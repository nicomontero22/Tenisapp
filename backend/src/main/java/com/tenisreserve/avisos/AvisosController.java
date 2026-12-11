package com.tenisreserve.avisos;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tenisreserve.avisos.Avisos.Bandeja;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Fase 5: el token de push de cada dispositivo y la bandeja de avisos. Todo con token y siempre
 * sobre los datos propios: el uid sale del token, nunca del pedido.
 */
@RestController
@RequestMapping("/api/me")
public class AvisosController {

    private final Avisos avisos;

    public AvisosController(Avisos avisos) {
        this.avisos = avisos;
    }

    /** Un token de FCM: caracteres de base64url y separadores, nada más. */
    public record PedidoDeDispositivo(
            @NotBlank @Size(min = 20, max = 4096) @Pattern(regexp = "[A-Za-z0-9_:\\-.]+") String token,
            @NotBlank @Pattern(regexp = "WEB|ANDROID|IOS") String platform) {
    }

    public record PedidoDeBaja(@NotBlank @Size(max = 4096) String token) {
    }

    public record PedidoDeLeidos(@Size(max = 100) List<UUID> ids) {
    }

    @PostMapping("/devices")
    public ResponseEntity<Map<String, String>> registrar(Authentication auth, @Valid @RequestBody PedidoDeDispositivo p) {
        return avisos.registrarDispositivo(auth.getName(), p.token(), p.platform())
                .map(id -> ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id)))
                // Todavía no completó el primer login (GET /api/me crea el usuario).
                .orElseGet(() -> ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "SIN_PERFIL")));
    }

    @DeleteMapping("/devices")
    public ResponseEntity<Void> borrar(Authentication auth, @Valid @RequestBody PedidoDeBaja p) {
        avisos.borrarDispositivo(auth.getName(), p.token());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/notifications")
    public Bandeja bandeja(Authentication auth, @RequestParam(defaultValue = "50") int limit) {
        return avisos.bandeja(auth.getName(), limit);
    }

    /** Marca leídos los avisos dados; sin ids, todos. */
    @PostMapping("/notifications/read")
    public Map<String, Integer> leer(Authentication auth, @Valid @RequestBody(required = false) PedidoDeLeidos p) {
        return Map.of("read", avisos.marcarLeidos(auth.getName(), p == null ? null : p.ids()));
    }
}
