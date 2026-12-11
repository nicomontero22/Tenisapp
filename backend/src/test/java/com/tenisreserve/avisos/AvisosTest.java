package com.tenisreserve.avisos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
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

@DisplayName("Fase 5 - Avisos: dispositivos, bandeja y cada momento de la reserva")
class AvisosTest extends PruebaIntegracion {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final String TOKEN_FCM = "fcm-token_de:prueba-0123456789abcdefghij";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired Recordatorios recordatorios;

    private final LocalDate fecha = LocalDate.now(ARG).plusDays(10);
    private UUID cancha;

    @BeforeEach
    void cargarClub() {
        UUID club = jdbc.sql("""
                INSERT INTO clubs (name, cancellation_policy) VALUES (:n, '{"freeCancellationHours": 24}'::jsonb)
                RETURNING id
                """).param("n", "Club Avisos " + UUID.randomUUID()).query(UUID.class).single();
        cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Cancha 3', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '14:00', 60, 20000)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
    }

    // ---------- ayudas ----------

    private static String nuevoUid() {
        return "uid-" + UUID.randomUUID();
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.token(uid)));
    }

    private UUID usuario(String uid) throws Exception {
        pedir(uid, get("/api/me")).andExpect(status().isOk());
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :u").param("u", uid).query(UUID.class).single();
    }

    private static String leer(ResultActions r, String ruta) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), ruta).toString();
    }

    private Instant turno(int hora) {
        return fecha.atTime(hora, 0).atZone(ARG).toInstant();
    }

    private String reservar(String uid, int hora) throws Exception {
        return leer(pedir(uid, post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("""
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60}
                """.formatted(cancha, turno(hora)))).andExpect(status().isCreated()), "$.id");
    }

    private void pagar(String uid, String ruta) throws Exception {
        String intento = leer(pedir(uid, post(ruta)).andExpect(status().isOk()), "$.intentId");
        pedir(uid, post("/api/test-payments/" + intento).contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\": \"approved\"}")).andExpect(status().isOk());
    }

    private List<String> tipos(UUID usuario) {
        return jdbc.sql("SELECT kind FROM notifications WHERE user_id = :u ORDER BY created_at, kind")
                .param("u", usuario).query(String.class).list();
    }

    private void registrar(String uid, String token) throws Exception {
        pedir(uid, post("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\", \"platform\": \"WEB\"}")).andExpect(status().isCreated());
    }

    // ---------- dispositivos ----------

    @Test
    @DisplayName("Token de push: se guarda una vez, pasa de cuenta si cambia el usuario y se valida")
    void dispositivos() throws Exception {
        String ana = nuevoUid();
        String beto = nuevoUid();
        UUID idAna = usuario(ana);
        UUID idBeto = usuario(beto);
        String token = TOKEN_FCM + UUID.randomUUID().toString().replace("-", "");

        registrar(ana, token);
        registrar(ana, token);
        assertThat(jdbc.sql("SELECT count(*) FROM push_devices WHERE user_id = :u").param("u", idAna)
                .query(Integer.class).single()).isEqualTo(1);

        // Mismo teléfono, otra cuenta: el token pasa a Beto.
        registrar(beto, token);
        assertThat(jdbc.sql("SELECT user_id FROM push_devices WHERE token_hash = :h").param("h", Avisos.hash(token))
                .query(UUID.class).single()).isEqualTo(idBeto);

        // Ana no puede dar de baja el token de Beto.
        pedir(ana, delete("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\"}")).andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT count(*) FROM push_devices WHERE user_id = :u").param("u", idBeto)
                .query(Integer.class).single()).isEqualTo(1);
        pedir(beto, delete("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\"}")).andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT count(*) FROM push_devices WHERE user_id = :u").param("u", idBeto)
                .query(Integer.class).single()).isZero();

        // Basura o plataforma inventada: 400. Sin token: 401.
        pedir(ana, post("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"<script>alert(1)</script>xxxxxxxxxxxx\", \"platform\": \"WEB\"}"))
                .andExpect(status().isBadRequest());
        pedir(ana, post("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\", \"platform\": \"FAX\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\", \"platform\": \"WEB\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Cada usuario guarda como mucho 10 dispositivos: se olvida el más viejo")
    void maximoDeDispositivos() throws Exception {
        String uid = nuevoUid();
        UUID id = usuario(uid);
        for (int i = 0; i < 12; i++) {
            registrar(uid, TOKEN_FCM + "-n" + i + "-" + UUID.randomUUID());
        }
        assertThat(jdbc.sql("SELECT count(*) FROM push_devices WHERE user_id = :u").param("u", id)
                .query(Integer.class).single()).isEqualTo(10);
    }

    // ---------- confirmar y bandeja ----------

    @Test
    @DisplayName("Al pagar llega el aviso de turno confirmado, queda en la bandeja y se marca leído")
    void alPagarQuedaEnLaBandeja() throws Exception {
        String uid = nuevoUid();
        String otro = nuevoUid();
        UUID yo = usuario(uid);
        usuario(otro);
        String reserva = reservar(uid, 8);
        assertThat(tipos(yo)).isEmpty();

        pagar(uid, "/api/bookings/" + reserva + "/checkout");
        assertThat(tipos(yo)).containsExactly("BOOKING_CONFIRMED");

        ResultActions bandeja = pedir(uid, get("/api/me/notifications")).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread", is(1)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].kind", is("BOOKING_CONFIRMED")))
                .andExpect(jsonPath("$.items[0].title", is("¡Turno confirmado!")))
                .andExpect(jsonPath("$.items[0].body", containsString("Cancha 3")))
                .andExpect(jsonPath("$.items[0].link", is("/?ver=mis")))
                .andExpect(jsonPath("$.items[0].bookingId", is(reserva)));
        String avisoId = leer(bandeja, "$.items[0].id");

        // Otro usuario no ve ni puede marcar el aviso ajeno.
        pedir(otro, get("/api/me/notifications")).andExpect(jsonPath("$.items", hasSize(0)));
        pedir(otro, post("/api/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\": [\"" + avisoId + "\"]}")).andExpect(jsonPath("$.read", is(0)));

        pedir(uid, post("/api/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\": [\"" + avisoId + "\"]}")).andExpect(jsonPath("$.read", is(1)));
        pedir(uid, get("/api/me/notifications")).andExpect(jsonPath("$.unread", is(0)))
                .andExpect(jsonPath("$.items[0].readAt", notNullValue()));
    }

    // ---------- lista de espera ----------

    @Test
    @DisplayName("Lista de espera: el aviso sale al ofrecer el turno y vence junto con la oferta")
    void ofertaDeListaDeEspera() throws Exception {
        String dueno = nuevoUid();
        String esperando = nuevoUid();
        UUID idEsperando = usuario(esperando);
        String reserva = reservar(dueno, 10);
        pedir(esperando, post("/api/courts/" + cancha + "/waitlist").contentType(MediaType.APPLICATION_JSON)
                .content("{\"startAt\": \"%s\", \"durationMinutes\": 60}".formatted(turno(10))))
                .andExpect(status().isCreated());

        Instant antes = Instant.now();
        pedir(dueno, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk());

        record Oferta(java.time.OffsetDateTime creada, java.time.OffsetDateTime vence, String body, String link) {
            Instant createdAt() { return creada.toInstant(); }
            Instant expiresAt() { return vence.toInstant(); }
        }
        Oferta oferta = jdbc.sql("""
                SELECT created_at AS creada, expires_at AS vence, body, link FROM notifications WHERE user_id = :u AND kind = 'WAITLIST_OFFER'
                """).param("u", idEsperando).query(Oferta.class).single();
        Instant plazo = jdbc.sql("SELECT offered_until FROM waitlist_entries WHERE user_id = :u")
                .param("u", idEsperando).query(java.time.OffsetDateTime.class).single().toInstant();
        // El aviso nace en la misma transacción que la oferta: mucho antes de que venza.
        assertThat(oferta.expiresAt()).isEqualTo(plazo);
        assertThat(oferta.createdAt()).isBetween(antes.minusSeconds(1), Instant.now());
        assertThat(Duration.between(oferta.createdAt(), plazo)).isGreaterThan(Duration.ofMinutes(4));
        assertThat(oferta.body()).contains("próximos 5 minutos");
        assertThat(oferta.link()).isEqualTo("/?ver=espera");
    }

    // ---------- cancelar y Pagá tu mitad ----------

    @Test
    @DisplayName("Dividida: recordatorio al rival que no pagó, una sola vez; si cancela el dueño, se avisa al rival")
    void mitadYCancelacion() throws Exception {
        String dueno = nuevoUid();
        String rival = nuevoUid();
        UUID idDueno = usuario(dueno);
        UUID idRival = usuario(rival);
        String reserva = reservar(dueno, 11);
        String codigo = leer(pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk()),
                "$.inviteCode");

        // Faltan pocos minutos y el rival ni se sumó: se le avisa al dueño.
        acercarVencimiento(reserva);
        recordatorios.recordarMitades();
        assertThat(tipos(idDueno)).containsExactly("SPLIT_PAYMENT_REMINDER");
        assertThat(tipos(idRival)).isEmpty();

        pedir(rival, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isOk());
        pagar(dueno, "/api/bookings/" + reserva + "/players/" + idDueno + "/checkout");
        recordatorios.recordarMitades();
        recordatorios.recordarMitades();
        assertThat(tipos(idRival)).containsExactly("SPLIT_PAYMENT_REMINDER");
        assertThat(jdbc.sql("SELECT link FROM notifications WHERE user_id = :u").param("u", idRival)
                .query(String.class).single()).isEqualTo("/pagos/resultado?reserva=" + reserva);

        // El dueño cancela: el rival se entera; el dueño no recibe aviso de lo que hizo él.
        pedir(dueno, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk());
        assertThat(tipos(idRival)).containsExactly("SPLIT_PAYMENT_REMINDER", "BOOKING_CANCELLED");
        assertThat(tipos(idDueno)).containsExactly("SPLIT_PAYMENT_REMINDER");
    }

    @Test
    @DisplayName("Dividida que vence con un solo pago: al que pagó se le avisa que se libera y se le devuelve")
    void liberadaSinElOtroPago() throws Exception {
        String dueno = nuevoUid();
        UUID idDueno = usuario(dueno);
        String reserva = reservar(dueno, 12);
        pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk());
        pagar(dueno, "/api/bookings/" + reserva + "/players/" + idDueno + "/checkout");
        jdbc.sql("UPDATE bookings SET hold_expires_at = now() - interval '1 second' WHERE id = :id")
                .param("id", UUID.fromString(reserva)).update();
        vencer();
        assertThat(tipos(idDueno)).contains("BOOKING_RELEASED");
    }

    @Autowired com.tenisreserve.reservas.VencimientoDeHolds vencimientos;

    private void vencer() {
        vencimientos.procesar();
    }

    private void acercarVencimiento(String reserva) {
        jdbc.sql("UPDATE bookings SET hold_expires_at = now() + interval '5 minutes' WHERE id = :id")
                .param("id", UUID.fromString(reserva)).update();
    }

    // ---------- recordatorio de 2 horas ----------

    @Test
    @DisplayName("Recordatorio 2 horas antes: una vez por jugador, y no si acaba de recibir la confirmación")
    void recordatorioAntesDeJugar() throws Exception {
        String uid = nuevoUid();
        String apurado = nuevoUid();
        UUID yo = usuario(uid);
        UUID idApurado = usuario(apurado);
        Instant enUnaHora = Instant.now().plus(Duration.ofMinutes(90)).truncatedTo(ChronoUnit.MINUTES);
        Instant lejos = Instant.now().plus(Duration.ofHours(5)).truncatedTo(ChronoUnit.MINUTES);
        UUID pronto = confirmadaA(cancha, yo, enUnaHora);
        UUID tarde = confirmadaA(cancha, yo, lejos);
        // El apurado reservó y le llegó "turno confirmado" hace un minuto: no se le repite.
        UUID otraCancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) SELECT club_id, 'Cancha 4', 'CLAY' FROM courts WHERE id = :c RETURNING id")
                .param("c", cancha).query(UUID.class).single();
        UUID recien = confirmadaA(otraCancha, idApurado, enUnaHora);
        jdbc.sql("""
                INSERT INTO notifications (user_id, kind, booking_id, title, body, link, dedupe_key, created_at)
                VALUES (:u, 'BOOKING_CONFIRMED', :b, 't', 'b', '/?ver=mis', :k, now() - interval '1 minute')
                """).param("u", idApurado).param("b", recien).param("k", "CONFIRMED:" + recien + ":" + idApurado)
                .update();

        recordatorios.recordarTurnos();
        recordatorios.recordarTurnos();

        List<UUID> recordadas = jdbc.sql("""
                SELECT booking_id FROM notifications WHERE kind = 'BOOKING_REMINDER' AND user_id IN (:a, :b)
                """).param("a", yo).param("b", idApurado).query(UUID.class).list();
        assertThat(recordadas).containsExactly(pronto);
        assertThat(recordadas).doesNotContain(tarde, recien);
        assertThat(jdbc.sql("SELECT body FROM notifications WHERE booking_id = :b").param("b", pronto)
                .query(String.class).single()).contains("Cancha 3");
    }

    private UUID confirmadaA(UUID enCancha, UUID usuario, Instant inicio) {
        UUID id = jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price)
                VALUES (:c, :u, :i, :f, 'CONFIRMED', 20000) RETURNING id
                """).param("c", enCancha).param("u", usuario).param("i", inicio.atOffset(java.time.ZoneOffset.UTC))
                .param("f", inicio.plus(Duration.ofMinutes(60)).atOffset(java.time.ZoneOffset.UTC))
                .query(UUID.class).single();
        jdbc.sql("INSERT INTO booking_players (booking_id, user_id, share_amount) VALUES (:b, :u, 20000)")
                .param("b", id).param("u", usuario).update();
        return id;
    }
}
