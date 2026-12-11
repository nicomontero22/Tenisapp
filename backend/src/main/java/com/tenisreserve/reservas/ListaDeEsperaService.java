package com.tenisreserve.reservas;

import static com.tenisreserve.reservas.Apoyo.utc;
import static com.tenisreserve.reservas.ConsultaDeReservas.instante;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.tenisreserve.canchas.Turno;
import com.tenisreserve.avisos.AvisosDeReserva;
import com.tenisreserve.espejo.EspejoEnVivo;
import com.tenisreserve.espejo.EspejoEnVivo.EsperaEnVivo;
import com.tenisreserve.reservas.Apoyo.Jugador;

/**
 * Lista de espera por turno: anotarse cuando está ocupado, salir y ver el lugar en la fila. Cuando el
 * turno se libera (cancelación o HOLD vencido), el primero de la fila recibe un HOLD corto; si no lo
 * toma a tiempo, pasa al siguiente. La oferta es solo para el primero (índice único en la base).
 */
@Service
public class ListaDeEsperaService {

    private static final String ACTIVAS = "('WAITING', 'OFFERED')";

    private static final String SELECT = """
            SELECT w.id, cl.id AS club_id, cl.name AS club_name, cl.timezone, co.id AS court_id, co.name AS court_name,
                   w.start_at, w.end_at, w.status, w.position, w.offered_until, w.offered_booking_id, w.created_at,
                   (SELECT count(*) FROM waitlist_entries o
                     WHERE o.court_id = w.court_id AND o.start_at = w.start_at AND o.status IN %1$s
                       AND o.position < w.position) AS ahead,
                   (SELECT count(*) FROM waitlist_entries o
                     WHERE o.court_id = w.court_id AND o.start_at = w.start_at AND o.status IN %1$s) AS total
            FROM waitlist_entries w
            JOIN courts co ON co.id = w.court_id
            JOIN clubs cl ON cl.id = co.club_id
            JOIN users u ON u.id = w.user_id
            """.formatted(ACTIVAS);

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final Apoyo apoyo;
    private final LimiteDeReservas limite;
    private final EspejoEnVivo espejo;
    private final ConsultaDeReservas consulta;
    private final AvisosDeReserva avisos;
    private final Duration duracionOferta;
    private final Duration duracionHold;
    private final int maxPorUsuario;
    private final int maxHolds;

    public ListaDeEsperaService(JdbcClient jdbc, Clock reloj, Apoyo apoyo, LimiteDeReservas limite,
            EspejoEnVivo espejo, ConsultaDeReservas consulta, AvisosDeReserva avisos,
            @Value("${app.lista-de-espera.duracion-oferta:5m}") Duration duracionOferta,
            @Value("${app.reservas.duracion-hold:10m}") Duration duracionHold,
            @Value("${app.lista-de-espera.max-por-usuario:3}") int maxPorUsuario,
            @Value("${app.reservas.max-holds-por-usuario:2}") int maxHolds) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.apoyo = apoyo;
        this.limite = limite;
        this.espejo = espejo;
        this.consulta = consulta;
        this.avisos = avisos;
        this.duracionOferta = duracionOferta;
        this.duracionHold = duracionHold;
        this.maxPorUsuario = maxPorUsuario;
        this.maxHolds = maxHolds;
    }

    @Transactional
    public Espera anotarse(String uid, UUID canchaId, Instant inicio, int duracionMinutos) {
        limite.contar(uid);
        Jugador jugador = apoyo.bloquearJugador(uid);
        int activas = jdbc.sql("SELECT count(*) FROM waitlist_entries WHERE user_id = :u AND status IN " + ACTIVAS)
                .param("u", jugador.id()).query(Integer.class).single();
        if (activas >= maxPorUsuario) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "MAXIMO_EN_LISTA",
                    "Ya estás esperando " + maxPorUsuario + " turnos. Salí de alguno para anotarte en otro.");
        }
        Turno turno = apoyo.turno(canchaId, inicio, duracionMinutos);
        switch (turno.status()) {
            case BOOKED -> { }
            case FREE -> throw new ErrorDeReserva(HttpStatus.CONFLICT, "TURNO_LIBRE",
                    "¡Ese turno está libre! Reservalo directamente.");
            case BLOCKED -> throw new ErrorDeReserva(HttpStatus.CONFLICT, "TURNO_BLOQUEADO",
                    "El club bloqueó la cancha en ese horario.");
            case PAST -> throw new ErrorDeReserva(HttpStatus.BAD_REQUEST, "TURNO_PASADO", "Ese turno ya pasó.");
        }
        boolean esTuyo = jdbc.sql("""
                SELECT count(*) FROM bookings WHERE court_id = :c AND user_id = :u AND status IN ('HOLD', 'CONFIRMED')
                  AND tstzrange(start_at, end_at, '[)') && tstzrange(:inicio, :fin, '[)')
                """).param("c", canchaId).param("u", jugador.id()).param("inicio", utc(turno.startAt()))
                .param("fin", utc(turno.endAt())).query(Integer.class).single() > 0;
        if (esTuyo) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "YA_ES_TUYO", "Ese turno ya es tuyo.");
        }

        apoyo.bloquearTurno(canchaId, inicio);
        Optional<String> anterior = jdbc.sql("""
                SELECT status FROM waitlist_entries WHERE court_id = :c AND start_at = :inicio AND user_id = :u FOR UPDATE
                """).param("c", canchaId).param("inicio", utc(inicio)).param("u", jugador.id())
                .query(String.class).optional();
        if (anterior.filter(s -> s.equals("WAITING") || s.equals("OFFERED")).isPresent()) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "YA_ANOTADO", "Ya estás en la lista de espera de este turno.");
        }
        int lugar = jdbc.sql("SELECT COALESCE(MAX(position), 0) + 1 FROM waitlist_entries WHERE court_id = :c AND start_at = :inicio")
                .param("c", canchaId).param("inicio", utc(inicio)).query(Integer.class).single();
        UUID id;
        if (anterior.isPresent()) {
            // Ya había estado en esta fila (salió o se le venció): vuelve al final.
            id = jdbc.sql("""
                    UPDATE waitlist_entries SET status = 'WAITING', position = :p, end_at = :fin, offered_until = NULL,
                           offered_booking_id = NULL, created_at = now(), updated_at = now()
                    WHERE court_id = :c AND start_at = :inicio AND user_id = :u RETURNING id
                    """).param("p", lugar).param("fin", utc(turno.endAt())).param("c", canchaId)
                    .param("inicio", utc(inicio)).param("u", jugador.id()).query(UUID.class).single();
        } else {
            id = jdbc.sql("""
                    INSERT INTO waitlist_entries (court_id, start_at, end_at, user_id, position)
                    VALUES (:c, :inicio, :fin, :u, :p) RETURNING id
                    """).param("c", canchaId).param("inicio", utc(inicio)).param("fin", utc(turno.endAt()))
                    .param("u", jugador.id()).param("p", lugar).query(UUID.class).single();
        }
        reflejar(id);
        return buscar(id).orElseThrow();
    }

    /** Las filas en las que está el usuario, más las de los últimos 2 días ya resueltas (para avisarle). */
    @Transactional(readOnly = true)
    public List<Espera> mias(String uid) {
        return jdbc.sql(SELECT + """
                WHERE u.firebase_uid = :uid
                  AND (w.status IN %s OR w.updated_at > now() - interval '2 days')
                ORDER BY w.start_at LIMIT 50
                """.formatted(ACTIVAS)).param("uid", uid).query(this::espera).list();
    }

    /** Sale de la fila. Si tenía una oferta, suelta ese HOLD y el turno pasa al siguiente. */
    @Transactional
    public void salir(String uid, UUID id) {
        Propia propia = propia(uid, id);
        if (!propia.status().equals("WAITING") && !propia.status().equals("OFFERED")) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "NO_ACTIVA", "Ya no estás en esa fila.");
        }
        apoyo.bloquearTurno(propia.courtId(), propia.startAt());
        jdbc.sql("UPDATE waitlist_entries SET status = 'LEFT', updated_at = now() WHERE id = :id").param("id", id).update();
        if (propia.status().equals("OFFERED") && propia.offeredBookingId() != null) {
            int soltadas = jdbc.sql("""
                    UPDATE bookings SET status = 'CANCELLED', cancelled_at = :ahora, updated_at = now()
                    WHERE id = :b AND status = 'HOLD'
                    """).param("ahora", utc(reloj.instant())).param("b", propia.offeredBookingId()).update();
            if (soltadas > 0) {
                reflejarReserva(propia.offeredBookingId());
                consulta.porId(propia.offeredBookingId()).ifPresent(
                        f -> ofrecerTurnoLiberado(f.courtId(), f.startAt(), f.endAt(), f.price()));
            }
        }
        reflejar(id);
    }

    /** Toma el turno ofrecido: el HOLD pasa a durar lo normal para pagarlo. */
    @Transactional
    public Reserva aceptar(String uid, UUID id) {
        limite.contar(uid);
        Instant ahora = reloj.instant();
        Propia propia = propia(uid, id);
        if (!propia.status().equals("OFFERED")) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "SIN_OFERTA", "Todavía no se liberó este turno para vos.");
        }
        if (!propia.offeredUntil().isAfter(ahora)) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "OFERTA_VENCIDA",
                    "Se venció el plazo para tomar este turno y pasó al siguiente de la fila.");
        }
        int tomadas = jdbc.sql("""
                UPDATE bookings SET hold_expires_at = :vence, updated_at = now()
                WHERE id = :b AND status = 'HOLD'
                """).param("vence", utc(ahora.plus(duracionHold))).param("b", propia.offeredBookingId()).update();
        if (tomadas == 0) {
            throw new ErrorDeReserva(HttpStatus.CONFLICT, "OFERTA_VENCIDA",
                    "Se venció el plazo para tomar este turno y pasó al siguiente de la fila.");
        }
        jdbc.sql("UPDATE waitlist_entries SET status = 'ACCEPTED', updated_at = now() WHERE id = :id")
                .param("id", id).update();
        reflejar(id);
        reflejarReserva(propia.offeredBookingId());
        return consulta.vista(consulta.porId(propia.offeredBookingId()).orElseThrow());
    }

    /**
     * Un turno quedó libre: si hay fila, el primero que espera recibe un HOLD corto. La oferta cuenta
     * para el máximo de HOLD: si ese jugador ya tiene el máximo sin pagar, pasa al siguiente (y él
     * conserva su lugar para la próxima). No hace nada si el turno ya empezó, si ya hay una oferta
     * viva o si alguien lo volvió a tomar.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ofrecerTurnoLiberado(UUID canchaId, Instant inicio, Instant fin, BigDecimal precio) {
        Instant ahora = reloj.instant();
        Instant plazo = ahora.plus(duracionOferta).isBefore(inicio) ? ahora.plus(duracionOferta) : inicio;
        if (!plazo.isAfter(ahora)) {
            return;
        }
        apoyo.bloquearTurno(canchaId, inicio);
        boolean hayOferta = jdbc.sql("""
                SELECT count(*) FROM waitlist_entries WHERE court_id = :c AND start_at = :inicio AND status = 'OFFERED'
                """).param("c", canchaId).param("inicio", utc(inicio)).query(Integer.class).single() > 0;
        boolean ocupado = jdbc.sql("""
                SELECT count(*) FROM bookings WHERE court_id = :c AND status IN ('HOLD', 'CONFIRMED')
                  AND tstzrange(start_at, end_at, '[)') && tstzrange(:inicio, :fin, '[)')
                """).param("c", canchaId).param("inicio", utc(inicio)).param("fin", utc(fin))
                .query(Integer.class).single() > 0;
        if (hayOferta || ocupado) {
            return;
        }
        record Siguiente(UUID id, UUID userId) {
        }
        Optional<Siguiente> siguiente = jdbc.sql("""
                SELECT w.id, w.user_id FROM waitlist_entries w JOIN users u ON u.id = w.user_id
                WHERE w.court_id = :c AND w.start_at = :inicio AND w.status = 'WAITING' AND u.deleted_at IS NULL
                  AND (w.end_at IS NULL OR w.end_at = :fin)
                  AND (SELECT count(*) FROM bookings b
                       WHERE b.user_id = w.user_id AND b.status = 'HOLD' AND b.hold_expires_at > :ahora) < :max
                ORDER BY w.position LIMIT 1 FOR UPDATE OF w
                """).param("c", canchaId).param("inicio", utc(inicio)).param("fin", utc(fin))
                .param("ahora", utc(ahora)).param("max", maxHolds).query(Siguiente.class).optional();
        if (siguiente.isEmpty()) {
            return;
        }
        UUID reserva = jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, hold_expires_at, price)
                VALUES (:c, :u, :inicio, :fin, 'HOLD', :plazo, :precio) RETURNING id
                """).param("c", canchaId).param("u", siguiente.get().userId()).param("inicio", utc(inicio))
                .param("fin", utc(fin)).param("plazo", utc(plazo)).param("precio", precio)
                .query(UUID.class).single();
        jdbc.sql("INSERT INTO booking_players (booking_id, user_id, share_amount) VALUES (:b, :u, :monto)")
                .param("b", reserva).param("u", siguiente.get().userId()).param("monto", precio).update();
        jdbc.sql("""
                UPDATE waitlist_entries SET status = 'OFFERED', offered_until = :plazo, offered_booking_id = :b,
                       updated_at = now()
                WHERE id = :id
                """).param("plazo", utc(plazo)).param("b", reserva).param("id", siguiente.get().id()).update();
        // Fase 5: push "se liberó tu turno", que vence junto con la oferta.
        avisos.ofertaDeEspera(siguiente.get().id(), siguiente.get().userId(), reserva, plazo, ahora);
        reflejar(siguiente.get().id());
        reflejarReserva(reserva);
    }

    /** La reserva ofrecida se soltó (cancelada o vencida): la oferta queda en el estado dado. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void alSoltarseOferta(UUID reservaId, String nuevoEstado) {
        List<UUID> ids = jdbc.sql("""
                UPDATE waitlist_entries SET status = :estado, updated_at = now()
                WHERE offered_booking_id = :b AND status = 'OFFERED' RETURNING id
                """).param("estado", nuevoEstado).param("b", reservaId).query(UUID.class).list();
        ids.forEach(this::reflejar);
    }

    private record Propia(UUID courtId, Instant startAt, String status, Instant offeredUntil, UUID offeredBookingId) {
    }

    private Propia propia(String uid, UUID id) {
        return jdbc.sql("""
                SELECT w.court_id, w.start_at, w.status, w.offered_until, w.offered_booking_id
                FROM waitlist_entries w JOIN users u ON u.id = w.user_id
                WHERE w.id = :id AND u.firebase_uid = :uid FOR UPDATE OF w
                """).param("id", id).param("uid", uid)
                .query((rs, n) -> new Propia(rs.getObject(1, UUID.class), instante(rs, "start_at"), rs.getString(3),
                        instante(rs, "offered_until"), rs.getObject(5, UUID.class)))
                .optional()
                .orElseThrow(() -> new ErrorDeReserva(HttpStatus.NOT_FOUND, "NO_ENCONTRADA",
                        "No encontramos ese lugar en la lista de espera."));
    }

    private Optional<Espera> buscar(UUID id) {
        return jdbc.sql(SELECT + " WHERE w.id = :id").param("id", id).query(this::espera).optional();
    }

    private Espera espera(ResultSet rs, int n) throws SQLException {
        String estado = rs.getString("status");
        boolean activa = estado.equals("WAITING") || estado.equals("OFFERED");
        return new Espera(rs.getObject("id", UUID.class), rs.getObject("club_id", UUID.class),
                rs.getString("club_name"), rs.getString("timezone"), rs.getObject("court_id", UUID.class),
                rs.getString("court_name"), instante(rs, "start_at"), instante(rs, "end_at"), estado,
                activa ? rs.getInt("ahead") + 1 : null, rs.getInt("total"), instante(rs, "offered_until"),
                rs.getObject("offered_booking_id", UUID.class), instante(rs, "created_at"));
    }

    private void reflejar(UUID esperaId) {
        Apoyo.alConfirmar(() -> jdbc.sql("""
                SELECT w.id, u.firebase_uid, w.court_id, w.start_at, w.status, w.offered_until, w.offered_booking_id
                FROM waitlist_entries w JOIN users u ON u.id = w.user_id WHERE w.id = :id
                """).param("id", esperaId)
                .query((rs, n) -> new EsperaEnVivo(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), instante(rs, "start_at"), rs.getString(5),
                        instante(rs, "offered_until"), rs.getObject(7, UUID.class)))
                .optional().ifPresent(espejo::publicar));
    }

    private void reflejarReserva(UUID reservaId) {
        Apoyo.alConfirmar(() -> consulta.porId(reservaId).ifPresent(f -> espejo.publicar(f.enVivo())));
    }
}
