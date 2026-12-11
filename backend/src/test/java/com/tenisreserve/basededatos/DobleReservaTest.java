package com.tenisreserve.basededatos;

import static com.tenisreserve.basededatos.DatosDePrueba.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tenisreserve.PruebaIntegracion;

/** La base impide la doble reserva (exclusión bookings_no_overlap), sin depender de Redis ni de la app. */
@DisplayName("Fase 0 - Doble reserva bloqueada por la base")
class DobleReservaTest extends PruebaIntegracion {

    /** SQLState de PostgreSQL para una restricción de exclusión violada. */
    private static final String EXCLUSION_VIOLADA = "23P01";

    @Autowired
    JdbcTemplate jdbc;

    DatosDePrueba datos;
    UUID jugadorA;
    UUID jugadorB;
    UUID cancha1;
    UUID cancha2;

    @BeforeEach
    void preparar() {
        datos = new DatosDePrueba(jdbc);
        datos.limpiar();
        jugadorA = datos.usuario("uid-a");
        jugadorB = datos.usuario("uid-b");
        UUID club = datos.club();
        cancha1 = datos.cancha(club, "Cancha 1");
        cancha2 = datos.cancha(club, "Cancha 2");
    }

    @ParameterizedTest(name = "{0} existente + {1} nueva que se pisa: la base la rechaza")
    @CsvSource({
            "HOLD, HOLD",
            "HOLD, CONFIRMED",
            "CONFIRMED, HOLD",
            "CONFIRMED, CONFIRMED"
    })
    @DisplayName("Dos reservas activas que se pisan en la misma cancha fallan")
    void dosReservasActivasQueSePisanFallan(String estadoExistente, String estadoNuevo) {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), estadoExistente);

        // Arranca 30 minutos después: se pisa con la existente.
        assertThatThrownBy(() -> datos.reserva(cancha1, jugadorB, BASE.plusMinutes(30), BASE.plusMinutes(120), estadoNuevo))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(EXCLUSION_VIOLADA))
                .hasMessageContaining("bookings_no_overlap");

        assertThat(contarReservas()).isEqualTo(1);
    }

    @Test
    @DisplayName("El mismo turno exacto reservado dos veces falla")
    void elMismoTurnoExactoDosVecesFalla() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(60), "CONFIRMED");

        assertThatThrownBy(() -> datos.reserva(cancha1, jugadorB, BASE, BASE.plusMinutes(60), "HOLD"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(EXCLUSION_VIOLADA));
    }

    @Test
    @DisplayName("Una reserva contenida dentro de otra falla")
    void unaReservaContenidaDentroDeOtraFalla() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(120), "CONFIRMED");

        assertThatThrownBy(() -> datos.reserva(cancha1, jugadorB, BASE.plusMinutes(30), BASE.plusMinutes(60), "HOLD"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(EXCLUSION_VIOLADA));
    }

    @Test
    @DisplayName("Reservas que no se pisan en la misma cancha se aceptan")
    void reservasQueNoSePisanSeAceptan() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(60), "CONFIRMED");

        assertThatCode(() -> datos.reserva(cancha1, jugadorB, BASE.plusHours(3), BASE.plusHours(4), "HOLD"))
                .doesNotThrowAnyException();
        assertThat(contarReservas()).isEqualTo(2);
    }

    @Test
    @DisplayName("Turnos contiguos (el fin de uno es el inicio del otro) se aceptan")
    void turnosContiguosSeAceptan() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), "CONFIRMED");

        assertThatCode(() -> {
            datos.reserva(cancha1, jugadorB, BASE.plusMinutes(90), BASE.plusMinutes(180), "CONFIRMED");
            datos.reserva(cancha1, jugadorB, BASE.minusMinutes(60), BASE, "HOLD");
        }).doesNotThrowAnyException();
        assertThat(contarReservas()).isEqualTo(3);
    }

    @Test
    @DisplayName("El mismo horario en otra cancha se acepta")
    void elMismoHorarioEnOtraCanchaSeAcepta() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), "CONFIRMED");

        assertThatCode(() -> datos.reserva(cancha2, jugadorB, BASE, BASE.plusMinutes(90), "CONFIRMED"))
                .doesNotThrowAnyException();
        assertThat(contarReservas()).isEqualTo(2);
    }

    @ParameterizedTest(name = "una {0} no ocupa la cancha")
    @CsvSource({"CANCELLED", "EXPIRED"})
    @DisplayName("Una reserva que se pisa con una CANCELLED o EXPIRED se acepta")
    void pisarUnaReservaInactivaSeAcepta(String estadoInactivo) {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), estadoInactivo);

        assertThatCode(() -> {
            datos.reserva(cancha1, jugadorB, BASE, BASE.plusMinutes(90), "HOLD");
        }).doesNotThrowAnyException();
        assertThat(contarReservas()).isEqualTo(2);
    }

    @Test
    @DisplayName("Dos reservas inactivas en el mismo horario conviven")
    void dosReservasInactivasEnElMismoHorarioConviven() {
        datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), "CANCELLED");

        assertThatCode(() -> datos.reserva(cancha1, jugadorB, BASE, BASE.plusMinutes(90), "EXPIRED"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Reactivar una reserva cancelada sobre un turno ya ocupado falla")
    void reactivarUnaCanceladaSobreUnTurnoOcupadoFalla() {
        UUID cancelada = datos.reserva(cancha1, jugadorA, BASE, BASE.plusMinutes(90), "CANCELLED");
        datos.reserva(cancha1, jugadorB, BASE, BASE.plusMinutes(90), "CONFIRMED");

        assertThatThrownBy(() -> jdbc.update("UPDATE bookings SET status = 'CONFIRMED' WHERE id = ?", cancelada))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(EXCLUSION_VIOLADA));
    }

    @Test
    @DisplayName("Diez pedidos simultáneos por el mismo turno dejan una sola reserva")
    void pedidosSimultaneosDejanUnaSolaReserva() throws Exception {
        int pedidos = 10;
        List<UUID> jugadores = new ArrayList<>();
        for (int i = 0; i < pedidos; i++) {
            jugadores.add(datos.usuario("uid-simultaneo-" + i));
        }

        CountDownLatch largada = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(pedidos);
        try {
            List<Future<Boolean>> resultados = new ArrayList<>();
            for (UUID jugador : jugadores) {
                Callable<Boolean> pedido = () -> {
                    largada.await();
                    try {
                        datos.reserva(cancha1, jugador, BASE, BASE.plusMinutes(90), "HOLD");
                        return true;
                    } catch (DataIntegrityViolationException e) {
                        assertThat(DatosDePrueba.sqlState(e)).isEqualTo(EXCLUSION_VIOLADA);
                        return false;
                    }
                };
                resultados.add(hilos.submit(pedido));
            }
            largada.countDown();

            int aceptados = 0;
            for (Future<Boolean> resultado : resultados) {
                if (resultado.get(30, TimeUnit.SECONDS)) {
                    aceptados++;
                }
            }
            assertThat(aceptados).isEqualTo(1);
            assertThat(contarReservas()).isEqualTo(1);
        } finally {
            hilos.shutdownNow();
        }
    }

    private int contarReservas() {
        return jdbc.queryForObject("SELECT count(*) FROM bookings", Integer.class);
    }
}
