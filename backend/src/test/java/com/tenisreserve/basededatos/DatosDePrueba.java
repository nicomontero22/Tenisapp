package com.tenisreserve.basededatos;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Ayudas para cargar filas mínimas con JdbcTemplate. Fechas fijas en UTC: nada depende del reloj real. */
final class DatosDePrueba {

    /** Lunes 1 de marzo de 2027, 13:00 UTC (10:00 en Argentina). */
    static final OffsetDateTime BASE = OffsetDateTime.of(2027, 3, 1, 13, 0, 0, 0, ZoneOffset.UTC);

    private final JdbcTemplate jdbc;

    DatosDePrueba(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Borra todo lo cargado por los tests (las tablas hijas caen por CASCADE). */
    void limpiar() {
        jdbc.execute("TRUNCATE users, clubs CASCADE");
    }

    UUID usuario(String firebaseUid) {
        return jdbc.queryForObject(
                "INSERT INTO users (firebase_uid, name, email) VALUES (?, ?, ?) RETURNING id",
                UUID.class, firebaseUid, "Jugador " + firebaseUid, firebaseUid + "@ejemplo.test");
    }

    UUID club() {
        return jdbc.queryForObject("INSERT INTO clubs (name) VALUES ('Club de prueba') RETURNING id", UUID.class);
    }

    UUID cancha(UUID clubId, String nombre) {
        return jdbc.queryForObject(
                "INSERT INTO courts (club_id, name, surface) VALUES (?, ?, 'CLAY') RETURNING id",
                UUID.class, clubId, nombre);
    }

    UUID reserva(UUID canchaId, UUID usuarioId, OffsetDateTime inicio, OffsetDateTime fin, String estado) {
        OffsetDateTime venceHold = "HOLD".equals(estado) ? BASE.minusDays(1).plusMinutes(10) : null;
        return reserva(canchaId, usuarioId, inicio, fin, estado, venceHold, new BigDecimal("15000.00"));
    }

    UUID reserva(UUID canchaId, UUID usuarioId, OffsetDateTime inicio, OffsetDateTime fin, String estado,
            OffsetDateTime venceHold, BigDecimal precio) {
        return jdbc.queryForObject("""
                INSERT INTO bookings (court_id, user_id, start_at, end_at, status, hold_expires_at, price)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, canchaId, usuarioId, inicio, fin, estado, venceHold, precio);
    }

    UUID pago(UUID reservaId, UUID usuarioId, String mpPaymentId) {
        return jdbc.queryForObject("""
                INSERT INTO payments (booking_id, user_id, mp_payment_id, status, amount)
                VALUES (?, ?, ?, 'APPROVED', 15000.00) RETURNING id
                """, UUID.class, reservaId, usuarioId, mpPaymentId);
    }

    /** SQLState de PostgreSQL de la causa SQL de una excepción (por ejemplo 23P01 = exclusión violada). */
    static String sqlState(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
