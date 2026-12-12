package com.tenisreserve.club;

import static com.tenisreserve.club.PanelService.instante;
import static com.tenisreserve.club.PanelService.utc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tenisreserve.club.AccesoDeAdmin.Admin;
import com.tenisreserve.reservas.PuntajeDeAsistencia;
import com.tenisreserve.reservas.PuntajeDeAsistencia.Hecho;

/**
 * Ingreso al club con QR (Fase 6). El pase de cada jugador lleva solo un token al azar que genera
 * el servidor (no se puede adivinar ni armar) y un código corto para cargar a mano sin conexión;
 * ninguno tiene datos personales. Del token se guarda solo su SHA-256: como no se puede volver a
 * mostrar, cada vez que el jugador pide el pase se le da un token nuevo y el anterior deja de
 * servir. El código corto se busca solo dentro del club del admin que registra el ingreso. Vale desde 30 minutos antes hasta 15 después del inicio y sirve
 * una sola vez. Solo un admin del club de la cancha puede registrar el ingreso.
 */
@Service
public class CheckinService {

    static final String PREFIJO = "TR1.";
    /** Sin letras ni números que se confunden (0/O, 1/I/L). */
    private static final char[] ALFABETO = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
    private static final int LARGO_CODIGO = 6;

    public record Pase(UUID bookingId, String qr, String shortCode, Instant validFrom, Instant validUntil,
            Instant usedAt) {
    }

    public record Ingreso(UUID bookingId, String courtName, Instant startAt, String playerName, String method,
            Instant checkedInAt) {
    }

    private record Reserva(UUID id, String status, Instant startAt) {
    }

    private record PaseGuardado(UUID bookingId, UUID userId, String status, Instant startAt, String courtName,
            String playerName, Instant usedAt) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final PuntajeDeAsistencia puntaje;
    private final Duration antes;
    private final Duration despues;
    private final SecureRandom azar = new SecureRandom();

    public CheckinService(JdbcClient jdbc, Clock reloj, PuntajeDeAsistencia puntaje,
            @Value("${app.checkin.desde-antes:30m}") Duration antes,
            @Value("${app.checkin.hasta-despues:15m}") Duration despues) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.puntaje = puntaje;
        this.antes = antes;
        this.despues = despues;
    }

    /**
     * El pase del jugador para una reserva confirmada en la que juega. Si ya lo tenía, conserva el
     * código corto y recibe un QR nuevo (el anterior deja de servir).
     */
    @Transactional
    public Pase pase(String uid, UUID reservaId) {
        UUID usuario = jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL")
                .param("uid", uid).query(UUID.class).optional()
                .orElseThrow(() -> ErrorDeClub.noEncontrado("esa reserva"));
        Reserva r = jdbc.sql("""
                SELECT b.id, b.status, b.start_at FROM bookings b
                JOIN booking_players bp ON bp.booking_id = b.id AND bp.user_id = :u
                WHERE b.id = :id
                """).param("u", usuario).param("id", reservaId)
                .query((rs, n) -> new Reserva(rs.getObject(1, UUID.class), rs.getString(2), instante(rs, "start_at")))
                .optional().orElseThrow(() -> ErrorDeClub.noEncontrado("esa reserva"));
        if (!"CONFIRMED".equals(r.status())) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "RESERVA_NO_CONFIRMADA",
                    "El pase de ingreso aparece cuando la reserva está confirmada.");
        }
        for (int intento = 0; intento < 5; intento++) {
            String token = nuevoToken();
            String hash = hash(token);
            int rotados = jdbc.sql("""
                    UPDATE checkin_passes SET token_hash = :h WHERE booking_id = :b AND user_id = :u
                    """).param("h", hash).param("b", reservaId).param("u", usuario).update();
            if (rotados == 0) {
                jdbc.sql("""
                        INSERT INTO checkin_passes (booking_id, user_id, token_hash, short_code) VALUES (:b, :u, :h, :c)
                        ON CONFLICT DO NOTHING
                        """).param("b", reservaId).param("u", usuario).param("h", hash).param("c", nuevoCodigo())
                        .update();
            }
            var pase = jdbc.sql("""
                    SELECT short_code, used_at FROM checkin_passes
                    WHERE booking_id = :b AND user_id = :u AND token_hash = :h
                    """).param("b", reservaId).param("u", usuario).param("h", hash)
                    .query((rs, n) -> new Pase(reservaId, token, rs.getString(1), r.startAt().minus(antes),
                            r.startAt().plus(despues), instante(rs, "used_at")))
                    .optional();
            if (pase.isPresent()) {
                return pase.get();
            }
            // El código corto chocó con otro pase, u otro pedido creó el pase a la vez (muy raro):
            // se prueba de nuevo.
        }
        throw new IllegalStateException("No se pudo generar un código de ingreso");
    }

    /**
     * El encargado escanea el QR o tipea el código corto. Otro club, código desconocido: 404.
     * Repetido o fuera de horario: 409 con el motivo.
     */
    @Transactional
    public Ingreso registrar(Admin admin, String codigo) {
        Instant ahora = reloj.instant();
        String limpio = codigo == null ? "" : codigo.strip();
        boolean esQr = limpio.startsWith(PREFIJO);
        String corto = limpio.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (!esQr && corto.length() != LARGO_CODIGO) {
            throw invalido();
        }
        PaseGuardado p = jdbc.sql("""
                SELECT p.booking_id, p.user_id, b.status, b.start_at, co.name AS court_name, u.name AS player_name,
                       p.used_at
                FROM checkin_passes p
                JOIN bookings b ON b.id = p.booking_id
                JOIN courts co ON co.id = b.court_id
                JOIN users u ON u.id = p.user_id
                WHERE co.club_id = :club AND %s = :codigo
                FOR UPDATE OF p
                """.formatted(esQr ? "p.token_hash" : "p.short_code")).param("club", admin.clubId())
                .param("codigo", esQr ? hash(limpio) : corto)
                .query((rs, n) -> new PaseGuardado(rs.getObject("booking_id", UUID.class),
                        rs.getObject("user_id", UUID.class), rs.getString("status"), instante(rs, "start_at"),
                        rs.getString("court_name"), rs.getString("player_name"), instante(rs, "used_at")))
                .optional().orElseThrow(CheckinService::invalido);
        if (p.usedAt() != null) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "CODIGO_USADO", "Este pase ya se usó para entrar.");
        }
        if (!"CONFIRMED".equals(p.status())) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "RESERVA_NO_ACTIVA", "Esta reserva ya no está activa.");
        }
        if (ahora.isBefore(p.startAt().minus(antes))) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "TODAVIA_NO",
                    "El ingreso se habilita " + antes.toMinutes() + " minutos antes del turno.");
        }
        if (ahora.isAfter(p.startAt().plus(despues))) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "CODIGO_VENCIDO",
                    "Este pase venció: servía hasta " + despues.toMinutes() + " minutos después del inicio.");
        }
        String metodo = esQr ? "QR" : "CODE";
        jdbc.sql("UPDATE checkin_passes SET used_at = :ahora WHERE booking_id = :b AND user_id = :u")
                .param("ahora", utc(ahora)).param("b", p.bookingId()).param("u", p.userId()).update();
        jdbc.sql("""
                INSERT INTO checkins (booking_id, user_id, checked_in_at, method, registered_by)
                VALUES (:b, :u, :ahora, :metodo, :admin) ON CONFLICT DO NOTHING
                """).param("b", p.bookingId()).param("u", p.userId()).param("ahora", utc(ahora))
                .param("metodo", metodo).param("admin", admin.id()).update();
        jdbc.sql("UPDATE booking_players SET checked_in = true WHERE booking_id = :b AND user_id = :u")
                .param("b", p.bookingId()).param("u", p.userId()).update();
        puntaje.registrar(p.userId(), p.bookingId(), Hecho.CHECK_IN);
        return new Ingreso(p.bookingId(), p.courtName(), p.startAt(), p.playerName(), metodo, ahora);
    }

    private static ErrorDeClub invalido() {
        return new ErrorDeClub(HttpStatus.NOT_FOUND, "CODIGO_INVALIDO", "Ese código no corresponde a ninguna reserva del club.");
    }

    /** SHA-256 del token en hex: es lo único que se guarda. */
    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String nuevoToken() {
        byte[] bytes = new byte[32];
        azar.nextBytes(bytes);
        return PREFIJO + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String nuevoCodigo() {
        char[] c = new char[LARGO_CODIGO];
        for (int i = 0; i < c.length; i++) {
            c[i] = ALFABETO[azar.nextInt(ALFABETO.length)];
        }
        return new String(c);
    }
}
