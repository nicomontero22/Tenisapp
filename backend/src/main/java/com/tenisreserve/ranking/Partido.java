package com.tenisreserve.ranking;

import java.time.Instant;
import java.util.UUID;

/**
 * Un partido visto por uno de sus dos jugadores. won y eloChange son de quien mira; waitingForMe es
 * true cuando le toca confirmar o rechazar el resultado que cargó el rival. eloChange es null si el
 * partido no movió el ELO (pendiente, rechazado o fuera del tope semanal).
 */
public record Partido(UUID id, UUID bookingId, Instant playedAt, String clubName, String rivalName, boolean won,
        String score, String status, boolean ranked, boolean reportedByMe, boolean waitingForMe, Integer eloChange) {
}
