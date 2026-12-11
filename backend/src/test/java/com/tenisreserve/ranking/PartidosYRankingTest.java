package com.tenisreserve.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;

@DisplayName("Fase 7 - Resultados de partidos y ranking ELO")
class PartidosYRankingTest extends PruebaIntegracion {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private UUID club;
    private UUID cancha;
    private String ana;
    private String beto;
    private UUID anaId;
    private UUID betoId;

    @BeforeEach
    void cargar() throws Exception {
        club = jdbc.sql("INSERT INTO clubs (name) VALUES (:n) RETURNING id").param("n", "Club " + UUID.randomUUID())
                .query(UUID.class).single();
        cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        ana = nuevoUid();
        beto = nuevoUid();
        anaId = crearUsuario(ana);
        betoId = crearUsuario(beto);
    }

    // ---------- ayudas ----------

    private static String nuevoUid() {
        return "uid-" + UUID.randomUUID();
    }

    private static String email(String uid) {
        return uid + "@example.com";
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.token(uid)));
    }

    private UUID crearUsuario(String uid) throws Exception {
        pedir(uid, get("/api/me")).andExpect(status().isOk());
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :u").param("u", uid).query(UUID.class).single();
    }

    /** Una reserva confirmada que empezó hace {@code horas} horas y duró una hora. */
    private UUID reservaJugada(UUID dueno, int horas) {
        Instant inicio = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(horas));
        return reserva(dueno, inicio, "CONFIRMED");
    }

    private UUID reserva(UUID dueno, Instant inicio, String estado) {
        return jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price)
                VALUES (:c, :u, :i, :f, :s, 15000) RETURNING id
                """).param("c", cancha).param("u", dueno).param("i", inicio.atOffset(ZoneOffset.UTC))
                .param("f", inicio.plus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC)).param("s", estado)
                .query(UUID.class).single();
    }

    private ResultActions cargarResultado(String uid, UUID reserva, String cuerpo) throws Exception {
        return pedir(uid, post("/api/bookings/" + reserva + "/result").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo));
    }

    private String cargarContraBeto(UUID reserva, boolean gane) throws Exception {
        ResultActions r = cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": %s, "score": "6-4 6-3"}
                """.formatted(email(beto), gane)).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private int elo(UUID usuario) {
        return jdbc.sql("SELECT elo FROM users WHERE id = :u").param("u", usuario).query(Integer.class).single();
    }

    // ---------- tests ----------

    @Test
    @DisplayName("Cargar el resultado y que el rival lo confirme mueve el ELO (K=32) y guarda el historial")
    void cargarYConfirmar() throws Exception {
        String partido = cargarContraBeto(reservaJugada(anaId, 3), true);
        // Hasta que el rival confirma, el ELO no se mueve.
        assertThat(elo(anaId)).isEqualTo(1200);

        pedir(beto, get("/api/matches/mine")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].waitingForMe", is(true)))
                .andExpect(jsonPath("$[0].won", is(false)));

        pedir(beto, post("/api/matches/" + partido + "/confirm")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CONFIRMED")))
                .andExpect(jsonPath("$.ranked", is(true)))
                .andExpect(jsonPath("$.eloChange", is(-16)));

        assertThat(elo(anaId)).isEqualTo(1216);
        assertThat(elo(betoId)).isEqualTo(1184);
        pedir(ana, get("/api/me/elo")).andExpect(status().isOk())
                .andExpect(jsonPath("$.elo", is(1216)))
                .andExpect(jsonPath("$.history", hasSize(1)))
                .andExpect(jsonPath("$.history[0].eloBefore", is(1200)))
                .andExpect(jsonPath("$.history[0].eloAfter", is(1216)));
    }

    @Test
    @DisplayName("Quien cargó el resultado no lo puede confirmar")
    void noSeConfirmaElPropio() throws Exception {
        String partido = cargarContraBeto(reservaJugada(anaId, 3), true);
        pedir(ana, post("/api/matches/" + partido + "/confirm")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("LO_CONFIRMA_EL_RIVAL")));
        assertThat(elo(anaId)).isEqualTo(1200);
    }

    @Test
    @DisplayName("Un tercero no ve la reserva ni el partido")
    void soloLosJugadores() throws Exception {
        UUID reserva = reservaJugada(anaId, 3);
        String carla = nuevoUid();
        crearUsuario(carla);
        cargarResultado(carla, reserva, """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(ana))).andExpect(status().isNotFound());

        String partido = cargarContraBeto(reserva, true);
        pedir(carla, post("/api/matches/" + partido + "/confirm")).andExpect(status().isNotFound());
        pedir(carla, get("/api/matches/mine")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("Sin token no se carga nada")
    void sinToken() throws Exception {
        mvc.perform(post("/api/bookings/" + reservaJugada(anaId, 3) + "/result")
                .contentType(MediaType.APPLICATION_JSON).content("{\"won\": true}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Solo se carga una reserva confirmada que ya terminó y dentro del plazo")
    void soloPartidosJugados() throws Exception {
        String cuerpo = """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(beto));
        Instant enUnaHora = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
        cargarResultado(ana, reserva(anaId, enUnaHora, "CONFIRMED"), cuerpo).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("PARTIDO_NO_TERMINADO")));
        cargarResultado(ana, reserva(anaId, enUnaHora.minus(Duration.ofHours(30)), "CANCELLED"), cuerpo)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("RESERVA_NO_JUGADA")));
        cargarResultado(ana, reservaJugada(anaId, 24 * 9), cuerpo).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("PLAZO_VENCIDO")));
    }

    @Test
    @DisplayName("Un solo resultado por reserva; si el rival lo rechaza, se puede volver a cargar sin tocar el ELO")
    void rechazarYVolverACargar() throws Exception {
        UUID reserva = reservaJugada(anaId, 3);
        String primero = cargarContraBeto(reserva, true);
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(beto))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("RESULTADO_YA_CARGADO")));

        pedir(beto, post("/api/matches/" + primero + "/reject")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("REJECTED")))
                .andExpect(jsonPath("$.eloChange", nullValue()));
        assertThat(elo(anaId)).isEqualTo(1200);
        assertThat(elo(betoId)).isEqualTo(1200);
        pedir(beto, post("/api/matches/" + primero + "/confirm")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("PARTIDO_YA_RESUELTO")));

        cargarContraBeto(reserva, false);
    }

    @Test
    @DisplayName("Tope de partidos rankeados por semana entre los mismos dos jugadores")
    void topeSemanal() throws Exception {
        for (int i = 0; i < 3; i++) {
            String partido = cargarContraBeto(reservaJugada(anaId, 3 + 2 * i), true);
            pedir(beto, post("/api/matches/" + partido + "/confirm")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.ranked", is(i < 2)));
        }
        int despuesDeDos = elo(anaId);
        assertThat(despuesDeDos).isGreaterThan(1216);
        assertThat(jdbc.sql("SELECT count(*) FROM rating_history WHERE user_id = :u").param("u", anaId)
                .query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("En un pago dividido el rival es quien pagó la otra mitad, sin pedir email")
    void rivalDelPagoDividido() throws Exception {
        UUID reserva = reservaJugada(anaId, 3);
        jdbc.sql("""
                INSERT INTO payment_shares (booking_id, position, holder_user_id, amount, status, paid_by)
                VALUES (:b, 1, :a, 7500, 'PAID', :a), (:b, 2, :r, 7500, 'PAID', :r)
                """).param("b", reserva).param("a", anaId).param("r", betoId).update();
        String carla = nuevoUid();
        crearUsuario(carla);
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(carla))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("RIVAL_NO_COINCIDE")));

        // Beto también puede cargarlo: es jugador de la reserva.
        cargarResultado(beto, reserva, "{\"won\": false}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.rivalName", is("Jugador " + ana)));
    }

    @Test
    @DisplayName("Valida el rival y el marcador")
    void validaciones() throws Exception {
        UUID reserva = reservaJugada(anaId, 3);
        cargarResultado(ana, reserva, "{\"won\": true}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FALTA_RIVAL")));
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(ana))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("RIVAL_INVALIDO")));
        cargarResultado(ana, reserva, """
                {"rivalEmail": "nadie-%s@example.com", "won": true}
                """.formatted(UUID.randomUUID())).andExpect(status().is(422));
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true, "score": "<script>"}
                """.formatted(email(beto))).andExpect(status().isBadRequest());
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true, "score": "7-6(5) 6-3"}
                """.formatted(email(beto))).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Ranking del club: solo partidos rankeados de ese club, por ELO y sin datos privados")
    void rankingDelClub() throws Exception {
        String partido = cargarContraBeto(reservaJugada(anaId, 3), true);
        pedir(beto, post("/api/matches/" + partido + "/confirm")).andExpect(status().isOk());

        pedir(beto, get("/api/clubs/" + club + "/ranking")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].position", is(1)))
                .andExpect(jsonPath("$[0].name", is("Jugador " + ana)))
                .andExpect(jsonPath("$[0].elo", is(1216)))
                .andExpect(jsonPath("$[0].matches", is(1)))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].id").doesNotExist());

        UUID otroClub = jdbc.sql("INSERT INTO clubs (name) VALUES ('Otro') RETURNING id").query(UUID.class).single();
        pedir(beto, get("/api/clubs/" + otroClub + "/ranking")).andExpect(jsonPath("$", hasSize(0)));
        pedir(beto, get("/api/clubs/" + UUID.randomUUID() + "/ranking")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Límite de cargas de resultado por hora: no sirve para buscar cuentas por email")
    void limiteDeCargas() throws Exception {
        UUID reserva = reservaJugada(anaId, 3);
        for (int i = 0; i < 20; i++) {
            cargarResultado(ana, reserva, """
                    {"rivalEmail": "nadie-%s@example.com", "won": true}
                    """.formatted(UUID.randomUUID())).andExpect(status().is(422));
        }
        cargarResultado(ana, reserva, """
                {"rivalEmail": "%s", "won": true}
                """.formatted(email(beto))).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code", is("DEMASIADOS_INTENTOS")));
    }
}
