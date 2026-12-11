package com.tenisreserve.basededatos;

import static com.tenisreserve.basededatos.DatosDePrueba.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tenisreserve.PruebaIntegracion;

@DisplayName("Fase 0 - Restricciones de la base (checks y únicos)")
class RestriccionesTest extends PruebaIntegracion {

    private static final String CHECK_VIOLADO = "23514";
    private static final String UNICO_VIOLADO = "23505";

    @Autowired
    JdbcTemplate jdbc;

    DatosDePrueba datos;
    UUID jugador;
    UUID cancha;

    @BeforeEach
    void preparar() {
        datos = new DatosDePrueba(jdbc);
        datos.limpiar();
        jugador = datos.usuario("uid-jugador");
        cancha = datos.cancha(datos.club(), "Cancha 1");
    }

    // --- Reservas ---

    @Test
    @DisplayName("Un HOLD sin hold_expires_at se rechaza")
    void unHoldSinVencimientoSeRechaza() {
        assertThatThrownBy(() -> datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "HOLD",
                null, new BigDecimal("15000.00")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Una CONFIRMED sin hold_expires_at se acepta")
    void unaConfirmadaSinVencimientoSeAcepta() {
        assertThatCode(() -> datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED",
                null, new BigDecimal("15000.00")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Una reserva con fin igual al inicio se rechaza")
    void finIgualAlInicioSeRechaza() {
        assertThatThrownBy(() -> datos.reserva(cancha, jugador, BASE, BASE, "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Una reserva con fin anterior al inicio se rechaza")
    void finAnteriorAlInicioSeRechaza() {
        assertThatThrownBy(() -> datos.reserva(cancha, jugador, BASE, BASE.minusMinutes(60), "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Una reserva con precio negativo se rechaza")
    void precioNegativoSeRechaza() {
        assertThatThrownBy(() -> datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED",
                null, new BigDecimal("-0.01")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Una reserva con precio cero se acepta (monto en cero es válido)")
    void precioCeroSeAcepta() {
        assertThatCode(() -> datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED",
                null, BigDecimal.ZERO))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un estado de reserva fuera de la lista se rechaza")
    void estadoDesconocidoSeRechaza() {
        assertThatThrownBy(() -> datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "PAGADA",
                null, new BigDecimal("15000.00")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Un precio negativo en las reglas de precio se rechaza")
    void precioNegativoEnReglaDePrecioSeRechaza() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                VALUES (?, 1, '08:00', '12:00', 60, -100)
                """, cancha))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    // --- Pagos ---

    @Test
    @DisplayName("Un pago de Mercado Pago no se guarda dos veces (mp_payment_id único)")
    void unPagoDeMercadoPagoNoSeGuardaDosVeces() {
        UUID reserva = datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED");
        datos.pago(reserva, jugador, "MP-123456789");

        assertThatThrownBy(() -> datos.pago(reserva, jugador, "MP-123456789"))
                .isInstanceOf(DuplicateKeyException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(UNICO_VIOLADO));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Pagos distintos de Mercado Pago para la misma reserva se aceptan")
    void pagosDistintosParaLaMismaReservaSeAceptan() {
        UUID reserva = datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED");
        datos.pago(reserva, jugador, "MP-1");

        assertThatCode(() -> datos.pago(reserva, jugador, "MP-2")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un monto de pago negativo se rechaza")
    void montoDePagoNegativoSeRechaza() {
        UUID reserva = datos.reserva(cancha, jugador, BASE, BASE.plusMinutes(60), "CONFIRMED");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO payments (booking_id, user_id, mp_payment_id, status, amount)
                VALUES (?, ?, 'MP-NEG', 'APPROVED', -1)
                """, reserva, jugador))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    // --- Usuarios ---

    @Test
    @DisplayName("Dos usuarios con el mismo firebase_uid se rechazan")
    void firebaseUidRepetidoSeRechaza() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (firebase_uid, name, email) VALUES ('uid-jugador', 'Otro', 'otro@ejemplo.test')"))
                .isInstanceOf(DuplicateKeyException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(UNICO_VIOLADO));
    }

    @Test
    @DisplayName("El mismo email con otras mayúsculas se rechaza")
    void emailRepetidoSinImportarMayusculasSeRechaza() {
        jdbc.update("INSERT INTO users (firebase_uid, name, email) VALUES ('uid-a', 'A', 'nico@ejemplo.test')");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (firebase_uid, name, email) VALUES ('uid-b', 'B', 'Nico@Ejemplo.TEST')"))
                .isInstanceOf(DuplicateKeyException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(UNICO_VIOLADO));
    }

    @Test
    @DisplayName("Un rol que no existe se rechaza (el rol no lo inventa el cliente)")
    void rolInexistenteSeRechaza() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (firebase_uid, name, email, role) VALUES ('uid-x', 'X', 'x@ejemplo.test', 'SUPERADMIN')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(DatosDePrueba.sqlState(e)).isEqualTo(CHECK_VIOLADO));
    }

    @Test
    @DisplayName("Un usuario nuevo arranca como PLAYER")
    void usuarioNuevoArrancaComoJugador() {
        String rol = jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, jugador);
        assertThat(rol).isEqualTo("PLAYER");
    }
}
