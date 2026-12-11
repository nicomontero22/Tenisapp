package com.tenisreserve.canchas;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tenisreserve.canchas.CalculoDeTurnos.Franja;
import com.tenisreserve.canchas.CalculoDeTurnos.Ocupacion;
import com.tenisreserve.canchas.Turno.Estado;

@DisplayName("Fase 2 - Cálculo de turnos libres")
class CalculoDeTurnosTest {

    private static final ZoneId ARG = ZoneId.of("America/Argentina/Buenos_Aires"); // UTC-3, sin horario de verano
    private static final LocalDate LUNES = LocalDate.of(2027, 3, 1);
    private static final Instant ANTES = Instant.parse("2027-02-01T00:00:00Z");
    private static final BigDecimal PRECIO = new BigDecimal("15000.00");

    private static Franja franja(String desde, String hasta, int minutos) {
        return new Franja(LocalTime.parse(desde), LocalTime.parse(hasta), minutos, PRECIO);
    }

    private static Ocupacion de(String desde, String hasta) {
        return new Ocupacion(Instant.parse(desde), Instant.parse(hasta));
    }

    @Test
    @DisplayName("Una franja de 8 a 12 con turnos de 60 da 4 turnos, en UTC y con su precio")
    void armaTurnosEnUtc() {
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG, List.of(franja("08:00", "12:00", 60)),
                List.of(), List.of(), ANTES);
        assertThat(turnos).hasSize(4);
        assertThat(turnos.getFirst().startAt()).isEqualTo(Instant.parse("2027-03-01T11:00:00Z"));
        assertThat(turnos.getLast().endAt()).isEqualTo(Instant.parse("2027-03-01T15:00:00Z"));
        assertThat(turnos).allMatch(t -> t.status() == Estado.FREE && t.price().equals(PRECIO));
    }

    @Test
    @DisplayName("Un turno que no entra entero en la franja no se ofrece")
    void turnoIncompletoNoEntra() {
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG, List.of(franja("08:00", "11:00", 90)),
                List.of(), List.of(), ANTES);
        assertThat(turnos).extracting(Turno::startAt).containsExactly(
                Instant.parse("2027-03-01T11:00:00Z"), Instant.parse("2027-03-01T12:30:00Z"));
    }

    @Test
    @DisplayName("Una reserva saca solo los turnos que pisa; el borde que se toca queda libre")
    void reservaSacaLoQuePisa() {
        // Reserva de 9 a 10 hora local = 12 a 13 UTC.
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG, List.of(franja("08:00", "11:00", 60)),
                List.of(de("2027-03-01T12:00:00Z", "2027-03-01T13:00:00Z")), List.of(), ANTES);
        assertThat(turnos).extracting(Turno::status).containsExactly(Estado.FREE, Estado.BOOKED, Estado.FREE);
    }

    @Test
    @DisplayName("Un bloqueo que cruza varios turnos los saca a todos, aunque los pise a medias")
    void bloqueoSacaVarios() {
        // Bloqueo de 8:30 a 10:15 hora local.
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG, List.of(franja("08:00", "12:00", 60)),
                List.of(), List.of(de("2027-03-01T11:30:00Z", "2027-03-01T13:15:00Z")), ANTES);
        assertThat(turnos).extracting(Turno::status)
                .containsExactly(Estado.BLOCKED, Estado.BLOCKED, Estado.BLOCKED, Estado.FREE);
    }

    @Test
    @DisplayName("Los turnos que ya empezaron salen como pasados")
    void turnosPasados() {
        Instant ahora = Instant.parse("2027-03-01T12:30:00Z"); // 9:30 hora local
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG, List.of(franja("08:00", "11:00", 60)),
                List.of(), List.of(), ahora);
        assertThat(turnos).extracting(Turno::status).containsExactly(Estado.PAST, Estado.PAST, Estado.FREE);
    }

    @Test
    @DisplayName("Varias franjas y duraciones salen ordenadas por horario")
    void variasFranjasOrdenadas() {
        List<Turno> turnos = CalculoDeTurnos.calcular(LUNES, ARG,
                List.of(franja("18:00", "20:00", 60), franja("08:00", "09:00", 60)), List.of(), List.of(), ANTES);
        assertThat(turnos).extracting(Turno::startAt).isSorted();
        assertThat(turnos).hasSize(3);
    }

    @Test
    @DisplayName("En una zona con horario de verano, la hora local se pasa bien a UTC")
    void horarioDeVerano() {
        ZoneId madrid = ZoneId.of("Europe/Madrid");
        // 28 de marzo de 2027: Madrid pasa de UTC+1 a UTC+2 a las 2:00.
        List<Turno> turnos = CalculoDeTurnos.calcular(LocalDate.of(2027, 3, 28), madrid,
                List.of(franja("10:00", "11:00", 60)), List.of(), List.of(), ANTES);
        assertThat(turnos.getFirst().startAt()).isEqualTo(Instant.parse("2027-03-28T08:00:00Z"));
    }

    @Test
    @DisplayName("En el salto del horario de verano, la hora que no existe no da turno ni duplicados")
    void saltoDeHorarioDeVerano() {
        // Madrid, 28 de marzo de 2027: de 2:00 se pasa a 3:00, así que las 2:00 no existen.
        List<Turno> turnos = CalculoDeTurnos.calcular(LocalDate.of(2027, 3, 28), ZoneId.of("Europe/Madrid"),
                List.of(franja("01:00", "04:00", 60)), List.of(), List.of(), ANTES);
        assertThat(turnos).extracting(Turno::startAt).containsExactly(
                Instant.parse("2027-03-28T00:00:00Z"), Instant.parse("2027-03-28T01:00:00Z"));
    }

    @Test
    @DisplayName("Sin franjas para ese día no hay turnos")
    void sinFranjas() {
        assertThat(CalculoDeTurnos.calcular(LUNES, ARG, List.of(), List.of(), List.of(), ANTES)).isEmpty();
    }
}
