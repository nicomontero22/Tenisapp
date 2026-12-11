package com.tenisreserve.cuenta;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Fase 8: términos y privacidad aceptados, y borrar mi cuenta. */
@RestController
@RequestMapping("/api/me")
public class CuentaController {

    private final BorradoDeCuenta borrado;
    private final CuentasDeFirebase firebase;
    private final Terminos terminos;
    private final Clock reloj;
    private final Duration loginReciente;

    public CuentaController(BorradoDeCuenta borrado, CuentasDeFirebase firebase, Terminos terminos, Clock reloj,
            @Value("${app.cuenta.login-reciente:5m}") Duration loginReciente) {
        this.borrado = borrado;
        this.firebase = firebase;
        this.terminos = terminos;
        this.reloj = reloj;
        this.loginReciente = loginReciente;
    }

    /**
     * Borra la cuenta. Pide un login reciente (claim auth_time de Firebase), para que un token robado o una
     * sesión abierta en otro dispositivo no alcancen para borrarla.
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrar(Authentication auth) {
        exigirLoginReciente(auth);
        UUID id = borrado.borrar(auth.getName());
        firebase.borrar(auth.getName(), id);
    }

    @GetMapping("/terms")
    public Terminos.Estado terminos(Authentication auth) {
        return terminos.estado(auth.getName());
    }

    @PutMapping("/terms")
    public Terminos.Estado aceptar(Authentication auth, @Valid @RequestBody Aceptacion aceptacion) {
        return terminos.aceptar(auth.getName(), aceptacion.version());
    }

    public record Aceptacion(@NotBlank @Size(max = 20) String version) {
    }

    private void exigirLoginReciente(Authentication auth) {
        Instant login = auth instanceof JwtAuthenticationToken jwt ? jwt.getToken().getClaimAsInstant("auth_time") : null;
        if (login == null || login.isBefore(reloj.instant().minus(loginReciente))) {
            throw new ErrorDeCuenta(HttpStatus.FORBIDDEN, "LOGIN_RECIENTE_REQUERIDO",
                    "Por seguridad, volvé a entrar con tu cuenta y probá de nuevo.");
        }
    }
}
