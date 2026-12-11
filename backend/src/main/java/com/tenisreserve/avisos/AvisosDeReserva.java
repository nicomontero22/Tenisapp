package com.tenisreserve.avisos;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.tenisreserve.avisos.Avisos.Texto;
import com.tenisreserve.avisos.Avisos.Tipo;

/**
 * Los avisos de cada momento de una reserva, con el texto de la bandeja ya armado (club, cancha y
 * hora en el huso del club). Lo llaman reservas, pagos, la lista de espera y los recordatorios,
 * siempre dentro de su transacción.
 */
@Component
public class AvisosDeReserva {

    private static final Locale ES = Locale.forLanguageTag("es-AR");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES);

    /** Rutas de la app. Nada de datos personales: solo dónde mirar. */
    static final String LINK_MIS_RESERVAS = "/?ver=mis";
    static final String LINK_EN_ESPERA = "/?ver=espera";

    private final JdbcClient jdbc;
    private final Avisos avisos;

    public AvisosDeReserva(JdbcClient jdbc, Avisos avisos) {
        this.jdbc = jdbc;
        this.avisos = avisos;
    }

    record Turno(UUID id, String clubName, String courtName, String timezone, OffsetDateTime startAt) {

        String cuando(Instant ahora) {
            ZoneId zona = ZoneId.of(timezone);
            ZonedDateTime inicio = startAt.atZoneSameInstant(zona);
            long dias = Duration.between(ahora.atZone(zona).toLocalDate().atStartOfDay(zona),
                    inicio.toLocalDate().atStartOfDay(zona)).toDays();
            String dia = dias == 0 ? "hoy" : dias == 1 ? "mañana"
                    : inicio.getDayOfWeek().getDisplayName(TextStyle.FULL, ES) + " " + inicio.getDayOfMonth();
            return dia + " a las " + HORA.format(inicio);
        }

        String donde() {
            return courtName + " · " + clubName;
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmada(UUID reservaId, Instant ahora) {
        turno(reservaId).ifPresent(t -> {
            for (UUID jugador : jugadores(reservaId)) {
                avisos.avisar(jugador, Tipo.BOOKING_CONFIRMED, reservaId,
                        new Texto("¡Turno confirmado!", "Jugás " + t.cuando(ahora) + " en " + t.donde() + ".",
                                LINK_MIS_RESERVAS),
                        null, "CONFIRMED:" + reservaId + ":" + jugador);
            }
        });
    }

    /** Avisa a todos los que juegan, menos a quien canceló (ya lo sabe). Si canceló el club, avisa a todos. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelada(UUID reservaId, UUID quienCancelo, boolean porElClub, Instant ahora) {
        turno(reservaId).ifPresent(t -> {
            for (UUID jugador : jugadores(reservaId)) {
                if (jugador.equals(quienCancelo)) {
                    continue;
                }
                String cuerpo = porElClub
                        ? "El club canceló el turno de " + t.cuando(ahora) + " en " + t.donde() + ". Te devolvemos lo que pagaste."
                        : "Se canceló el turno de " + t.cuando(ahora) + " en " + t.donde() + ".";
                avisos.avisar(jugador, Tipo.BOOKING_CANCELLED, reservaId,
                        new Texto("Turno cancelado", cuerpo, LINK_MIS_RESERVAS), null,
                        "CANCELLED:" + reservaId + ":" + jugador);
            }
        });
    }

    /**
     * Un pago dividido en el que faltó la otra mitad: el turno se liberó y a quien pagó se le devuelve
     * lo suyo. Solo se avisa a quien había pagado.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void liberadaSinElOtroPago(UUID reservaId, Instant ahora) {
        List<UUID> pagaron = jdbc.sql("""
                SELECT DISTINCT paid_by FROM payment_shares WHERE booking_id = :b AND paid_by IS NOT NULL
                """).param("b", reservaId).query(UUID.class).list();
        if (pagaron.isEmpty()) {
            return;
        }
        turno(reservaId).ifPresent(t -> {
            for (UUID jugador : pagaron) {
                avisos.avisar(jugador, Tipo.BOOKING_RELEASED, reservaId,
                        new Texto("No llegó la otra mitad",
                                "Se liberó el turno de " + t.cuando(ahora) + ". Te devolvemos lo que pagaste.",
                                LINK_MIS_RESERVAS),
                        null, "RELEASED:" + reservaId + ":" + jugador);
            }
        });
    }

    /** Lista de espera: se liberó el turno y es tuyo hasta {@code plazo}. El push vence con la oferta. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ofertaDeEspera(UUID esperaId, UUID jugador, UUID reservaId, Instant plazo, Instant ahora) {
        turno(reservaId).ifPresent(t -> {
            long minutos = Math.max(1, Duration.between(ahora, plazo).plusSeconds(30).toMinutes());
            avisos.avisar(jugador, Tipo.WAITLIST_OFFER, reservaId,
                    new Texto("¡Se liberó tu turno!",
                            "El de " + t.cuando(ahora) + " en " + t.donde() + " es tuyo si lo tomás en los próximos "
                                    + minutos + " minutos.",
                            LINK_EN_ESPERA),
                    plazo, "OFFER:" + esperaId + ":" + reservaId);
        });
    }

    /** Recordatorio antes de jugar. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recordatorio(UUID reservaId, UUID jugador, Instant ahora) {
        Optional<Turno> t = turno(reservaId);
        return t.isPresent() && avisos.avisar(jugador, Tipo.BOOKING_REMINDER, reservaId,
                new Texto("Hoy se juega", "Tu turno es " + t.get().cuando(ahora) + " en " + t.get().donde()
                        + ". ¡Buen partido!", LINK_MIS_RESERVAS),
                null, "REMINDER:" + reservaId + ":" + jugador);
    }

    /**
     * Pagá tu mitad: al rival que se sumó y no pagó se le recuerda su parte. Si el rival todavía no
     * se sumó, se le avisa a quien reservó, que puede reenviar el link o cubrir la mitad.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean faltaLaMitad(UUID reservaId, UUID jugador, boolean esElRival, Instant vence, Instant ahora) {
        Optional<Turno> t = turno(reservaId);
        if (t.isEmpty()) {
            return false;
        }
        long minutos = Math.max(1, Duration.between(ahora, vence).plusSeconds(30).toMinutes());
        Texto texto = esElRival
                ? new Texto("Falta tu mitad", "Pagá tu parte del turno de " + t.get().cuando(ahora) + " en los próximos "
                        + minutos + " minutos o se libera.", "/pagos/resultado?reserva=" + reservaId)
                : new Texto("Tu rival todavía no se sumó", "Quedan " + minutos + " minutos para el turno de "
                        + t.get().cuando(ahora) + ". Reenviale el link o cubrí su mitad.",
                        "/pagos/resultado?reserva=" + reservaId);
        return avisos.avisar(jugador, Tipo.SPLIT_PAYMENT_REMINDER, reservaId, texto, vence,
                "SPLIT:" + reservaId + ":" + jugador);
    }

    // ---------- piezas ----------

    private Optional<Turno> turno(UUID reservaId) {
        return jdbc.sql("""
                SELECT b.id, cl.name AS club_name, c.name AS court_name, cl.timezone, b.start_at
                FROM bookings b JOIN courts c ON c.id = b.court_id JOIN clubs cl ON cl.id = c.club_id
                WHERE b.id = :b
                """).param("b", reservaId).query(Turno.class).optional();
    }

    private List<UUID> jugadores(UUID reservaId) {
        return jdbc.sql("""
                SELECT user_id FROM booking_players WHERE booking_id = :b
                UNION SELECT user_id FROM bookings WHERE id = :b
                """).param("b", reservaId).query(UUID.class).list();
    }
}
