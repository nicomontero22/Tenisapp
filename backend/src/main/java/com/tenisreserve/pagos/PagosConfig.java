package com.tenisreserve.pagos;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestClient;

/**
 * Arma la pasarela: con MP_ACCESS_TOKEN usa la API real de Mercado Pago; sin él, la pasarela de
 * prueba (solo si MP_MODO_PRUEBA_PERMITIDO no es false: en producción va en false y el arranque
 * falla si falta el token). También abre sin token el webhook, que se protege con la firma.
 */
@Configuration
class PagosConfig {

    private static final Logger log = LoggerFactory.getLogger(PagosConfig.class);

    @Bean
    @ConditionalOnMissingBean
    PasarelaDePagos pasarelaDePagos(
            @Value("${app.mercadopago.access-token:}") String token,
            @Value("${app.mercadopago.base-url:https://api.mercadopago.com}") String baseUrl,
            @Value("${app.mercadopago.notification-url:}") String urlDeAvisos,
            @Value("${app.mercadopago.modo-prueba-permitido:true}") boolean pruebaPermitida,
            @Value("${app.web-url:http://localhost:3000}") String urlDelFront) {
        if (token == null || token.isBlank()) {
            if (!pruebaPermitida) {
                throw new IllegalStateException("Falta MP_ACCESS_TOKEN y el modo de prueba de pagos está apagado");
            }
            log.warn("Pagos en MODO DE PRUEBA: sin MP_ACCESS_TOKEN no se cobra nada de verdad");
            return new PasarelaDePrueba(urlDelFront);
        }
        if (urlDeAvisos == null || urlDeAvisos.isBlank()) {
            throw new IllegalStateException("Con MP_ACCESS_TOKEN también hace falta MP_NOTIFICATION_URL");
        }
        return new MercadoPagoApi(RestClient.builder(), baseUrl, token, urlDeAvisos, urlDelFront);
    }

    @Bean
    FirmaDeWebhook firmaDeWebhook(@Value("${app.mercadopago.webhook-secret:}") String clave, Clock reloj,
            @Value("${app.mercadopago.antiguedad-maxima-aviso:10m}") Duration ventana) {
        return new FirmaDeWebhook(clave, reloj, ventana);
    }

    /** El webhook no lleva token de Firebase: lo valida WebhookController con la firma de MP. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain webhookDeMercadoPago(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/webhooks/mercadopago")
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }
}
