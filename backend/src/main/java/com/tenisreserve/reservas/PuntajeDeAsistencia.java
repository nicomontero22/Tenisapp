package com.tenisreserve.reservas;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puntaje de asistencia (0 a 100). Solo lo calcula el servidor: sube con cada check-in y baja con
 * cada falta o cancelación tardía. Cada hecho cuenta una sola vez por reserva.
 */
@Service
public class PuntajeDeAsistencia {

    public enum Hecho {
        CHECK_IN(5), NO_SHOW(-20), LATE_CANCELLATION(-10);

        final int delta;

        Hecho(int delta) {
            this.delta = delta;
        }
    }

    /** Qué se le pide pagar al reservar (lo usa la Fase 4 al armar el cobro). */
    public enum RequisitoDePago {
        /** Puntaje bajo: paga el 100% por adelantado. */
        FULL,
        /** Lo normal: seña según el club. */
        DEPOSIT,
        /** Puntaje alto: el club puede eximirle la seña. */
        DEPOSIT_WAIVABLE
    }

    private final JdbcClient jdbc;
    private final int pagoCompletoDebajoDe;
    private final int eximibleDesde;

    public PuntajeDeAsistencia(JdbcClient jdbc,
            @Value("${app.asistencia.pago-completo-debajo-de:70}") int pagoCompletoDebajoDe,
            @Value("${app.asistencia.sena-eximible-desde:90}") int eximibleDesde) {
        this.jdbc = jdbc;
        this.pagoCompletoDebajoDe = pagoCompletoDebajoDe;
        this.eximibleDesde = eximibleDesde;
    }

    /** Registra el hecho y mueve el puntaje. Devuelve false si ese hecho ya estaba contado. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registrar(UUID usuarioId, UUID reservaId, Hecho hecho) {
        int nuevo = jdbc.sql("""
                INSERT INTO attendance_events (user_id, booking_id, kind, delta) VALUES (:u, :b, :k, :d)
                ON CONFLICT (booking_id, user_id, kind) DO NOTHING
                """).param("u", usuarioId).param("b", reservaId).param("k", hecho.name()).param("d", hecho.delta)
                .update();
        if (nuevo == 0) {
            return false;
        }
        jdbc.sql("""
                UPDATE users SET attendance_score = LEAST(100, GREATEST(0, attendance_score + :d)), updated_at = now()
                WHERE id = :u
                """).param("d", hecho.delta).param("u", usuarioId).update();
        return true;
    }

    public RequisitoDePago requisito(int puntaje) {
        if (puntaje < pagoCompletoDebajoDe) {
            return RequisitoDePago.FULL;
        }
        return puntaje >= eximibleDesde ? RequisitoDePago.DEPOSIT_WAIVABLE : RequisitoDePago.DEPOSIT;
    }
}
