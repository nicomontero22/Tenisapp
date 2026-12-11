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

    /**
     * Fase 5: documento users/{ownerUid}/notifications/{id}, la bandeja. Al crearse, una Cloud Function
     * manda el push con un texto fijo según {@code kind}: el título y el cuerpo de acá solo se ven en la app.
     */
    record AvisoEnVivo(UUID id, String ownerUid, String kind, String title, String body, String link,
            UUID bookingId, Instant createdAt, Instant expiresAt, Instant readAt) {
    }

    /** Fase 5: documento users/{ownerUid}/fcmTokens/{tokenHash}, de donde la Function saca a quién mandar. */
    record DispositivoEnVivo(String ownerUid, String tokenHash, String token, String platform) {
    }

    void publicar(ReservaEnVivo reserva);

    void publicar(EsperaEnVivo espera);

    void publicar(AvisoEnVivo aviso);

    void publicar(DispositivoEnVivo dispositivo);

    void borrarDispositivo(String ownerUid, String tokenHash);

    /**
     * Fase 8, borrar mi cuenta: saca del espejo todo lo del uid (users/{uid} con sus avisos y tokens, y sus
     * documentos en bookings y waitlist).
     */
    void borrarUsuario(String ownerUid);
}
