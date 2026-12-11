package com.tenisreserve.club;

import java.time.ZoneId;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Cada admin toca solo su club: cualquier otro club responde 404, como si no existiera. */
@Component
public class AccesoDeAdmin {

    /** El admin logueado dentro de uno de sus clubes. */
    public record Admin(UUID id, String name, UUID clubId, ZoneId zona) {
    }

    private final JdbcClient jdbc;

    public AccesoDeAdmin(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Admin de(String uid, UUID clubId) {
        return jdbc.sql("""
                SELECT u.id, u.name, c.id AS club_id, c.timezone FROM clubs c
                JOIN club_admins ca ON ca.club_id = c.id
                JOIN users u ON u.id = ca.user_id
                WHERE c.id = :club AND u.firebase_uid = :uid AND u.deleted_at IS NULL
                """).param("club", clubId).param("uid", uid)
                .query((rs, n) -> new Admin(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        ZoneId.of(rs.getString(4))))
                .optional().orElseThrow(() -> ErrorDeClub.noEncontrado("ese club"));
    }

    /** La cancha si es de este club; si no, 404. */
    public void canchaDelClub(Admin admin, UUID canchaId) {
        boolean es = jdbc.sql("SELECT EXISTS (SELECT 1 FROM courts WHERE id = :id AND club_id = :club)")
                .param("id", canchaId).param("club", admin.clubId()).query(Boolean.class).single();
        if (!es) {
            throw ErrorDeClub.noEncontrado("esa cancha");
        }
    }
}
