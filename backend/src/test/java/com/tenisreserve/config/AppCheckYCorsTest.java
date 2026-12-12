package com.tenisreserve.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import jakarta.servlet.http.HttpServlet;

/** Fase 1 (seguridad): App Check y CORS cerrado. Sin Spring ni Docker: se prueba la pieza sola. */
@DisplayName("Fase 1 - App Check y CORS cerrado")
class AppCheckYCorsTest {

    private static final String PROYECTO = "123456789012";

    /** Acepta solo el token "valido"; cualquier otro es rechazado como lo haría Nimbus. */
    private final JwtDecoder decoder = token -> {
        if (!"valido".equals(token)) throw new BadJwtException("token de App Check inválido");
        return Jwt.withTokenValue(token).header("alg", "RS256").subject("app").build();
    };
    private final AppCheckFilter filtro = new AppCheckFilter(decoder, List.of("/api/webhooks/mercadopago"));

    private int pasar(String metodo, String ruta, String token, AtomicBoolean llego) throws Exception {
        MockHttpServletRequest pedido = new MockHttpServletRequest(metodo, ruta);
        if (token != null) pedido.addHeader(AppCheckFilter.CABECERA, token);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        filtro.doFilter(pedido, respuesta, new MockFilterChain(new HttpServlet() {
            @Override
            protected void service(jakarta.servlet.http.HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res) {
                llego.set(true);
            }
        }));
        return respuesta.getStatus();
    }

    @Test
    @DisplayName("Sin token de App Check, un pedido a /api da 401 y no sigue")
    void sinTokenDa401() throws Exception {
        AtomicBoolean llego = new AtomicBoolean();
        assertThat(pasar("GET", "/api/me", null, llego)).isEqualTo(401);
        assertThat(llego).isFalse();
    }

    @Test
    @DisplayName("Con un token inventado da 401")
    void tokenInventadoDa401() throws Exception {
        AtomicBoolean llego = new AtomicBoolean();
        assertThat(pasar("PUT", "/api/me", "inventado", llego)).isEqualTo(401);
        assertThat(llego).isFalse();
    }

    @Test
    @DisplayName("Con un token válido sigue hacia el login")
    void tokenValidoSigue() throws Exception {
        AtomicBoolean llego = new AtomicBoolean();
        pasar("GET", "/api/me", "valido", llego);
        assertThat(llego).isTrue();
    }

    @Test
    @DisplayName("El preflight, el health y el webhook de Mercado Pago no lo piden")
    void rutasQueNoLoPiden() throws Exception {
        for (String[] caso : new String[][] {
                {"OPTIONS", "/api/me"}, {"GET", "/actuator/health"}, {"POST", "/api/webhooks/mercadopago"}}) {
            AtomicBoolean llego = new AtomicBoolean();
            pasar(caso[0], caso[1], null, llego);
            assertThat(llego).as(caso[0] + " " + caso[1]).isTrue();
        }
        // La ruta libre es exacta: otra bajo /api/webhooks sí lo pide.
        AtomicBoolean llego = new AtomicBoolean();
        assertThat(pasar("POST", "/api/webhooks/otro", null, llego)).isEqualTo(401);
        assertThat(llego).isFalse();
    }

    @Test
    @DisplayName("El validador exige emisor y audiencia del proyecto")
    void validadorExigeEmisorYAudiencia() {
        var validador = AppCheckFilter.validador(PROYECTO);
        Jwt bueno = jwt("https://firebaseappcheck.googleapis.com/" + PROYECTO, "projects/" + PROYECTO);
        Jwt otroProyecto = jwt("https://firebaseappcheck.googleapis.com/999", "projects/999");
        Jwt otraAudiencia = jwt("https://firebaseappcheck.googleapis.com/" + PROYECTO, "projects/999");
        assertThat(validador.validate(bueno).hasErrors()).isFalse();
        assertThat(validador.validate(otroProyecto).hasErrors()).isTrue();
        assertThat(validador.validate(otraAudiencia).hasErrors()).isTrue();
    }

    @Test
    @DisplayName("Exigir App Check sin número de proyecto frena el arranque")
    void sinNumeroDeProyectoNoArranca() {
        assertThatThrownBy(() -> AppCheckFilter.validador("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AppCheckFilter.validador("mi-proyecto")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("CORS acepta solo orígenes exactos y frena comodines, vacíos o http:// que no sea localhost")
    void corsCerrado() {
        assertThat(SecurityConfig.origenesPermitidos(List.of("https://tenisreserve.app", " http://localhost:3000 ",
                "http://127.0.0.1:3000", "http://localhost")))
                .containsExactly("https://tenisreserve.app", "http://localhost:3000", "http://127.0.0.1:3000",
                        "http://localhost");
        // http:// solo para localhost: cualquier otro origen sin cifrar frena el arranque.
        for (List<String> malo : List.of(List.of("*"), List.of("https://*.web.app"), List.of(""), List.<String>of(),
                List.of("tenisreserve.app"), List.of("https://tenisreserve.app/"), List.of("http://tenisreserve.app"),
                List.of("https://tenisreserve.app", "http://192.168.0.10:3000"), List.of("http://localhost.evil.com"),
                List.of("http://127.0.0.1.nip.io:3000"))) {
            assertThatThrownBy(() -> SecurityConfig.origenesPermitidos(malo)).as(malo.toString())
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    private static Jwt jwt(String emisor, String audiencia) {
        Instant ahora = Instant.now();
        return Jwt.withTokenValue("t").header("alg", "RS256")
                .issuer(emisor).audience(List.of(audiencia)).subject("1:123:web:abc")
                .issuedAt(ahora.minusSeconds(10)).expiresAt(ahora.plusSeconds(3600)).build();
    }
}
