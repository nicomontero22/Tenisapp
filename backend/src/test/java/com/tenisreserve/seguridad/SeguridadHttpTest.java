package com.tenisreserve.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.tenisreserve.PruebaIntegracion;

import jakarta.servlet.RequestDispatcher;

/** Seguridad HTTP de la Fase 0: todo cerrado salvo el health check. */
@DisplayName("Fase 0 - Seguridad HTTP cerrada por defecto")
class SeguridadHttpTest extends PruebaIntegracion {

    private static final String ORIGEN_PROPIO = "http://localhost:3000";
    private static final String ORIGEN_AJENO = "https://evil.example";

    @Autowired
    MockMvc mvc;

    // --- Health ---

    @Test
    @DisplayName("GET /actuator/health responde 200 sin token y no muestra detalles")
    void healthEsPublicoYSinDetalles() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    @DisplayName("POST /actuator/health sin token no está permitido")
    void healthSoloPorGet() throws Exception {
        int estado = mvc.perform(post("/actuator/health")).andReturn().getResponse().getStatus();
        assertThat(estado).isIn(401, 405);
    }

    // --- /api sin token ---

    @ParameterizedTest(name = "GET {0} sin token da 401")
    @ValueSource(strings = {"/api/x", "/api/bookings", "/api/users/me", "/api/admin/clubs", "/api"})
    @DisplayName("Cualquier GET a /api sin token da 401")
    void getApiSinTokenDa401(String ruta) throws Exception {
        MvcResult resultado = mvc.perform(get(ruta)).andExpect(status().isUnauthorized()).andReturn();
        assertThat(resultado.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    @DisplayName("POST, PUT y DELETE a /api sin token dan 401 (no 403 por CSRF ni 404)")
    void escriturasSinTokenDan401() throws Exception {
        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/me").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/bookings/123")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un token Bearer inventado da 401")
    void tokenInventadoDa401() throws Exception {
        mvc.perform(get("/api/x").header(HttpHeaders.AUTHORIZATION, "Bearer token-inventado"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Basic auth está apagado: usuario y contraseña dan 401 y no se pide Basic")
    void basicAuthApagado() throws Exception {
        mvc.perform(get("/api/x").with(request -> {
                    request.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNzd29yZA=="); // user:password
                    return request;
                }))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));
    }

    @Test
    @DisplayName("No hay login por formulario ni sesión: /login no existe para un anónimo y no se crea cookie")
    void sinFormLoginNiSesion() throws Exception {
        MvcResult resultado = mvc.perform(get("/login")).andExpect(status().isUnauthorized()).andReturn();
        assertThat(resultado.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
        assertThat(resultado.getRequest().getSession(false)).isNull();
    }

    // --- Actuator ---

    @ParameterizedTest(name = "{0} sin token no expone nada")
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/configprops", "/actuator/heapdump",
            "/actuator/mappings", "/actuator/loggers", "/actuator", "/actuator/health/db"})
    @DisplayName("Los endpoints internos de actuator sin token no exponen nada")
    void actuatorInternoNoExpone(String ruta) throws Exception {
        MvcResult resultado = mvc.perform(get(ruta)).andReturn();
        assertThat(resultado.getResponse().getStatus()).isIn(401, 404);
        assertThat(resultado.getResponse().getContentAsString())
                .doesNotContain("propertySources", "beans", "contexts", "_links");
    }

    @ParameterizedTest(name = "{0} con usuario logueado tampoco existe")
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/configprops"})
    @DisplayName("Los endpoints internos de actuator no están expuestos ni siquiera con sesión")
    void actuatorInternoNoExpuestoAunAutenticado(String ruta) throws Exception {
        mvc.perform(get(ruta).with(user("jugador"))).andExpect(status().isNotFound());
    }

    // --- Errores ---

    @Test
    @DisplayName("La respuesta de error no incluye stacktrace, excepción ni mensaje interno")
    void errorSinStacktrace() throws Exception {
        MvcResult resultado = mvc.perform(get("/error")
                        .with(user("jugador"))
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/x")
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                new IllegalStateException("detalle interno secreto")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist())
                .andReturn();

        assertThat(resultado.getResponse().getContentAsString())
                .doesNotContain("detalle interno secreto", "IllegalStateException", "at com.", "at org.");
    }

    @Test
    @DisplayName("Aun pidiendo ?trace=true el error no incluye stacktrace")
    void errorSinStacktraceAunquePidan() throws Exception {
        MvcResult resultado = mvc.perform(get("/error")
                        .param("trace", "true")
                        .param("message", "true")
                        .with(user("jugador"))
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                new IllegalStateException("detalle interno secreto")))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andReturn();

        assertThat(resultado.getResponse().getContentAsString())
                .doesNotContain("detalle interno secreto", "IllegalStateException");
    }

    @Test
    @DisplayName("Un 401 no devuelve cuerpo con detalles internos")
    void unauthorizedSinDetalles() throws Exception {
        MvcResult resultado = mvc.perform(get("/api/x")).andExpect(status().isUnauthorized()).andReturn();
        assertThat(resultado.getResponse().getContentAsString())
                .doesNotContain("trace", "exception", "Exception");
    }

    // --- CORS ---

    @Test
    @DisplayName("CORS: un preflight desde http://localhost:3000 a /api/x se permite")
    void corsPreflightDesdeOrigenPropioSePermite() throws Exception {
        mvc.perform(options("/api/x")
                        .header(HttpHeaders.ORIGIN, ORIGEN_PROPIO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEN_PROPIO))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    @DisplayName("CORS: el preflight acepta la cabecera de App Check desde el origen propio")
    void corsPreflightAceptaAppCheck() throws Exception {
        mvc.perform(options("/api/me")
                        .header(HttpHeaders.ORIGIN, ORIGEN_PROPIO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type, X-Firebase-AppCheck"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEN_PROPIO));
    }

    @Test
    @DisplayName("CORS: un preflight desde https://evil.example se rechaza")
    void corsPreflightDesdeOrigenAjenoSeRechaza() throws Exception {
        mvc.perform(options("/api/x")
                        .header(HttpHeaders.ORIGIN, ORIGEN_AJENO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    @DisplayName("CORS: un pedido real desde https://evil.example no recibe Access-Control-Allow-Origin")
    void corsPedidoRealDesdeOrigenAjenoNoRecibeCabecera() throws Exception {
        MvcResult resultado = mvc.perform(get("/api/x").header(HttpHeaders.ORIGIN, ORIGEN_AJENO)).andReturn();
        assertThat(resultado.getResponse().getStatus()).isIn(401, 403);
        assertThat(resultado.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @Test
    @DisplayName("CORS: un preflight con un método no permitido (PATCH) se rechaza")
    void corsPreflightConMetodoNoPermitidoSeRechaza() throws Exception {
        mvc.perform(options("/api/x")
                        .header(HttpHeaders.ORIGIN, ORIGEN_PROPIO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CORS: un preflight con una cabecera no permitida se rechaza")
    void corsPreflightConCabeceraNoPermitidaSeRechaza() throws Exception {
        mvc.perform(options("/api/x")
                        .header(HttpHeaders.ORIGIN, ORIGEN_PROPIO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "X-Inventada"))
                .andExpect(status().isForbidden());
    }
}
