package com.tenisreserve.pagos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.tenisreserve.avisos.AvisosDeReserva;
import com.tenisreserve.espejo.EspejoEnVivo;
import com.tenisreserve.pagos.PasarelaDePagos.PagoInformado;
import com.tenisreserve.pagos.PasarelaDePagos.PedidoDePreferencia;
import com.tenisreserve.pagos.PasarelaDePagos.Preferencia;
import com.tenisreserve.reservas.ConsultaDeReservas;
import com.tenisreserve.reservas.PuntajeDeAsistencia;
import com.tenisreserve.reservas.ReservasService;
import com.tenisreserve.reservas.PuntajeDeAsistencia.RequisitoDePago;
import com.tenisreserve.reservas.ConsultaDeReservas.Fila;

/**
 * Fase 4: cobrar una reserva con Checkout Pro, entero o dividido entre dos jugadores ("Pagá tu
 * mitad"), y aplicar lo que informa Mercado Pago.
 *
 * <p>Reglas: el precio, la seña y cada parte los calcula el servidor (la suma de las partes es lo
 * que se cobra online: el precio, o la seña del club; el resto se paga en el club);
 * cada link está atado a una parte, a quien paga y a su monto; un pago se aplica una sola vez
 * (mp_payment_id único); la reserva se confirma solo cuando todas sus partes están pagas.
 */
@Service
public class PagosService {

    private static final Logger log = LoggerFactory.getLogger(PagosService.class);
    private static final SecureRandom AZAR = new SecureRandom();
    private static final DateTimeFormatter TITULO = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.forLanguageTag("es-AR"));

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final TransactionTemplate tx;
    private final PasarelaDePagos pasarela;
    private final Reintegros reintegros;
    private final ConsultaDeReservas consulta;
    private final EspejoEnVivo espejo;
    private final AvisosDeReserva avisos;
    private final PuntajeDeAsistencia puntaje;
    private final ReservasService reservas;
    private final Duration duracionHoldDividido;
    private final String moneda;

    public PagosService(JdbcClient jdbc, Clock reloj, TransactionTemplate tx, PasarelaDePagos pasarela,
            Reintegros reintegros, ConsultaDeReservas consulta, EspejoEnVivo espejo, PuntajeDeAsistencia puntaje, AvisosDeReserva avisos,
            ReservasService reservas,
            @Value("${app.pagos.duracion-hold-dividido:30m}") Duration duracionHoldDividido,
            @Value("${app.pagos.moneda:ARS}") String moneda) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.tx = tx;
        this.pasarela = pasarela;
        this.reintegros = reintegros;
        this.consulta = consulta;
        this.espejo = espejo;
        this.avisos = avisos;
        this.puntaje = puntaje;
        this.reservas = reservas;
        this.duracionHoldDividido = duracionHoldDividido;
        this.moneda = moneda;
    }

    // ---------- lo que ve el jugador ----------

    /** Una parte del precio: la del que reservó (1) o la del rival (2). */
    public record Parte(UUID id, int position, UUID holderId, String holderName, BigDecimal amount, String status,
            boolean mine, boolean paidByMe, String paidByName) {
    }

    /** Reintegros de plata que pagó este jugador. */
    public record ReintegroVisible(BigDecimal amount, String status, String reason, Instant requestedAt,
            Instant refundedAt) {
    }

    /** "Estado del pago": lo que necesitan las pantallas de pago, de dividir y de resultado. */
    public record EstadoDelPago(UUID bookingId, String bookingStatus, Instant holdExpiresAt, BigDecimal price,
            String currency, boolean split, boolean owner, String clubName, String courtName, String clubTimezone,
            Instant startAt, Instant endAt, List<Parte> shares, String inviteCode, boolean canSplit,
            boolean canCover, List<ReintegroVisible> refunds, boolean testMode,
            /** Lo que se cobra online (precio o seña), si es seña, y lo que queda para pagar en el club. */
            BigDecimal onlineAmount, boolean deposit, BigDecimal balanceAtClub,
            /** Puntaje alto y el club exime la seña: puede confirmar sin pagar online. Y si ya lo hizo. */
            boolean canWaiveDeposit, boolean depositWaived) {
    }

    /** Un link de Checkout Pro listo para abrir. */
    public record Checkout(UUID intentId, String checkoutUrl, BigDecimal amount, String currency, Instant expiresAt,
            boolean testMode) {
    }

    /** Lo que ve el rival antes de sumarse. */
    public record Invitacion(UUID bookingId, String ownerName, String clubName, String courtName,
            String clubTimezone, Instant startAt, Instant endAt, BigDecimal amount, Instant holdExpiresAt,
            String state) {
    }

    // ---------- filas internas ----------

    record Yo(UUID id, String name, String email) {
    }

    record ReservaPago(UUID id, UUID courtId, UUID userId, String status, BigDecimal price, boolean split,
            OffsetDateTime holdExpiresAt, OffsetDateTime startAt, OffsetDateTime endAt, OffsetDateTime createdAt,
            String splitInviteCode, BigDecimal onlineAmount, boolean deposit, boolean depositWaived) {

        boolean holdVivo(Instant ahora) {
            return "HOLD".equals(status) && holdExpiresAt != null && holdExpiresAt.toInstant().isAfter(ahora);
        }
    }

    record ParteFila(UUID id, UUID bookingId, int position, UUID holderUserId, BigDecimal amount, String status,
            UUID paidBy) {
    }

    record Intento(UUID id, UUID bookingId, UUID shareId, UUID payerUserId, BigDecimal amount, String currency,
            String status, String checkoutUrl, OffsetDateTime expiresAt) {
    }

    // ---------- consultas ----------

    public EstadoDelPago estado(String uid, UUID reservaId) {
        return tx.execute(s -> {
            Yo yo = yo(uid);
            ReservaPago r = reserva(reservaId, false);
            exigirParticipante(r, yo);
            return armarEstado(r, yo);
        });
    }

    public Invitacion verInvitacion(String uid, String codigo) {
        return tx.execute(s -> {
            yo(uid);
            ReservaPago r = porCodigo(codigo, false);
            Fila f = consulta.porId(r.id()).orElseThrow(ErrorDePago::noEncontrada);
            ParteFila rival = partes(r.id()).stream().filter(p -> p.position() == 2).findFirst()
                    .orElseThrow(ErrorDePago::noEncontrada);
            String estado = !r.holdVivo(reloj.instant()) ? "EXPIRED"
                    : rival.holderUserId() != null || !"PENDING".equals(rival.status()) ? "TAKEN" : "OPEN";
            String dueno = jdbc.sql("SELECT name FROM users WHERE id = :u").param("u", r.userId())
                    .query(String.class).single();
            return new Invitacion(r.id(), primerNombre(dueno), f.clubName(), f.courtName(), f.clubTimezone(),
                    f.startAt(), f.endAt(), rival.amount(), instante(r.holdExpiresAt()), estado);
        });
    }

    // ---------- pagar todo, dividir, sumarse, cubrir ----------

    /** Pagar todo: un solo link por el precio completo, para quien reservó. */
    public Checkout pagarTodo(String uid, UUID reservaId) {
        return checkout(uid, reservaId, (yo, r, partes) -> {
            exigirDueno(r, yo);
            if (r.split()) {
                throw ErrorDePago.conflicto("RESERVA_DIVIDIDA",
                        "Esta reserva está dividida: cada uno paga su parte.");
            }
            return partes.get(0);
        });
    }

    /** Pagar mi parte (o la del rival, si quien reservó la quiere cubrir con este mismo endpoint). */
    public Checkout pagarParte(String uid, UUID reservaId, UUID jugadorId) {
        return checkout(uid, reservaId, (yo, r, partes) -> {
            ParteFila parte = partes.stream().filter(p -> jugadorId.equals(p.holderUserId())).findFirst()
                    .orElseThrow(ErrorDePago::noEncontrada);
            boolean propia = yo.id().equals(jugadorId);
            boolean cubre = yo.id().equals(r.userId()) && parte.position() == 2;
            if (!propia && !cubre) {
                // Nadie paga ni ve el link de otro (salvo quien reservó, que puede cubrir al rival).
                throw ErrorDePago.noEncontrada();
            }
            return parte;
        });
    }

    /** Quien reservó paga la mitad que falta, se haya sumado o no el rival. */
    public Checkout cubrir(String uid, UUID reservaId) {
        return checkout(uid, reservaId, (yo, r, partes) -> {
            exigirDueno(r, yo);
            if (!r.split()) {
                throw ErrorDePago.conflicto("RESERVA_NO_DIVIDIDA", "Esta reserva no está dividida.");
            }
            return partes.stream().filter(p -> p.position() == 2).findFirst().orElseThrow();
        });
    }

    /**
     * Reservar sin seña: si el club exime de la seña a quien tiene puntaje de asistencia alto, quien
     * reservó confirma el turno sin pagar online y paga todo en el club. Un link que haya abierto
     * antes queda viejo: si igual lo paga, se le reintegra.
     */
    public EstadoDelPago eximirSena(String uid, UUID reservaId) {
        return tx.execute(s -> {
            Yo yo = yo(uid);
            ReservaPago r = reserva(reservaId, true);
            exigirDueno(r, yo);
            if (r.depositWaived()) {
                return armarEstado(r, yo);
            }
            exigirHoldVivo(r, reloj.instant());
            if (r.split()) {
                throw ErrorDePago.conflicto("RESERVA_DIVIDIDA", "Esta reserva está dividida: cada uno paga su parte.");
            }
            if (!puedeEximir(r)) {
                throw ErrorDePago.conflicto("SIN_EXENCION", "Para este turno el club pide pagar online.");
            }
            int pagadas = jdbc.sql("SELECT count(*) FROM payment_shares WHERE booking_id = :b AND status <> 'PENDING'")
                    .param("b", r.id()).query(Integer.class).single();
            if (pagadas > 0) {
                throw ErrorDePago.conflicto("YA_PAGADA", "Esta reserva ya está paga.");
            }
            jdbc.sql("UPDATE payment_intents SET status = 'SUPERSEDED' WHERE booking_id = :b AND status = 'OPEN'")
                    .param("b", r.id()).update();
            jdbc.sql("""
                    UPDATE bookings SET online_amount = 0, deposit = false, deposit_waived = true, updated_at = now()
                    WHERE id = :id
                    """).param("id", r.id()).update();
            confirmar(r);
            log.info("Reserva {} confirmada sin seña (puntaje alto, el club la exime)", r.id());
            reflejar(r.id());
            return armarEstado(reserva(r.id(), false), yo);
        });
    }

    /** "Pagá tu mitad": parte el precio en dos, extiende el HOLD y devuelve el código para el rival. */
    public EstadoDelPago dividir(String uid, UUID reservaId) {
        return tx.execute(s -> {
            Instant ahora = reloj.instant();
            Yo yo = yo(uid);
            ReservaPago r = reserva(reservaId, true);
            exigirDueno(r, yo);
            if (r.split()) {
                return armarEstado(r, yo);
            }
            exigirHoldVivo(r, ahora);
            List<ParteFila> partes = asegurarPartes(r);
            ParteFila mia = partes.get(0);
            if (!"PENDING".equals(mia.status())) {
                throw ErrorDePago.conflicto("YA_PAGADA", "Esta reserva ya está paga.");
            }
            // Se divide lo que se cobra online (precio o seña). La parte de quien reservó se lleva el
            // centavo impar: la suma siempre da exacto.
            BigDecimal total = mia.amount();
            BigDecimal suya = total.divide(BigDecimal.TWO, 2, RoundingMode.UP);
            BigDecimal delRival = total.subtract(suya);
            if (delRival.signum() <= 0) {
                throw ErrorDePago.conflicto("NO_DIVISIBLE", "Este turno no se puede dividir.");
            }
            jdbc.sql("UPDATE payment_shares SET amount = :m, updated_at = now() WHERE id = :id")
                    .param("m", suya).param("id", mia.id()).update();
            jdbc.sql("INSERT INTO payment_shares (booking_id, position, amount) VALUES (:b, 2, :m)")
                    .param("b", r.id()).param("m", delRival).update();
            jdbc.sql("UPDATE booking_players SET share_amount = :m WHERE booking_id = :b AND user_id = :u")
                    .param("m", suya).param("b", r.id()).param("u", r.userId()).update();
            // Los links por el total ya no sirven: si alguien los paga igual, se le reintegra.
            jdbc.sql("UPDATE payment_intents SET status = 'SUPERSEDED' WHERE booking_id = :b AND status = 'OPEN'")
                    .param("b", r.id()).update();
            Instant vence = r.createdAt().toInstant().plus(duracionHoldDividido);
            if (vence.isBefore(r.holdExpiresAt().toInstant())) {
                vence = r.holdExpiresAt().toInstant();
            }
            if (vence.isAfter(r.startAt().toInstant())) {
                vence = r.startAt().toInstant();
            }
            jdbc.sql("""
                    UPDATE bookings SET split = true, split_at = :ahora, split_invite_code = :codigo,
                           hold_expires_at = :vence, updated_at = now()
                    WHERE id = :id
                    """).param("ahora", utc(ahora)).param("codigo", codigoNuevo()).param("vence", utc(vence))
                    .param("id", r.id()).update();
            reflejar(r.id());
            return armarEstado(reserva(r.id(), false), yo);
        });
    }

    /** El rival se suma con el código: la parte 2 queda atada a él. */
    public EstadoDelPago sumarse(String uid, String codigo) {
        return tx.execute(s -> {
            Yo yo = yo(uid);
            ReservaPago r = porCodigo(codigo, true);
            if (yo.id().equals(r.userId())) {
                throw ErrorDePago.conflicto("ES_TU_RESERVA",
                        "Esta invitación es para tu rival. Mandale el link a quien juega con vos.");
            }
            exigirHoldVivo(r, reloj.instant());
            ParteFila rival = jdbc.sql("""
                    SELECT id, booking_id, position, holder_user_id, amount, status, paid_by FROM payment_shares
                    WHERE booking_id = :b AND position = 2 FOR UPDATE
                    """).param("b", r.id()).query(ParteFila.class).single();
            if (yo.id().equals(rival.holderUserId())) {
                return armarEstado(r, yo);
            }
            if (rival.holderUserId() != null || !"PENDING".equals(rival.status())) {
                throw ErrorDePago.conflicto("INVITACION_USADA", "Otra persona ya se sumó a este partido.");
            }
            jdbc.sql("UPDATE payment_shares SET holder_user_id = :u, updated_at = now() WHERE id = :id")
                    .param("u", yo.id()).param("id", rival.id()).update();
            jdbc.sql("""
                    INSERT INTO booking_players (booking_id, user_id, share_amount) VALUES (:b, :u, :m)
                    ON CONFLICT (booking_id, user_id) DO NOTHING
                    """).param("b", r.id()).param("u", yo.id()).param("m", rival.amount()).update();
            // El código se usa una sola vez.
            jdbc.sql("UPDATE bookings SET split_invite_code = NULL, updated_at = now() WHERE id = :id")
                    .param("id", r.id()).update();
            return armarEstado(reserva(r.id(), false), yo);
        });
    }

    @FunctionalInterface
    private interface ElegirParte {
        ParteFila elegir(Yo yo, ReservaPago r, List<ParteFila> partes);
    }

    private record Preparado(UUID intentId, UUID reservaId, UUID parteId, UUID pagador, BigDecimal monto,
            String titulo, String email, Instant vence, Checkout yaHecho) {
    }

    /**
     * Arma un link: valida y elige la parte en una transacción, pide la preferencia a Mercado Pago
     * fuera de ella (no se retiene la fila mientras se espera la red) y la guarda en otra, volviendo a
     * validar que la parte siga pendiente y con el mismo monto. Reusa el link abierto si ya había uno.
     */
    private Checkout checkout(String uid, UUID reservaId, ElegirParte elegir) {
        Preparado p = tx.execute(s -> {
            Instant ahora = reloj.instant();
            Yo yo = yo(uid);
            ReservaPago r = reserva(reservaId, true);
            exigirParticipante(r, yo);
            exigirHoldVivo(r, ahora);
            List<ParteFila> todas = asegurarPartes(r);
            r = reserva(reservaId, false);
            ParteFila parte = elegir.elegir(yo, r, todas);
            if (!"PENDING".equals(parte.status())) {
                throw ErrorDePago.conflicto("PARTE_PAGADA", "Esta parte ya está paga.");
            }
            Optional<Intento> abierto = jdbc.sql("""
                    SELECT id, booking_id, share_id, payer_user_id, amount, currency, status, checkout_url, expires_at
                    FROM payment_intents
                    WHERE share_id = :s AND payer_user_id = :u AND status = 'OPEN' AND amount = :m
                      AND expires_at = :vence
                    ORDER BY created_at DESC LIMIT 1
                    """).param("s", parte.id()).param("u", yo.id()).param("m", parte.amount())
                    .param("vence", r.holdExpiresAt()).query(Intento.class).optional();
            if (abierto.isPresent()) {
                Intento i = abierto.get();
                return new Preparado(i.id(), r.id(), parte.id(), yo.id(), i.amount(), null, null, null,
                        new Checkout(i.id(), i.checkoutUrl(), i.amount(), i.currency(), instante(i.expiresAt()),
                                pasarela.esDePrueba()));
            }
            Fila f = consulta.porId(r.id()).orElseThrow(ErrorDePago::noEncontrada);
            String titulo = (r.deposit() ? "Seña · " : "") + "Cancha " + f.courtName() + " · " + f.clubName() + " · "
                    + TITULO.format(f.startAt().atZone(ZoneId.of(f.clubTimezone())));
            return new Preparado(UUID.randomUUID(), r.id(), parte.id(), yo.id(), parte.amount(), titulo, yo.email(),
                    r.holdExpiresAt().toInstant(), null);
        });
        if (p.yaHecho() != null) {
            return p.yaHecho();
        }
        Preferencia pref;
        try {
            pref = pasarela.crearPreferencia(new PedidoDePreferencia(p.intentId(), p.reservaId(), p.titulo(),
                    p.monto(), moneda, p.email(), p.vence()));
        } catch (RuntimeException e) {
            log.warn("Mercado Pago no creó la preferencia de la reserva {}: {}", p.reservaId(),
                    e.getClass().getSimpleName());
            throw new ErrorDePago(HttpStatus.BAD_GATEWAY, "MERCADO_PAGO_NO_RESPONDE",
                    "Mercado Pago no responde. Probá de nuevo en un momento.");
        }
        return tx.execute(s -> {
            ReservaPago r = reserva(p.reservaId(), true);
            exigirHoldVivo(r, reloj.instant());
            ParteFila parte = jdbc.sql("""
                    SELECT id, booking_id, position, holder_user_id, amount, status, paid_by FROM payment_shares
                    WHERE id = :id
                    """).param("id", p.parteId()).query(ParteFila.class).single();
            if (!"PENDING".equals(parte.status()) || parte.amount().compareTo(p.monto()) != 0) {
                throw ErrorDePago.conflicto("PARTE_CAMBIO", "La reserva cambió mientras armábamos el pago. Probá de nuevo.");
            }
            jdbc.sql("""
                    INSERT INTO payment_intents (id, booking_id, share_id, payer_user_id, amount, currency,
                                                 preference_id, checkout_url, expires_at)
                    VALUES (:id, :b, :s, :u, :m, :moneda, :pref, :url, :vence)
                    """).param("id", p.intentId()).param("b", p.reservaId()).param("s", p.parteId())
                    .param("u", p.pagador()).param("m", p.monto()).param("moneda", moneda).param("pref", pref.id())
                    .param("url", pref.urlDePago()).param("vence", utc(p.vence())).update();
            return new Checkout(p.intentId(), pref.urlDePago(), p.monto(), moneda, p.vence(), pasarela.esDePrueba());
        });
    }

    // ---------- lo que informa Mercado Pago ----------

    /** Qué pasó con un aviso, para el log y los tests. */
    public enum Aplicado { NUEVO, REPETIDO, SIN_REFERENCIA }

    /**
     * Aplica un pago: lo consulta a Mercado Pago (nunca se confía en el aviso), lo busca por su
     * referencia y lo aplica una sola vez. Un aviso repetido no cambia nada.
     */
    public Aplicado procesarPago(String mpPaymentId) {
        PagoInformado pago = pasarela.consultarPago(mpPaymentId);
        UUID referencia;
        try {
            referencia = UUID.fromString(String.valueOf(pago.referenciaExterna()));
        } catch (IllegalArgumentException e) {
            log.warn("Pago {} sin referencia nuestra: se ignora", mpPaymentId);
            return Aplicado.SIN_REFERENCIA;
        }
        return tx.execute(s -> aplicar(pago, referencia));
    }

    private Aplicado aplicar(PagoInformado pago, UUID referencia) {
        Optional<Intento> buscado = jdbc.sql("""
                SELECT id, booking_id, share_id, payer_user_id, amount, currency, status, checkout_url, expires_at
                FROM payment_intents WHERE id = :id
                """).param("id", referencia).query(Intento.class).optional();
        if (buscado.isEmpty()) {
            log.warn("Pago {} con una referencia que no es de ningún link nuestro", pago.id());
            return Aplicado.SIN_REFERENCIA;
        }
        // La fila de la reserva serializa todos los avisos de esa reserva (también los repetidos) y
        // los cambios de sus links (dividir, eximir la seña). El intento se vuelve a leer ya con la
        // reserva bloqueada: el de antes pudo quedar viejo (SUPERSEDED) mientras se esperaba.
        ReservaPago r = reserva(buscado.get().bookingId(), true);
        Intento intento = jdbc.sql("""
                SELECT id, booking_id, share_id, payer_user_id, amount, currency, status, checkout_url, expires_at
                FROM payment_intents WHERE id = :id FOR UPDATE
                """).param("id", referencia).query(Intento.class).single();
        String estado = estadoNuestro(pago.estado());
        record Existente(UUID id, String status) {
        }
        Optional<Existente> existente = jdbc.sql("SELECT id, status FROM payments WHERE mp_payment_id = :mp FOR UPDATE")
                .param("mp", pago.id()).query(Existente.class).optional();
        UUID pagoId;
        if (existente.isEmpty()) {
            pagoId = jdbc.sql("""
                    INSERT INTO payments (booking_id, user_id, mp_payment_id, status, amount, currency, received_at,
                                          intent_id, share_id)
                    VALUES (:b, :u, :mp, :estado, :m, :moneda, :ahora, :i, :s)
                    RETURNING id
                    """).param("b", r.id()).param("u", intento.payerUserId()).param("mp", pago.id())
                    .param("estado", "REFUNDED".equals(estado) ? "REJECTED" : estado)
                    .param("m", pago.monto() == null ? BigDecimal.ZERO : pago.monto())
                    .param("moneda", pago.moneda() == null ? moneda : pago.moneda())
                    .param("ahora", utc(reloj.instant())).param("i", intento.id()).param("s", intento.shareId())
                    .query(UUID.class).single();
        } else {
            Existente e = existente.get();
            pagoId = e.id();
            if (e.status().equals(estado) || "REFUNDED".equals(e.status())) {
                return Aplicado.REPETIDO;
            }
            if ("REFUNDED".equals(estado)) {
                if ("APPROVED".equals(e.status())) {
                    // Lo reintegraron desde el panel de Mercado Pago o hubo un contracargo sobre un pago
                    // que pagaba una parte: la parte deja de estar paga y, si el turno todavía no
                    // empezó, la reserva se cancela (no se juega gratis) y se libera el turno.
                    reintegros.revertidoEnMercadoPago(pagoId);
                    if (reservas.cancelarPorPagoRevertido(r.id())) {
                        log.info("Pago {} revertido en Mercado Pago: se cancela la reserva {}", pago.id(), r.id());
                    } else {
                        log.warn("Pago {} revertido en Mercado Pago sobre la reserva {}, que ya empezó o no está activa",
                                pago.id(), r.id());
                    }
                    reflejar(r.id());
                } else if ("REFUND_PENDING".equals(e.status())) {
                    // Ya lo estábamos reintegrando: queda hecho.
                    reintegros.marcarReintegrado(pagoId, null);
                }
                return Aplicado.NUEVO;
            }
            if ("REFUND_PENDING".equals(e.status()) || "APPROVED".equals(e.status())) {
                return Aplicado.REPETIDO;
            }
            jdbc.sql("UPDATE payments SET status = :estado, updated_at = now() WHERE id = :id")
                    .param("estado", estado).param("id", pagoId).update();
        }
        if ("APPROVED".equals(estado)) {
            aprobar(pagoId, pago, intento, r);
        }
        reflejar(r.id());
        return Aplicado.NUEVO;
    }

    private void aprobar(UUID pagoId, PagoInformado pago, Intento intento, ReservaPago r) {
        Instant ahora = reloj.instant();
        ParteFila parte = jdbc.sql("""
                SELECT id, booking_id, position, holder_user_id, amount, status, paid_by FROM payment_shares
                WHERE id = :id FOR UPDATE
                """).param("id", intento.shareId()).query(ParteFila.class).single();
        String motivo = null;
        if (pago.monto() == null || pago.monto().compareTo(intento.amount()) != 0
                || !intento.currency().equals(pago.moneda())) {
            motivo = Reintegros.MONTO_DISTINTO;
            log.warn("Pago {} por un monto o moneda que no es el del link: se reintegra", pago.id());
        } else if (!"OPEN".equals(intento.status()) || parte.amount().compareTo(intento.amount()) != 0) {
            // Un link viejo, o uno por un monto que ya no es el de la parte (por ejemplo, por el total
            // de una reserva que después se dividió): no se aplica, se reintegra.
            motivo = Reintegros.LINK_VIEJO;
        } else if (!"PENDING".equals(parte.status())) {
            motivo = Reintegros.PAGO_DUPLICADO;
        } else if (!"HOLD".equals(r.status()) && !"EXPIRED".equals(r.status())) {
            motivo = "CONFIRMED".equals(r.status()) ? Reintegros.PAGO_DUPLICADO : Reintegros.RESERVA_NO_ACTIVA;
        }
        if (motivo != null) {
            reintegros.pedir(pagoId, null, motivo);
            return;
        }
        jdbc.sql("""
                UPDATE payment_shares SET status = 'PAID', paid_by = :u, paid_at = :ahora, updated_at = now()
                WHERE id = :id
                """).param("u", intento.payerUserId()).param("ahora", utc(ahora)).param("id", parte.id()).update();
        if (parte.holderUserId() != null) {
            jdbc.sql("UPDATE booking_players SET payment_status = 'PAID' WHERE booking_id = :b AND user_id = :u")
                    .param("b", r.id()).param("u", parte.holderUserId()).update();
        }
        boolean todasPagas = jdbc.sql("SELECT count(*) FROM payment_shares WHERE booking_id = :b AND status <> 'PAID'")
                .param("b", r.id()).query(Integer.class).single() == 0;
        if ("HOLD".equals(r.status())) {
            if (todasPagas) {
                confirmar(r);
            }
            return;
        }
        // La reserva ya se había vencido cuando entró el pago.
        if (!todasPagas) {
            reintegros.alLiberarse(r.id(), null, Reintegros.FALTO_EL_OTRO_PAGO);
            return;
        }
        if (!r.startAt().toInstant().isAfter(ahora) || turnoOcupado(r)) {
            log.info("Pago aprobado tarde para la reserva {}: el turno ya no está, se reintegra", r.id());
            reintegros.alLiberarse(r.id(), null, Reintegros.TURNO_YA_TOMADO);
            return;
        }
        log.info("Pago aprobado tarde para la reserva {}: el turno sigue libre, se confirma", r.id());
        confirmar(r);
    }

    private void confirmar(ReservaPago r) {
        jdbc.sql("UPDATE bookings SET status = 'CONFIRMED', updated_at = now() WHERE id = :id")
                .param("id", r.id()).update();
        // Fase 5: "¡Turno confirmado!" a cada jugador (bandeja + push después del commit).
        avisos.confirmada(r.id(), reloj.instant());
        jdbc.sql("""
                UPDATE waitlist_entries SET status = 'ACCEPTED', updated_at = now()
                WHERE offered_booking_id = :b AND status = 'OFFERED'
                """).param("b", r.id()).update();
    }

    /** Con el mismo candado de turno que usan reservas y lista de espera. */
    private boolean turnoOcupado(ReservaPago r) {
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))) AS candado")
                .param("k", "turno:" + r.courtId() + ":" + r.startAt().toInstant().getEpochSecond())
                .query(Integer.class).single();
        return jdbc.sql("""
                SELECT count(*) FROM bookings WHERE court_id = :c AND id <> :id AND status IN ('HOLD', 'CONFIRMED')
                  AND tstzrange(start_at, end_at, '[)') && tstzrange(:inicio, :fin, '[)')
                """).param("c", r.courtId()).param("id", r.id()).param("inicio", r.startAt())
                .param("fin", r.endAt()).query(Integer.class).single() > 0;
    }

    static String estadoNuestro(String estadoMp) {
        return switch (estadoMp == null ? "" : estadoMp) {
            case "approved" -> "APPROVED";
            case "rejected" -> "REJECTED";
            case "cancelled" -> "CANCELLED";
            case "refunded", "charged_back" -> "REFUNDED";
            default -> "PENDING"; // pending, in_process, authorized, in_mediation
        };
    }

    // ---------- piezas ----------

    private EstadoDelPago armarEstado(ReservaPago r, Yo yo) {
        Instant ahora = reloj.instant();
        Fila f = consulta.porId(r.id()).orElseThrow(ErrorDePago::noEncontrada);
        boolean dueno = yo.id().equals(r.userId());
        // Si todavía no se armó ningún pago, se muestra lo que se cobraría.
        BigDecimal online = r.onlineAmount() != null ? r.onlineAmount() : montoOnline(r);
        boolean esSena = !r.depositWaived() && online.compareTo(r.price()) < 0;
        record ParteVista(UUID id, int position, UUID holderUserId, String holderName, BigDecimal amount,
                String status, UUID paidBy, String paidByName) {
        }
        List<ParteVista> filas = jdbc.sql("""
                SELECT s.id, s.position, s.holder_user_id, h.name AS holder_name, s.amount, s.status, s.paid_by,
                       pb.name AS paid_by_name
                FROM payment_shares s
                LEFT JOIN users h ON h.id = s.holder_user_id
                LEFT JOIN users pb ON pb.id = s.paid_by
                WHERE s.booking_id = :b ORDER BY s.position
                """).param("b", r.id()).query(ParteVista.class).list();
        List<Parte> partes = r.depositWaived() ? List.<Parte>of() : filas.isEmpty()
                ? List.of(new Parte(null, 1, r.userId(), primerNombre(nombre(r.userId())), online, "PENDING",
                        dueno, false, null))
                : filas.stream().map(p -> new Parte(p.id(), p.position(), p.holderUserId(),
                        primerNombre(p.holderName()), p.amount(), p.status(), yo.id().equals(p.holderUserId()),
                        yo.id().equals(p.paidBy()), primerNombre(p.paidByName()))).toList();
        boolean vivo = r.holdVivo(ahora);
        boolean nadiePago = partes.stream().allMatch(p -> "PENDING".equals(p.status()));
        boolean rivalPendiente = partes.stream().anyMatch(p -> p.position() == 2 && "PENDING".equals(p.status()));
        List<ReintegroVisible> reintegrosMios = jdbc.sql("""
                SELECT amount, status, refund_reason AS reason, refund_requested_at AS requested_at, refunded_at
                FROM payments WHERE booking_id = :b AND user_id = :u AND status IN ('REFUND_PENDING', 'REFUNDED')
                ORDER BY refund_requested_at
                """).param("b", r.id()).param("u", yo.id())
                .query((rs, n) -> new ReintegroVisible(rs.getBigDecimal("amount"), rs.getString("status"),
                        rs.getString("reason"), instante(rs.getObject("requested_at", OffsetDateTime.class)),
                        instante(rs.getObject("refunded_at", OffsetDateTime.class))))
                .list();
        return new EstadoDelPago(r.id(), r.status(), instante(r.holdExpiresAt()), r.price(), moneda, r.split(), dueno,
                f.clubName(), f.courtName(), f.clubTimezone(), f.startAt(), f.endAt(), partes,
                dueno && r.split() && vivo ? r.splitInviteCode() : null,
                dueno && !r.split() && vivo && nadiePago,
                dueno && r.split() && vivo && rivalPendiente,
                reintegrosMios, pasarela.esDePrueba(), online, esSena, r.price().subtract(online),
                dueno && vivo && !r.split() && nadiePago && puedeEximir(r), r.depositWaived());
    }

    /**
     * Crea las partes la primera vez que se paga: una sola, del que reservó, por lo que se cobra
     * online. Eso es la seña que fija el club (el resto se paga en el club), o el turno completo si
     * el club no cobra seña o si el jugador tiene puntaje de asistencia bajo.
     */
    private List<ParteFila> asegurarPartes(ReservaPago r) {
        List<ParteFila> partes = partes(r.id());
        if (!partes.isEmpty()) {
            return partes;
        }
        BigDecimal online = montoOnline(r);
        jdbc.sql("UPDATE bookings SET online_amount = :o, deposit = :d, updated_at = now() WHERE id = :id")
                .param("o", online).param("d", online.compareTo(r.price()) < 0).param("id", r.id()).update();
        jdbc.sql("""
                INSERT INTO payment_shares (booking_id, position, holder_user_id, amount) VALUES (:b, 1, :u, :m)
                """).param("b", r.id()).param("u", r.userId()).param("m", online).update();
        return partes(r.id());
    }

    /** El club exime la seña y quien reservó tiene puntaje alto (lo decide solo el servidor). */
    private boolean puedeEximir(ReservaPago r) {
        record Exencion(boolean waiveDepositHighScore, int attendanceScore) {
        }
        Exencion e = jdbc.sql("""
                SELECT cl.waive_deposit_high_score, u.attendance_score FROM bookings b
                JOIN courts co ON co.id = b.court_id JOIN clubs cl ON cl.id = co.club_id JOIN users u ON u.id = b.user_id
                WHERE b.id = :id
                """).param("id", r.id()).query(Exencion.class).single();
        return e.waiveDepositHighScore()
                && puntaje.requisito(e.attendanceScore()) == RequisitoDePago.DEPOSIT_WAIVABLE;
    }

    private BigDecimal montoOnline(ReservaPago r) {
        record Regla(int depositPercent, int attendanceScore) {
        }
        Regla regla = jdbc.sql("""
                SELECT cl.deposit_percent, u.attendance_score FROM bookings b
                JOIN courts co ON co.id = b.court_id JOIN clubs cl ON cl.id = co.club_id JOIN users u ON u.id = b.user_id
                WHERE b.id = :id
                """).param("id", r.id()).query(Regla.class).single();
        boolean completo = puntaje.requisito(regla.attendanceScore()) == RequisitoDePago.FULL
                || regla.depositPercent() >= 100;
        if (completo || r.price().signum() <= 0) {
            return r.price();
        }
        BigDecimal sena = r.price().multiply(BigDecimal.valueOf(regla.depositPercent()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return sena.signum() > 0 ? sena : r.price();
    }

    private List<ParteFila> partes(UUID reservaId) {
        return jdbc.sql("""
                SELECT id, booking_id, position, holder_user_id, amount, status, paid_by FROM payment_shares
                WHERE booking_id = :b ORDER BY position
                """).param("b", reservaId).query(ParteFila.class).list();
    }

    private Yo yo(String uid) {
        return jdbc.sql("SELECT id, name, email FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL")
                .param("uid", uid).query(Yo.class).optional()
                .orElseThrow(() -> new ErrorDePago(HttpStatus.FORBIDDEN, "CUENTA_NO_DISPONIBLE",
                        "Tu cuenta no está disponible."));
    }

    private String nombre(UUID usuario) {
        return jdbc.sql("SELECT name FROM users WHERE id = :u").param("u", usuario).query(String.class).single();
    }

    private static final String COLUMNAS_RESERVA = """
            SELECT id, court_id, user_id, status, price, split, hold_expires_at, start_at, end_at, created_at,
                   split_invite_code, online_amount, deposit, deposit_waived FROM bookings
            """;

    private ReservaPago reserva(UUID id, boolean bloquear) {
        return jdbc.sql(COLUMNAS_RESERVA + " WHERE id = :id" + (bloquear ? " FOR UPDATE" : ""))
                .param("id", id).query(ReservaPago.class).optional().orElseThrow(ErrorDePago::noEncontrada);
    }

    private ReservaPago porCodigo(String codigo, boolean bloquear) {
        if (codigo == null || !codigo.matches("[A-Za-z0-9_-]{20,64}")) {
            throw invitacionInvalida();
        }
        return jdbc.sql(COLUMNAS_RESERVA + " WHERE split_invite_code = :c" + (bloquear ? " FOR UPDATE" : ""))
                .param("c", codigo).query(ReservaPago.class).optional().orElseThrow(PagosService::invitacionInvalida);
    }

    private static ErrorDePago invitacionInvalida() {
        return new ErrorDePago(HttpStatus.NOT_FOUND, "INVITACION_INVALIDA",
                "Este link de invitación no existe o ya se usó.");
    }

    private void exigirParticipante(ReservaPago r, Yo yo) {
        if (yo.id().equals(r.userId())) {
            return;
        }
        boolean rival = jdbc.sql("""
                SELECT count(*) FROM payment_shares WHERE booking_id = :b AND holder_user_id = :u
                """).param("b", r.id()).param("u", yo.id()).query(Integer.class).single() > 0;
        if (!rival) {
            // 404 aunque exista: no se revela la reserva de otro.
            throw ErrorDePago.noEncontrada();
        }
    }

    private static void exigirDueno(ReservaPago r, Yo yo) {
        if (!yo.id().equals(r.userId())) {
            throw ErrorDePago.noEncontrada();
        }
    }

    private static void exigirHoldVivo(ReservaPago r, Instant ahora) {
        if ("CONFIRMED".equals(r.status())) {
            throw ErrorDePago.conflicto("YA_CONFIRMADA", "Esta reserva ya está confirmada.");
        }
        if (!r.holdVivo(ahora)) {
            throw ErrorDePago.conflicto("HOLD_VENCIDO",
                    "Se venció el tiempo para pagar y el turno se liberó. Si sigue libre, podés reservarlo de nuevo.");
        }
    }

    private void reflejar(UUID reservaId) {
        Runnable accion = () -> consulta.porId(reservaId).ifPresent(f -> espejo.publicar(f.enVivo()));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accion.run();
                }
            });
        } else {
            accion.run();
        }
    }

    private static String codigoNuevo() {
        byte[] b = new byte[24];
        AZAR.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String primerNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return null;
        }
        return nombre.trim().split("\\s+")[0];
    }

    static Instant instante(OffsetDateTime valor) {
        return valor == null ? null : valor.toInstant();
    }

    static OffsetDateTime utc(Instant instante) {
        return instante == null ? null : instante.atOffset(ZoneOffset.UTC);
    }
}
