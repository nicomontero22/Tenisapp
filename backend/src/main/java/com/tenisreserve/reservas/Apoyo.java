package com.tenisreserve.reservas;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.tenisreserve.canchas.CanchasService;
import com.tenisreserve.canchas.Turno;

/** Piezas compartidas por reservas y lista de espera: jugador, turno pedido, candados y espejo. */
@Component
class Apoyo {

    /** El usuario logueado, con lo que necesitan las reglas. */
    record Jugador(UUID id, String uid, boolean phoneVerified, int attendanceScore) {
    }

    private final JdbcClient jdbc;
    private final CanchasService canchas;

    Apoyo(JdbcClient jdbc, CanchasService canchas) {
        this.jdbc = jdbc;
        this.canchas = canchas;
    }

    /** Bloquea la fila del usuario hasta el fin de la transacción: sus pedidos van de a uno. */
    Jugador bloquearJugador(String uid) {
        return jdbc.sql("""
                SELECT id, firebase_uid AS uid, phone_verified, attendance_score FROM users
                WHERE firebase_uid = :uid AND deleted_at IS NULL FOR UPDATE
                """).param("uid", uid).query(Jugador.class).optional()
                .orElseThrow(() -> new ErrorDeReserva(HttpStatus.FORBIDDEN, "CUENTA_NO_DISPONIBLE",
                        "Tu cuenta no está disponible."));
    }

    /**
     * El turno pedido tal como lo calcula la disponibilidad de la Fase 2: así el precio y los
     * horarios salen siempre del servidor, nunca de lo que manda el cliente.
     */
    Turno turno(UUID canchaId, Instant inicio, int duracionMinutos) {
        String zona = jdbc.sql("""
                SELECT cl.timezone FROM courts co JOIN clubs cl ON cl.id = co.club_id
                WHERE co.id = :id AND co.active
                """).param("id", canchaId).query(String.class).optional()
                .orElseThrow(() -> new ErrorDeReserva(HttpStatus.NOT_FOUND, "CANCHA_NO_ENCONTRADA",
                        "No encontramos esa cancha."));
        LocalDate fecha = LocalDate.ofInstant(inicio, ZoneId.of(zona));
        CanchasService.Disponibilidad dia;
        try {
            dia = canchas.disponibilidad(canchaId, fecha).orElseThrow();
        } catch (ResponseStatusException e) {
            throw new ErrorDeReserva(HttpStatus.BAD_REQUEST, "FECHA_FUERA_DE_RANGO",
                    "Esa fecha todavía no se puede reservar.");
        }
        return dia.slots().stream()
                .filter(t -> t.startAt().equals(inicio) && t.durationMinutes() == duracionMinutos)
                .findFirst()
                .orElseThrow(() -> new ErrorDeReserva(HttpStatus.BAD_REQUEST, "TURNO_INEXISTENTE",
                        "Ese horario no es un turno de esta cancha."));
    }

    /** Serializa en la base todo lo que toca la fila de espera de un turno (cancha + inicio). */
    void bloquearTurno(UUID canchaId, Instant inicio) {
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))) AS candado")
                .param("k", "turno:" + canchaId + ":" + inicio.getEpochSecond()).query(Integer.class).single();
    }

    /** Corre la acción cuando la transacción se confirma (o ya, si no hay transacción). */
    static void alConfirmar(Runnable accion) {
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

    static OffsetDateTime utc(Instant instante) {
        return instante == null ? null : instante.atOffset(ZoneOffset.UTC);
    }

    /** SQLState de PostgreSQL en la cadena de causas (23P01 = exclusión anti doble reserva). */
    static String sqlState(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
