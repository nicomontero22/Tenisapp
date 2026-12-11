package com.tenisreserve.cuenta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;
import com.tenisreserve.espejo.EspejoEnVivo;

@DisplayName("Fase 8 - Borrar mi cuenta, términos y cabeceras de seguridad")
class BorrarCuentaYTerminosTest extends PruebaIntegracion {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @MockitoBean CuentasDeFirebase firebase;
    @MockitoBean EspejoEnVivo espejo;

    private static String uid() {
        return "uid-" + UUID.randomUUID();
    }

    /** Token de alguien que acaba de entrar (auth_time de ahora). */
    private static String tokenReciente(String uid) {
        return TokensDePrueba.token(uid, c -> c.claim("auth_time", Instant.now().getEpochSecond()));
    }

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder req, String token) {
        return req.header("Authorization", "Bearer " + token);
    }

    private UUID crearJugador(String uid) throws Exception {
        mvc.perform(con(put("/api/me"), TokensDePrueba.token(uid)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Ana Pérez\",\"phone\":\"3515551234\",\"skillLevel\":\"INTERMEDIATE\"}"))
                .andExpect(status().isOk());
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = ?").param(uid).query(UUID.class).single();
    }

    private UUID reserva(UUID usuario, Instant inicio, String estado) {
        UUID club = jdbc.sql("INSERT INTO clubs (name) VALUES (:n) RETURNING id")
                .param("n", "Club " + UUID.randomUUID()).query(UUID.class).single();
        UUID cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        return jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price)
                VALUES (:cancha, :u, :inicio, :fin, :estado, 15000) RETURNING id
                """)
                .param("cancha", cancha).param("u", usuario)
                .param("inicio", Timestamp.from(inicio)).param("fin", Timestamp.from(inicio.plus(90, ChronoUnit.MINUTES)))
                .param("estado", estado)
                .query(UUID.class).single();
    }

    @Test
    @DisplayName("Borrar mi cuenta deja la fila anónima, guarda las reservas jugadas y saca los permisos de admin")
    void borrarAnonimiza() throws Exception {
        String uid = uid();
        UUID id = crearJugador(uid);
        UUID jugada = reserva(id, Instant.now().minus(3, ChronoUnit.DAYS), "CONFIRMED");
        UUID club = jdbc.sql("INSERT INTO clubs (name) VALUES ('Club del admin') RETURNING id").query(UUID.class).single();
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) VALUES (?, ?)").params(club, id).update();

        mvc.perform(con(delete("/api/me"), tokenReciente(uid))).andExpect(status().isNoContent());

        Map<String, Object> fila = jdbc.sql("SELECT firebase_uid, name, email, phone, skill_level, deleted_at FROM users WHERE id = ?")
                .param(id).query().singleRow();
        assertThat(fila.get("firebase_uid")).isEqualTo("borrado:" + id);
        assertThat(fila.get("name")).isEqualTo("Jugador eliminado");
        assertThat(fila.get("email")).isEqualTo(id + "@borrado.invalid");
        assertThat(fila.get("phone")).isNull();
        assertThat(fila.get("skill_level")).isNull();
        assertThat(fila.get("deleted_at")).isNotNull();
        assertThat(jdbc.sql("SELECT count(*) FROM bookings WHERE id = ?").param(jugada).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM club_admins WHERE user_id = ?").param(id).query(Integer.class).single()).isZero();
        verify(espejo).borrarUsuario(uid);
    }

    @Test
    @DisplayName("Si vuelve a entrar con el mismo login empieza de cero, sin los datos viejos")
    void volverAEntrarEsCuentaNueva() throws Exception {
        String uid = uid();
        UUID id = crearJugador(uid);
        mvc.perform(con(delete("/api/me"), tokenReciente(uid))).andExpect(status().isNoContent());

        String loginNuevo = TokensDePrueba.token(uid, c -> c.claim("auth_time", Instant.now().plusSeconds(5).getEpochSecond()));
        mvc.perform(con(get("/api/me"), loginNuevo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.profileComplete").value(false));
        UUID nuevo = jdbc.sql("SELECT id FROM users WHERE firebase_uid = ?").param(uid).query(UUID.class).single();
        assertThat(nuevo).isNotEqualTo(id);
    }

    @Test
    @DisplayName("Un token de antes del borrado no vuelve a crear la cuenta")
    void tokenViejoNoRecrea() throws Exception {
        String uid = uid();
        crearJugador(uid);
        mvc.perform(con(delete("/api/me"), tokenReciente(uid))).andExpect(status().isNoContent());

        String anterior = TokensDePrueba.token(uid, c -> c.claim("auth_time", Instant.now().minusSeconds(60).getEpochSecond()));
        mvc.perform(con(get("/api/me"), anterior)).andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE firebase_uid = ?").param(uid).query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("Si Firebase no borra el login, la base vuelve atrás y se puede reintentar")
    void falloDeFirebaseVuelveAtras() throws Exception {
        String uid = uid();
        UUID id = crearJugador(uid);
        doThrow(new ErrorDeCuenta(HttpStatus.SERVICE_UNAVAILABLE, "BORRADO_NO_TERMINADO", "No pudimos borrar tu cuenta."))
                .when(firebase).borrar(eq(uid), any());

        mvc.perform(con(delete("/api/me"), tokenReciente(uid)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BORRADO_NO_TERMINADO"));
        Map<String, Object> fila = jdbc.sql("SELECT firebase_uid, deleted_at FROM users WHERE id = ?").param(id).query().singleRow();
        assertThat(fila.get("firebase_uid")).isEqualTo(uid);
        assertThat(fila.get("deleted_at")).isNull();
        verify(espejo, never()).borrarUsuario(any());
    }

    @Test
    @DisplayName("Con una reserva por jugar no se puede borrar la cuenta")
    void reservaProximaFrena() throws Exception {
        String uid = uid();
        UUID id = crearJugador(uid);
        reserva(id, Instant.now().plus(2, ChronoUnit.DAYS), "CONFIRMED");

        mvc.perform(con(delete("/api/me"), tokenReciente(uid)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TIENE_RESERVAS_PROXIMAS"));
        assertThat(jdbc.sql("SELECT deleted_at IS NULL FROM users WHERE id = ?").param(id).query(Boolean.class).single()).isTrue();
    }

    @Test
    @DisplayName("Borrar pide haber entrado hace poco: un token con un login viejo no alcanza")
    void pideLoginReciente() throws Exception {
        String uid = uid();
        UUID id = crearJugador(uid);
        String viejo = TokensDePrueba.token(uid, c -> c.claim("auth_time", Instant.now().minus(2, ChronoUnit.HOURS).getEpochSecond()));
        mvc.perform(con(delete("/api/me"), viejo))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LOGIN_RECIENTE_REQUERIDO"));
        mvc.perform(con(delete("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT deleted_at IS NULL FROM users WHERE id = ?").param(id).query(Boolean.class).single()).isTrue();
    }

    @Test
    @DisplayName("Sin token no se puede borrar nada")
    void sinToken() throws Exception {
        mvc.perform(delete("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Aceptar los términos guarda la versión y la fecha; una versión vieja se rechaza")
    void aceptarTerminos() throws Exception {
        String uid = uid();
        crearJugador(uid);
        String token = TokensDePrueba.token(uid);
        mvc.perform(con(get("/api/me/terms"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(false))
                .andExpect(jsonPath("$.currentVersion").value("2026-12-11"));

        mvc.perform(con(put("/api/me/terms"), token).contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"2020-01-01\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TERMINOS_DESACTUALIZADOS"));
        mvc.perform(con(put("/api/me/terms"), token).contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"2026-12-11\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.acceptedVersion").value("2026-12-11"))
                .andExpect(jsonPath("$.acceptedAt").exists());
    }

    @Test
    @DisplayName("Las respuestas llevan HSTS, CSP y las demás cabeceras, también un 401")
    void cabeceras() throws Exception {
        for (MockHttpServletRequestBuilder pedido : new MockHttpServletRequestBuilder[] {
                get("/actuator/health"), get("/api/me") }) {
            mvc.perform(pedido)
                    .andExpect(header().string("Strict-Transport-Security", "max-age=31536000; includeSubDomains"))
                    .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                    .andExpect(header().string("Referrer-Policy", "no-referrer"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        }
    }
}
