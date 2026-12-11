package com.tenisreserve.canchas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;

@DisplayName("Fase 2 - Límite de pedidos por IP en las consultas")
class LimiteDeConsultasTest extends PruebaIntegracion {

    @Autowired MockMvc mvc;
    @Value("${app.rate-limit.consultas-por-minuto}") int limite;

    private static MockHttpServletRequestBuilder desde(String ip, String url) {
        return get(url).with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private static String ipAlAzar() {
        UUID u = UUID.randomUUID();
        return "10." + (u.hashCode() & 0xff) + "." + ((u.hashCode() >> 8) & 0xff) + "." + ((u.hashCode() >> 16) & 0xff);
    }

    @Test
    @DisplayName("Pasado el límite por minuto, la misma IP recibe 429 y otra IP sigue entrando")
    void pasadoElLimiteDa429() throws Exception {
        String ip = ipAlAzar();
        String token = "Bearer " + TokensDePrueba.token("uid-" + UUID.randomUUID());
        // Si el minuto cambia en medio del test, la cuenta vuelve a cero: se reintenta una vez.
        for (int intento = 0; intento < 2; intento++) {
            int ok = 0;
            boolean frenado = false;
            for (int i = 0; i <= limite + 1 && !frenado; i++) {
                int estado = mvc.perform(desde(ip, "/api/clubs").header("Authorization", token))
                        .andReturn().getResponse().getStatus();
                if (estado == 429) {
                    frenado = true;
                } else {
                    ok++;
                }
            }
            if (frenado && ok == limite) {
                mvc.perform(desde(ip, "/api/clubs").header("Authorization", token))
                        .andExpect(status().isTooManyRequests())
                        .andExpect(header().exists("Retry-After"));
                mvc.perform(desde(ipAlAzar(), "/api/clubs").header("Authorization", token))
                        .andExpect(status().isOk());
                return;
            }
            ip = ipAlAzar();
        }
        throw new AssertionError("El límite de " + limite + " pedidos por minuto no se aplicó");
    }

    @Test
    @DisplayName("El límite también frena pedidos sin token")
    void frenaSinToken() throws Exception {
        String ip = ipAlAzar();
        boolean frenado = false;
        // Hasta dos ventanas completas, por si el minuto cambia en medio del test.
        for (int i = 0; i <= 2 * (limite + 1) && !frenado; i++) {
            frenado = mvc.perform(desde(ip, "/api/courts/" + UUID.randomUUID() + "/availability?date=2027-03-01"))
                    .andReturn().getResponse().getStatus() == 429;
        }
        org.assertj.core.api.Assertions.assertThat(frenado).isTrue();
    }

    @Test
    @DisplayName("HEAD cuenta para el límite igual que GET")
    void headTambienCuenta() throws Exception {
        String ip = ipAlAzar();
        boolean frenado = false;
        for (int i = 0; i <= 2 * (limite + 1) && !frenado; i++) {
            frenado = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head("/api/clubs")
                    .with(r -> {
                        r.setRemoteAddr(ip);
                        return r;
                    })).andReturn().getResponse().getStatus() == 429;
        }
        org.assertj.core.api.Assertions.assertThat(frenado).isTrue();
    }

    @Test
    @DisplayName("El resto de /api no cuenta para el límite de consultas")
    void otrasRutasNoCuentan() throws Exception {
        String ip = ipAlAzar();
        String token = "Bearer " + TokensDePrueba.token("uid-" + UUID.randomUUID());
        for (int i = 0; i <= limite + 1; i++) {
            mvc.perform(desde(ip, "/api/me").header("Authorization", token)).andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("Detrás de un proxy, cada cliente tiene su propio límite y no se puede saltear inventando la IP")
    void detrasDeUnProxy() throws Exception {
        String token = "Bearer " + TokensDePrueba.token("uid-" + UUID.randomUUID());
        String proxy = "169.254.10.10";
        String cliente = "200." + (UUID.randomUUID().hashCode() & 0xff) + ".1.1";
        for (int intento = 0; intento < 2; intento++) {
            int ok = 0;
            boolean frenado = false;
            for (int i = 0; i <= limite + 1 && !frenado; i++) {
                // El cliente inventa una IP distinta cada vez; el proxy agrega la real al final.
                String inventada = "1.1.1." + (i % 250);
                int estado = mvc.perform(desde(proxy, "/api/clubs").header("Authorization", token)
                        .header("X-Forwarded-For", inventada + ", " + cliente)).andReturn().getResponse().getStatus();
                if (estado == 429) {
                    frenado = true;
                } else {
                    ok++;
                }
            }
            if (frenado && ok == limite) {
                // Otro cliente detrás del mismo proxy sigue entrando.
                mvc.perform(desde(proxy, "/api/clubs").header("Authorization", token)
                        .header("X-Forwarded-For", "201.2.2." + (UUID.randomUUID().hashCode() & 0xff)))
                        .andExpect(status().isOk());
                return;
            }
        }
        throw new AssertionError("El límite por cliente detrás del proxy no se aplicó");
    }
}
