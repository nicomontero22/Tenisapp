package com.tenisreserve.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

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
import com.tenisreserve.reservas.VencimientoDeHolds;

@DisplayName("Fase 4 - Pagos con Mercado Pago y Pagá tu mitad")
class PagosTest extends PruebaIntegracion {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired VencimientoDeHolds vencimientos;
    @Autowired Reintegros reintegros;
    @Autowired PasarelaDePagos pasarela;

    /** Diez días adelante: reservable y lejos del plazo de cancelación tardía. */
    private final LocalDate fecha = LocalDate.now(ARG).plusDays(10);
    private UUID cancha;
    private UUID club;

    @BeforeEach
    void cargarClub() {
        club = jdbc.sql("""
                INSERT INTO clubs (name, cancellation_policy) VALUES (:n, '{"freeCancellationHours": 24}'::jsonb)
                RETURNING id
                """).param("n", "Club " + UUID.randomUUID()).query(UUID.class).single();
        cancha = jdbc.sql("INSERT INTO courts (club_id, name, surface) VALUES (:c, 'Central', 'CLAY') RETURNING id")
                .param("c", club).query(UUID.class).single();
        // Precio impar a propósito: la división tiene que sumar exacto.
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '14:00', 60, 15000.05)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
    }

    // ---------- ayudas ----------

    private PasarelaDePrueba prueba() {
        return (PasarelaDePrueba) pasarela;
    }

    private static String nuevoUid() {
        return "uid-" + UUID.randomUUID();
    }

    private Instant turno(int hora) {
        return fecha.atTime(hora, 0).atZone(ARG).toInstant();
    }

    private ResultActions pedir(String uid, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + TokensDePrueba.conDobleVerificacion(uid)));
    }

    private String reservar(String uid, int hora) throws Exception {
        ResultActions r = pedir(uid, post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("""
                {"courtId": "%s", "startAt": "%s", "durationMinutes": 60}
                """.formatted(cancha, turno(hora)))).andExpect(status().isCreated());
        return leer(r, "$.id");
    }

    private static String leer(ResultActions r, String ruta) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), ruta).toString();
    }

    private UUID usuario(String uid) throws Exception {
        pedir(uid, get("/api/me")).andExpect(status().isOk());
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :u").param("u", uid).query(UUID.class).single();
    }

    private String estadoReserva(String id) {
        return jdbc.sql("SELECT status FROM bookings WHERE id = :id").param("id", UUID.fromString(id))
                .query(String.class).single();
    }

    /** El jugador "paga" en el checkout simulado: mismo camino que un aviso real. */
    private ResultActions pagarEnCheckout(String uid, String intentId, String resultado) throws Exception {
        return pedir(uid, post("/api/test-payments/" + intentId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\": \"" + resultado + "\"}"));
    }

    private String link(String uid, String ruta) throws Exception {
        return leer(pedir(uid, post(ruta)).andExpect(status().isOk()), "$.intentId");
    }

    private void vencerHold(String reservaId) {
        jdbc.sql("UPDATE bookings SET hold_expires_at = now() - interval '1 second' WHERE id = :id")
                .param("id", UUID.fromString(reservaId)).update();
        vencimientos.procesar();
    }

    private int pagos(String reservaId, String estado) {
        return jdbc.sql("SELECT count(*) FROM payments WHERE booking_id = :b AND status = :s")
                .param("b", UUID.fromString(reservaId)).param("s", estado).query(Integer.class).single();
    }

    private static String firmar(String dataId, String requestId, long ts) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRETO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String manifiesto = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
        return "ts=" + ts + ",v1=" + HexFormat.of().formatHex(mac.doFinal(manifiesto.getBytes(StandardCharsets.UTF_8)));
    }

    private ResultActions aviso(String mpId, String firma, String requestId) throws Exception {
        return mvc.perform(post("/api/webhooks/mercadopago").param("data.id", mpId).param("type", "payment")
                .header("x-signature", firma).header("x-request-id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + mpId + "\"}}"));
    }

    private ResultActions avisoFirmado(String mpId) throws Exception {
        String requestId = UUID.randomUUID().toString();
        return aviso(mpId, firmar(mpId, requestId, Instant.now().getEpochSecond()), requestId);
    }

    // ---------- pagar todo ----------

    @Test
    @DisplayName("Pagar todo: el link es por el precio del servidor y el pago aprobado confirma la reserva")
    void pagarTodoConfirma() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 8);
        ResultActions checkout = pedir(uid, post("/api/bookings/" + reserva + "/checkout")).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", closeTo(15000.05, 0.001)))
                .andExpect(jsonPath("$.currency", is("ARS")))
                .andExpect(jsonPath("$.testMode", is(true)))
                .andExpect(jsonPath("$.checkoutUrl", startsWith("http://localhost:3000/pagos/prueba/")));
        String intento = leer(checkout, "$.intentId");
        // Pedirlo otra vez devuelve el mismo link (no se crean preferencias de más).
        assertThat(link(uid, "/api/bookings/" + reserva + "/checkout")).isEqualTo(intento);

        pagarEnCheckout(uid, intento, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
        pedir(uid, get("/api/bookings/" + reserva + "/payment")).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus", is("CONFIRMED")))
                .andExpect(jsonPath("$.shares", hasSize(1)))
                .andExpect(jsonPath("$.shares[0].status", is("PAID")))
                .andExpect(jsonPath("$.shares[0].paidByMe", is(true)));
        // Ya pagada: no hay link nuevo.
        pedir(uid, post("/api/bookings/" + reserva + "/checkout")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("YA_CONFIRMADA")));
    }

    @Test
    @DisplayName("Un pago rechazado no confirma: el HOLD sigue para reintentar hasta que vence")
    void rechazadoNoConfirma() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 9);
        String intento = link(uid, "/api/bookings/" + reserva + "/checkout");
        pagarEnCheckout(uid, intento, "rejected").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        assertThat(pagos(reserva, "REJECTED")).isEqualTo(1);
        pagarEnCheckout(uid, intento, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
    }

    // ---------- webhook ----------

    @Test
    @DisplayName("Webhook: sin token pero con firma; uno repetido no duplica nada; firma mala o vieja da 401")
    void webhookFirmadoEIdempotente() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 10);
        UUID intento = UUID.fromString(link(uid, "/api/bookings/" + reserva + "/checkout"));
        String mpId = prueba().cobrar(intento, "approved", null);

        // Firma inválida, vieja o ausente: no se toca nada.
        aviso(mpId, "ts=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64), "req-1")
                .andExpect(status().isUnauthorized());
        aviso(mpId, firmar(mpId, "req-2", Instant.now().minus(Duration.ofHours(1)).getEpochSecond()), "req-2")
                .andExpect(status().isUnauthorized());
        aviso(mpId, null, "req-3").andExpect(status().isUnauthorized());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");

        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
        // El mismo aviso tres veces más: un solo pago, nada se reintegra.
        avisoFirmado(mpId).andExpect(status().isOk());
        avisoFirmado(mpId).andExpect(status().isOk());
        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(pagos(reserva, "APPROVED")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM payments WHERE booking_id = :b")
                .param("b", UUID.fromString(reserva)).query(Integer.class).single()).isEqualTo(1);

        // Avisos que no son de pagos se aceptan y se ignoran.
        String rid = UUID.randomUUID().toString();
        mvc.perform(post("/api/webhooks/mercadopago").param("data.id", "123").param("type", "merchant_order")
                .header("x-signature", firmar("123", rid, Instant.now().getEpochSecond())).header("x-request-id", rid))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Un pago con otro monto que el del link no confirma y se reintegra")
    void montoDistintoSeReintegra() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 11);
        UUID intento = UUID.fromString(link(uid, "/api/bookings/" + reserva + "/checkout"));
        String mpId = prueba().cobrar(intento, "approved", new BigDecimal("10.00"));
        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        assertThat(jdbc.sql("SELECT refund_reason FROM payments WHERE mp_payment_id = :m").param("m", mpId)
                .query(String.class).single()).isEqualTo("MONTO_DISTINTO");
    }

    // ---------- pago tarde y reintegros ----------

    @Test
    @DisplayName("Pago aprobado después de vencer el HOLD: si el turno sigue libre se confirma; si no, se reintegra")
    void pagoTarde() throws Exception {
        String uid = nuevoUid();
        String libre = reservar(uid, 12);
        UUID intento = UUID.fromString(link(uid, "/api/bookings/" + libre + "/checkout"));
        vencerHold(libre);
        assertThat(estadoReserva(libre)).isEqualTo("EXPIRED");
        avisoFirmado(prueba().cobrar(intento, "approved", null)).andExpect(status().isOk());
        assertThat(estadoReserva(libre)).isEqualTo("CONFIRMED");

        String otro = nuevoUid();
        String tomada = reservar(otro, 13);
        UUID intento2 = UUID.fromString(link(otro, "/api/bookings/" + tomada + "/checkout"));
        vencerHold(tomada);
        reservar(nuevoUid(), 13); // alguien más toma el turno liberado
        avisoFirmado(prueba().cobrar(intento2, "approved", null)).andExpect(status().isOk());
        assertThat(estadoReserva(tomada)).isEqualTo("EXPIRED");
        assertThat(pagos(tomada, "REFUND_PENDING") + pagos(tomada, "REFUNDED")).isEqualTo(1);
        reintegros.enviarPendientes();
        assertThat(pagos(tomada, "REFUNDED")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT refund_reason FROM payments WHERE booking_id = :b")
                .param("b", UUID.fromString(tomada)).query(String.class).single()).isEqualTo("TURNO_YA_TOMADO");
    }

    @Test
    @DisplayName("Cancelar a tiempo reintegra lo pagado y registra quién y cuándo; tarde no se reintegra")
    void reintegroAlCancelar() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 8);
        pagarEnCheckout(uid, link(uid, "/api/bookings/" + reserva + "/checkout"), "approved");
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");

        pedir(uid, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCancellation", is(false)));
        reintegros.enviarPendientes();
        record Registro(UUID refundRequestedBy, Instant refundRequestedAt, String refundReason, String status) {
        }
        var r = jdbc.sql("""
                SELECT refund_requested_by, refund_requested_at, refund_reason, status FROM payments WHERE booking_id = :b
                """).param("b", UUID.fromString(reserva)).query((rs, n) -> new Registro(
                rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4)))
                .single();
        assertThat(r.refundRequestedBy()).isEqualTo(usuario(uid));
        assertThat(r.refundRequestedAt()).isNotNull();
        assertThat(r.refundReason()).isEqualTo("CANCELACION_EN_PLAZO");
        assertThat(r.status()).isEqualTo("REFUNDED");
        pedir(uid, get("/api/bookings/" + reserva + "/payment"))
                .andExpect(jsonPath("$.refunds", hasSize(1)))
                .andExpect(jsonPath("$.refunds[0].status", is("REFUNDED")));
    }

    @Test
    @DisplayName("Si Mercado Pago falla, el reintegro se reintenta espaciado y nunca se abandona")
    void reintegroSeReintentaSinLimite() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 13);
        pagarEnCheckout(uid, link(uid, "/api/bookings/" + reserva + "/checkout"), "approved");
        prueba().caerReintegros(true);
        try {
            pedir(uid, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk());
            reintegros.enviarPendientes();
            assertThat(pagos(reserva, "REFUND_PENDING")).isEqualTo(1);
            assertThat(jdbc.sql("SELECT refund_next_attempt_at > now() FROM payments WHERE booking_id = :b")
                    .param("b", UUID.fromString(reserva)).query(Boolean.class).single()).isTrue();
            // Muchísimos intentos fallidos después, sigue en la cola.
            jdbc.sql("UPDATE payments SET refund_attempts = 50, refund_next_attempt_at = now() - interval '1 second' WHERE booking_id = :b")
                    .param("b", UUID.fromString(reserva)).update();
        } finally {
            prueba().caerReintegros(false);
        }
        reintegros.enviarPendientes();
        assertThat(pagos(reserva, "REFUNDED")).isEqualTo(1);
        assertThat(reintegros.espera(50)).isEqualTo(Duration.ofHours(1));
        assertThat(reintegros.espera(1)).isEqualTo(Duration.ofMinutes(1));
    }

    // ---------- Seña por club ----------

    @Test
    @DisplayName("Seña: el admin del club fija el porcentaje, se cobra online solo la seña y no se reintegra al cancelar")
    void senaDelClub() throws Exception {
        String admin = nuevoUid();
        UUID adminId = usuario(admin);
        jdbc.sql("UPDATE users SET role = 'CLUB_ADMIN' WHERE id = :u").param("u", adminId).update();
        String ajeno = nuevoUid();
        jdbc.sql("UPDATE users SET role = 'CLUB_ADMIN' WHERE id = :u").param("u", usuario(ajeno)).update();
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) VALUES (:c, :u)").param("c", club).param("u", adminId).update();

        String cuerpo = "{\"depositPercent\": 30}";
        pedir(ajeno, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/club-admin/clubs/" + club + "/deposit")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isNotFound());
        pedir(admin, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/club-admin/clubs/" + club + "/deposit")
                .contentType(MediaType.APPLICATION_JSON).content("{\"depositPercent\": 0}")).andExpect(status().isBadRequest());
        pedir(admin, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/club-admin/clubs/" + club + "/deposit")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk())
                .andExpect(jsonPath("$.depositPercent", is(30)));

        // 30% de 15000.05 = 4500.02 online; el resto se paga en el club.
        String uid = nuevoUid();
        String reserva = reservar(uid, 8);
        pedir(uid, get("/api/bookings/" + reserva + "/payment"))
                .andExpect(jsonPath("$.deposit", is(true)))
                .andExpect(jsonPath("$.onlineAmount", closeTo(4500.02, 0.001)))
                .andExpect(jsonPath("$.balanceAtClub", closeTo(10500.03, 0.001)));
        String intento = leer(pedir(uid, post("/api/bookings/" + reserva + "/checkout")).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", closeTo(4500.02, 0.001))), "$.intentId");
        pagarEnCheckout(uid, intento, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");

        // Cancela a tiempo: la seña no se devuelve.
        pedir(uid, post("/api/bookings/" + reserva + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCancellation", is(false)));
        reintegros.enviarPendientes();
        assertThat(pagos(reserva, "APPROVED")).isEqualTo(1);
        assertThat(pagos(reserva, "REFUND_PENDING") + pagos(reserva, "REFUNDED")).isZero();

        // Dividida con seña: cada uno paga la mitad de la seña.
        String otro = nuevoUid();
        String dividida = reservar(otro, 9);
        pedir(otro, post("/api/bookings/" + dividida + "/split")).andExpect(status().isOk())
                .andExpect(jsonPath("$.shares[0].amount", closeTo(2250.01, 0.001)))
                .andExpect(jsonPath("$.shares[1].amount", closeTo(2250.01, 0.001)));

        // Con puntaje de asistencia bajo se paga el turno completo, haya seña o no.
        String faltador = nuevoUid();
        jdbc.sql("UPDATE users SET attendance_score = 40 WHERE id = :u").param("u", usuario(faltador)).update();
        String completa = reservar(faltador, 10);
        pedir(faltador, post("/api/bookings/" + completa + "/checkout")).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", closeTo(15000.05, 0.001)));
    }

    // ---------- Pagá tu mitad ----------

    @Test
    @DisplayName("Dividir: dos partes que suman el precio, HOLD de 30 minutos, se confirma solo con los dos pagos")
    void divididaConfirmaConLosDos() throws Exception {
        String dueno = nuevoUid();
        String rival = nuevoUid();
        String extrano = nuevoUid();
        String reserva = reservar(dueno, 9);

        ResultActions dividida = pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk())
                .andExpect(jsonPath("$.split", is(true)))
                .andExpect(jsonPath("$.shares", hasSize(2)))
                .andExpect(jsonPath("$.shares[0].amount", closeTo(7500.03, 0.001)))
                .andExpect(jsonPath("$.shares[1].amount", closeTo(7500.02, 0.001)))
                .andExpect(jsonPath("$.inviteCode", notNullValue()));
        String codigo = leer(dividida, "$.inviteCode");
        Instant vence = Instant.parse(leer(dividida, "$.holdExpiresAt"));
        assertThat(vence).isAfter(Instant.now().plus(Duration.ofMinutes(25)));

        // No se puede pagar todo con un link de una reserva dividida.
        pedir(dueno, post("/api/bookings/" + reserva + "/checkout")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("RESERVA_DIVIDIDA")));
        // Un extraño no ve el pago ni la parte de nadie.
        pedir(extrano, get("/api/bookings/" + reserva + "/payment")).andExpect(status().isNotFound());

        // El rival ve la invitación y se suma; el código sirve una sola vez.
        pedir(rival, get("/api/split-invites/" + codigo)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("OPEN")))
                .andExpect(jsonPath("$.amount", closeTo(7500.02, 0.001)));
        pedir(dueno, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("ES_TU_RESERVA")));
        pedir(rival, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isOk())
                .andExpect(jsonPath("$.shares[1].mine", is(true)))
                .andExpect(jsonPath("$.inviteCode", nullValue()));
        pedir(extrano, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("INVITACION_INVALIDA")));

        UUID idDueno = usuario(dueno);
        UUID idRival = usuario(rival);
        // Nadie saca el link de la parte de otro (salvo quien reservó, que puede cubrir al rival).
        pedir(rival, post("/api/bookings/" + reserva + "/players/" + idDueno + "/checkout"))
                .andExpect(status().isNotFound());
        pedir(extrano, post("/api/bookings/" + reserva + "/players/" + idRival + "/checkout"))
                .andExpect(status().isNotFound());

        String linkDueno = link(dueno, "/api/bookings/" + reserva + "/players/" + idDueno + "/checkout");
        String linkRival = link(rival, "/api/bookings/" + reserva + "/players/" + idRival + "/checkout");
        // El rival no puede "pagar" el link de otro en el checkout simulado.
        pagarEnCheckout(rival, linkDueno, "approved").andExpect(status().isNotFound());

        pagarEnCheckout(dueno, linkDueno, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        pedir(rival, get("/api/bookings/" + reserva + "/payment"))
                .andExpect(jsonPath("$.shares[0].status", is("PAID")))
                .andExpect(jsonPath("$.shares[1].status", is("PENDING")));

        pagarEnCheckout(rival, linkRival, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
        BigDecimal suma = jdbc.sql("SELECT sum(amount) FROM payments WHERE booking_id = :b AND status = 'APPROVED'")
                .param("b", UUID.fromString(reserva)).query(BigDecimal.class).single();
        assertThat(suma).isEqualByComparingTo("15000.05");
    }

    @Test
    @DisplayName("Dividida: si el rival no paga a tiempo, se le reintegra al que pagó y se libera el turno")
    void divididaSinElOtroPagoSeReintegra() throws Exception {
        String dueno = nuevoUid();
        String reserva = reservar(dueno, 10);
        pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk());
        String mio = link(dueno, "/api/bookings/" + reserva + "/players/" + usuario(dueno) + "/checkout");
        pagarEnCheckout(dueno, mio, "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");

        vencerHold(reserva);
        assertThat(estadoReserva(reserva)).isEqualTo("EXPIRED");
        reintegros.enviarPendientes();
        assertThat(pagos(reserva, "REFUNDED")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT refund_reason FROM payments WHERE booking_id = :b")
                .param("b", UUID.fromString(reserva)).query(String.class).single()).isEqualTo("FALTO_EL_OTRO_PAGO");
        assertThat(jdbc.sql("SELECT status FROM payment_shares WHERE booking_id = :b AND position = 1")
                .param("b", UUID.fromString(reserva)).query(String.class).single()).isEqualTo("REFUNDED");
        // El turno quedó libre.
        reservar(nuevoUid(), 10);
    }

    @Test
    @DisplayName("Quien reservó puede pagar la mitad que falta y la reserva se confirma")
    void duenoCubreLaOtraMitad() throws Exception {
        String dueno = nuevoUid();
        String reserva = reservar(dueno, 11);
        pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk())
                .andExpect(jsonPath("$.canCover", is(true)));
        pagarEnCheckout(dueno, link(dueno, "/api/bookings/" + reserva + "/players/" + usuario(dueno) + "/checkout"),
                "approved");
        ResultActions cubrir = pedir(dueno, post("/api/bookings/" + reserva + "/cover")).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", closeTo(7500.02, 0.001)));
        pagarEnCheckout(dueno, leer(cubrir, "$.intentId"), "approved").andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
        pedir(dueno, get("/api/bookings/" + reserva + "/payment"))
                .andExpect(jsonPath("$.shares[1].paidByMe", is(true)))
                .andExpect(jsonPath("$.canCover", is(false)));
    }

    @Test
    @DisplayName("Un link por el total pagado después de dividir no se aplica: se reintegra")
    void linkViejoSeReintegra() throws Exception {
        String dueno = nuevoUid();
        String reserva = reservar(dueno, 12);
        UUID total = UUID.fromString(link(dueno, "/api/bookings/" + reserva + "/checkout"));
        pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk());
        avisoFirmado(prueba().cobrar(total, "approved", null)).andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        assertThat(jdbc.sql("SELECT refund_reason FROM payments WHERE booking_id = :b")
                .param("b", UUID.fromString(reserva)).query(String.class).single()).isEqualTo("LINK_VIEJO");
    }

    // ---------- Exención de seña por puntaje alto ----------

    @Test
    @DisplayName("Sin seña: con puntaje alto y si el club lo permite se confirma sin pagar; un link viejo se reintegra")
    void senaEximidaPorPuntajeAlto() throws Exception {
        String admin = nuevoUid();
        UUID adminId = usuario(admin);
        jdbc.sql("UPDATE users SET role = 'CLUB_ADMIN' WHERE id = :u").param("u", adminId).update();
        jdbc.sql("INSERT INTO club_admins (club_id, user_id) VALUES (:c, :u)").param("c", club).param("u", adminId).update();

        // Mientras el club no lo habilite, nadie se libra de pagar.
        String bueno = nuevoUid();
        String reserva = reservar(bueno, 8);
        pedir(bueno, get("/api/bookings/" + reserva + "/payment")).andExpect(jsonPath("$.canWaiveDeposit", is(false)));
        pedir(bueno, post("/api/bookings/" + reserva + "/waive-deposit")).andExpect(status().isConflict());

        pedir(admin, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/club-admin/clubs/" + club + "/deposit")
                .contentType(MediaType.APPLICATION_JSON).content("{\"depositPercent\": 30, \"waiveDepositHighScore\": true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.waiveDepositHighScore", is(true)));
        // Cambiar solo el porcentaje no apaga la exención.
        pedir(admin, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/club-admin/clubs/" + club + "/deposit")
                .contentType(MediaType.APPLICATION_JSON).content("{\"depositPercent\": 40}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.waiveDepositHighScore", is(true)));

        // Puntaje 100: abre un link, pero después elige no pagar seña.
        UUID viejo = UUID.fromString(link(bueno, "/api/bookings/" + reserva + "/checkout"));
        pedir(bueno, get("/api/bookings/" + reserva + "/payment")).andExpect(jsonPath("$.canWaiveDeposit", is(true)));
        pedir(bueno, post("/api/bookings/" + reserva + "/waive-deposit")).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus", is("CONFIRMED")))
                .andExpect(jsonPath("$.depositWaived", is(true)))
                .andExpect(jsonPath("$.deposit", is(false)))
                .andExpect(jsonPath("$.onlineAmount", closeTo(0, 0.001)))
                .andExpect(jsonPath("$.balanceAtClub", closeTo(15000.05, 0.001)))
                .andExpect(jsonPath("$.canWaiveDeposit", is(false)));
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
        // Repetirlo no cambia nada.
        pedir(bueno, post("/api/bookings/" + reserva + "/waive-deposit")).andExpect(status().isOk());

        // Si igual paga el link que había abierto, se le devuelve.
        avisoFirmado(prueba().cobrar(viejo, "approved", null)).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT refund_reason FROM payments WHERE booking_id = :b")
                .param("b", UUID.fromString(reserva)).query(String.class).single()).isEqualTo("LINK_VIEJO");

        // Puntaje medio (80): paga la seña como todos.
        String medio = nuevoUid();
        jdbc.sql("UPDATE users SET attendance_score = 80 WHERE id = :u").param("u", usuario(medio)).update();
        String otra = reservar(medio, 9);
        pedir(medio, get("/api/bookings/" + otra + "/payment")).andExpect(jsonPath("$.canWaiveDeposit", is(false)));
        pedir(medio, post("/api/bookings/" + otra + "/waive-deposit")).andExpect(status().isConflict());

        // Solo quien reservó puede pedirlo.
        String tercera = reservar(nuevoUid(), 10);
        pedir(bueno, post("/api/bookings/" + tercera + "/waive-deposit")).andExpect(status().isNotFound());
        assertThat(estadoReserva(tercera)).isEqualTo("HOLD");
    }

    // ---------- revisión de seguridad ----------

    private String parte(String reservaId, int posicion) {
        return jdbc.sql("SELECT status FROM payment_shares WHERE booking_id = :b AND position = :p")
                .param("b", UUID.fromString(reservaId)).param("p", posicion).query(String.class).single();
    }

    private String estadoPago(String mpId) {
        return jdbc.sql("SELECT status FROM payments WHERE mp_payment_id = :m").param("m", mpId)
                .query(String.class).single();
    }

    private String motivo(String mpId) {
        return jdbc.sql("SELECT refund_reason FROM payments WHERE mp_payment_id = :m").param("m", mpId)
                .query(String.class).single();
    }

    @Test
    @DisplayName("Reintegro desde el panel de Mercado Pago: la parte deja de estar paga y la reserva se cancela")
    void reintegroDesdeElPanelCancela() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 8);
        String mpId = leer(pagarEnCheckout(uid, link(uid, "/api/bookings/" + reserva + "/checkout"), "approved")
                .andExpect(status().isOk()), "$.paymentId");
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");

        prueba().cambiarEstado(mpId, "refunded");
        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(estadoPago(mpId)).isEqualTo("REFUNDED");
        assertThat(motivo(mpId)).isEqualTo("REINTEGRO_EN_MERCADO_PAGO");
        assertThat(parte(reserva, 1)).isEqualTo("REFUNDED");
        assertThat(estadoReserva(reserva)).isEqualTo("CANCELLED");
        // Repetido no cambia nada, y el turno quedó libre para otro.
        avisoFirmado(mpId).andExpect(status().isOk());
        reservar(nuevoUid(), 8);
    }

    @Test
    @DisplayName("Contracargo de una mitad: se cancela la reserva y al otro jugador se le devuelve lo suyo")
    void contracargoDeUnaMitad() throws Exception {
        String dueno = nuevoUid();
        String rival = nuevoUid();
        String reserva = reservar(dueno, 9);
        String codigo = leer(pedir(dueno, post("/api/bookings/" + reserva + "/split")).andExpect(status().isOk()),
                "$.inviteCode");
        pedir(rival, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isOk());
        String mpDueno = leer(pagarEnCheckout(dueno,
                link(dueno, "/api/bookings/" + reserva + "/players/" + usuario(dueno) + "/checkout"), "approved"),
                "$.paymentId");
        String mpRival = leer(pagarEnCheckout(rival,
                link(rival, "/api/bookings/" + reserva + "/players/" + usuario(rival) + "/checkout"), "approved"),
                "$.paymentId");
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");

        prueba().cambiarEstado(mpRival, "charged_back");
        avisoFirmado(mpRival).andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("CANCELLED");
        assertThat(parte(reserva, 2)).isEqualTo("REFUNDED");
        assertThat(estadoPago(mpRival)).isEqualTo("REFUNDED");
        assertThat(estadoPago(mpDueno)).isEqualTo("REFUND_PENDING");
        assertThat(motivo(mpDueno)).isEqualTo("FALTO_EL_OTRO_PAGO");
        reintegros.enviarPendientes();
        assertThat(estadoPago(mpDueno)).isEqualTo("REFUNDED");
        assertThat(parte(reserva, 1)).isEqualTo("REFUNDED");
    }

    @Test
    @DisplayName("Reintegro desde el panel de un turno que ya empezó: la parte queda reintegrada y la reserva no se toca")
    void reintegroDesdeElPanelDeUnTurnoEmpezado() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 10);
        String mpId = leer(pagarEnCheckout(uid, link(uid, "/api/bookings/" + reserva + "/checkout"), "approved"),
                "$.paymentId");
        jdbc.sql("""
                UPDATE bookings SET start_at = now() - interval '30 minutes', end_at = now() + interval '30 minutes'
                WHERE id = :id
                """).param("id", UUID.fromString(reserva)).update();
        prueba().cambiarEstado(mpId, "refunded");
        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(parte(reserva, 1)).isEqualTo("REFUNDED");
        assertThat(estadoReserva(reserva)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("Cancelar con seña: un HOLD reintegra todo; una confirmada le devuelve al rival lo suyo, a quien cancela no")
    void cancelarConSenaReintegraAlRival() throws Exception {
        jdbc.sql("UPDATE clubs SET deposit_percent = 30 WHERE id = :c").param("c", club).update();

        // HOLD dividido: pagó solo el rival y quien reservó lo suelta.
        String dueno = nuevoUid();
        String rival = nuevoUid();
        String hold = reservar(dueno, 8);
        String codigo = leer(pedir(dueno, post("/api/bookings/" + hold + "/split")).andExpect(status().isOk()),
                "$.inviteCode");
        pedir(rival, post("/api/split-invites/" + codigo + "/join")).andExpect(status().isOk());
        String mpRival = leer(pagarEnCheckout(rival,
                link(rival, "/api/bookings/" + hold + "/players/" + usuario(rival) + "/checkout"), "approved"),
                "$.paymentId");
        assertThat(estadoReserva(hold)).isEqualTo("HOLD");
        pedir(dueno, post("/api/bookings/" + hold + "/cancel")).andExpect(status().isOk());
        assertThat(estadoPago(mpRival)).isEqualTo("REFUND_PENDING");
        assertThat(motivo(mpRival)).isEqualTo("CANCELACION_DEL_HOLD");

        // HOLD dividido en el que pagó solo quien reservó: al soltarlo, su seña también se devuelve.
        String dueno3 = nuevoUid();
        String hold2 = reservar(dueno3, 11);
        pedir(dueno3, post("/api/bookings/" + hold2 + "/split")).andExpect(status().isOk());
        String mpDueno3 = leer(pagarEnCheckout(dueno3,
                link(dueno3, "/api/bookings/" + hold2 + "/players/" + usuario(dueno3) + "/checkout"), "approved"),
                "$.paymentId");
        assertThat(estadoReserva(hold2)).isEqualTo("HOLD");
        pedir(dueno3, post("/api/bookings/" + hold2 + "/cancel")).andExpect(status().isOk());
        assertThat(estadoPago(mpDueno3)).isEqualTo("REFUND_PENDING");

        // Confirmada dividida: pagaron los dos y quien reservó cancela a tiempo.
        String dueno2 = nuevoUid();
        String rival2 = nuevoUid();
        String confirmada = reservar(dueno2, 9);
        String codigo2 = leer(pedir(dueno2, post("/api/bookings/" + confirmada + "/split")).andExpect(status().isOk()),
                "$.inviteCode");
        pedir(rival2, post("/api/split-invites/" + codigo2 + "/join")).andExpect(status().isOk());
        String mpDueno2 = leer(pagarEnCheckout(dueno2,
                link(dueno2, "/api/bookings/" + confirmada + "/players/" + usuario(dueno2) + "/checkout"), "approved"),
                "$.paymentId");
        String mpRival2 = leer(pagarEnCheckout(rival2,
                link(rival2, "/api/bookings/" + confirmada + "/players/" + usuario(rival2) + "/checkout"), "approved"),
                "$.paymentId");
        assertThat(estadoReserva(confirmada)).isEqualTo("CONFIRMED");
        pedir(dueno2, post("/api/bookings/" + confirmada + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCancellation", is(false)));
        reintegros.enviarPendientes();
        assertThat(estadoPago(mpRival2)).isEqualTo("REFUNDED");
        assertThat(motivo(mpRival2)).isEqualTo("CANCELO_QUIEN_RESERVO");
        assertThat(parte(confirmada, 2)).isEqualTo("REFUNDED");
        // La seña de quien canceló no se devuelve.
        assertThat(estadoPago(mpDueno2)).isEqualTo("APPROVED");
        assertThat(parte(confirmada, 1)).isEqualTo("PAID");
    }

    @Test
    @DisplayName("Un pago por un monto que ya no es el de la parte no se aplica: se reintegra")
    void pagoPorMontoQueNoEsElDeLaParte() throws Exception {
        String uid = nuevoUid();
        String reserva = reservar(uid, 12);
        UUID total = UUID.fromString(link(uid, "/api/bookings/" + reserva + "/checkout"));
        // Como si la reserva se hubiera dividido mientras el link seguía abierto.
        jdbc.sql("UPDATE payment_shares SET amount = 7500.03 WHERE booking_id = :b")
                .param("b", UUID.fromString(reserva)).update();
        String mpId = prueba().cobrar(total, "approved", null);
        avisoFirmado(mpId).andExpect(status().isOk());
        assertThat(estadoReserva(reserva)).isEqualTo("HOLD");
        assertThat(parte(reserva, 1)).isEqualTo("PENDING");
        assertThat(estadoPago(mpId)).isEqualTo("REFUND_PENDING");
        assertThat(motivo(mpId)).isEqualTo("LINK_VIEJO");
    }

    // ---------- firma ----------

    @Test
    @DisplayName("Manifiesto de la firma: data.id alfanumérico en minúsculas y partes ausentes omitidas")
    void manifiesto() {
        assertThat(FirmaDeWebhook.manifiesto("ABC123", "req", "1")).isEqualTo("id:abc123;request-id:req;ts:1;");
        assertThat(FirmaDeWebhook.manifiesto(null, null, "1")).isEqualTo("ts:1;");
    }
}
