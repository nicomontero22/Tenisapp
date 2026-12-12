package com.tenisreserve.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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

@DisplayName("Fase 6 - Panel del club y check-in con QR")
class PanelDelClubTest extends PruebaIntegracion {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired CierreDeTurnos cierre;

    /** Una semana adelante: siempre reservable. */
    private final LocalDate fecha = LocalDate.now(ARG).plusDays(7);
    private UUID club;
    private UUID cancha;
    private UUID otroClub;
    private UUID canchaAjena;
    private String admin;
    private String adminAjeno;
    private String jugador;

    @BeforeEach
    void cargar() {
        club = nuevoClub();
        cancha = nuevaCancha(club);
        otroClub = nuevoClub();
        canchaAjena = nuevaCancha(otroClub);
        admin = nuevoUsuario("CLUB_ADMIN");
        adminAjeno = nuevoUsuario("CLUB_ADMIN");
        jugador = nuevoUsuario("PLAYER");
        administra(admin, club);
        administra(adminAjeno, otroClub);
    }

    // ---------- ayudas ----------

    private UUID nuevoClub() {
        return jdbc.sql("INSERT INTO clubs (name) VALUES (:n) RETURNING id").param("n", "Club " + UUID.randomUUID())
                .query(UUID.class).single();
    }

    private UUID nuevaCancha(UUID clubId) {
        UUID id = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", clubId).query(UUID.class).single();
        // De 8 a 12 hora local: cuatro turnos de 60 minutos a $15.000.
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '12:00', 60, 15000.00)
                """).param("c", id).param("d", fecha.getDayOfWeek().getValue()).update();
        return id;
    }

    private String nuevoUsuario(String rol) {
        String uid = "uid-" + UUID.randomUUID();
        jdbc.sql("INSERT INTO users (firebase_uid, name, email, role) VALUES (:u, :n, :e, :r)")
                .param("u", uid).param("n", "Jugador " + uid).param("e", uid + "@example.com").param("r", rol).update();
        return uid;
    }

    private UUID idDe(String uid) {
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :u").param("u", uid).query(UUID.class).single();
    }

    private void administra(String uid, UUID clubId) {
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) VALUES (:c, :u)").param("c", clubId).param("u", idDe(uid))
                .update();
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.conDobleVerificacion(uid)));
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req, String json) throws Exception {
        return pedir(uid, req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String panel(UUID clubId) {
        return "/api/club-admin/clubs/" + clubId;
    }

    private Instant turno(int hora) {
        return fecha.atTime(hora, 0).atZone(ARG).toInstant();
    }

    private UUID reservaConfirmada(UUID canchaId, Instant inicio, Duration duracion, String... jugadores) {
        UUID id = jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price)
                VALUES (:c, :u, :inicio, :fin, 'CONFIRMED', 15000) RETURNING id
                """).param("c", canchaId).param("u", idDe(jugadores[0])).param("inicio", inicio.atOffset(ZoneOffset.UTC))
                .param("fin", inicio.plus(duracion).atOffset(ZoneOffset.UTC)).query(UUID.class).single();
        for (String j : jugadores) {
            jdbc.sql("INSERT INTO booking_players (booking_id, user_id, share_amount) VALUES (:b, :u, 7500)")
                    .param("b", id).param("u", idDe(j)).update();
        }
        return id;
    }

    private int puntaje(String uid) {
        return jdbc.sql("SELECT attendance_score FROM users WHERE firebase_uid = :u").param("u", uid)
                .query(Integer.class).single();
    }

    private String pase(String uid, UUID reserva, String campo) throws Exception {
        String body = pedir(uid, get("/api/bookings/" + reserva + "/pass")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$." + campo);
    }

    // ---------- seguridad ----------

    @Test
    @DisplayName("El admin de otro club recibe 404 en todo el panel y un jugador recibe 403")
    void soloSuClub() throws Exception {
        String p = panel(club);
        pedir(adminAjeno, get(p + "/agenda?date=" + fecha)).andExpect(status().isNotFound());
        pedir(adminAjeno, post(p + "/blocks"), """
                {"courtId": "%s", "startsAt": "%s", "endsAt": "%s", "reason": "MAINTENANCE"}
                """.formatted(cancha, turno(9), turno(10))).andExpect(status().isNotFound());
        pedir(adminAjeno, get(p + "/courts/" + cancha + "/prices")).andExpect(status().isNotFound());
        pedir(adminAjeno, put(p + "/courts/" + cancha + "/prices"), "{\"rules\": []}").andExpect(status().isNotFound());
        pedir(adminAjeno, post(p + "/bookings"), """
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60, "customerName": "X"}
                """.formatted(cancha, turno(9))).andExpect(status().isNotFound());
        pedir(adminAjeno, get(p + "/payments?from=" + fecha + "&to=" + fecha)).andExpect(status().isNotFound());
        pedir(adminAjeno, get(p + "/audit")).andExpect(status().isNotFound());
        pedir(adminAjeno, put(p + "/checkin"), "{\"enabled\": true}").andExpect(status().isNotFound());
        pedir(adminAjeno, post(p + "/checkins"), "{\"code\": \"ABCDEF\"}").andExpect(status().isNotFound());

        // Con su propio club pero una cancha ajena: tampoco.
        pedir(admin, get(p + "/courts/" + canchaAjena + "/prices")).andExpect(status().isNotFound());
        pedir(admin, post(p + "/bookings"), """
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60, "customerName": "X"}
                """.formatted(canchaAjena, turno(9))).andExpect(status().isNotFound());

        pedir(jugador, get(p + "/agenda?date=" + fecha)).andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT count(*) FROM admin_audit_log WHERE club_id = :c").param("c", club)
                .query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("Sin verificación en dos pasos el admin no entra al panel")
    void dobleVerificacion() throws Exception {
        mvc.perform(get(panel(club) + "/agenda?date=" + fecha)
                .header("Authorization", "Bearer " + TokensDePrueba.token(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DOBLE_VERIFICACION_REQUERIDA"));
        pedir(admin, get(panel(club) + "/agenda?date=" + fecha)).andExpect(status().isOk());
    }

    // ---------- panel ----------

    @Test
    @DisplayName("Bloquear un horario lo saca de la disponibilidad, no pisa reservas y queda auditado")
    void bloqueos() throws Exception {
        String body = pedir(admin, post(panel(club) + "/blocks"), """
                {"courtId": "%s", "startsAt": "%s", "endsAt": "%s", "reason": "CLASS", "note": "Clase de menores"}
                """.formatted(cancha, turno(9), turno(10)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String bloqueo = JsonPath.read(body, "$.id");

        pedir(jugador, get("/api/courts/" + cancha + "/availability?date=" + fecha))
                .andExpect(jsonPath("$.slots[1].status").value("BLOCKED"));
        pedir(admin, get(panel(club) + "/agenda?date=" + fecha))
                .andExpect(jsonPath("$.courts[0].blocks[0].note").value("Clase de menores"));

        reservaConfirmada(cancha, turno(10), Duration.ofHours(1), jugador);
        pedir(admin, post(panel(club) + "/blocks"), """
                {"courtId": "%s", "startsAt": "%s", "endsAt": "%s", "reason": "MAINTENANCE"}
                """.formatted(cancha, turno(10), turno(11)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HAY_RESERVAS"));

        pedir(adminAjeno, delete(panel(otroClub) + "/blocks/" + bloqueo)).andExpect(status().isNotFound());
        pedir(admin, delete(panel(club) + "/blocks/" + bloqueo)).andExpect(status().isNoContent());
        pedir(jugador, get("/api/courts/" + cancha + "/availability?date=" + fecha))
                .andExpect(jsonPath("$.slots[1].status").value("FREE"));

        pedir(admin, get(panel(club) + "/audit"))
                .andExpect(jsonPath("$[0].action").value("BLOCK_DELETED"))
                .andExpect(jsonPath("$[1].action").value("BLOCK_CREATED"))
                .andExpect(jsonPath("$[1].actorName").value("Jugador " + admin))
                .andExpect(jsonPath("$[1].details.reason").value("CLASS"));
    }

    @Test
    @DisplayName("Editar precios cambia la disponibilidad, valida las franjas y guarda el antes y el después")
    void precios() throws Exception {
        int dia = fecha.getDayOfWeek().getValue();
        pedir(admin, put(panel(club) + "/courts/" + cancha + "/prices"), """
                {"rules": [{"dayOfWeek": %d, "startTime": "08:00", "endTime": "10:00", "durationMinutes": 60, "price": 20000}]}
                """.formatted(dia)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        pedir(jugador, get("/api/courts/" + cancha + "/availability?date=" + fecha))
                .andExpect(jsonPath("$.slots.length()").value(2))
                .andExpect(jsonPath("$.slots[0].price").value(20000.0));

        pedir(admin, put(panel(club) + "/courts/" + cancha + "/prices"), """
                {"rules": [{"dayOfWeek": %d, "startTime": "08:00", "endTime": "10:00", "durationMinutes": 60, "price": 1},
                           {"dayOfWeek": %d, "startTime": "09:00", "endTime": "11:00", "durationMinutes": 60, "price": 1}]}
                """.formatted(dia, dia)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRECIOS_SUPERPUESTOS"));
        pedir(admin, put(panel(club) + "/courts/" + cancha + "/prices"), """
                {"rules": [{"dayOfWeek": %d, "startTime": "08:00", "endTime": "10:00", "durationMinutes": 45, "price": 1}]}
                """.formatted(dia)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRECIOS_INVALIDOS"));

        pedir(admin, get(panel(club) + "/audit"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].action").value("PRICES_UPDATED"))
                .andExpect(jsonPath("$[0].details.before[0]").value(dia + " 08:00-12:00 60min $15000.00"))
                .andExpect(jsonPath("$[0].details.after[0]").value(dia + " 08:00-10:00 60min $20000.00"));
    }

    @Test
    @DisplayName("Reserva manual: queda confirmada a nombre del cliente, no se repite y el club la cancela sin penalidad")
    void reservaManual() throws Exception {
        String pedido = """
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60, "customerName": "Carla Gómez",
                 "customerPhone": "+54 351 555-1234"}
                """.formatted(cancha, turno(9));
        String body = pedir(admin, post(panel(club) + "/bookings"), pedido)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.price").value(15000.0))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        pedir(admin, post(panel(club) + "/bookings"), pedido)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TURNO_TOMADO"));
        pedir(admin, get(panel(club) + "/agenda?date=" + fecha))
                .andExpect(jsonPath("$.courts[0].bookings[0].holderName").value("Carla Gómez"))
                .andExpect(jsonPath("$.courts[0].bookings[0].source").value("MANUAL"))
                .andExpect(jsonPath("$.courts[0].bookings[0].customerPhone").value("+54 351 555-1234"));
        // No aparece entre las reservas propias del admin.
        pedir(admin, get("/api/bookings/mine")).andExpect(jsonPath("$.upcoming.length()").value(0));

        // Las reglas del cliente no las pone el panel: el precio sale de la disponibilidad.
        pedir(admin, post(panel(club) + "/bookings"), """
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60}
                """.formatted(cancha, turno(10))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FALTA_EL_NOMBRE"));

        pedir(admin, post("/api/bookings/" + id + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(puntaje(admin)).isEqualTo(100);
        pedir(admin, get(panel(club) + "/audit"))
                .andExpect(jsonPath("$[0].action").value("BOOKING_CANCELLED_BY_CLUB"))
                .andExpect(jsonPath("$[1].action").value("MANUAL_BOOKING_CREATED"))
                .andExpect(jsonPath("$[1].details.customerName").value("Carla Gómez"));
    }

    @Test
    @DisplayName("Cobros del período: solo los del club, con lo cobrado y lo devuelto")
    void cobros() throws Exception {
        Instant hoy = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID r1 = reservaConfirmada(cancha, turno(8), Duration.ofHours(1), jugador);
        UUID r2 = reservaConfirmada(cancha, turno(9), Duration.ofHours(1), jugador);
        UUID r3 = reservaConfirmada(canchaAjena, turno(8), Duration.ofHours(1), jugador);
        pago(r1, "APPROVED", "15000", hoy);
        pago(r2, "REFUNDED", "4500", hoy);
        pago(r3, "APPROVED", "99999", hoy);
        pago(r1, "PENDING", "1000", hoy);
        LocalDate dia = LocalDate.ofInstant(hoy, ARG);

        pedir(admin, get(panel(club) + "/payments?from=" + dia + "&to=" + dia))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.collected").value(19500.0))
                .andExpect(jsonPath("$.refunded").value(4500.0))
                .andExpect(jsonPath("$.net").value(15000.0))
                .andExpect(jsonPath("$.items[*].amount", not(hasItem(99999.0))));
        pedir(admin, get(panel(club) + "/payments?from=" + dia + "&to=" + dia.plusDays(200)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PERIODO_INVALIDO"));
    }

    private void pago(UUID reserva, String estado, String monto, Instant cuando) {
        jdbc.sql("""
                INSERT INTO payments (booking_id, user_id, mp_payment_id, status, amount, received_at,
                                      refund_requested_at, refund_reason)
                VALUES (:b, :u, :mp, :s, CAST(:m AS numeric), :r, :pedido, :motivo)
                """).param("b", reserva).param("u", idDe(jugador)).param("mp", UUID.randomUUID().toString())
                .param("s", estado).param("m", monto).param("r", cuando.atOffset(ZoneOffset.UTC))
                .param("pedido", "REFUNDED".equals(estado) ? cuando.atOffset(ZoneOffset.UTC) : null)
                .param("motivo", "REFUNDED".equals(estado) ? "PRUEBA" : null).update();
    }

    // ---------- QR ----------

    @Test
    @DisplayName("QR: el encargado registra la llegada una vez; repetido, de otro club o de otro jugador no sirve")
    void ingresoConQr() throws Exception {
        String companero = nuevoUsuario("PLAYER");
        UUID reserva = reservaConfirmada(cancha, Instant.now().plus(Duration.ofMinutes(10)), Duration.ofHours(1),
                jugador, companero);
        jdbc.sql("UPDATE users SET attendance_score = 80 WHERE firebase_uid = :u").param("u", jugador).update();

        String body = pedir(jugador, get("/api/bookings/" + reserva + "/pass")).andExpect(status().isOk())
                .andExpect(jsonPath("$.qr").value(startsWith("TR1.")))
                .andExpect(jsonPath("$.shortCode").value(org.hamcrest.Matchers.matchesPattern("[A-Z2-9]{6}")))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(jugador).doesNotContain("@");
        String viejo = JsonPath.read(body, "$.qr");
        String cortoDelJugador = JsonPath.read(body, "$.shortCode");
        // En la base queda solo el SHA-256 del token, nunca el token.
        assertThat(jdbc.sql("SELECT token_hash FROM checkin_passes WHERE booking_id = :b AND short_code = :c")
                .param("b", reserva).param("c", cortoDelJugador).query(String.class).single())
                .isEqualTo(CheckinService.hash(viejo)).isNotEqualTo(viejo).matches("[0-9a-f]{64}");
        // Pedirlo de nuevo da el mismo código corto y un QR nuevo: el anterior ya no sirve.
        String qr = pase(jugador, reserva, "qr");
        assertThat(qr).isNotEqualTo(viejo).startsWith("TR1.");
        assertThat(pase(jugador, reserva, "shortCode")).isEqualTo(cortoDelJugador);
        qr = pase(jugador, reserva, "qr");
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s\"}".formatted(viejo))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODIGO_INVALIDO"));
        // Alguien que no juega esa reserva no tiene pase.
        pedir(nuevoUsuario("PLAYER"), get("/api/bookings/" + reserva + "/pass")).andExpect(status().isNotFound());

        pedir(adminAjeno, post(panel(otroClub) + "/checkins"), "{\"code\": \"%s\"}".formatted(qr))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODIGO_INVALIDO"));
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s\"}".formatted(qr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.method").value("QR"))
                .andExpect(jsonPath("$.playerName").value("Jugador " + jugador));
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s\"}".formatted(qr))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODIGO_USADO"));
        assertThat(puntaje(jugador)).isEqualTo(85);
        assertThat(jdbc.sql("SELECT registered_by FROM checkins WHERE booking_id = :b").param("b", reserva)
                .query(UUID.class).single()).isEqualTo(idDe(admin));

        // El compañero entra con el código corto, tipeado en minúsculas y con guion.
        String corto = pase(companero, reserva, "shortCode");
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s-%s\"}".formatted(
                corto.substring(0, 3).toLowerCase(), corto.substring(3).toLowerCase()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.method").value("CODE"));
        pedir(admin, get(panel(club) + "/agenda?date=" + LocalDate.ofInstant(Instant.now().plus(Duration.ofMinutes(10)), ARG)))
                .andExpect(jsonPath("$.courts[0].bookings[0].checkedIn").value(2));
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"ZZZZZZ\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODIGO_INVALIDO"));
    }

    @Test
    @DisplayName("QR vencido o antes de hora se rechaza; sin reserva confirmada no hay pase")
    void qrFueraDeHorario() throws Exception {
        UUID vencida = reservaConfirmada(cancha, Instant.now().minus(Duration.ofMinutes(20)), Duration.ofHours(1), jugador);
        UUID temprana = reservaConfirmada(cancha, Instant.now().plus(Duration.ofHours(3)), Duration.ofHours(1), jugador);
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s\"}".formatted(pase(jugador, vencida, "qr")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODIGO_VENCIDO"));
        pedir(admin, post(panel(club) + "/checkins"), "{\"code\": \"%s\"}".formatted(pase(jugador, temprana, "shortCode")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TODAVIA_NO"));

        jdbc.sql("UPDATE bookings SET status = 'CANCELLED' WHERE id = :id").param("id", temprana).update();
        pedir(jugador, get("/api/bookings/" + temprana + "/pass"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESERVA_NO_CONFIRMADA"));
    }

    @Test
    @DisplayName("Al cerrar el turno, quien no hizo check-in queda ausente (solo en clubes que usan check-in)")
    void cierreConFaltas() throws Exception {
        pedir(admin, put(panel(club) + "/checkin"), "{\"enabled\": true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        // Prendido desde ayer, para que cuente el turno de hace dos horas.
        jdbc.sql("UPDATE clubs SET checkin_enabled_at = now() - interval '1 day' WHERE id = :c").param("c", club).update();

        String llego = nuevoUsuario("PLAYER");
        String falto = nuevoUsuario("PLAYER");
        String deOtroClub = nuevoUsuario("PLAYER");
        Instant inicio = Instant.now().minus(Duration.ofHours(2));
        UUID reserva = reservaConfirmada(cancha, inicio, Duration.ofHours(1), llego, falto);
        UUID ajena = reservaConfirmada(canchaAjena, inicio, Duration.ofHours(1), deOtroClub);
        jdbc.sql("INSERT INTO checkins (booking_id, user_id, method, registered_by) VALUES (:b, :u, 'CODE', :a)")
                .param("b", reserva).param("u", idDe(llego)).param("a", idDe(admin)).update();

        for (int i = 0; i < 50 && !cerradas(reserva, ajena); i++) {
            cierre.procesar();
        }
        cierre.procesar();
        assertThat(puntaje(falto)).isEqualTo(80);
        assertThat(puntaje(llego)).isEqualTo(100);
        assertThat(puntaje(deOtroClub)).isEqualTo(100);
        assertThat(jdbc.sql("SELECT count(*) FROM attendance_events WHERE booking_id = :b AND kind = 'NO_SHOW'")
                .param("b", reserva).query(Integer.class).single()).isEqualTo(1);
    }

    private boolean cerradas(UUID... reservas) {
        for (UUID r : reservas) {
            if (jdbc.sql("SELECT closed_at IS NULL FROM bookings WHERE id = :id").param("id", r).query(Boolean.class).single()) {
                return false;
            }
        }
        return true;
    }
}
