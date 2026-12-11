package com.tenisreserve.avisos;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tareas programadas de la Fase 5: el recordatorio antes de jugar y el de "falta tu mitad". Cada
 * aviso tiene clave única, así que varias instancias pueden correrlas a la vez sin duplicar nada.
 */
@Component
public class Recordatorios {

    private static final Logger log = LoggerFactory.getLogger(Recordatorios.class);

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final AvisosDeReserva avisos;
    private final Duration antesDeJugar;
    private final Duration mitadAntesDeVencer;
    private final Duration margenTrasConfirmar;

    public Recordatorios(JdbcClient jdbc, Clock reloj, AvisosDeReserva avisos,
            @Value("${app.avisos.recordar-antes-de-jugar:2h}") Duration antesDeJugar,
            @Value("${app.avisos.recordar-mitad-antes-de-vencer:10m}") Duration mitadAntesDeVencer,
            @Value("${app.avisos.sin-recordatorio-tras-confirmar:30m}") Duration margenTrasConfirmar) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.avisos = avisos;
        this.antesDeJugar = antesDeJugar;
        this.mitadAntesDeVencer = mitadAntesDeVencer;
        this.margenTrasConfirmar = margenTrasConfirmar;
    }

    private record Pendiente(UUID bookingId, UUID userId) {
    }

    private record Mitad(UUID bookingId, UUID userId, boolean rival, OffsetDateTime holdExpiresAt) {
    }

    /**
     * Turnos confirmados que empiezan dentro de las próximas 2 horas: un recordatorio a cada jugador.
     * Si el jugador recibió el "turno confirmado" hace muy poco (reservó sobre la hora), no se le repite.
     */
    @Scheduled(fixedDelayString = "${app.avisos.revisar-cada:1m}", initialDelayString = "${app.avisos.revisar-cada:1m}")
    @Transactional
    public int recordarTurnos() {
        Instant ahora = reloj.instant();
        List<Pendiente> pendientes = jdbc.sql("""
                SELECT b.id AS booking_id, p.user_id FROM bookings b JOIN booking_players p ON p.booking_id = b.id
                WHERE b.status = 'CONFIRMED' AND b.start_at > :ahora AND b.start_at <= :hasta
                  AND NOT EXISTS (SELECT 1 FROM notifications n WHERE n.dedupe_key = 'REMINDER:' || b.id || ':' || p.user_id)
                  AND NOT EXISTS (SELECT 1 FROM notifications n WHERE n.booking_id = b.id AND n.user_id = p.user_id
                                  AND n.kind = 'BOOKING_CONFIRMED' AND n.created_at > :reciente)
                ORDER BY b.start_at LIMIT 200
                """).param("ahora", utc(ahora)).param("hasta", utc(ahora.plus(antesDeJugar)))
                .param("reciente", utc(ahora.minus(margenTrasConfirmar))).query(Pendiente.class).list();
        int enviados = 0;
        for (Pendiente p : pendientes) {
            if (avisos.recordatorio(p.bookingId(), p.userId(), ahora)) {
                enviados++;
            }
        }
        if (enviados > 0) {
            log.info("Se mandaron {} recordatorios de turno", enviados);
        }
        return enviados;
    }

    /**
     * Pagos divididos a los que les quedan pocos minutos: al rival que no pagó su mitad se le recuerda;
     * si el rival ni siquiera se sumó, se le avisa a quien reservó.
     */
    @Scheduled(fixedDelayString = "${app.avisos.revisar-mitades-cada:30s}",
            initialDelayString = "${app.avisos.revisar-mitades-cada:30s}")
    @Transactional
    public int recordarMitades() {
        Instant ahora = reloj.instant();
        List<Mitad> mitades = jdbc.sql("""
                SELECT b.id AS booking_id, coalesce(s.holder_user_id, b.user_id) AS user_id,
                       s.holder_user_id IS NOT NULL AS rival, b.hold_expires_at
                FROM bookings b JOIN payment_shares s ON s.booking_id = b.id AND s.position = 2
                WHERE b.status = 'HOLD' AND b.split AND s.status = 'PENDING'
                  AND b.hold_expires_at > :ahora AND b.hold_expires_at <= :hasta
                  AND NOT EXISTS (SELECT 1 FROM notifications n
                                  WHERE n.dedupe_key = 'SPLIT:' || b.id || ':' || coalesce(s.holder_user_id, b.user_id))
                LIMIT 200
                """).param("ahora", utc(ahora)).param("hasta", utc(ahora.plus(mitadAntesDeVencer)))
                .query(Mitad.class).list();
        int enviados = 0;
        for (Mitad m : mitades) {
            if (avisos.faltaLaMitad(m.bookingId(), m.userId(), m.rival(), m.holdExpiresAt().toInstant(), ahora)) {
                enviados++;
            }
        }
        return enviados;
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
