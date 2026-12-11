package com.tenisreserve.basededatos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tenisreserve.PruebaIntegracion;

@DisplayName("Fase 0 - Migraciones de Flyway sobre PostgreSQL real")
class MigracionesTest extends PruebaIntegracion {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    @DisplayName("Flyway aplica la V1 con éxito")
    void flywayAplicaLaV1ConExito() {
        List<Map<String, Object>> historial = jdbc.queryForList(
                "SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");

        assertThat(historial).isNotEmpty();
        assertThat(historial.getFirst().get("version")).isEqualTo("1");
        assertThat(historial).allSatisfy(fila -> assertThat(fila.get("success")).isEqualTo(true));
    }

    @Test
    @DisplayName("La base es PostgreSQL real, no una base en memoria")
    void laBaseEsPostgresqlReal() {
        String version = jdbc.queryForObject("SELECT version()", String.class);
        assertThat(version).startsWith("PostgreSQL 17");
    }

    @Test
    @DisplayName("Existen todas las tablas del modelo")
    void existenTodasLasTablasDelModelo() {
        List<String> tablas = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String.class);

        assertThat(tablas).contains(
                "users", "clubs", "club_admins", "courts", "price_rules", "court_blocks", "bookings",
                "booking_players", "payments", "waitlist_entries", "checkins", "matches", "rating_history");
    }

    @Test
    @DisplayName("Los ids son UUID y las fechas de reservas son timestamptz (UTC)")
    void idsUuidYFechasConZonaHoraria() {
        List<String> tablasConId = List.of("users", "clubs", "courts", "price_rules", "court_blocks",
                "bookings", "payments", "waitlist_entries", "matches");
        for (String tabla : tablasConId) {
            String tipo = jdbc.queryForObject(
                    "SELECT data_type FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ? AND column_name = 'id'",
                    String.class, tabla);
            assertThat(tipo).as("tipo de %s.id", tabla).isEqualTo("uuid");
        }

        List<String> tiposFecha = jdbc.queryForList("""
                SELECT data_type FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'bookings'
                  AND column_name IN ('start_at', 'end_at', 'hold_expires_at')
                """, String.class);
        assertThat(tiposFecha).hasSize(3).containsOnly("timestamp with time zone");
    }

    @Test
    @DisplayName("Existen la exclusión anti doble reserva y los únicos de mp_payment_id y firebase_uid")
    void existenLasRestriccionesClave() {
        Integer exclusion = jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'bookings_no_overlap' AND contype = 'x'",
                Integer.class);
        assertThat(exclusion).isEqualTo(1);

        List<String> columnasUnicas = jdbc.queryForList("""
                SELECT tc.table_name || '.' || kcu.column_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
                WHERE tc.table_schema = 'public' AND tc.constraint_type = 'UNIQUE'
                """, String.class);
        assertThat(columnasUnicas).contains("payments.mp_payment_id", "users.firebase_uid");
    }
}
