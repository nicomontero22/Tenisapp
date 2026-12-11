package com.tenisreserve.reservas;

import static com.tenisreserve.reservas.Apoyo.utc;
import static com.tenisreserve.reservas.ConsultaDeReservas.instante;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tenisreserve.espejo.EspejoEnVivo;

/**
 * Tarea programada: pasa a EXPIRED los HOLD vencidos y ofrece cada turno liberado al primero de su
 * lista de espera. Con SKIP LOCKED, varias instancias pueden correrla a la vez sin pisarse.
 */
@Component
public class VencimientoDeHolds {

    private static final Logger log = LoggerFactory.getLogger(VencimientoDeHolds.class);

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final ListaDeEsperaService lista;
    private final ConsultaDeReservas consulta;
    private final EspejoEnVivo espejo;

    public VencimientoDeHolds(JdbcClient jdbc, Clock reloj, ListaDeEsperaService lista, ConsultaDeReservas consulta,
            EspejoEnVivo espejo) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.lista = lista;
        this.consulta = consulta;
        this.espejo = espejo;
    }

    private record Vencida(UUID id, UUID courtId, Instant startAt, Instant endAt, BigDecimal price) {
    }

    /** Procesa hasta 100 HOLD vencidos por pasada. Devuelve cuántos venció. */
    @Scheduled(fixedDelayString = "${app.reservas.revisar-vencidos-cada:5s}",
            initialDelayString = "${app.reservas.revisar-vencidos-cada:5s}")
    @Transactional
    public int procesar() {
        Instant ahora = reloj.instant();
        List<Vencida> vencidas = jdbc.sql("""
                UPDATE bookings SET status = 'EXPIRED', updated_at = now()
                WHERE id IN (SELECT id FROM bookings WHERE status = 'HOLD' AND hold_expires_at <= :ahora
                             ORDER BY hold_expires_at LIMIT 100 FOR UPDATE SKIP LOCKED)
                RETURNING id, court_id, start_at, end_at, price
                """).param("ahora", utc(ahora))
                .query((rs, n) -> new Vencida(rs.getObject("id", UUID.class), rs.getObject("court_id", UUID.class),
                        instante(rs, "start_at"), instante(rs, "end_at"), rs.getBigDecimal("price")))
                .list();
        for (Vencida v : vencidas) {
            lista.alSoltarseOferta(v.id(), "EXPIRED");
            lista.ofrecerTurnoLiberado(v.courtId(), v.startAt(), v.endAt(), v.price());
            Apoyo.alConfirmar(() -> consulta.porId(v.id()).ifPresent(f -> espejo.publicar(f.enVivo())));
        }
        if (!vencidas.isEmpty()) {
            log.info("Se vencieron {} HOLD sin pagar", vencidas.size());
        }
        return vencidas.size();
    }
}
