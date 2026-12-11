package com.tenisreserve.club;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints del admin del club. SecurityConfig exige el rol CLUB_ADMIN para /api/club-admin/**. */
@RestController
@RequestMapping("/api/club-admin")
public class ClubAdminController {

    private final JdbcClient jdbc;

    public ClubAdminController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Clubes que administra el usuario logueado. */
    @GetMapping("/clubs")
    public List<ClubResumen> misClubes(Authentication auth) {
        return jdbc.sql("""
                SELECT c.id, c.name FROM clubs c
                JOIN club_admins ca ON ca.club_id = c.id
                JOIN users u ON u.id = ca.user_id
                WHERE u.firebase_uid = :uid AND u.deleted_at IS NULL
                ORDER BY c.name
                """)
                .param("uid", auth.getName())
                .query(ClubResumen.class)
                .list();
    }

    public record ClubResumen(UUID id, String name) {
    }
}
