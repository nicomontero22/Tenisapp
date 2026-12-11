package com.tenisreserve.cuenta;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registro del consentimiento: qué versión de los términos y la política de privacidad aceptó cada jugador
 * y cuándo. La versión vigente sale de la configuración; al cambiar los textos se sube la versión y todos
 * tienen que volver a aceptar.
 */
@Service
public class Terminos {

    private final JdbcClient jdbc;
    private final String vigente;

    public Terminos(JdbcClient jdbc, @Value("${app.legal.version-terminos}") String vigente) {
        this.jdbc = jdbc;
        this.vigente = vigente;
    }

    public record Estado(String currentVersion, String acceptedVersion, Instant acceptedAt, boolean accepted) {
    }

    public Estado estado(String firebaseUid) {
        record Fila(String termsVersion, Instant termsAcceptedAt) {
        }
        Fila fila = jdbc.sql("""
                SELECT terms_version, terms_accepted_at FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL
                """)
                .param("uid", firebaseUid)
                .query(Fila.class)
                .optional()
                .orElseThrow(() -> new ErrorDeCuenta(HttpStatus.NOT_FOUND, "CUENTA_NO_ENCONTRADA",
                        "No encontramos tu cuenta."));
        return new Estado(vigente, fila.termsVersion(), fila.termsAcceptedAt(), vigente.equals(fila.termsVersion()));
    }

    @Transactional
    public Estado aceptar(String firebaseUid, String version) {
        if (!vigente.equals(version)) {
            throw new ErrorDeCuenta(HttpStatus.CONFLICT, "TERMINOS_DESACTUALIZADOS",
                    "Los términos cambiaron. Volvé a leerlos antes de aceptar.");
        }
        jdbc.sql("""
                UPDATE users SET terms_version = :version, terms_accepted_at = now(), updated_at = now()
                WHERE firebase_uid = :uid AND deleted_at IS NULL
                """)
                .param("version", version)
                .param("uid", firebaseUid)
                .update();
        return estado(firebaseUid);
    }
}
