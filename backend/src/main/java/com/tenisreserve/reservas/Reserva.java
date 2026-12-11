package com.tenisreserve.reservas;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.tenisreserve.reservas.PuntajeDeAsistencia.RequisitoDePago;

/**
 * Una reserva como la ve el jugador (o el admin de su club). Horarios en UTC; clubTimezone sirve
 * para mostrarlos en la hora del club.
 */
public record Reserva(
        UUID id,
        UUID clubId, String clubName, String clubTimezone,
        UUID courtId, String courtName, String surface,
        Instant startAt, Instant endAt, int durationMinutes,
        String status, Instant holdExpiresAt, BigDecimal price,
        boolean fromWaitlist,
        /** Hasta cuándo se cancela sin penalidad (política del club). */
        Instant freeCancellationUntil,
        /** Si hoy se puede cancelar, y si contaría como cancelación tardía. */
        boolean cancellable, boolean lateIfCancelledNow,
        Instant cancelledAt, boolean lateCancellation,
        RequisitoDePago paymentRequirement) {
}
