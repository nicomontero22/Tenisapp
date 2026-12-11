package com.tenisreserve.espejo;

import java.time.Instant;
import java.util.UUID;

/**
 * Espejo en Firestore del estado de reservas y ofertas de lista de espera, para que la app lo
 * escuche en vivo. Solo refleja: la fuente de verdad es PostgreSQL y un fallo acá no frena nada.
 * Los documentos llevan el uid de Firebase del dueño para que las reglas dejen leer solo a él.
 */
public interface EspejoEnVivo {

    /** Documento bookings/{id}. */
    record ReservaEnVivo(UUID id, String ownerUid, UUID courtId, Instant startAt, Instant endAt,
            String status, Instant holdExpiresAt) {
    }

    /** Documento waitlist/{id}: lo que el jugador necesita para ver que se le liberó el turno. */
    record EsperaEnVivo(UUID id, String ownerUid, UUID courtId, Instant startAt, String status,
            Instant offeredUntil, UUID offeredBookingId) {
    }

    void publicar(ReservaEnVivo reserva);

    void publicar(EsperaEnVivo espera);
}
