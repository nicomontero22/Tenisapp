package com.tenisreserve.club;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

/** Registro de lo que hace cada admin en el panel: quién, qué, sobre qué y con qué datos. */
@Component
public class Auditoria {

    public static final String PRECIOS = "PRICES_UPDATED";
    public static final String BLOQUEO_CREADO = "BLOCK_CREATED";
    public static final String BLOQUEO_BORRADO = "BLOCK_DELETED";
    public static final String RESERVA_MANUAL = "MANUAL_BOOKING_CREATED";
    public static final String RESERVA_CANCELADA = "BOOKING_CANCELLED_BY_CLUB";
    public static final String CHECKIN_ACTIVADO = "CHECKIN_SETTINGS_UPDATED";

    public record Entrada(UUID id, String actorName, String action, UUID entityId, Map<String, Object> details,
            Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public Auditoria(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Se escribe en la misma transacción que el cambio: si el cambio no queda, el registro tampoco. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(UUID clubId, UUID actorId, String accion, UUID entidad, Map<String, ?> detalles) {
        jdbc.sql("""
                INSERT INTO admin_audit_log (club_id, actor_id, action, entity_id, details)
                VALUES (:club, :actor, :accion, :entidad, CAST(:detalles AS jsonb))
                """).param("club", clubId).param("actor", actorId).param("accion", accion).param("entidad", entidad)
                .param("detalles", json.writeValueAsString(detalles)).update();
    }

    /** Lo último del club, de lo más nuevo a lo más viejo. */
    public List<Entrada> ultimas(UUID clubId, int limite) {
        return jdbc.sql("""
                SELECT a.id, u.name, a.action, a.entity_id, a.details::text, a.created_at
                FROM admin_audit_log a JOIN users u ON u.id = a.actor_id
                WHERE a.club_id = :club ORDER BY a.created_at DESC, a.id LIMIT :limite
                """).param("club", clubId).param("limite", limite)
                .query((rs, n) -> new Entrada(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, UUID.class), detalles(rs.getString(5)), rs.getObject(6, OffsetDateTime.class).toInstant()))
                .list();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> detalles(String texto) {
        return json.readValue(texto, Map.class);
    }
}
