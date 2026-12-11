package com.tenisreserve.cuenta;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Borra una cuenta (Ley 25.326, derecho de supresión). La fila de users se anonimiza en vez de borrarse:
 * así las reservas y pagos que la ley contable pide guardar siguen cerrando, pero sin nombre, email ni
 * teléfono. Lo que solo sirve para avisarle al jugador (dispositivos, bandeja de avisos) se borra.
 */
@Service
public class BorradoDeCuenta {

    /** Tablas con datos que solo le sirven al jugador; se borran si existen en este esquema. */
    private static final List<String> TABLAS_PERSONALES = List.of("push_devices", "notifications");

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final CuentasDeFirebase firebase;

    public BorradoDeCuenta(JdbcClient jdbc, Clock reloj, CuentasDeFirebase firebase) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.firebase = firebase;
    }

    /**
     * Anonimiza la cuenta del uid y devuelve su id interno. El usuario de Firebase se borra al final, dentro
     * de la misma transacción: si Firebase falla, la base vuelve atrás y el jugador puede reintentar.
     */
    @Transactional
    public UUID borrar(String firebaseUid) {
        UUID id = jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL FOR UPDATE")
                .param("uid", firebaseUid)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new ErrorDeCuenta(HttpStatus.NOT_FOUND, "CUENTA_NO_ENCONTRADA",
                        "No encontramos tu cuenta."));

        boolean tieneReservasProximas = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM bookings b
                    WHERE b.status IN ('HOLD', 'CONFIRMED') AND b.end_at > :ahora
                      AND (b.user_id = :id
                           OR EXISTS (SELECT 1 FROM booking_players p WHERE p.booking_id = b.id AND p.user_id = :id))
                )
                """)
                .param("id", id)
                .param("ahora", java.sql.Timestamp.from(reloj.instant()))
                .query(Boolean.class)
                .single();
        if (tieneReservasProximas) {
            throw new ErrorDeCuenta(HttpStatus.CONFLICT, "TIENE_RESERVAS_PROXIMAS",
                    "Tenés reservas por jugar. Cancelalas o esperá a que pasen para borrar tu cuenta.");
        }

        jdbc.sql("UPDATE waitlist_entries SET status = 'LEFT' WHERE user_id = :id AND status IN ('WAITING', 'OFFERED')")
                .param("id", id)
                .update();
        jdbc.sql("DELETE FROM club_admins WHERE user_id = :id").param("id", id).update();
        for (String tabla : TABLAS_PERSONALES) {
            if (existe(tabla)) {
                // El nombre sale de la lista fija de arriba, nunca del pedido.
                jdbc.sql("DELETE FROM " + tabla + " WHERE user_id = :id").param("id", id).update();
            }
        }
        jdbc.sql("""
                UPDATE users SET
                    deleted_uid_hash = encode(sha256(convert_to(firebase_uid, 'UTF8')), 'hex'),
                    firebase_uid = 'borrado:' || id,
                    name = 'Jugador eliminado',
                    email = id || '@borrado.invalid',
                    phone = NULL,
                    phone_verified = false,
                    skill_level = NULL,
                    role = 'PLAYER',
                    terms_version = NULL,
                    terms_accepted_at = NULL,
                    deleted_at = now(),
                    updated_at = now()
                WHERE id = :id
                """)
                .param("id", id)
                .update();
        firebase.borrar(firebaseUid, id);
        return id;
    }

    private boolean existe(String tabla) {
        return jdbc.sql("SELECT to_regclass(:tabla) IS NOT NULL")
                .param("tabla", "public." + tabla)
                .query(Boolean.class)
                .single();
    }
}
