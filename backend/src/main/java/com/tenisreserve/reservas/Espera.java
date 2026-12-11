package com.tenisreserve.reservas;

import java.time.Instant;
import java.util.UUID;

/**
 * Un lugar en la lista de espera de un turno. position es el lugar actual en la fila (1 = el
 * próximo); waitingCount, cuántos esperan ese turno en total. Si status es OFFERED, el turno se
 * liberó y el jugador tiene hasta offeredUntil para tomarlo (offeredBookingId es su HOLD).
 */
public record Espera(UUID id, UUID clubId, String clubName, String clubTimezone, UUID courtId, String courtName,
        Instant startAt, Instant endAt, String status, Integer position, int waitingCount, Instant offeredUntil,
        UUID offeredBookingId, Instant createdAt) {
}
