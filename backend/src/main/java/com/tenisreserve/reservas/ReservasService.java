package com.tenisreserve.reservas;

import static com.tenisreserve.reservas.Apoyo.utc;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.tenisreserve.avisos.AvisosDeReserva;
import com.tenisreserve.canchas.Turno;
import com.tenisreserve.club.Auditoria;
import com.tenisreserve.espejo.EspejoEnVivo;
import com.tenisreserve.pagos.Reintegros;
import com.tenisreserve.reservas.Apoyo.Jugador;
import com.tenisreserve.reservas.CandadoDeTurno.Candado;
import com.tenisreserve.reservas.ConsultaDeReservas.Fila;
import com.tenisreserve.reservas.PuntajeDeAsistencia.Hecho;

/**
 * Reservas con HOLD: tomar un turno por unos minutos mientras se paga (Fase 4), verlas y cancelarlas
 * según la política del club. La doble reserva la impide la exclusión de PostgreSQL; el candado de
 * Redis solo hace que el segundo pedido falle rápido y con un mensaje claro.
 */
@Service
public class ReservasService {

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final TransactionTemplate tx;
    private final Apoyo apoyo;
    private final CandadoDeTurno candados;
    private final LimiteDeReservas limite;
    private final ConsultaDeReservas consulta;
    private final ListaDeEsperaService lista;
    private final PuntajeDeAsistencia puntaje;
    private final EspejoEnVivo espejo;
    private final Reintegros reintegros;
    private final Auditoria auditoria;
    private final AvisosDeReserva avisos;
    private final Duration duracionHold;
    private final int maxHolds;
    private final boolean exigirTelefono;

    private final boolean exigirDobleVerificacion;

    public ReservasService(JdbcClient jdbc, Clock reloj, TransactionTemplate tx, Apoyo apoyo,
            CandadoDeTurno candados, LimiteDeReservas limite, ConsultaDeReservas consulta,
            ListaDeEsperaService lista, PuntajeDeAsistencia puntaje, EspejoEnVivo espejo, Reintegros reintegros,
            Auditoria auditoria, AvisosDeReserva avisos,
            @Value("${app.reservas.duracion-hold:10m}") Duration duracionHold,
            @Value("${app.reservas.max-holds-por-usuario:2}") int maxHolds,
            @Value("${app.reservas.exigir-telefono-verificado:false}") boolean exigirTelefono,
            @Value("${app.admin.exigir-doble-verificacion:true}") boolean exigirDobleVerificacion) {
        this.exigirDobleVerificacion = exigirDobleVerificacion;
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.tx = tx;
        this.apoyo = apoyo;
        this.candados = candados;
        this.limite = limite;
        this.consulta = consulta;
        this.lista = lista;
        this.puntaje = puntaje;
        this.espejo = espejo;
        this.reintegros = reintegros;
        this.avisos = avisos;
        this.duracionHold = duracionHold;
        this.maxHolds = maxHolds;
        this.exigirTelefono = exigirTelefono;
        this.auditoria = auditoria;
    }

    /** Toma el turno en HOLD. El precio y el horario de fin salen del servidor. */
    public Reserva crear(String uid, UUID canchaId, Instant inicio, int duracionMinutos) {
        limite.contar(uid);
        Candado candado = candados.tomar(canchaId, inicio).orElseThrow(() -> new ErrorDeReserva(
                HttpStatus.CONFLICT, "TURNO_TOMADO",
                "Otra persona está tomando este turno en este mismo momento. Podés anotarte en la lista de espera."));
        try {
            UUID id = tx.execute(estado -> crearEnTransaccion(uid, canchaId, inicio, duracionMinutos));
            return consulta.vista(consulta.porId(id).orElseThrow());
        } finally {
            candados.soltar(candado);
        }
    }

    private UUID crearEnTransaccion(String uid, UUID canchaId, Instant inicio, int duracionMinutos) {
        Instant ahora = reloj.instant();
        Jugador jugador = apoyo.bloquearJugador(uid);
        if (exigirTelefono && !jugador.phoneVerified()) {
            throw new ErrorDeReserva(HttpStatus.FORBIDDEN, "TELEFONO_NO_VERIFICADO",
                    "Verificá tu teléfono para poder reservar.");
        }
        int holds = jdbc.sql("""
                SELECT count(*) FROM bookings WHERE user_id = :u AND status = 'HOLD' AND hold_expires_at > :ahora
                """).param("u", jugador.id()).param("ahora", utc(ahora)).query(Integer.class).single();
        if (holds >= maxHolds) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "MAXIMO_DE_HOLDS",
                    "Ya tenés " + maxHolds + " turnos esperando pago. Pagá o soltá uno para tomar otro.");
        }

        // Ordena contra un bloqueo o una reserva manual del panel (toman la cancha con FOR UPDATE);
        // dos jugadores no se frenan entre sí: para eso está la exclusión de la base.
        jdbc.sql("SELECT id FROM courts WHERE id = :id FOR SHARE").param("id", canchaId).query(UUID.class).optional();
        Turno turno = apoyo.turno(canchaId, inicio, duracionMinutos);
        switch (turno.status()) {
            case FREE -> { }
            case BOOKED -> throw ErrorDeReserva.turnoTomado();
            case BLOCKED -> throw new ErrorDeReserva(HttpStatus.CONFLICT, "TURNO_BLOQUEADO",
                    "El club bloqueó la cancha en ese horario.");
            case PAST -> throw new ErrorDeReserva(HttpStatus.BAD_REQUEST, "TURNO_PASADO", "Ese turno ya pasó.");
        }

        UUID id;
        try {
            id = jdbc.sql("""
                    INSERT INTO bookings (court_id, user_id, start_at, end_at, status, hold_expires_at, price)
                    VALUES (:c, :u, :inicio, :fin, 'HOLD', :vence, :precio) RETURNING id
                    """).param("c", canchaId).param("u", jugador.id()).param("inicio", utc(turno.startAt()))
                    .param("fin", utc(turno.endAt())).param("vence", utc(ahora.plus(duracionHold)))
                    .param("precio", turno.price()).query(UUID.class).single();
        } catch (DataAccessException e) {
            if ("23P01".equals(Apoyo.sqlState(e))) {
                throw ErrorDeReserva.turnoTomado();
            }
            throw e;
        }
        jdbc.sql("INSERT INTO booking_players (booking_id, user_id, share_amount) VALUES (:b, :u, :monto)")
                .param("b", id).param("u", jugador.id()).param("monto", turno.price()).update();
        reflejar(id);
        return id;
    }

    @Transactional(readOnly = true)
    public Reserva ver(String uid, UUID id) {
        return consulta.vista(consulta.visible(id, uid).orElseThrow(ErrorDeReserva::noEncontrada));
    }

    /** Próximas (activas y sin terminar, de la más cercana a la más lejana) y pasadas (el resto). */
    public record MisReservas(List<Reserva> upcoming, List<Reserva> past) {
    }

    @Transactional(readOnly = true)
    public MisReservas mias(String uid) {
        Instant ahora = reloj.instant();
        List<Reserva> todas = consulta.delUsuario(uid).stream().map(consulta::vista).toList();
        List<Reserva> proximas = todas.stream()
                .filter(r -> ("HOLD".equals(r.status()) || "CONFIRMED".equals(r.status())) && r.endAt().isAfter(ahora))
                .sorted((a, b) -> a.startAt().compareTo(b.startAt())).toList();
        List<Reserva> pasadas = todas.stream().filter(r -> !proximas.contains(r)).toList();
        return new MisReservas(proximas, pasadas);
    }

    /**
     * Cancela según la política del club: un HOLD se suelta siempre; una confirmada se puede cancelar
     * hasta que empieza, y si es dentro del plazo sin penalidad cuenta como cancelación tardía (baja el
     * puntaje del jugador; si cancela el admin del club, no). Lo pagado se reintegra si es un HOLD, si se
     * cancela a tiempo o si cancela el club; cuando quien reservó cancela tarde o con seña, no se le
     * devuelve lo suyo, pero lo que pagó otro jugador se reintegra siempre. El turno liberado va a la
     * lista de espera.
     */
    @Transactional
    public Reserva cancelar(String uid, UUID id, boolean conSegundoFactor) {
        Instant ahora = reloj.instant();
        Fila f = consulta.visible(id, uid).orElseThrow(ErrorDeReserva::noEncontrada);
        String estado = jdbc.sql("SELECT status FROM bookings WHERE id = :id FOR UPDATE").param("id", id)
                .query(String.class).single();
        if (!"HOLD".equals(estado) && !"CONFIRMED".equals(estado)) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "NO_CANCELABLE", "Esta reserva ya no está activa.");
        }
        if (!ahora.isBefore(f.startAt())) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "YA_EMPEZO", "El turno ya empezó: no se puede cancelar.");
        }
        // Una reserva manual la cargó el club para alguien que llamó: cancelarla es cosa del club.
        boolean manual = "MANUAL".equals(jdbc.sql("SELECT source FROM bookings WHERE id = :id").param("id", id)
                .query(String.class).single());
        boolean cancelaElDueno = f.ownerUid().equals(uid) && !manual;
        // Fase 6: cancelar como club mueve plata (reintegros), así que pide el mismo segundo factor que el panel.
        if (!cancelaElDueno && exigirDobleVerificacion && !conSegundoFactor) {
            throw new ErrorDeReserva(HttpStatus.FORBIDDEN, "DOBLE_VERIFICACION_REQUERIDA",
                    "Para cancelar como club activá la verificación en dos pasos en tu cuenta.");
        }
        boolean tarde = "CONFIRMED".equals(estado) && !ahora.isBefore(f.cancelacionGratisHasta());
        marcarCancelada(id, ahora, tarde);
        UUID quien = jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid").param("uid", uid)
                .query(UUID.class).single();
        if (!cancelaElDueno) {
            auditoria.registrar(f.clubId(), quien, Auditoria.RESERVA_CANCELADA, id,
                    Map.of("courtId", f.courtId(), "startAt", f.startAt().toString(), "manual", manual));
        }
        if (tarde && cancelaElDueno) {
            puntaje.registrar(f.userId(), id, Hecho.LATE_CANCELLATION);
        }
        // Fase 5: avisa a los demás jugadores (y a todos si canceló el club).
        avisos.cancelada(id, quien, !cancelaElDueno, ahora);
        // Fase 4: si cancela el club o se suelta un HOLD, se devuelve todo. Si cancela quien reservó una
        // confirmada, tarde o con seña, lo suyo no se devuelve (la seña nunca, así lo decidió Nico,
        // 11/12); lo que pagó otro jugador, sí.
        boolean esSena = jdbc.sql("SELECT deposit FROM bookings WHERE id = :id").param("id", id)
                .query(Boolean.class).single();
        if (!cancelaElDueno) {
            reintegros.alLiberarse(id, quien, Reintegros.CANCELADA_POR_EL_CLUB);
        } else if ("HOLD".equals(estado)) {
            reintegros.alLiberarse(id, quien, Reintegros.CANCELACION_DEL_HOLD);
        } else if (tarde || esSena) {
            reintegros.alLiberarse(id, quien, Reintegros.CANCELO_QUIEN_RESERVO, f.userId());
        } else {
            reintegros.alLiberarse(id, quien, Reintegros.CANCELACION_EN_PLAZO);
        }
        soltarTurno(f, "LEFT");
        return consulta.vista(consulta.porId(id).orElseThrow());
    }

    /**
     * Mercado Pago revirtió un pago aprobado de esta reserva (reintegro desde su panel o
     * contracargo): si todavía no empezó, se cancela como cualquier otra (sin penalidad), a los demás
     * jugadores se les devuelve lo suyo y el turno vuelve a la lista de espera. Devuelve si la canceló.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean cancelarPorPagoRevertido(UUID id) {
        Instant ahora = reloj.instant();
        String estado = jdbc.sql("SELECT status FROM bookings WHERE id = :id FOR UPDATE").param("id", id)
                .query(String.class).single();
        Fila f = consulta.porId(id).orElseThrow();
        if ((!"HOLD".equals(estado) && !"CONFIRMED".equals(estado)) || !ahora.isBefore(f.startAt())) {
            return false;
        }
        marcarCancelada(id, ahora, false);
        avisos.cancelada(id, null, false, ahora);
        reintegros.alLiberarse(id, null, Reintegros.FALTO_EL_OTRO_PAGO);
        soltarTurno(f, "LEFT");
        return true;
    }

    private void marcarCancelada(UUID id, Instant ahora, boolean tarde) {
        jdbc.sql("""
                UPDATE bookings SET status = 'CANCELLED', cancelled_at = :ahora, late_cancellation = :tarde,
                       updated_at = now()
                WHERE id = :id
                """).param("ahora", utc(ahora)).param("tarde", tarde).param("id", id).update();
    }

    /** El turno de una reserva que se soltó vuelve a ofrecerse a la lista de espera. */
    private void soltarTurno(Fila f, String estadoDeLaOferta) {
        lista.alSoltarseOferta(f.id(), estadoDeLaOferta);
        lista.ofrecerTurnoLiberado(f.courtId(), f.startAt(), f.endAt(), f.price());
        reflejar(f.id());
    }

    private void reflejar(UUID id) {
        Apoyo.alConfirmar(() -> consulta.porId(id).ifPresent(f -> espejo.publicar(f.enVivo())));
    }
}
