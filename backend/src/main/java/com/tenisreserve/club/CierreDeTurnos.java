package com.tenisreserve.club;

import static com.tenisreserve.club.PanelService.utc;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tenisreserve.reservas.PuntajeDeAsistencia;
import com.tenisreserve.reservas.PuntajeDeAsistencia.Hecho;

/**
 * Tarea programada: cierra los turnos confirmados que ya terminaron. En los clubes que usan el
 * check-in, cada jugador que no hizo check-in queda ausente y baja su puntaje de asistencia (una
 * sola vez por reserva). Con SKIP LOCKED, varias instancias pueden correrla a la vez.
 */
@Component
public class CierreDeTurnos {

    private static final Logger log = LoggerFactory.getLogger(CierreDeTurnos.class);

    private record Ausente(UUID bookingId, UUID userId) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final PuntajeDeAsistencia puntaje;

    public CierreDeTurnos(JdbcClient jdbc, Clock reloj, PuntajeDeAsistencia puntaje) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.puntaje = puntaje;
    }

    /** Cierra hasta 200 turnos por pasada. Devuelve cuántas faltas marcó. */
    @Scheduled(fixedDelayString = "${app.checkin.cerrar-turnos-cada:60s}",
            initialDelayString = "${app.checkin.cerrar-turnos-cada:60s}")
    @Transactional
    public int procesar() {
        List<UUID> cerradas = jdbc.sql("""
                UPDATE bookings SET closed_at = :ahora, updated_at = now()
                WHERE id IN (SELECT id FROM bookings WHERE status = 'CONFIRMED' AND closed_at IS NULL AND end_at <= :ahora
                             ORDER BY end_at LIMIT 200 FOR UPDATE SKIP LOCKED)
                RETURNING id
                """).param("ahora", utc(reloj.instant())).query(UUID.class).list();
        if (cerradas.isEmpty()) {
            return 0;
        }
        List<Ausente> ausentes = jdbc.sql("""
                SELECT bp.booking_id, bp.user_id FROM booking_players bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN courts co ON co.id = b.court_id
                JOIN clubs cl ON cl.id = co.club_id
                WHERE bp.booking_id IN (:ids) AND b.source = 'APP'
                  AND cl.checkin_enabled_at IS NOT NULL AND cl.checkin_enabled_at <= b.start_at
                  AND NOT EXISTS (SELECT 1 FROM checkins c WHERE c.booking_id = bp.booking_id AND c.user_id = bp.user_id)
                """).param("ids", cerradas)
                .query((rs, n) -> new Ausente(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list();
        int marcadas = 0;
        for (Ausente a : ausentes) {
            if (puntaje.registrar(a.userId(), a.bookingId(), Hecho.NO_SHOW)) {
                marcadas++;
            }
        }
        if (marcadas > 0) {
            log.info("Turnos cerrados: {}, faltas marcadas: {}", cerradas.size(), marcadas);
        }
        return marcadas;
    }
}
