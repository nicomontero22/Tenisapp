package com.tenisreserve.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

@DisplayName("Configuración de pagos: sin modo de prueba por defecto y sin arrancar a medias")
class PagosConfigTest {

    private final PagosConfig config = new PagosConfig();

    /** application.yml resuelto solo contra sí mismo (sin variables de entorno de la máquina). */
    private static PropertySourcesPropertyResolver applicationYml(String archivo) throws Exception {
        MutablePropertySources fuentes = new MutablePropertySources();
        new YamlPropertySourceLoader().load(archivo, new ClassPathResource(archivo)).forEach(fuentes::addLast);
        return new PropertySourcesPropertyResolver(fuentes);
    }

    @Test
    @DisplayName("El modo de prueba de pagos viene apagado: solo el perfil dev lo prende")
    void modoDePruebaApagadoPorDefecto() throws Exception {
        assertThat(applicationYml("application.yml").getProperty("app.mercadopago.modo-prueba-permitido", Boolean.class))
                .isFalse();
        assertThat(applicationYml("application-dev.yml").getProperty("app.mercadopago.modo-prueba-permitido", Boolean.class))
                .isTrue();
        // La única ruta sin App Check es la exacta del webhook.
        assertThat(applicationYml("application.yml").getProperty("app.app-check.rutas-libres"))
                .isEqualTo("/api/webhooks/mercadopago");
    }

    @Test
    @DisplayName("Sin MP_ACCESS_TOKEN y con el modo de prueba apagado, el arranque falla")
    void sinTokenNiModoDePruebaNoArranca() {
        assertThatThrownBy(() -> config.pasarelaDePagos("", "https://api.mercadopago.com", "", "", false,
                "http://localhost:3000")).isInstanceOf(IllegalStateException.class).hasMessageContaining("MP_ACCESS_TOKEN");
        assertThat(config.pasarelaDePagos("", "https://api.mercadopago.com", "", "", true, "http://localhost:3000"))
                .isInstanceOf(PasarelaDePrueba.class);
    }

    @Test
    @DisplayName("Con MP_ACCESS_TOKEN sin MP_WEBHOOK_SECRET (o sin MP_NOTIFICATION_URL) el arranque falla")
    void conTokenSinClaveDelWebhookNoArranca() {
        String url = "https://api.tenisreserve.app/api/webhooks/mercadopago";
        assertThatThrownBy(() -> config.pasarelaDePagos("token", "https://api.mercadopago.com", url, " ", false,
                "https://tenisreserve.app")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MP_WEBHOOK_SECRET");
        assertThatThrownBy(() -> config.pasarelaDePagos("token", "https://api.mercadopago.com", "", "clave", false,
                "https://tenisreserve.app")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MP_NOTIFICATION_URL");
        assertThat(config.pasarelaDePagos("token", "https://api.mercadopago.com", url, "clave", false,
                "https://tenisreserve.app")).isInstanceOf(MercadoPagoApi.class);
    }
}
