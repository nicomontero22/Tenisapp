package com.tenisreserve.canchas;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Arma los turnos de una cancha en un día a partir de sus franjas de precio y les resta
 * las reservas activas y los bloqueos. No toca la base ni el reloj: todo entra por parámetro.
 */
final class CalculoDeTurnos {

    /** Franja de precio del día: de inicio a fin (hora local del club), turnos de la duración dada. */
    record Franja(LocalTime inicio, LocalTime fin, int duracionMinutos, BigDecimal precio) {
    }

    /** Intervalo ocupado [desde, hasta) en UTC: una reserva o un bloqueo. */
    record Ocupacion(Instant desde, Instant hasta) {

        boolean pisa(Instant inicio, Instant fin) {
            return desde.isBefore(fin) && inicio.isBefore(hasta);
        }
    }

    private CalculoDeTurnos() {
    }

    static List<Turno> calcular(LocalDate fecha, ZoneId zona, List<Franja> franjas,
            List<Ocupacion> reservas, List<Ocupacion> bloqueos, Instant ahora) {
        List<Turno> turnos = new ArrayList<>();
        for (Franja franja : franjas) {
            int desde = franja.inicio().toSecondOfDay() / 60;
            int hasta = franja.fin().toSecondOfDay() / 60;
            for (int m = desde; m + franja.duracionMinutos() <= hasta; m += franja.duracionMinutos()) {
                // La hora local del club se pasa a UTC con su zona horaria. Si esa hora no existe
                // (salto del horario de verano), el turno no se ofrece.
                LocalDateTime local = fecha.atTime(LocalTime.ofSecondOfDay(m * 60L));
                if (zona.getRules().getValidOffsets(local).isEmpty()) {
                    continue;
                }
                Instant inicio = local.atZone(zona).toInstant();
                Instant fin = inicio.plusSeconds(franja.duracionMinutos() * 60L);
                turnos.add(new Turno(inicio, fin, franja.duracionMinutos(), franja.precio(),
                        estado(inicio, fin, reservas, bloqueos, ahora)));
            }
        }
        turnos.sort(Comparator.comparing(Turno::startAt).thenComparingInt(Turno::durationMinutes));
        return turnos;
    }

    private static Turno.Estado estado(Instant inicio, Instant fin, List<Ocupacion> reservas,
            List<Ocupacion> bloqueos, Instant ahora) {
        if (inicio.isBefore(ahora)) {
            return Turno.Estado.PAST;
        }
        if (bloqueos.stream().anyMatch(b -> b.pisa(inicio, fin))) {
            return Turno.Estado.BLOCKED;
        }
        if (reservas.stream().anyMatch(r -> r.pisa(inicio, fin))) {
            return Turno.Estado.BOOKED;
        }
        return Turno.Estado.FREE;
    }
}
