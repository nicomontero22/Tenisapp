package com.tenisreserve.usuario;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Perfil del usuario logueado. El rol no se puede cambiar desde acá. */
@RestController
@RequestMapping("/api/me")
public class MeController {

    private final UsuarioService usuarios;

    public MeController(UsuarioService usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping
    public Perfil obtener(Authentication auth) {
        return Perfil.de(usuarios.buscar(auth.getName()).orElseThrow());
    }

    @PutMapping
    public Perfil actualizar(Authentication auth, @Valid @RequestBody CambioDePerfil cambio) {
        return Perfil.de(usuarios.actualizarPerfil(auth.getName(), cambio.name(), cambio.phone(), cambio.skillLevel()));
    }

    public record CambioDePerfil(
            @NotBlank @Size(max = 120) String name,
            @NotNull @Pattern(regexp = "^\\+?[0-9 ]{8,20}$") String phone,
            @NotNull NivelDeJuego skillLevel) {
    }

    public record Perfil(UUID id, String name, String email, String phone, boolean phoneVerified,
            String role, String skillLevel, int elo, int attendanceScore, boolean profileComplete) {

        static Perfil de(Usuario u) {
            return new Perfil(u.id(), u.name(), u.email(), u.phone(), u.phoneVerified(), u.role(),
                    u.skillLevel(), u.elo(), u.attendanceScore(), u.perfilCompleto());
        }
    }
}
