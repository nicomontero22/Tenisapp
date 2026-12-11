package com.tenisreserve.usuario;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsuarioService {

    private static final String COLUMNAS = """
            id, firebase_uid, name, email, phone, phone_verified, role, skill_level, elo, attendance_score
            """;

    private final JdbcClient jdbc;

    public UsuarioService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Devuelve el usuario del token; si es su primer login, lo crea como jugador. Si ese uid borró su cuenta,
     * solo un login posterior al borrado (auth_time) puede empezar una cuenta nueva: un token viejo que
     * sigue vivo en otro dispositivo no la recrea.
     */
    public Usuario obtenerOCrear(String firebaseUid, String email, String nombre, Instant ingreso) {
        Optional<Usuario> existente = buscar(firebaseUid);
        if (existente.isPresent()) {
            return existente.get();
        }
        Timestamp borrada = jdbc.sql("""
                SELECT deleted_at FROM users
                WHERE deleted_uid_hash = encode(sha256(convert_to(:uid, 'UTF8')), 'hex')
                ORDER BY deleted_at DESC LIMIT 1
                """)
                .param("uid", firebaseUid)
                .query(Timestamp.class)
                .optional()
                .orElse(null);
        if (borrada != null && (ingreso == null || !ingreso.isAfter(borrada.toInstant()))) {
            throw new DisabledException("La cuenta se borró; hay que volver a entrar");
        }
        try {
            jdbc.sql("""
                    INSERT INTO users (firebase_uid, name, email) VALUES (:uid, :name, :email)
                    ON CONFLICT (firebase_uid) DO NOTHING
                    """)
                    .param("uid", firebaseUid)
                    .param("name", nombreInicial(nombre, email))
                    .param("email", email.trim())
                    .update();
        } catch (DuplicateKeyException e) {
            // El email ya pertenece a otra cuenta de Firebase.
            throw new DisabledException("El email ya está asociado a otra cuenta");
        }
        return buscar(firebaseUid).orElseThrow(() -> new DisabledException("Cuenta no disponible"));
    }

    public Optional<Usuario> buscar(String firebaseUid) {
        return jdbc.sql("SELECT " + COLUMNAS + " FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL")
                .param("uid", firebaseUid)
                .query(Usuario.class)
                .optional();
    }

    @Transactional
    public Usuario actualizarPerfil(String firebaseUid, String nombre, String telefono, NivelDeJuego nivel) {
        jdbc.sql("""
                UPDATE users SET
                    name = :name,
                    phone_verified = CASE WHEN phone IS DISTINCT FROM :phone THEN false ELSE phone_verified END,
                    phone = :phone,
                    skill_level = :level,
                    updated_at = now()
                WHERE firebase_uid = :uid AND deleted_at IS NULL
                """)
                .param("name", nombre.trim())
                .param("phone", telefono.replace(" ", ""))
                .param("level", nivel.name())
                .param("uid", firebaseUid)
                .update();
        return buscar(firebaseUid).orElseThrow();
    }

    private static String nombreInicial(String nombre, String email) {
        String n = (nombre == null || nombre.isBlank()) ? email.substring(0, email.indexOf('@') > 0 ? email.indexOf('@') : email.length()) : nombre.trim();
        return n.length() > 120 ? n.substring(0, 120) : n;
    }
}
