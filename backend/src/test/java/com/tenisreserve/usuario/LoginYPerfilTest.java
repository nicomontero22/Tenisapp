package com.tenisreserve.usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;

@DisplayName("Fase 1 - Login con Firebase, perfil y roles")
class LoginYPerfilTest extends PruebaIntegracion {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private static String uid() {
        return "uid-" + UUID.randomUUID();
    }

    private static MockHttpServletRequestBuilder conToken(MockHttpServletRequestBuilder req, String token) {
        return req.header("Authorization", "Bearer " + token);
    }

    @Test
    @DisplayName("Usuario nuevo: el primer GET /api/me lo crea como jugador con perfil incompleto")
    void primerLoginCreaUsuario() throws Exception {
        String uid = uid();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(uid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(uid + "@example.com"))
                .andExpect(jsonPath("$.role").value("PLAYER"))
                .andExpect(jsonPath("$.profileComplete").value(false));
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE firebase_uid = ?").param(uid)
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("Hecho cuando: entra con Google, completa el perfil y queda guardado")
    void completaPerfil() throws Exception {
        String token = TokensDePrueba.token(uid());
        mvc.perform(conToken(put("/api/me"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana Pérez\",\"phone\":\"+54 351 555 1234\",\"skillLevel\":\"INTERMEDIATE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Ana Pérez"))
                .andExpect(jsonPath("$.phone").value("+543515551234"))
                .andExpect(jsonPath("$.skillLevel").value("INTERMEDIATE"))
                .andExpect(jsonPath("$.profileComplete").value(true));
        mvc.perform(conToken(get("/api/me"), token))
                .andExpect(jsonPath("$.name").value("Ana Pérez"))
                .andExpect(jsonPath("$.profileComplete").value(true));
    }

    @Test
    @DisplayName("El cliente no puede cambiarse el rol desde PUT /api/me")
    void rolNoSeCambiaDesdeElCliente() throws Exception {
        String uid = uid();
        mvc.perform(conToken(put("/api/me"), TokensDePrueba.token(uid)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\",\"phone\":\"3515551234\",\"skillLevel\":\"ADVANCED\",\"role\":\"CLUB_ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("PLAYER"));
    }

    @Test
    @DisplayName("Un claim de rol en el token no da permisos de admin")
    void rolDelTokenSeIgnora() throws Exception {
        String token = TokensDePrueba.token(uid(), c -> c.claim("role", "CLUB_ADMIN").claim("roles", List.of("CLUB_ADMIN")));
        mvc.perform(conToken(get("/api/club-admin/clubs"), token)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Datos de perfil inválidos dan 400")
    void perfilInvalido() throws Exception {
        String token = TokensDePrueba.token(uid());
        for (String body : List.of(
                "{\"name\":\"\",\"phone\":\"3515551234\",\"skillLevel\":\"BEGINNER\"}",
                "{\"name\":\"Ana\",\"phone\":\"llamame\",\"skillLevel\":\"BEGINNER\"}",
                "{\"name\":\"Ana\",\"phone\":\"3515551234\",\"skillLevel\":\"EXPERTO\"}",
                "{\"name\":\"Ana\",\"phone\":\"3515551234\"}")) {
            mvc.perform(conToken(put("/api/me"), token).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("Cambiar el teléfono lo deja sin verificar")
    void cambiarTelefonoDesverifica() throws Exception {
        String uid = uid();
        String token = TokensDePrueba.token(uid);
        mvc.perform(conToken(get("/api/me"), token)).andExpect(status().isOk());
        jdbc.sql("UPDATE users SET phone = '3515551234', phone_verified = true WHERE firebase_uid = ?").param(uid).update();
        mvc.perform(conToken(put("/api/me"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\",\"phone\":\"3515559999\",\"skillLevel\":\"BEGINNER\"}"))
                .andExpect(jsonPath("$.phoneVerified").value(false));
    }

    @Test
    @DisplayName("Sin token: GET y PUT /api/me dan 401")
    void sinTokenDa401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/me").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Tokens inválidos dan 401: otro proyecto, otro emisor, vencido, otra clave, email sin verificar")
    void tokensInvalidos() throws Exception {
        String uid = uid();
        List<String> tokens = List.of(
                TokensDePrueba.token(uid, c -> c.audience("otro-proyecto")),
                TokensDePrueba.token(uid, c -> c.issuer("https://securetoken.google.com/otro-proyecto")),
                TokensDePrueba.token(uid, c -> c.issueTime(Date.from(Instant.now().minusSeconds(7200)))
                        .expirationTime(Date.from(Instant.now().minusSeconds(3600)))),
                TokensDePrueba.tokenConOtraClave(uid),
                TokensDePrueba.token(uid, c -> c.claim("email_verified", false)),
                TokensDePrueba.token(uid, c -> c.claim("email", null)));
        for (String token : tokens) {
            mvc.perform(conToken(get("/api/me"), token)).andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE firebase_uid = ?").param(uid)
                .query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("Un email que ya usa otra cuenta da 401 y no crea un usuario duplicado")
    void emailDeOtraCuenta() throws Exception {
        String uid = uid();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isOk());
        String otro = uid();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(otro, c -> c.claim("email", uid.toUpperCase() + "@example.com"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Una cuenta borrada no puede entrar")
    void cuentaBorrada() throws Exception {
        String uid = uid();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isOk());
        jdbc.sql("UPDATE users SET deleted_at = now() WHERE firebase_uid = ?").param(uid).update();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(uid))).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Roles: el jugador recibe 403 en el panel del club; el admin ve solo sus clubes")
    void roles() throws Exception {
        String jugador = uid();
        mvc.perform(conToken(get("/api/club-admin/clubs"), TokensDePrueba.token(jugador)))
                .andExpect(status().isForbidden());

        String admin = uid();
        mvc.perform(conToken(get("/api/me"), TokensDePrueba.token(admin))).andExpect(status().isOk());
        jdbc.sql("UPDATE users SET role = 'CLUB_ADMIN' WHERE firebase_uid = ?").param(admin).update();
        UUID suyo = jdbc.sql("INSERT INTO clubs (name) VALUES ('Club Suyo') RETURNING id").query(UUID.class).single();
        jdbc.sql("INSERT INTO clubs (name) VALUES ('Club Ajeno')").update();
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) SELECT ?, id FROM users WHERE firebase_uid = ?")
                .params(suyo, admin).update();

        mvc.perform(conToken(get("/api/club-admin/clubs"), TokensDePrueba.conDobleVerificacion(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Club Suyo"));
    }
}
