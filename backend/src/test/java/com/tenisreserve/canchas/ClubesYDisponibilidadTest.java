package com.tenisreserve.canchas;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.tenisreserve.PruebaIntegracion;
import com.tenisreserve.TokensDePrueba;

@DisplayName("Fase 2 - Clubes, canchas y disponibilidad")
class ClubesYDisponibilidadTest extends PruebaIntegracion {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final UUID CLUB_SEED = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;

    private final String token = TokensDePrueba.token("uid-" + UUID.randomUUID());
    /** Una semana adelante, en la fecha local del club: siempre dentro del rango y con todos los turnos futuros. */
    private final LocalDate fecha = LocalDate.now(ARG).plusDays(7);
    private UUID club;
    private UUID cancha;

    @BeforeEach
    void cargarClub() {
        club = jdbc.sql("INSERT INTO clubs (name, address) VALUES (:n, 'Calle 1') RETURNING id")
                .param("n", "Club " + UUID.randomUUID()).query(UUID.class).single();
        cancha = cancha(club, "Cancha 1", true);
        // De 8 a 12 hora local, turnos de 60 minutos a $15.000, el día de la semana de la fecha consultada.
        jdbc.sql("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (:c, :d, '08:00', '12:00', 60, 15000.00)
                """).param("c", cancha).param("d", fecha.getDayOfWeek().getValue()).update();
    }

    private UUID cancha(UUID clubId, String nombre, boolean activa) {
        return jdbc.sql("INSERT INTO courts (club_id, name, surface, active) VALUES (:c, :n, 'CLAY', :a) RETURNING id")
                .param("c", clubId).param("n", nombre).param("a", activa).query(UUID.class).single();
    }

    private OffsetDateTime local(int hora, int minuto) {
        return fecha.atTime(hora, minuto).atZone(ARG).toOffsetDateTime();
    }

    private ResultActions pedir(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    private ResultActions disponibilidad(UUID canchaId, Object dia) throws Exception {
        return pedir("/api/courts/" + canchaId + "/availability?date=" + dia);
    }

    private UUID reserva(String estado, OffsetDateTime inicio, OffsetDateTime fin) {
        UUID usuario = jdbc.sql("INSERT INTO users (firebase_uid, name, email) VALUES (:u, 'Ana', :e) RETURNING id")
                .param("u", "uid-" + UUID.randomUUID()).param("e", UUID.randomUUID() + "@ejemplo.test")
                .query(UUID.class).single();
        return jdbc.sql("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, hold_expires_at, price)
                VALUES (:c, :u, :i, :f, :s, :h, 15000.00) RETURNING id
                """).param("c", cancha).param("u", usuario).param("i", inicio).param("f", fin).param("s", estado)
                .param("h", "HOLD".equals(estado) ? OffsetDateTime.now().plusMinutes(10) : null)
                .query(UUID.class).single();
    }

    // --- Sin token ---

    @ParameterizedTest(name = "GET {0} sin token da 401")
    @ValueSource(strings = {"/api/clubs", "/api/clubs/00000000-0000-4000-8000-000000000001/courts",
            "/api/courts/00000000-0000-4000-8000-000000000101/availability?date=2027-03-01"})
    void sinTokenDa401(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    // --- Clubes y canchas ---

    @Test
    @DisplayName("GET /api/clubs lista los clubes con su zona horaria")
    void listaClubes() throws Exception {
        pedir("/api/clubs").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(club.toString())))
                .andExpect(jsonPath("$[?(@.id == '" + club + "')].timezone").value(ARG.getId()));
    }

    @Test
    @DisplayName("GET /api/clubs/{id}/courts devuelve solo las canchas activas del club")
    void canchasActivas() throws Exception {
        cancha(club, "Cancha vieja", false);
        UUID otroClub = jdbc.sql("INSERT INTO clubs (name) VALUES ('Otro') RETURNING id").query(UUID.class).single();
        cancha(otroClub, "Ajena", true);
        pedir("/api/clubs/" + club + "/courts").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(cancha.toString()))
                .andExpect(jsonPath("$[0].surface").value("CLAY"));
    }

    @Test
    @DisplayName("Club inexistente da 404 y un id que no es UUID da 400")
    void clubInexistente() throws Exception {
        pedir("/api/clubs/" + UUID.randomUUID() + "/courts").andExpect(status().isNotFound());
        pedir("/api/clubs/1/courts").andExpect(status().isBadRequest());
        pedir("/api/clubs/x' OR '1'='1/courts").andExpect(status().isBadRequest());
    }

    // --- Disponibilidad ---

    @Test
    @DisplayName("Sin reservas ni bloqueos: 4 turnos libres de 8 a 12, con precio y en UTC")
    void turnosLibres() throws Exception {
        disponibilidad(cancha, fecha).andExpect(status().isOk())
                .andExpect(jsonPath("$.timezone").value(ARG.getId()))
                .andExpect(jsonPath("$.slots", hasSize(4)))
                .andExpect(jsonPath("$.slots[0].startAt").value(local(8, 0).toInstant().toString()))
                .andExpect(jsonPath("$.slots[0].price").value(15000.0))
                .andExpect(jsonPath("$.slots[*].available", everyItem(is(true))));
    }

    @Test
    @DisplayName("Hecho cuando: un bloqueo cargado a mano saca los turnos que pisa")
    void bloqueoSacaTurnos() throws Exception {
        jdbc.sql("INSERT INTO court_blocks (court_id, starts_at, ends_at, reason) VALUES (:c, :i, :f, 'MAINTENANCE')")
                .param("c", cancha).param("i", local(9, 0)).param("f", local(11, 0)).update();
        disponibilidad(cancha, fecha).andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[*].status").value(org.hamcrest.Matchers.contains(
                        "FREE", "BLOCKED", "BLOCKED", "FREE")));
    }

    @Test
    @DisplayName("Reservas HOLD y CONFIRMED ocupan; CANCELLED y EXPIRED no")
    void reservasOcupan() throws Exception {
        reserva("CONFIRMED", local(8, 0), local(9, 0));
        reserva("HOLD", local(9, 0), local(10, 0));
        reserva("CANCELLED", local(10, 0), local(11, 0));
        reserva("EXPIRED", local(11, 0), local(12, 0));
        disponibilidad(cancha, fecha).andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[*].status").value(org.hamcrest.Matchers.contains(
                        "BOOKED", "BOOKED", "FREE", "FREE")));
    }

    @Test
    @DisplayName("Un bloqueo de otra cancha no afecta")
    void bloqueoDeOtraCancha() throws Exception {
        UUID otra = cancha(club, "Cancha 2", true);
        jdbc.sql("INSERT INTO court_blocks (court_id, starts_at, ends_at, reason) VALUES (:c, :i, :f, 'CLASS')")
                .param("c", otra).param("i", local(8, 0)).param("f", local(12, 0)).update();
        disponibilidad(cancha, fecha).andExpect(jsonPath("$.slots[*].status", not(hasItem("BLOCKED"))));
    }

    @Test
    @DisplayName("Un día sin franjas de precio no tiene turnos")
    void diaSinFranjas() throws Exception {
        disponibilidad(cancha, fecha.plusDays(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.slots", hasSize(0)));
    }

    @Test
    @DisplayName("Cancha inexistente o inactiva da 404")
    void canchaInexistente() throws Exception {
        disponibilidad(UUID.randomUUID(), fecha).andExpect(status().isNotFound());
        disponibilidad(cancha(club, "Cerrada", false), fecha).andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "date={0} da 400")
    @ValueSource(strings = {"", "2027-13-01", "01-03-2027", "hoy", "2027-03-01T10:00"})
    void fechaInvalida(String dia) throws Exception {
        disponibilidad(cancha, dia).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Fechas fuera de rango dan 400: ayer o más de 60 días adelante")
    void fechaFueraDeRango() throws Exception {
        LocalDate hoy = LocalDate.now(ARG);
        disponibilidad(cancha, hoy.minusDays(1)).andExpect(status().isBadRequest());
        disponibilidad(cancha, hoy.plusDays(61)).andExpect(status().isBadRequest());
        disponibilidad(cancha, hoy.plusDays(60)).andExpect(status().isOk());
        disponibilidad(cancha, hoy).andExpect(status().isOk());
        pedir("/api/courts/" + cancha + "/availability").andExpect(status().isBadRequest());
    }

    // --- Datos de ejemplo ---

    @Test
    @DisplayName("Los datos de ejemplo del perfil dev cargan sin errores, dos veces, y dan turnos")
    void datosDeEjemplo() throws Exception {
        ResourceDatabasePopulator seed = new ResourceDatabasePopulator(
                new ClassPathResource("db/seed/R__datos_de_ejemplo.sql"));
        try {
            seed.execute(dataSource);
            seed.execute(dataSource);
            pedir("/api/clubs/" + CLUB_SEED + "/courts").andExpect(jsonPath("$", hasSize(3)));
            // Cancha 1: 10 turnos de 8 a 18 y 5 de 18 a 23, todos los días.
            disponibilidad(UUID.fromString("00000000-0000-4000-8000-000000000101"), fecha)
                    .andExpect(jsonPath("$.slots", hasSize(15)))
                    .andExpect(jsonPath("$.slots[14].price").value(new BigDecimal("20000.00").doubleValue()));
            // Cancha techada: turnos de 90 minutos de 8 a 23 = 10 turnos.
            disponibilidad(UUID.fromString("00000000-0000-4000-8000-000000000103"), fecha)
                    .andExpect(jsonPath("$.slots", hasSize(10)))
                    .andExpect(jsonPath("$.slots[0].durationMinutes").value(90));
        } finally {
            jdbc.sql("DELETE FROM clubs WHERE id = :id").param("id", CLUB_SEED).update();
        }
    }
}
