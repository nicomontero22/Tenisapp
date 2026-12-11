package com.tenisreserve.cuenta;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.google.auth.oauth2.GoogleCredentials;

/**
 * Borra el usuario de Firebase Authentication con la API de Identity Toolkit y la cuenta de servicio del
 * entorno (en Cloud Run, la del servicio). Apagado por defecto: en local y en los tests solo deja una línea
 * en el log. Si falla, los datos ya quedaron borrados en la base; el log lleva el id interno, nunca el email.
 */
@Component
public class CuentasDeFirebase {

    private static final Logger log = LoggerFactory.getLogger(CuentasDeFirebase.class);
    private static final List<String> ALCANCE = List.of("https://www.googleapis.com/auth/cloud-platform");

    private final boolean habilitado;
    private final String proyecto;
    private final RestClient http;

    public CuentasDeFirebase(@Value("${app.firebase.borrar-cuentas:false}") boolean habilitado,
            @Value("${app.firebase.project-id:}") String proyecto) {
        this.habilitado = habilitado;
        this.proyecto = proyecto;
        this.http = RestClient.builder().baseUrl("https://identitytoolkit.googleapis.com").build();
    }

    public void borrar(String firebaseUid, UUID idInterno) {
        if (!habilitado || proyecto.isBlank()) {
            log.info("Cuenta {} borrada en la base; el borrado en Firebase está apagado", idInterno);
            return;
        }
        try {
            GoogleCredentials credenciales = GoogleCredentials.getApplicationDefault().createScoped(ALCANCE);
            credenciales.refreshIfExpired();
            http.post()
                    .uri("/v1/projects/{proyecto}/accounts:delete", proyecto)
                    .header("Authorization", "Bearer " + credenciales.getAccessToken().getTokenValue())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("localId", firebaseUid))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            log.warn("No se pudo borrar en Firebase la cuenta {}: {}", idInterno, e.getClass().getSimpleName());
        }
    }
}
