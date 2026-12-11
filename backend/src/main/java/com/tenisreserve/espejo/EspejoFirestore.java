package com.tenisreserve.espejo;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.SetOptions;

/**
 * Escribe los documentos con el cliente de Firestore, en hilos virtuales aparte para no demorar el pedido.
 * Los clientes nunca escriben estas colecciones (ver firebase/firestore.rules).
 */
class EspejoFirestore implements EspejoEnVivo {

    private static final Logger log = LoggerFactory.getLogger(EspejoFirestore.class);

    /** Carriles de escritura: un mismo documento siempre va por el mismo, en orden. */
    private static final int CARRILES = 16;

    private final Firestore firestore;
    private final ExecutorService[] carriles = new ExecutorService[CARRILES];

    EspejoFirestore(Firestore firestore) {
        this.firestore = firestore;
        for (int i = 0; i < CARRILES; i++) {
            carriles[i] = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("espejo-" + i).factory());
        }
    }

    @Override
    public void publicar(ReservaEnVivo r) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("ownerUid", r.ownerUid());
        doc.put("courtId", r.courtId().toString());
        doc.put("startAt", ts(r.startAt()));
        doc.put("endAt", ts(r.endAt()));
        doc.put("status", r.status());
        doc.put("holdExpiresAt", ts(r.holdExpiresAt()));
        escribir("bookings", r.id().toString(), doc);
    }

    @Override
    public void publicar(EsperaEnVivo e) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("ownerUid", e.ownerUid());
        doc.put("courtId", e.courtId().toString());
        doc.put("startAt", ts(e.startAt()));
        doc.put("status", e.status());
        doc.put("offeredUntil", ts(e.offeredUntil()));
        doc.put("offeredBookingId", e.offeredBookingId() == null ? null : e.offeredBookingId().toString());
        escribir("waitlist", e.id().toString(), doc);
    }

    private void escribir(String coleccion, String id, Map<String, Object> doc) {
        doc.put("updatedAt", Timestamp.now());
        // Cada documento se escribe siempre en el mismo carril: una actualización vieja no puede
        // terminar después de una nueva y dejar el espejo atrasado.
        carriles[Math.floorMod((coleccion + id).hashCode(), CARRILES)].submit(() -> {
            try {
                firestore.collection(coleccion).document(id).set(doc, SetOptions.merge()).get();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } catch (Exception ex) {
                // Solo es un espejo: la app igual consulta la API si el documento no llega.
                log.warn("No se pudo reflejar {}/{} en Firestore: {}", coleccion, id, ex.getMessage());
            }
        });
    }

    private static Timestamp ts(Instant instante) {
        return instante == null ? null : Timestamp.ofTimeSecondsAndNanos(instante.getEpochSecond(), instante.getNano());
    }
}
