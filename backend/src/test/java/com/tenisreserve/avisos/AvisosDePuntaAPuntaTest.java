package com.tenisreserve.avisos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.jayway.jsonpath.JsonPath;
import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TestcontainersConfig;
import com.tenisreserve.TokensDePrueba;

/**
 * Fase 5 de punta a punta, con el emulador de Firebase (Firestore + Functions) corriendo:
 *   cd functions && npm run emuladores     (en otra terminal)
 *   FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 ./mvnw -B verify -Dtest=AvisosDePuntaAPuntaTest
 * Spring refleja el aviso en Firestore, la Function de verdad (functions/index.js) lo toma y, en el
 * emulador, deja el push que mandaría en pruebaPush/{avisoId}. Sin el emulador, este test se saltea.
 */
@EnabledIfEnvironmentVariable(named = "FIRESTORE_EMULATOR_HOST", matches = ".+")
@SpringBootTest(properties = {"app.firebase.project-id=" + TokensDePrueba.PROYECTO,
        "app.firebase.espejo.habilitado=true", "app.firebase.espejo.project-id=demo-tenisreserve",
        "app.mercadopago.webhook-secret=" + PruebaIntegracion.SECRETO_WEBHOOK,
        "app.mercadopago.modo-prueba-permitido=true"})
@AutoConfigureMockMvc
@Import({TestcontainersConfig.class, TokensDePrueba.class})
@DisplayName("Fase 5 - De punta a punta con el emulador: pagar, push y bandeja; lista de espera a tiempo")
class AvisosDePuntaAPuntaTest {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired Firestore firestore;

    private final LocalDate fecha = LocalDate.now(ARG).plusDays(9);
    private UUID cancha;

    @BeforeEach
    void cargarClub() {
        UUID club = jdbc.sql("""
                INSERT INTO clubs (name, cancellation_policy) VALUES (:n, '{"freeCancellationHours": 24}'::jsonb) RETURNING id
                """).param("n", "Club E2E " + UUID.randomUUID()).query(UUID.class).single();
        cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '14:00', 60, 18000)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.token(uid)));
    }

    private static String leer(ResultActions r, String ruta) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), ruta).toString();
    }

    private String nuevoJugadorConTelefono() throws Exception {
        String uid = "e2e-" + UUID.randomUUID();
        pedir(uid, get("/api/me")).andExpect(status().isOk());
        pedir(uid, post("/api/me/devices").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"token-e2e-" + UUID.randomUUID() + "\", \"platform\": \"ANDROID\"}"))
                .andExpect(status().isCreated());
        return uid;
    }

    private String reservar(String uid, int hora) throws Exception {
        Instant inicio = fecha.atTime(hora, 0).atZone(ARG).toInstant();
        return leer(pedir(uid, post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("""
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60}
                """.formatted(cancha, inicio))).andExpect(status().isCreated()), "$.id");
    }

    private UUID aviso(String uid, String tipo) {
        return jdbc.sql("""
                SELECT n.id FROM notifications n JOIN users u ON u.id = n.user_id WHERE u.firebase_uid = :uid AND n.kind = :k
                """).param("uid", uid).param("k", tipo).query(UUID.class).single();
    }

    private static DocumentSnapshot esperar(Supplier<DocumentSnapshot> doc, Duration maximo) throws InterruptedException {
        Instant limite = Instant.now().plus(maximo);
        while (Instant.now().isBefore(limite)) {
            DocumentSnapshot d = doc.get();
            if (d.exists()) {
                return d;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("No apareció el documento a tiempo");
    }

    private Supplier<DocumentSnapshot> doc(String ruta) {
        return () -> {
            try {
                return firestore.document(ruta).get().get();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
    }

    @Test
    @DisplayName("Al pagar: la bandeja queda en Firestore y la Function manda el push, sin datos personales")
    void alPagarLlegaElPush() throws Exception {
        String uid = nuevoJugadorConTelefono();
        esperar(() -> {
            try {
                var q = firestore.collection("users/" + uid + "/fcmTokens").get().get();
                return q.isEmpty() ? doc("users/" + uid + "/fcmTokens/nada").get() : q.getDocuments().get(0);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, Duration.ofSeconds(10));

        String reserva = reservar(uid, 8);
        String intento = leer(pedir(uid, post("/api/bookings/" + reserva + "/checkout")).andExpect(status().isOk()),
                "$.intentId");
        Instant pago = Instant.now();
        pedir(uid, post("/api/test-payments/" + intento).contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\": \"approved\"}")).andExpect(status().isOk());

        UUID avisoId = aviso(uid, "BOOKING_CONFIRMED");
        DocumentSnapshot bandeja = esperar(doc("users/" + uid + "/notifications/" + avisoId), Duration.ofSeconds(10));
        assertThat(bandeja.getString("title")).isEqualTo("¡Turno confirmado!");
        assertThat(bandeja.getString("body")).contains("Central");

        DocumentSnapshot push = esperar(doc("pruebaPush/" + avisoId), Duration.ofSeconds(30));
        assertThat(push.getString("uid")).isEqualTo(uid);
        assertThat(push.getString("mensaje.notification.title")).isEqualTo("Turno confirmado");
        assertThat(push.getString("mensaje.data.link")).isEqualTo("/?ver=mis");
        String todo = String.valueOf(push.getData());
        assertThat(todo).doesNotContain("Central").doesNotContain("Club E2E");
        System.out.printf("Push de 'turno confirmado' %d ms después del pago%n",
                Duration.between(pago, push.getTimestamp("enviadoAt").toDate().toInstant()).toMillis());
    }

    @Test
    @DisplayName("Lista de espera: el push sale mucho antes de que venza la oferta de 5 minutos")
    void ofertaLlegaATiempo() throws Exception {
        String dueno = nuevoJugadorConTelefono();
        String esperando = nuevoJugadorConTelefono();
        String reserva = reservar(dueno, 9);
        pedir(esperando, post("/api/courts/" + cancha + "/waitlist").contentType(MediaType.APPLICATION_JSON)
                .content("{\"startAt\": \"%s\", \"durationMinutes\": 60}".formatted(fecha.atTime(9, 0).atZone(ARG).toInstant())))
                .andExpect(status().isCreated());
        pedir(dueno, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk());

        UUID avisoId = aviso(esperando, "WAITLIST_OFFER");
        DocumentSnapshot push = esperar(doc("pruebaPush/" + avisoId), Duration.ofSeconds(30));
        DocumentSnapshot bandeja = doc("users/" + esperando + "/notifications/" + avisoId).get();
        Timestamp vence = bandeja.getTimestamp("expiresAt");
        Instant enviado = push.getTimestamp("enviadoAt").toDate().toInstant();
        assertThat(enviado).isBefore(vence.toDate().toInstant());
        Duration margen = Duration.between(enviado, vence.toDate().toInstant());
        assertThat(margen).isGreaterThan(Duration.ofMinutes(4));
        assertThat(push.getString("mensaje.android.priority")).isEqualTo("high");
        System.out.printf("Push de lista de espera enviado con %d s de margen antes de que venza la oferta%n",
                margen.toSeconds());
    }
}
