package com.tenisreserve.avisos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.tenisreserve.espejo.EspejoEnVivo;
import com.tenisreserve.espejo.EspejoEnVivo.AvisoEnVivo;
import com.tenisreserve.espejo.EspejoEnVivo.DispositivoEnVivo;

/**
 * Fase 5: avisos. Spring decide qué se avisa y a quién, lo guarda en PostgreSQL (la bandeja) y lo
 * refleja en Firestore; la Cloud Function solo manda el push de lo que aparece ahí. Cada aviso tiene
 * una clave única, así que repetir el mismo hecho no duplica nada.
 */
@Service
public class Avisos {

    /** Lo que se avisa. El texto del push lo fija la Function según el tipo: nunca lleva datos personales. */
    public enum Tipo {
        BOOKING_CONFIRMED, BOOKING_CANCELLED, BOOKING_RELEASED, BOOKING_REMINDER, WAITLIST_OFFER,
        SPLIT_PAYMENT_REMINDER
    }

    public record Aviso(UUID id, String kind, String title, String body, String link, UUID bookingId,
            Instant createdAt, Instant expiresAt, Instant readAt) {
    }

    public record Bandeja(List<Aviso> items, int unread) {
    }

    private static final String COLUMNAS = """
            n.id, n.kind, n.title, n.body, n.link, n.booking_id, n.created_at, n.expires_at, n.read_at
            """;

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final EspejoEnVivo espejo;
    private final int maxDispositivos;

    public Avisos(JdbcClient jdbc, Clock reloj, EspejoEnVivo espejo,
            @Value("${app.avisos.max-dispositivos-por-usuario:10}") int maxDispositivos) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.espejo = espejo;
        this.maxDispositivos = maxDispositivos;
    }

    // ---------- crear avisos (lo llaman reservas, pagos y las tareas programadas) ----------

    /**
     * Deja un aviso en la bandeja del usuario, dentro de la transacción de quien lo pide. Si la
     * transacción se deshace, el aviso tampoco existe. Se refleja en Firestore (y sale el push) recién
     * después del commit. Devuelve false si ese aviso ya se había dado.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean avisar(UUID userId, Tipo tipo, UUID reservaId, Texto texto, Instant vence, String clave) {
        Optional<Aviso> nuevo = jdbc.sql("""
                INSERT INTO notifications (user_id, kind, booking_id, title, body, link, expires_at, dedupe_key, created_at)
                SELECT u.id, :kind, :b, :title, :body, :link, :vence, :clave, :ahora FROM users u
                WHERE u.id = :u AND u.deleted_at IS NULL
                ON CONFLICT (dedupe_key) DO NOTHING
                RETURNING id, kind, title, body, link, booking_id, created_at, expires_at, read_at
                """).param("u", userId).param("kind", tipo.name()).param("b", reservaId)
                .param("title", texto.titulo()).param("body", texto.cuerpo()).param("link", texto.link())
                .param("vence", utc(vence)).param("clave", clave).param("ahora", utc(reloj.instant()))
                .query(Avisos::aviso).optional();
        nuevo.ifPresent(a -> reflejar(userId, a));
        return nuevo.isPresent();
    }

    /** Texto de la bandeja: puede nombrar club, cancha y hora porque solo lo lee el dueño. */
    public record Texto(String titulo, String cuerpo, String link) {
        public Texto {
            if (link == null || !link.startsWith("/") || link.startsWith("//")) {
                throw new IllegalArgumentException("El link de un aviso es una ruta de la app");
            }
        }
    }

    // ---------- bandeja ----------

    @Transactional(readOnly = true)
    public Bandeja bandeja(String uid, int limite) {
        Optional<UUID> yo = usuario(uid);
        if (yo.isEmpty()) {
            return new Bandeja(List.of(), 0);
        }
        List<Aviso> items = jdbc.sql("SELECT " + COLUMNAS + """
                FROM notifications n WHERE n.user_id = :u ORDER BY n.created_at DESC, n.id LIMIT :limite
                """).param("u", yo.get()).param("limite", Math.max(1, Math.min(limite, 100)))
                .query(Avisos::aviso).list();
        int sinLeer = jdbc.sql("SELECT count(*) FROM notifications WHERE user_id = :u AND read_at IS NULL")
                .param("u", yo.get()).query(Integer.class).single();
        return new Bandeja(items, sinLeer);
    }

    /** Marca leídos los avisos dados (o todos, si no se da ninguno). Solo toca los propios. */
    @Transactional
    public int marcarLeidos(String uid, List<UUID> ids) {
        Optional<UUID> yo = usuario(uid);
        if (yo.isEmpty()) {
            return 0;
        }
        boolean todos = ids == null || ids.isEmpty();
        List<Aviso> leidos = jdbc.sql("UPDATE notifications n SET read_at = :ahora WHERE n.user_id = :u AND n.read_at IS NULL"
                + (todos ? "" : " AND n.id IN (:ids)") + " RETURNING " + COLUMNAS)
                .param("ahora", utc(reloj.instant())).param("u", yo.get())
                .param("ids", todos ? List.of(new UUID(0, 0)) : ids)
                .query(Avisos::aviso).list();
        leidos.forEach(a -> reflejar(yo.get(), a));
        return leidos.size();
    }

    // ---------- dispositivos ----------

    /**
     * Guarda el token de push de este dispositivo. Si el token era de otra cuenta (mismo teléfono,
     * otro usuario), pasa a esta y se borra de la anterior. Cada usuario tiene un máximo de dispositivos:
     * al pasarse, se olvida el que hace más tiempo que no aparece.
     */
    @Transactional
    public Optional<String> registrarDispositivo(String uid, String token, String plataforma) {
        Optional<UUID> yo = usuario(uid);
        if (yo.isEmpty()) {
            return Optional.empty();
        }
        String hash = hash(token);
        Instant ahora = reloj.instant();
        Optional<String> anterior = jdbc.sql("""
                SELECT u.firebase_uid FROM push_devices d JOIN users u ON u.id = d.user_id
                WHERE d.token_hash = :h AND d.user_id <> :u
                """).param("h", hash).param("u", yo.get()).query(String.class).optional();
        jdbc.sql("""
                INSERT INTO push_devices (user_id, token_hash, token, platform, created_at, last_seen_at)
                VALUES (:u, :h, :t, :p, :ahora, :ahora)
                ON CONFLICT (token_hash) DO UPDATE SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform,
                       last_seen_at = EXCLUDED.last_seen_at
                """).param("u", yo.get()).param("h", hash).param("t", token).param("p", plataforma)
                .param("ahora", utc(ahora)).update();
        List<String> sobrantes = jdbc.sql("""
                DELETE FROM push_devices WHERE id IN (
                    SELECT id FROM push_devices WHERE user_id = :u ORDER BY last_seen_at DESC, created_at DESC
                    OFFSET :max)
                RETURNING token_hash
                """).param("u", yo.get()).param("max", maxDispositivos).query(String.class).list();
        despues(() -> {
            anterior.ifPresent(otro -> espejo.borrarDispositivo(otro, hash));
            sobrantes.forEach(h -> espejo.borrarDispositivo(uid, h));
            espejo.publicar(new DispositivoEnVivo(uid, hash, token, plataforma));
        });
        return Optional.of(hash);
    }

    /** Al cerrar sesión o desactivar los avisos en ese dispositivo. No dice si el token existía. */
    @Transactional
    public void borrarDispositivo(String uid, String token) {
        String hash = hash(token);
        int borrados = jdbc.sql("""
                DELETE FROM push_devices WHERE token_hash = :h
                  AND user_id = (SELECT id FROM users WHERE firebase_uid = :uid)
                """).param("h", hash).param("uid", uid).update();
        if (borrados > 0) {
            despues(() -> espejo.borrarDispositivo(uid, hash));
        }
    }

    // ---------- piezas ----------

    private Optional<UUID> usuario(String uid) {
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL")
                .param("uid", uid).query(UUID.class).optional();
    }

    private void reflejar(UUID userId, Aviso a) {
        despues(() -> jdbc.sql("SELECT firebase_uid FROM users WHERE id = :u").param("u", userId)
                .query(String.class).optional()
                .ifPresent(uid -> espejo.publicar(new AvisoEnVivo(a.id(), uid, a.kind(), a.title(), a.body(),
                        a.link(), a.bookingId(), a.createdAt(), a.expiresAt(), a.readAt()))));
    }

    private static void despues(Runnable accion) {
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

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Aviso aviso(ResultSet rs, int n) throws SQLException {
        return new Aviso(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("title"),
                rs.getString("body"), rs.getString("link"), rs.getObject("booking_id", UUID.class),
                instante(rs, "created_at"), instante(rs, "expires_at"), instante(rs, "read_at"));
    }

    private static Instant instante(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime v = rs.getObject(columna, OffsetDateTime.class);
        return v == null ? null : v.toInstant();
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante == null ? null : instante.atOffset(ZoneOffset.UTC);
    }
}
