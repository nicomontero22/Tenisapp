package com.tenisreserve.reservas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;

@DisplayName("Fase 3 - Reservas con HOLD y lista de espera")
class ReservasYListaDeEsperaTest extends PruebaIntegracion {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired VencimientoDeHolds vencimientos;

    /** Una semana adelante: siempre reservable y fuera del plazo de cancelación tardía. */
    private final LocalDate fecha = LocalDate.now(ARG).plusDays(7);
    private UUID club;
    private UUID cancha;

    @BeforeEach
    void cargarClub() {
        club = jdbc.sql("""
                INSERT INTO clubs (name, cancellation_policy) VALUES (:n, '{"freeCancellationHours": 24}'::jsonb)
                RETURNING id
                """).param("n", "Club " + UUID.randomUUID()).query(UUID.class).single();
        cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        // De 8 a 12 hora local: cuatro turnos de 60 minutos a $15.000.
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '12:00', 60, 15000.00)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
    }

    // ---------- ayudas ----------

    private static String nuevoUid() {
        return "uid-" + UUID.randomUUID();
    }

    private Instant turno(int hora) {
        return fecha.atTime(hora, 0).atZone(ARG).toInstant();
    }

    private ResultActions reservar(String uid, Instant inicio) throws Exception {
        return reservar(uid, inicio, "");
    }

    private ResultActions reservar(String uid, Instant inicio, String extra) throws Exception {
        return mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + TokensDePrueba.token(uid))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"courtId": "%s", "startAt": "%s", "durationMinutes": 60 %s}
                        """.formatted(cancha, inicio, extra)));
    }

    private ResultActions anotarse(String uid, Instant inicio) throws Exception {
        return mvc.perform(post("/api/courts/" + cancha + "/waitlist")
                .header("Authorization", "Bearer " + TokensDePrueba.token(uid))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"startAt": "%s", "durationMinutes": 60}
                        """.formatted(inicio)));
    }

    private ResultActions pedir(String uid, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req)
            throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.token(uid)));
    }

    private static String id(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private UUID usuario(String uid) {
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :u").param("u", uid).query(UUID.class).single();
    }

    /** Asegura que el usuario exista (lo crea el primer pedido con token). */
    private UUID crearUsuario(String uid) throws Exception {
        pedir(uid, get("/api/me")).andExpect(status().isOk());
        return usuario(uid);
    }

    private void vencerHold(String reservaId) {
        jdbc.sql("UPDATE bookings SET hold_expires_at = now() - interval '1 second' WHERE id = :id")
                .param("id", UUID.fromString(reservaId)).update();
        vencimientos.procesar();
    }

    private String estadoReserva(String id) {
        return jdbc.sql("SELECT status FROM bookings WHERE id = :id").param("id", UUID.fromString(id))
                .query(String.class).single();
    }

    private UUID reservaConfirmada(UUID usuario, Instant inicio) {
        return jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price)
                VALUES (:c, :u, :i, :f, 'CONFIRMED', 15000) RETURNING id
                """).param("c", cancha).param("u", usuario).param("i", inicio.atOffset(ZoneOffset.UTC))
                .param("f", inicio.plus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC)).query(UUID.class).single();
    }

    // ---------- reservas ----------

    @Test
    @DisplayName("Reservar deja el turno en HOLD por 10 minutos, con el precio del servidor")
    void reservarDaHold() throws Exception {
        String uid = nuevoUid();
        Instant antes = Instant.now();
        MvcResult r = reservar(uid, turno(9), ", \"price\": 1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("HOLD")))
                .andExpect(jsonPath("$.price", is(15000.0)))
                .andExpect(jsonPath("$.durationMinutes", is(60)))
                .andExpect(jsonPath("$.courtName", is("Central")))
                .andExpect(jsonPath("$.paymentRequirement", is("DEPOSIT_WAIVABLE")))
                .andReturn();
        Instant vence = Instant.parse(JsonPath.read(r.getResponse().getContentAsString(), "$.holdExpiresAt"));
        assertThat(vence).isBetween(antes.plus(Duration.ofMinutes(9)), antes.plus(Duration.ofMinutes(11)));

        pedir(uid, get("/api/courts/" + cancha + "/availability?date=" + fecha))
                .andExpect(jsonPath("$.slots[1].status", is("BOOKED")));
    }

    @Test
    @DisplayName("Dos usuarios piden el mismo turno a la vez: uno lo gana y el otro recibe un error claro")
    void dosUsuariosMismoTurno() throws Exception {
        String a = nuevoUid();
        String b = nuevoUid();
        crearUsuario(a);
        crearUsuario(b);
        CountDownLatch largada = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Future<MvcResult>> resultados = new ArrayList<>();
        for (String uid : List.of(a, b)) {
            Callable<MvcResult> pedido = () -> {
                largada.await();
                return reservar(uid, turno(10)).andReturn();
            };
            resultados.add(hilos.submit(pedido));
        }
        largada.countDown();
        List<Integer> estados = new ArrayList<>();
        String error = null;
        for (Future<MvcResult> f : resultados) {
            MvcResult r = f.get();
            estados.add(r.getResponse().getStatus());
            if (r.getResponse().getStatus() == 409) {
                error = r.getResponse().getContentAsString();
            }
        }
        hilos.shutdown();

        assertThat(estados).containsExactlyInAnyOrder(201, 409);
        assertThat(JsonPath.<String>read(error, "$.code")).isEqualTo("TURNO_TOMADO");
        assertThat(JsonPath.<String>read(error, "$.detail")).containsIgnoringCase("otra persona");
        int activas = jdbc.sql("""
                SELECT count(*) FROM bookings WHERE court_id = :c AND status IN ('HOLD', 'CONFIRMED')
                """).param("c", cancha).query(Integer.class).single();
        assertThat(activas).isEqualTo(1);
    }

    @Test
    @DisplayName("Un turno ya tomado da 409 con código, aunque no haya carrera")
    void turnoYaTomado() throws Exception {
        reservar(nuevoUid(), turno(8)).andExpect(status().isCreated());
        reservar(nuevoUid(), turno(8))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("TURNO_TOMADO")))
                .andExpect(jsonPath("$.detail", notNullValue()));
    }

    @Test
    @DisplayName("Un horario que no es turno de la cancha da 400")
    void horarioInexistente() throws Exception {
        reservar(nuevoUid(), turno(9).plus(Duration.ofMinutes(15)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("TURNO_INEXISTENTE")));
    }

    @Test
    @DisplayName("Máximo 2 HOLD por usuario al mismo tiempo")
    void maximoDosHolds() throws Exception {
        String uid = nuevoUid();
        reservar(uid, turno(8)).andExpect(status().isCreated());
        reservar(uid, turno(9)).andExpect(status().isCreated());
        reservar(uid, turno(10)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("MAXIMO_DE_HOLDS")));
    }

    @Test
    @DisplayName("Más de 10 intentos de reserva por minuto da 429")
    void limiteDeIntentos() throws Exception {
        String uid = nuevoUid();
        Instant malo = turno(9).plus(Duration.ofMinutes(7));
        for (int i = 0; i < 10; i++) {
            reservar(uid, malo).andExpect(status().isBadRequest());
        }
        reservar(uid, malo).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code", is("DEMASIADOS_INTENTOS")));
    }

    @Test
    @DisplayName("Solo el dueño o el admin del club (con rol CLUB_ADMIN) ve o cancela una reserva")
    void soloDuenoOAdmin() throws Exception {
        String dueno = nuevoUid();
        String otro = nuevoUid();
        String admin = nuevoUid();
        String reserva = id(reservar(dueno, turno(11)).andExpect(status().isCreated()));

        pedir(otro, get("/api/bookings/" + reserva)).andExpect(status().isNotFound());
        pedir(otro, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isNotFound());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");

        UUID adminId = crearUsuario(admin);
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) VALUES (:c, :u)").param("c", club).param("u", adminId)
                .update();
        // Anotado en club_admins pero sin el rol CLUB_ADMIN (se lo sacaron): no ve ni cancela.
        pedir(admin, get("/api/bookings/" + reserva)).andExpect(status().isNotFound());
        pedir(admin, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isNotFound());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");

        jdbc.sql("UPDATE users SET role = 'CLUB_ADMIN' WHERE id = :u").param("u", adminId).update();
        pedir(admin, get("/api/bookings/" + reserva)).andExpect(status().isOk());
        // Cancelar como club pide el segundo factor, igual que el panel.
        pedir(admin, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("DOBLE_VERIFICACION_REQUERIDA")));
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        mvc.perform(post("/api/bookings/" + reserva + "/cancel")
                .header("Authorization", "Bearer " + TokensDePrueba.conDobleVerificacion(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CANCELLED")));
    }

    @Test
    @DisplayName("Un HOLD sin pagar se libera solo y el turno vuelve a estar libre")
    void holdSinPagarSeLibera() throws Exception {
        String uid = nuevoUid();
        String reserva = id(reservar(uid, turno(9)).andExpect(status().isCreated()));
        vencerHold(reserva);

        pedir(uid, get("/api/bookings/" + reserva)).andExpect(jsonPath("$.status", is("EXPIRED")));
        pedir(uid, get("/api/courts/" + cancha + "/availability?date=" + fecha))
                .andExpect(jsonPath("$.slots[1].status", is("FREE")));
        reservar(nuevoUid(), turno(9)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Cancelar un HOLD lo suelta sin penalidad; cancelar una confirmada dentro del plazo baja el puntaje")
    void cancelacionSegunPolitica() throws Exception {
        String uid = nuevoUid();
        String hold = id(reservar(uid, turno(8)).andExpect(status().isCreated()));
        pedir(uid, post("/api/bookings/" + hold + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CANCELLED")))
                .andExpect(jsonPath("$.lateCancellation", is(false)));
        pedir(uid, post("/api/bookings/" + hold + "/cancel")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("NO_CANCELABLE")));

        // Confirmada que empieza en 3 horas: el club da 24 h sin penalidad, así que es tardía.
        UUID cercana = reservaConfirmada(usuario(uid), Instant.now().plus(Duration.ofHours(3)).truncatedTo(java.time.temporal.ChronoUnit.HOURS));
        pedir(uid, get("/api/bookings/" + cercana)).andExpect(jsonPath("$.lateIfCancelledNow", is(true)));
        pedir(uid, post("/api/bookings/" + cercana + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCancellation", is(true)));
        pedir(uid, get("/api/me")).andExpect(jsonPath("$.attendanceScore", is(90)));

        // Una confirmada lejana se cancela sin penalidad.
        UUID lejana = reservaConfirmada(usuario(uid), turno(10));
        pedir(uid, post("/api/bookings/" + lejana + "/cancel")).andExpect(jsonPath("$.lateCancellation", is(false)));
        pedir(uid, get("/api/me")).andExpect(jsonPath("$.attendanceScore", is(90)));
    }

    @Test
    @DisplayName("El puntaje lo calcula el servidor: el cliente no lo puede editar, y bajo exige pago completo")
    void puntajeSoloDelServidor() throws Exception {
        String uid = nuevoUid();
        crearUsuario(uid);
        pedir(uid, put("/api/me").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Nico", "phone": "+5493515550000", "skillLevel": "INTERMEDIATE", "attendanceScore": 0}
                """)).andExpect(status().isOk());
        pedir(uid, get("/api/me")).andExpect(jsonPath("$.attendanceScore", is(100)));

        jdbc.sql("UPDATE users SET attendance_score = 60 WHERE firebase_uid = :u").param("u", uid).update();
        reservar(uid, turno(8)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentRequirement", is("FULL")));
    }

    @Test
    @DisplayName("Mis reservas separa próximas y pasadas")
    void misReservas() throws Exception {
        String uid = nuevoUid();
        String activa = id(reservar(uid, turno(8)).andExpect(status().isCreated()));
        String cancelada = id(reservar(uid, turno(9)).andExpect(status().isCreated()));
        pedir(uid, post("/api/bookings/" + cancelada + "/cancel")).andExpect(status().isOk());

        pedir(uid, get("/api/bookings/mine")).andExpect(status().isOk())
                .andExpect(jsonPath("$.upcoming", hasSize(1)))
                .andExpect(jsonPath("$.upcoming[0].id", is(activa)))
                .andExpect(jsonPath("$.past", hasSize(1)))
                .andExpect(jsonPath("$.past[0].id", is(cancelada)));
        pedir(nuevoUid(), get("/api/bookings/mine")).andExpect(jsonPath("$.upcoming", hasSize(0)));
    }

    // ---------- lista de espera ----------

    @Test
    @DisplayName("El turno liberado le llega al primero de la fila; si no lo toma, pasa al siguiente")
    void turnoLiberadoAlPrimeroDeLaFila() throws Exception {
        String a = nuevoUid();
        String b = nuevoUid();
        String c = nuevoUid();
        String holdA = id(reservar(a, turno(10)).andExpect(status().isCreated()));

        String esperaB = id(anotarse(b, turno(10)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.position", is(1))).andExpect(jsonPath("$.status", is("WAITING"))));
        String esperaC = id(anotarse(c, turno(10)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.position", is(2))).andExpect(jsonPath("$.waitingCount", is(2))));

        // El HOLD de A vence sin pagar: B (primero) recibe un HOLD de 5 minutos.
        vencerHold(holdA);
        MvcResult misB = pedir(b, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("OFFERED")))
                .andReturn();
        String holdB = JsonPath.read(misB.getResponse().getContentAsString(), "$[0].offeredBookingId");
        Instant plazo = Instant.parse(JsonPath.read(misB.getResponse().getContentAsString(), "$[0].offeredUntil"));
        assertThat(plazo).isBetween(Instant.now().plus(Duration.ofMinutes(4)), Instant.now().plus(Duration.ofMinutes(6)));
        assertThat(estadoReserva(holdB)).isEqualTo("HOLD");
        pedir(c, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("WAITING")))
                .andExpect(jsonPath("$[0].position", is(2)));
        // La oferta es solo para B: C no la puede aceptar.
        pedir(c, post("/api/waitlist/" + esperaC + "/accept")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("SIN_OFERTA")));

        // B no la toma a tiempo: pasa a C.
        vencerHold(holdB);
        pedir(b, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("EXPIRED")));
        pedir(b, post("/api/waitlist/" + esperaB + "/accept")).andExpect(status().isConflict());
        pedir(c, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("OFFERED")));

        // C la acepta: queda con un HOLD normal para pagar.
        pedir(c, post("/api/waitlist/" + esperaC + "/accept")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("HOLD")))
                .andExpect(jsonPath("$.fromWaitlist", is(true)));
        pedir(c, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("ACCEPTED")));
    }

    @Test
    @DisplayName("La oferta cuenta para el máximo de 2 HOLD: si el primero ya tiene 2, pasa al siguiente")
    void ofertaCuentaParaElMaximoDeHolds() throws Exception {
        String a = nuevoUid();
        String b = nuevoUid();
        String c = nuevoUid();
        String holdA = id(reservar(a, turno(11)).andExpect(status().isCreated()));
        anotarse(b, turno(11)).andExpect(status().isCreated());
        anotarse(c, turno(11)).andExpect(status().isCreated());
        // B toma otros dos turnos sin pagar: ya tiene el máximo.
        reservar(b, turno(8)).andExpect(status().isCreated());
        reservar(b, turno(9)).andExpect(status().isCreated());

        pedir(a, post("/api/bookings/" + holdA + "/cancel")).andExpect(status().isOk());
        pedir(b, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("WAITING")))
                .andExpect(jsonPath("$[0].position", is(1)));
        pedir(c, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("OFFERED")));
    }

    @Test
    @DisplayName("La oferta respeta la duración pedida: quien esperaba 60 minutos no recibe un turno de 90")
    void ofertaRespetaLaDuracion() throws Exception {
        // A la misma hora la cancha ofrece turnos de 60 y de 90 minutos.
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '09:30', 90, 21000.00)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
        String a = nuevoUid();
        String b = nuevoUid();
        String c = nuevoUid();
        String de90 = id(mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + TokensDePrueba.token(a))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"courtId\": \"%s\", \"startAt\": \"%s\", \"durationMinutes\": 90}".formatted(cancha, turno(8))))
                .andExpect(status().isCreated()));
        anotarse(b, turno(8)).andExpect(status().isCreated()); // pide 60 minutos
        mvc.perform(post("/api/courts/" + cancha + "/waitlist").header("Authorization", "Bearer " + TokensDePrueba.token(c))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"startAt\": \"%s\", \"durationMinutes\": 90}".formatted(turno(8))))
                .andExpect(status().isCreated());

        pedir(a, post("/api/bookings/" + de90 + "/cancel")).andExpect(status().isOk());
        pedir(b, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("WAITING")));
        pedir(c, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("OFFERED")));
    }

    @Test
    @DisplayName("Cancelar libera el turno y se ofrece enseguida al primero de la fila")
    void cancelarOfreceAlPrimero() throws Exception {
        String a = nuevoUid();
        String b = nuevoUid();
        String holdA = id(reservar(a, turno(11)).andExpect(status().isCreated()));
        anotarse(b, turno(11)).andExpect(status().isCreated());
        pedir(a, post("/api/bookings/" + holdA + "/cancel")).andExpect(status().isOk());
        pedir(b, get("/api/waitlist/mine")).andExpect(jsonPath("$[0].status", is("OFFERED")));
    }

    @Test
    @DisplayName("Reglas de la fila: turno libre, repetido, máximo 3 por usuario, salir y ajenos")
    void reglasDeLaFila() throws Exception {
        String uid = nuevoUid();
        anotarse(uid, turno(8)).andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("TURNO_LIBRE")));

        UUID otro = crearUsuario(nuevoUid());
        for (int h = 8; h <= 11; h++) {
            reservaConfirmada(otro, turno(h));
        }
        String primera = id(anotarse(uid, turno(8)).andExpect(status().isCreated()));
        anotarse(uid, turno(8)).andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("YA_ANOTADO")));
        anotarse(uid, turno(9)).andExpect(status().isCreated());
        anotarse(uid, turno(10)).andExpect(status().isCreated());
        anotarse(uid, turno(11)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("MAXIMO_EN_LISTA")));

        pedir(nuevoUid(), delete("/api/waitlist/" + primera)).andExpect(status().isNotFound());
        pedir(uid, delete("/api/waitlist/" + primera)).andExpect(status().isNoContent());
        String ultima = id(anotarse(uid, turno(11)).andExpect(status().isCreated()));
        pedir(uid, delete("/api/waitlist/" + ultima)).andExpect(status().isNoContent());
        // Volver a una fila de la que salió: se anota de nuevo, al final.
        anotarse(uid, turno(8)).andExpect(status().isCreated()).andExpect(jsonPath("$.status", is("WAITING")));
    }
}
