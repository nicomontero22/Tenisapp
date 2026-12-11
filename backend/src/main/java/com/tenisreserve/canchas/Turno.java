package com.tenisreserve.canchas;

import java.math.BigDecimal;
import java.time.Instant;

/** Un turno de una cancha en un día: horario en UTC, duración, precio y si se puede reservar. */
public record Turno(Instant startAt, Instant endAt, int durationMinutes, BigDecimal price, Estado status) {

    public enum Estado {
        /** Libre para reservar. */
        FREE,
        /** Tiene una reserva activa (HOLD o CONFIRMED). */
        BOOKED,
        /** El club bloqueó la cancha (mantenimiento, clase, torneo, evento). */
        BLOCKED,
        /** Ya empezó o pasó. */
        PAST
    }

    public boolean available() {
        return status == Estado.FREE;
    }
}
