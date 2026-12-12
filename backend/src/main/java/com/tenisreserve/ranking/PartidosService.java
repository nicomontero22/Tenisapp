package com.tenisreserve.ranking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fase 7: resultados de partidos y ELO. Uno de los dos jugadores de una reserva jugada carga el
 * resultado; el rival lo confirma o lo rechaza. El ELO se calcula solo acá, solo al confirmar, y con
 * un tope de partidos rankeados por semana entre los mismos dos jugadores.
 */
@Service
public class PartidosService {

    /** Una fila del ranking de un club. Sin id ni email: solo lo que se muestra. */
    public record Puesto(int position, String name, int elo, int matches) {
    }

    /** Un cambio de ELO del historial del jugador. */
    public record Movimiento(UUID matchId, Instant at, int eloBefore, int eloAfter) {
    }

    public record MiElo(int elo, List<Movimiento> history) {
    }

    private record ReservaJugada(UUID id, UUID owner, String status, Instant endAt, UUID partner) {
    }

    private record Fila(UUID id, UUID playerA, UUID playerB, UUID winner, String status) {
    }

    private static final Logger log = LoggerFactory.getLogger(PartidosService.class);

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final StringRedisTemplate redis;
    private final int k;
    private final int topeSemanal;
    private final Duration plazoParaCargar;
    private final int cargasPorHora;

    public PartidosService(JdbcClient jdbc, Clock reloj, StringRedisTemplate redis,
            @Value("${app.ranking.k:32}") int k,
            @Value("${app.ranking.partidos-rankeados-por-semana:2}") int topeSemanal,
            @Value("${app.ranking.plazo-para-cargar:7d}") Duration plazoParaCargar,
            @Value("${app.ranking.cargas-por-hora:20}") int cargasPorHora) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.redis = redis;
        this.k = k;
        this.topeSemanal = topeSemanal;
        this.plazoParaCargar = plazoParaCargar;
        this.cargasPorHora = cargasPorHora;
    }

    /**
     * Carga el resultado de una reserva jugada. Si la reserva se pagó dividida, el rival es quien pagó
     * la otra mitad; si no, se indica con el email de su cuenta.
     */
    @Transactional
    public Partido reportar(String uid, UUID reservaId, String emailRival, boolean gane, String marcador) {
        contarCarga(uid);
        UUID yo = usuario(uid);
        ReservaJugada reserva = jdbc.sql("""
                SELECT b.id, b.user_id, b.status, b.end_at,
                       (SELECT ps.holder_user_id FROM payment_shares ps
                        WHERE ps.booking_id = b.id AND ps.position = 2) AS partner
                FROM bookings b WHERE b.id = :id FOR UPDATE OF b
                """).param("id", reservaId)
                .query((rs, n) -> new ReservaJugada(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getString("status"), instante(rs, "end_at"), rs.getObject("partner", UUID.class)))
                .optional().orElseThrow(ErrorDePartido::reservaNoEncontrada);
        boolean soyDueno = yo.equals(reserva.owner());
        boolean soyCompanero = yo.equals(reserva.partner());
        if (!soyDueno && !soyCompanero) {
            throw ErrorDePartido.reservaNoEncontrada();
        }
        if (!"CONFIRMED".equals(reserva.status())) {
            throw new ErrorDePartido(HttpStatus.CONFLICT, "RESERVA_NO_JUGADA",
                    "Solo se puede cargar el resultado de una reserva confirmada.");
        }
        Instant ahora = reloj.instant();
        if (reserva.endAt().isAfter(ahora)) {
            throw new ErrorDePartido(HttpStatus.CONFLICT, "PARTIDO_NO_TERMINADO",
                    "Podés cargar el resultado cuando termine el turno.");
        }
        if (reserva.endAt().plus(plazoParaCargar).isBefore(ahora)) {
            throw new ErrorDePartido(HttpStatus.CONFLICT, "PLAZO_VENCIDO",
                    "Pasó el plazo para cargar el resultado de este partido.");
        }

        UUID rival = rival(yo, reserva, emailRival);
        boolean yaHay = jdbc.sql("SELECT count(*) FROM matches WHERE booking_id = :b AND status <> 'REJECTED'")
                .param("b", reservaId).query(Integer.class).single() > 0;
        if (yaHay) {
            throw resultadoYaCargado();
        }
        UUID partido;
        try {
            partido = jdbc.sql("""
                    INSERT INTO matches (booking_id, player_a_id, player_b_id, winner_id, score, reported_by)
                    VALUES (:b, :a, :r, :w, :s, :a) RETURNING id
                    """).param("b", reservaId).param("a", yo).param("r", rival).param("w", gane ? yo : rival)
                    .param("s", marcador == null || marcador.isBlank() ? null : marcador.trim())
                    .query(UUID.class).single();
        } catch (DuplicateKeyException e) {
            throw resultadoYaCargado();
        }
        return ver(yo, partido);
    }

    /** El rival confirma: recién ahí se mueve el ELO (si la pareja no llegó al tope semanal). */
    @Transactional
    public Partido confirmar(String uid, UUID partidoId) {
        UUID yo = usuario(uid);
        Fila fila = pendienteDelRival(yo, partidoId);
        // Bloquea a los dos jugadores siempre en el mismo orden: dos confirmaciones de la misma pareja
        // van de a una (el tope semanal no se pasa) y no hay abrazo mortal. (Este orden es el de Java;
        // el de PostgreSQL para uuid es otro, por eso la consulta del tope compara con LEAST/GREATEST.)
        UUID primero = fila.playerA().compareTo(fila.playerB()) < 0 ? fila.playerA() : fila.playerB();
        UUID segundo = primero.equals(fila.playerA()) ? fila.playerB() : fila.playerA();
        int eloPrimero = bloquearElo(primero);
        int eloSegundo = bloquearElo(segundo);

        Instant ahora = reloj.instant();
        int rankeadosEstaSemana = jdbc.sql("""
                SELECT count(*) FROM matches
                WHERE status = 'CONFIRMED' AND ranked
                  AND LEAST(player_a_id, player_b_id) = LEAST(CAST(:x AS uuid), CAST(:y AS uuid))
                  AND GREATEST(player_a_id, player_b_id) = GREATEST(CAST(:x AS uuid), CAST(:y AS uuid))
                  AND confirmed_at > :desde
                """).param("x", primero).param("y", segundo).param("desde", utc(ahora.minus(Duration.ofDays(7))))
                .query(Integer.class).single();
        boolean rankeado = rankeadosEstaSemana < topeSemanal;

        if (rankeado) {
            UUID ganador = fila.winner();
            UUID perdedor = ganador.equals(fila.playerA()) ? fila.playerB() : fila.playerA();
            int eloGanador = ganador.equals(primero) ? eloPrimero : eloSegundo;
            int eloPerdedor = perdedor.equals(primero) ? eloPrimero : eloSegundo;
            Elo.Resultado nuevo = Elo.calcular(eloGanador, eloPerdedor, k);
            moverElo(ganador, partidoId, eloGanador, nuevo.ganador(), ahora);
            moverElo(perdedor, partidoId, eloPerdedor, nuevo.perdedor(), ahora);
        }
        jdbc.sql("""
                UPDATE matches SET status = 'CONFIRMED', confirmed_by_rival = true, confirmed_at = :t, ranked = :r
                WHERE id = :id
                """).param("t", utc(ahora)).param("r", rankeado).param("id", partidoId).update();
        return ver(yo, partidoId);
    }

    /** El rival no está de acuerdo: el resultado no cuenta y se puede volver a cargar. */
    @Transactional
    public Partido rechazar(String uid, UUID partidoId) {
        UUID yo = usuario(uid);
        pendienteDelRival(yo, partidoId);
        jdbc.sql("UPDATE matches SET status = 'REJECTED', rejected_at = :t WHERE id = :id")
                .param("t", utc(reloj.instant())).param("id", partidoId).update();
        return ver(yo, partidoId);
    }

    @Transactional(readOnly = true)
    public List<Partido> mios(String uid) {
        UUID yo = usuario(uid);
        return jdbc.sql(CONSULTA + " ORDER BY b.start_at DESC, m.created_at DESC LIMIT 50")
                .param("yo", yo).param("id", null).query(PartidosService::partido).list();
    }

    @Transactional(readOnly = true)
    public MiElo miElo(String uid) {
        UUID yo = usuario(uid);
        int elo = jdbc.sql("SELECT elo FROM users WHERE id = :u").param("u", yo).query(Integer.class).single();
        List<Movimiento> historial = jdbc.sql("""
                SELECT match_id, created_at, elo_before, elo_after FROM rating_history
                WHERE user_id = :u ORDER BY created_at DESC LIMIT 100
                """).param("u", yo)
                .query((rs, n) -> new Movimiento(rs.getObject("match_id", UUID.class), instante(rs, "created_at"),
                        rs.getInt("elo_before"), rs.getInt("elo_after")))
                .list();
        return new MiElo(elo, historial);
    }

    /** Ranking del club: quienes jugaron ahí al menos un partido rankeado, por ELO. */
    @Transactional(readOnly = true)
    public List<Puesto> ranking(UUID clubId) {
        boolean existe = jdbc.sql("SELECT count(*) FROM clubs WHERE id = :c").param("c", clubId)
                .query(Integer.class).single() > 0;
        if (!existe) {
            throw new ErrorDePartido(HttpStatus.NOT_FOUND, "CLUB_NO_ENCONTRADO", "No encontramos ese club.");
        }
        List<Object[]> filas = jdbc.sql("""
                WITH jugados AS (
                    SELECT unnest(ARRAY[m.player_a_id, m.player_b_id]) AS user_id
                    FROM matches m
                    JOIN bookings b ON b.id = m.booking_id
                    JOIN courts c ON c.id = b.court_id
                    WHERE c.club_id = :c AND m.status = 'CONFIRMED' AND m.ranked
                )
                SELECT u.name, u.elo, count(*) AS partidos
                FROM jugados j JOIN users u ON u.id = j.user_id
                WHERE u.deleted_at IS NULL
                GROUP BY u.id, u.name, u.elo
                ORDER BY u.elo DESC, u.name, u.id
                LIMIT 100
                """).param("c", clubId)
                .query((rs, n) -> new Object[] {rs.getString("name"), rs.getInt("elo"), rs.getInt("partidos")})
                .list();
        java.util.ArrayList<Puesto> puestos = new java.util.ArrayList<>(filas.size());
        for (int i = 0; i < filas.size(); i++) {
            Object[] f = filas.get(i);
            puestos.add(new Puesto(i + 1, (String) f[0], (Integer) f[1], (Integer) f[2]));
        }
        return puestos;
    }

    // ---------- piezas ----------

    /**
     * Límite de cargas de resultado por usuario y por hora (en Redis): la búsqueda del rival por
     * email no sirve para averiguar en masa quién tiene cuenta. Si Redis no responde se deja pasar.
     */
    private void contarCarga(String uid) {
        String clave = "rl:resultados:" + uid + ":" + reloj.instant().getEpochSecond() / 3600;
        Long cuenta = null;
        try {
            cuenta = redis.opsForValue().increment(clave);
            redis.expire(clave, Duration.ofMinutes(65));
        } catch (RuntimeException e) {
            log.warn("No se pudo contar la carga de resultado en Redis; se deja pasar: {}", e.getMessage());
        }
        if (cuenta != null && cuenta > cargasPorHora) {
            throw new ErrorDePartido(HttpStatus.TOO_MANY_REQUESTS, "DEMASIADOS_INTENTOS",
                    "Cargaste muchos resultados seguidos. Esperá un rato y probá de nuevo.");
        }
    }

    private UUID rival(UUID yo, ReservaJugada reserva, String emailRival) {
        if (reserva.partner() != null) {
            UUID rival = yo.equals(reserva.owner()) ? reserva.partner() : reserva.owner();
            if (emailRival != null && !emailRival.isBlank()) {
                boolean coincide = jdbc.sql("SELECT lower(email) = lower(:e) FROM users WHERE id = :u")
                        .param("e", emailRival.trim()).param("u", rival).query(Boolean.class).single();
                if (!coincide) {
                    throw new ErrorDePartido(HttpStatus.BAD_REQUEST, "RIVAL_NO_COINCIDE",
                            "En esta reserva tu rival es quien pagó la otra mitad.");
                }
            }
            return rival;
        }
        if (emailRival == null || emailRival.isBlank()) {
            throw new ErrorDePartido(HttpStatus.BAD_REQUEST, "FALTA_RIVAL", "Indicá el email de tu rival.");
        }
        UUID rival = jdbc.sql("SELECT id FROM users WHERE lower(email) = lower(:e) AND deleted_at IS NULL")
                .param("e", emailRival.trim()).query(UUID.class).optional()
                .orElseThrow(() -> new ErrorDePartido(HttpStatus.UNPROCESSABLE_CONTENT, "RIVAL_NO_ENCONTRADO",
                        "Tu rival tiene que tener cuenta en TenisReserve con ese email."));
        if (rival.equals(yo)) {
            throw new ErrorDePartido(HttpStatus.BAD_REQUEST, "RIVAL_INVALIDO", "No podés jugar contra vos mismo.");
        }
        return rival;
    }

    /** El partido pendiente que le toca resolver a {@code yo} como rival, bloqueado. */
    private Fila pendienteDelRival(UUID yo, UUID partidoId) {
        Fila fila = jdbc.sql("""
                SELECT id, player_a_id, player_b_id, winner_id, status FROM matches WHERE id = :id FOR UPDATE
                """).param("id", partidoId)
                .query((rs, n) -> new Fila(rs.getObject("id", UUID.class), rs.getObject("player_a_id", UUID.class),
                        rs.getObject("player_b_id", UUID.class), rs.getObject("winner_id", UUID.class),
                        rs.getString("status")))
                .optional().orElseThrow(ErrorDePartido::partidoNoEncontrado);
        if (yo.equals(fila.playerA())) {
            throw new ErrorDePartido(HttpStatus.FORBIDDEN, "LO_CONFIRMA_EL_RIVAL",
                    "El resultado lo tiene que confirmar tu rival.");
        }
        if (!yo.equals(fila.playerB())) {
            throw ErrorDePartido.partidoNoEncontrado();
        }
        if (!"PENDING".equals(fila.status())) {
            throw new ErrorDePartido(HttpStatus.CONFLICT, "PARTIDO_YA_RESUELTO", "Ese resultado ya está resuelto.");
        }
        return fila;
    }

    private int bloquearElo(UUID usuario) {
        return jdbc.sql("SELECT elo FROM users WHERE id = :u FOR UPDATE").param("u", usuario)
                .query(Integer.class).single();
    }

    private void moverElo(UUID usuario, UUID partido, int antes, int despues, Instant cuando) {
        jdbc.sql("UPDATE users SET elo = :e, updated_at = now() WHERE id = :u")
                .param("e", despues).param("u", usuario).update();
        jdbc.sql("""
                INSERT INTO rating_history (user_id, match_id, elo_before, elo_after, created_at)
                VALUES (:u, :m, :a, :d, :t)
                """).param("u", usuario).param("m", partido).param("a", antes).param("d", despues)
                .param("t", utc(cuando)).update();
    }

    private UUID usuario(String uid) {
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid AND deleted_at IS NULL")
                .param("uid", uid).query(UUID.class).optional()
                .orElseThrow(() -> new ErrorDePartido(HttpStatus.FORBIDDEN, "CUENTA_NO_DISPONIBLE",
                        "Tu cuenta no está disponible."));
    }

    private Partido ver(UUID yo, UUID partidoId) {
        return jdbc.sql(CONSULTA).param("yo", yo).param("id", partidoId).query(PartidosService::partido).single();
    }

    private static final String CONSULTA = """
            SELECT m.id, m.booking_id, b.start_at, cl.name AS club_name, r.name AS rival_name,
                   (m.winner_id = :yo) AS won, m.score, m.status, m.ranked,
                   (m.reported_by = :yo) AS reported_by_me,
                   (m.status = 'PENDING' AND m.player_b_id = :yo) AS waiting_for_me,
                   (h.elo_after - h.elo_before) AS elo_change
            FROM matches m
            JOIN bookings b ON b.id = m.booking_id
            JOIN courts co ON co.id = b.court_id
            JOIN clubs cl ON cl.id = co.club_id
            JOIN users r ON r.id = CASE WHEN m.player_a_id = :yo THEN m.player_b_id ELSE m.player_a_id END
            LEFT JOIN rating_history h ON h.match_id = m.id AND h.user_id = :yo
            WHERE (m.player_a_id = :yo OR m.player_b_id = :yo)
              AND (CAST(:id AS uuid) IS NULL OR m.id = CAST(:id AS uuid))
            """;

    private static Partido partido(ResultSet rs, int n) throws SQLException {
        Object cambio = rs.getObject("elo_change");
        return new Partido(rs.getObject("id", UUID.class), rs.getObject("booking_id", UUID.class),
                instante(rs, "start_at"), rs.getString("club_name"), rs.getString("rival_name"),
                rs.getBoolean("won"), rs.getString("score"), rs.getString("status"), rs.getBoolean("ranked"),
                rs.getBoolean("reported_by_me"), rs.getBoolean("waiting_for_me"),
                cambio == null ? null : ((Number) cambio).intValue());
    }

    private static ErrorDePartido resultadoYaCargado() {
        return new ErrorDePartido(HttpStatus.CONFLICT, "RESULTADO_YA_CARGADO",
                "El resultado de este partido ya está cargado.");
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }

    private static Instant instante(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }
}
