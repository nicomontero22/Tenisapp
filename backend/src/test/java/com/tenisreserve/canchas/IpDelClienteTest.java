package com.tenisreserve.canchas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("Fase 2 - IP real del cliente detrás de un proxy")
class IpDelClienteTest {

    private final IpDelCliente ip = new IpDelCliente("127.0.0.0/8,10.0.0.0/8,169.254.0.0/16,::1/128");

    private static MockHttpServletRequest pedido(String directa, String reenviada) {
        MockHttpServletRequest p = new MockHttpServletRequest();
        p.setRemoteAddr(directa);
        if (reenviada != null) {
            p.addHeader("X-Forwarded-For", reenviada);
        }
        return p;
    }

    @Test
    @DisplayName("Sin proxy se usa la IP directa")
    void sinProxy() {
        assertThat(ip.de(pedido("200.1.1.1", null))).isEqualTo("200.1.1.1");
    }

    @Test
    @DisplayName("Desde un proxy de confianza se usa la IP del cliente que manda el proxy")
    void desdeProxyDeConfianza() {
        assertThat(ip.de(pedido("169.254.1.1", "200.1.1.1"))).isEqualTo("200.1.1.1");
        assertThat(ip.de(pedido("10.0.0.5", "200.1.1.1, 10.0.0.9"))).isEqualTo("200.1.1.1");
    }

    @Test
    @DisplayName("Lo que el cliente invente al principio del encabezado no cuenta")
    void noSePuedeInventarLaIp() {
        // El cliente 200.1.1.1 manda "1.2.3.4" inventado; el proxy agrega la IP real al final.
        assertThat(ip.de(pedido("169.254.1.1", "1.2.3.4, 200.1.1.1"))).isEqualTo("200.1.1.1");
    }

    @Test
    @DisplayName("Si el pedido no viene de un proxy de confianza, se ignora el encabezado")
    void sinProxyDeConfianzaSeIgnoraElEncabezado() {
        assertThat(ip.de(pedido("200.1.1.1", "5.6.7.8"))).isEqualTo("200.1.1.1");
    }

    @Test
    @DisplayName("Un encabezado con basura no rompe nada ni hace consultas de DNS")
    void encabezadoConBasura() {
        assertThat(ip.de(pedido("169.254.1.1", "ejemplo.com"))).isEqualTo("169.254.1.1");
        assertThat(ip.de(pedido("169.254.1.1", "ejemplo.com, 200.1.1.1"))).isEqualTo("200.1.1.1");
    }

    @Test
    @DisplayName("IPv6 también funciona")
    void ipv6() {
        assertThat(ip.de(pedido("::1", "2800:810:1::1"))).isEqualTo("2800:810:1::1");
    }
}
