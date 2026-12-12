package com.tenisreserve.reservas;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.tenisreserve.espejo.EspejoEnVivo.ReservaEnVivo;

/** Lectura de reservas con su club y cancha, respetando quién puede verlas. */
@Component
public class ConsultaDeReservas {

    /** Horas de cancelación gratis cuando el club no definió política. */
    static final int HORAS_GRATIS_POR_DEFECTO = 24;

    private static final String SELECT = """
            SELECT b.id, cl.id AS club_id, cl.name AS club_name, cl.timezone, co.id AS court_id,
                   co.name AS court_name, co.surface, b.start_at, b.end_at, b.status, b.hold_expires_at,
                   b.price, b.cancelled_at, b.late_cancellation, b.user_id, u.firebase_uid, u.attendance_score,
                   CASE WHEN (cl.cancellation_policy ->> 'freeCancellationHours') ~ '^[0-9]{1,3}$'
                        THEN (cl.cancellation_policy ->> 'freeCancellationHours')::int
                        ELSE %d END AS free_hours,
                   EXISTS (SELECT 1 FROM waitlist_entries w WHERE w.offered_booking_id = b.id) AS from_waitlist
            FROM bookings b
            JOIN courts co ON co.id = b.court_id
            JOIN clubs cl ON cl.id = co.club_id
            JOIN users u ON u.id = b.user_id
            """.formatted(HORAS_GRATIS_POR_DEFECTO);

    /** Dueño de la reserva o admin del club de la cancha (anotado en club_admins y con rol CLUB_ADMIN). */
    private static final String PUEDE_VER = """
            (u.firebase_uid = :uid OR EXISTS (
                SELECT 1 FROM club_admins ca JOIN users a ON a.id = ca.user_id
                WHERE ca.club_id = cl.id AND a.firebase_uid = :uid AND a.deleted_at IS NULL
                  AND a.role = 'CLUB_ADMIN'))
            """;

    /** Fila completa, con lo que necesitan las reglas además de lo que ve el jugador. */
    public record Fila(UUID id, UUID clubId, String clubName, String clubTimezone, UUID courtId, String courtName,
            String surface, Instant startAt, Instant endAt, String status, Instant holdExpiresAt, BigDecimal price,
            Instant cancelledAt, boolean lateCancellation, UUID userId, String ownerUid, int attendanceScore,
            int freeHours, boolean fromWaitlist) {

        public Instant cancelacionGratisHasta() {
            return startAt.minus(Duration.ofHours(freeHours));
        }

        public ReservaEnVivo enVivo() {
            return new ReservaEnVivo(id, ownerUid, courtId, startAt, endAt, status, holdExpiresAt);
        }
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final PuntajeDeAsistencia puntaje;

    ConsultaDeReservas(JdbcClient jdbc, Clock reloj, PuntajeDeAsistencia puntaje) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.puntaje = puntaje;
    }

    /** La reserva si el usuario la puede ver. */
    public Optional<Fila> visible(UUID id, String uid) {
        return jdbc.sql(SELECT + " WHERE b.id = :id AND " + PUEDE_VER).param("id", id).param("uid", uid)
                .query(ConsultaDeReservas::fila).optional();
    }

    /** Sin control de acceso: para las tareas internas. */
    public Optional<Fila> porId(UUID id) {
        return jdbc.sql(SELECT + " WHERE b.id = :id").param("id", id).query(ConsultaDeReservas::fila).optional();
    }

    /** Las reservas del usuario (de las más nuevas a las más viejas), hasta 200. Las manuales del club no. */
    List<Fila> delUsuario(String uid) {
        return jdbc.sql(SELECT + " WHERE u.firebase_uid = :uid AND b.source = 'APP' ORDER BY b.start_at DESC LIMIT 200")
                .param("uid", uid).query(ConsultaDeReservas::fila).list();
    }

    public Reserva vista(Fila f) {
        Instant ahora = reloj.instant();
        boolean activa = "HOLD".equals(f.status()) || "CONFIRMED".equals(f.status());
        boolean cancelable = activa && ahora.isBefore(f.startAt());
        boolean tarde = cancelable && "CONFIRMED".equals(f.status()) && !ahora.isBefore(f.cancelacionGratisHasta());
        int minutos = (int) Duration.between(f.startAt(), f.endAt()).toMinutes();
        return new Reserva(f.id(), f.clubId(), f.clubName(), f.clubTimezone(), f.courtId(), f.courtName(),
                f.surface(), f.startAt(), f.endAt(), minutos, f.status(), f.holdExpiresAt(), f.price(),
                f.fromWaitlist(), f.cancelacionGratisHasta(), cancelable, tarde, f.cancelledAt(),
                f.lateCancellation(), puntaje.requisito(f.attendanceScore()));
    }

    private static Fila fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getObject("club_id", UUID.class),
                rs.getString("club_name"), rs.getString("timezone"), rs.getObject("court_id", UUID.class),
                rs.getString("court_name"), rs.getString("surface"), instante(rs, "start_at"),
                instante(rs, "end_at"), rs.getString("status"), instante(rs, "hold_expires_at"),
                rs.getBigDecimal("price"), instante(rs, "cancelled_at"), rs.getBoolean("late_cancellation"),
                rs.getObject("user_id", UUID.class), rs.getString("firebase_uid"), rs.getInt("attendance_score"),
                rs.getInt("free_hours"), rs.getBoolean("from_waitlist"));
    }

    static Instant instante(java.sql.ResultSet rs, String columna) throws java.sql.SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }
}
