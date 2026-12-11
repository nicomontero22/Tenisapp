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

    @Override
    public void publicar(AvisoEnVivo a) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("kind", a.kind());
        doc.put("title", a.title());
        doc.put("body", a.body());
        doc.put("link", a.link());
        doc.put("bookingId", a.bookingId() == null ? null : a.bookingId().toString());
        doc.put("createdAt", ts(a.createdAt()));
        doc.put("expiresAt", ts(a.expiresAt()));
        doc.put("readAt", ts(a.readAt()));
        escribir("users/" + a.ownerUid() + "/notifications", a.id().toString(), doc);
    }

    @Override
    public void publicar(DispositivoEnVivo d) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("token", d.token());
        doc.put("platform", d.platform());
        escribir("users/" + d.ownerUid() + "/fcmTokens", d.tokenHash(), doc);
    }

    @Override
    public void borrarDispositivo(String ownerUid, String tokenHash) {
        String coleccion = "users/" + ownerUid + "/fcmTokens";
        enCarril(coleccion, tokenHash, () -> firestore.collection(coleccion).document(tokenHash).delete().get());
    }

    @Override
    public void borrarUsuario(String ownerUid) {
        enCarril("users", ownerUid, () -> {
            firestore.recursiveDelete(firestore.collection("users").document(ownerUid)).get();
            for (String coleccion : new String[] { "bookings", "waitlist" }) {
                for (var doc : firestore.collection(coleccion).whereEqualTo("ownerUid", ownerUid).get().get().getDocuments()) {
                    doc.getReference().delete().get();
                }
            }
        });
    }

    private void escribir(String coleccion, String id, Map<String, Object> doc) {
        doc.put("updatedAt", Timestamp.now());
        enCarril(coleccion, id, () -> firestore.collection(coleccion).document(id).set(doc, SetOptions.merge()).get());
    }

    @FunctionalInterface
    private interface Escritura {
        void hacer() throws Exception;
    }

    private void enCarril(String coleccion, String id, Escritura escritura) {
        // Cada documento se escribe siempre en el mismo carril: una actualización vieja no puede
        // terminar después de una nueva y dejar el espejo atrasado.
        carriles[Math.floorMod((coleccion + id).hashCode(), CARRILES)].submit(() -> {
            try {
                escritura.hacer();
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
