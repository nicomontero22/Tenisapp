package com.tenisreserve.canchas;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.tenisreserve.canchas.CalculoDeTurnos.Franja;
import com.tenisreserve.canchas.CalculoDeTurnos.Ocupacion;

/** Consultas de clubes, canchas y turnos libres. Solo lectura. */
@Service
@Transactional(readOnly = true)
public class CanchasService {

    private final JdbcClient jdbc;
    private final int diasAdelante;

    public CanchasService(JdbcClient jdbc, @Value("${app.disponibilidad.dias-adelante:60}") int diasAdelante) {
        this.jdbc = jdbc;
        this.diasAdelante = diasAdelante;
    }

    public record Club(UUID id, String name, String address, String phone, String timezone) {
    }

    public record Cancha(UUID id, String name, String surface, boolean covered, boolean hasLights) {
    }

    public record Disponibilidad(UUID courtId, LocalDate date, String timezone, List<Turno> slots) {
    }

    private record CanchaConZona(UUID id, String timezone) {
    }

    public List<Club> clubes() {
        return jdbc.sql("SELECT id, name, address, phone, timezone FROM clubs ORDER BY name, id LIMIT 200")
                .query(Club.class).list();
    }

    /** Canchas activas del club. Vacío si el club no existe. */
    public Optional<List<Cancha>> canchas(UUID clubId) {
        boolean existe = jdbc.sql("SELECT count(*) FROM clubs WHERE id = :id").param("id", clubId)
                .query(Integer.class).single() > 0;
        if (!existe) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql("""
                SELECT id, name, surface, covered, has_lights FROM courts
                WHERE club_id = :club AND active ORDER BY name
                """).param("club", clubId).query(Cancha.class).list());
    }

    /** Turnos de una cancha activa en un día (fecha local del club). Vacío si la cancha no existe. */
    public Optional<Disponibilidad> disponibilidad(UUID canchaId, LocalDate fecha) {
        return disponibilidad(canchaId, fecha, Instant.now());
    }

    Optional<Disponibilidad> disponibilidad(UUID canchaId, LocalDate fecha, Instant ahora) {
        Optional<CanchaConZona> cancha = jdbc.sql("""
                SELECT co.id, cl.timezone FROM courts co JOIN clubs cl ON cl.id = co.club_id
                WHERE co.id = :id AND co.active
                """).param("id", canchaId).query(CanchaConZona.class).optional();
        if (cancha.isEmpty()) {
            return Optional.empty();
        }
        ZoneId zona = ZoneId.of(cancha.get().timezone());
        LocalDate hoy = LocalDate.ofInstant(ahora, zona);
        if (fecha.isBefore(hoy) || fecha.isAfter(hoy.plusDays(diasAdelante))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        OffsetDateTime desde = fecha.atStartOfDay(zona).toInstant().atOffset(ZoneOffset.UTC);
        OffsetDateTime hasta = fecha.plusDays(1).atStartOfDay(zona).toInstant().atOffset(ZoneOffset.UTC);

        List<Franja> franjas = jdbc.sql("""
                SELECT start_time, end_time, duration_minutes, price FROM price_rules
                WHERE court_id = :id AND day_of_week = :dia ORDER BY start_time
                """).param("id", canchaId).param("dia", fecha.getDayOfWeek().getValue())
                .query((rs, n) -> new Franja(rs.getObject(1, LocalTime.class), rs.getObject(2, LocalTime.class),
                        rs.getInt(3), rs.getBigDecimal(4)))
                .list();

        // Mismo criterio que la exclusión anti doble reserva de la base: HOLD y CONFIRMED ocupan.
        List<Ocupacion> reservas = ocupaciones("""
                SELECT start_at, end_at FROM bookings
                WHERE court_id = :id AND status IN ('HOLD', 'CONFIRMED')
                  AND tstzrange(start_at, end_at, '[)') && tstzrange(:desde, :hasta, '[)')
                """, canchaId, desde, hasta);
        List<Ocupacion> bloqueos = ocupaciones("""
                SELECT starts_at, ends_at FROM court_blocks
                WHERE court_id = :id AND starts_at < :hasta AND ends_at > :desde
                """, canchaId, desde, hasta);

        List<Turno> turnos = CalculoDeTurnos.calcular(fecha, zona, franjas, reservas, bloqueos, ahora);
        return Optional.of(new Disponibilidad(canchaId, fecha, zona.getId(), turnos));
    }

    private List<Ocupacion> ocupaciones(String sql, UUID canchaId, OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.sql(sql).param("id", canchaId).param("desde", desde).param("hasta", hasta)
                .query((rs, n) -> new Ocupacion(rs.getObject(1, OffsetDateTime.class).toInstant(),
                        rs.getObject(2, OffsetDateTime.class).toInstant()))
                .list();
    }

}
