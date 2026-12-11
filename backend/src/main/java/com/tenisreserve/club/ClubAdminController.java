package com.tenisreserve.club;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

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
                SELECT c.id, c.name, c.deposit_percent, c.waive_deposit_high_score FROM clubs c
                JOIN club_admins ca ON ca.club_id = c.id
                JOIN users u ON u.id = ca.user_id
                WHERE u.firebase_uid = :uid AND u.deleted_at IS NULL
                ORDER BY c.name
                """)
                .param("uid", auth.getName())
                .query(ClubResumen.class)
                .list();
    }

    public record ClubResumen(UUID id, String name, int depositPercent, boolean waiveDepositHighScore) {
    }

    /**
     * Porcentaje del turno que se cobra online como seña (100 = el turno completo) y, opcional, si
     * se exime de la seña a quien tiene puntaje de asistencia alto (vacío = no cambia).
     */
    public record PedidoDeSena(@NotNull @Min(1) @Max(100) Integer depositPercent, Boolean waiveDepositHighScore) {
    }

    /**
     * Fase 4: el club define su seña. Solo un admin de ese club (otro club da 404). Aplica a los
     * pagos que se armen desde ahora; lo ya cobrado no cambia.
     */
    @PutMapping("/clubs/{id}/deposit")
    public ClubResumen definirSena(Authentication auth, @PathVariable UUID id, @Valid @RequestBody PedidoDeSena pedido) {
        int n = jdbc.sql("""
                UPDATE clubs c SET deposit_percent = :p,
                    waive_deposit_high_score = COALESCE(CAST(:eximir AS boolean), waive_deposit_high_score), updated_at = now()
                WHERE c.id = :id AND EXISTS (
                    SELECT 1 FROM club_admins ca JOIN users u ON u.id = ca.user_id
                    WHERE ca.club_id = c.id AND u.firebase_uid = :uid AND u.deleted_at IS NULL)
                """).param("p", pedido.depositPercent())
                .param("eximir", pedido.waiveDepositHighScore()).param("id", id).param("uid", auth.getName()).update();
        if (n == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return jdbc.sql("SELECT id, name, deposit_percent, waive_deposit_high_score FROM clubs WHERE id = :id").param("id", id)
                .query(ClubResumen.class).single();
    }
}
