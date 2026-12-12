package com.tenisreserve.pagos;

import static com.tenisreserve.pagos.PagosService.utc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reintegros. Se piden dentro de la transacción que libera la reserva (o que detecta un pago que no
 * corresponde) y quedan en cola como REFUND_PENDING, con quién los pidió (vacío = el sistema), cuándo
 * y por qué. Una tarea los manda a Mercado Pago fuera de esa transacción, con clave de idempotencia
 * para que un reintento nunca reintegre dos veces.
 */
@Component
public class Reintegros {

    private static final Logger log = LoggerFactory.getLogger(Reintegros.class);

    /** Motivos que quedan registrados en payments.refund_reason. */
    public static final String CANCELACION_EN_PLAZO = "CANCELACION_EN_PLAZO";
    public static final String CANCELACION_DEL_HOLD = "CANCELACION_DEL_HOLD";
    public static final String CANCELADA_POR_EL_CLUB = "CANCELADA_POR_EL_CLUB";
    public static final String FALTO_EL_OTRO_PAGO = "FALTO_EL_OTRO_PAGO";
    /** Quien reservó canceló (tarde o con seña): a los demás jugadores se les devuelve lo suyo. */
    public static final String CANCELO_QUIEN_RESERVO = "CANCELO_QUIEN_RESERVO";
    static final String TURNO_YA_TOMADO = "TURNO_YA_TOMADO";
    static final String MONTO_DISTINTO = "MONTO_DISTINTO";
    static final String LINK_VIEJO = "LINK_VIEJO";
    static final String PAGO_DUPLICADO = "PAGO_DUPLICADO";
    static final String RESERVA_NO_ACTIVA = "RESERVA_NO_ACTIVA";
    static final String REINTEGRO_EN_MERCADO_PAGO = "REINTEGRO_EN_MERCADO_PAGO";

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final TransactionTemplate tx;
    private final PasarelaDePagos pasarela;
    private final Duration esperaMaxima;

    public Reintegros(JdbcClient jdbc, Clock reloj, TransactionTemplate tx, PasarelaDePagos pasarela,
            @Value("${app.pagos.espera-maxima-entre-reintentos:1h}") Duration esperaMaxima) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.tx = tx;
        this.pasarela = pasarela;
        this.esperaMaxima = esperaMaxima;
    }

    /** Espera antes del intento n+1: 30 s, 1 min, 2 min... hasta el máximo. Nunca se deja de intentar. */
    Duration espera(int intentosFallidos) {
        Duration d = Duration.ofSeconds(30L << Math.min(intentosFallidos, 20));
        return d.compareTo(esperaMaxima) > 0 ? esperaMaxima : d;
    }

    /**
     * La reserva se liberó (vencida, cancelada a tiempo, o se confirmó tarde y el turno ya no estaba):
     * todo lo cobrado por sus partes vuelve a quien pagó. Devuelve cuántos pagos se reintegran.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int alLiberarse(UUID reservaId, UUID pedidoPor, String motivo) {
        return alLiberarse(reservaId, pedidoPor, motivo, null);
    }

    /**
     * Igual que {@link #alLiberarse(UUID, UUID, String)}, pero sin tocar lo que pagó
     * {@code salvoLoPagadoPor} (por ejemplo, la seña de quien cancela): lo de los demás jugadores
     * se reintegra igual. Con {@code null} se reintegra todo.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int alLiberarse(UUID reservaId, UUID pedidoPor, String motivo, UUID salvoLoPagadoPor) {
        record Cobrado(UUID id, UUID shareId) {
        }
        JdbcClient.StatementSpec consulta = jdbc.sql("""
                SELECT p.id, p.share_id FROM payments p JOIN payment_shares s ON s.id = p.share_id
                WHERE p.booking_id = :b AND p.status = 'APPROVED' AND s.status = 'PAID'
                """ + (salvoLoPagadoPor == null ? "" : "  AND p.user_id <> :salvo\n") + """
                FOR UPDATE OF p, s
                """).param("b", reservaId);
        if (salvoLoPagadoPor != null) {
            consulta = consulta.param("salvo", salvoLoPagadoPor);
        }
        List<Cobrado> pagos = consulta.query(Cobrado.class).list();
        if (pagos.isEmpty()) {
            return 0;
        }
        for (Cobrado pago : pagos) {
            pedir(pago.id(), pedidoPor, motivo);
        }
        jdbc.sql("""
                UPDATE payment_shares SET status = 'REFUND_PENDING', updated_at = now()
                WHERE id IN (:partes) AND status = 'PAID'
                """).param("partes", pagos.stream().map(Cobrado::shareId).distinct().toList()).update();
        return pagos.size();
    }

    /**
     * Mercado Pago informa como reintegrado (desde su panel) o contracargado un pago que teníamos
     * aprobado: queda registrado y la parte que pagaba deja de estar paga.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void revertidoEnMercadoPago(UUID pagoId) {
        pedir(pagoId, null, REINTEGRO_EN_MERCADO_PAGO);
        jdbc.sql("""
                UPDATE payment_shares SET status = 'REFUND_PENDING', updated_at = now()
                WHERE id = (SELECT share_id FROM payments WHERE id = :p) AND status = 'PAID'
                """).param("p", pagoId).update();
        marcarReintegrado(pagoId, null);
    }

    /** Pone un pago aprobado en la cola de reintegros. No hace nada si ya estaba. */
    @Transactional(propagation = Propagation.MANDATORY)
    void pedir(UUID pagoId, UUID pedidoPor, String motivo) {
        int n = jdbc.sql("""
                UPDATE payments SET status = 'REFUND_PENDING', refund_requested_by = :por,
                       refund_requested_at = :ahora, refund_reason = :motivo, updated_at = now()
                WHERE id = :id AND status = 'APPROVED'
                """).param("por", pedidoPor).param("ahora", utc(reloj.instant())).param("motivo", motivo)
                .param("id", pagoId).update();
        if (n > 0) {
            log.info("Reintegro pedido: pago {} motivo {}", pagoId, motivo);
        }
    }

    private record Pendiente(UUID id, String mpPaymentId, BigDecimal amount, UUID shareId, UUID bookingId,
            int refundAttempts) {
    }

    /** Manda a Mercado Pago los reintegros en cola. Devuelve cuántos quedaron hechos. */
    @Scheduled(fixedDelayString = "${app.pagos.enviar-reintegros-cada:15s}",
            initialDelayString = "${app.pagos.enviar-reintegros-cada:15s}")
    public int enviarPendientes() {
        List<UUID> ids = jdbc.sql("""
                SELECT id FROM payments WHERE status = 'REFUND_PENDING'
                  AND (refund_next_attempt_at IS NULL OR refund_next_attempt_at <= :ahora)
                ORDER BY refund_requested_at LIMIT 20
                """).param("ahora", utc(reloj.instant())).query(UUID.class).list();
        int hechos = 0;
        for (UUID id : ids) {
            Boolean ok = tx.execute(estado -> enviar(id));
            if (Boolean.TRUE.equals(ok)) {
                hechos++;
            }
        }
        return hechos;
    }

    private boolean enviar(UUID id) {
        Optional<Pendiente> p = jdbc.sql("""
                SELECT id, mp_payment_id, amount, share_id, booking_id, refund_attempts FROM payments
                WHERE id = :id AND status = 'REFUND_PENDING' FOR UPDATE SKIP LOCKED
                """).param("id", id).query(Pendiente.class).optional();
        if (p.isEmpty()) {
            return false;
        }
        String reintegroId;
        try {
            reintegroId = pasarela.reintegrar(p.get().mpPaymentId(), p.get().amount(), "reintegro-" + id);
        } catch (RuntimeException e) {
            int fallidos = p.get().refundAttempts() + 1;
            if (fallidos >= 10) {
                log.error("El reintegro del pago {} lleva {} intentos fallidos: revisar Mercado Pago", id, fallidos);
            } else {
                log.warn("No se pudo reintegrar el pago {}: {}", id, e.getClass().getSimpleName());
            }
            jdbc.sql("""
                    UPDATE payments SET refund_attempts = :n, refund_next_attempt_at = :prox, updated_at = now()
                    WHERE id = :id
                    """).param("n", fallidos).param("prox", utc(reloj.instant().plus(espera(fallidos))))
                    .param("id", id).update();
            return false;
        }
        marcarReintegrado(p.get().id(), reintegroId);
        return true;
    }

    /** El reintegro ya está hecho en Mercado Pago (lo hicimos nosotros o alguien desde su panel). */
    @Transactional(propagation = Propagation.MANDATORY)
    void marcarReintegrado(UUID pagoId, String reintegroId) {
        record Pago(UUID shareId, UUID bookingId, String refundReason) {
        }
        Pago pago = jdbc.sql("SELECT share_id, booking_id, refund_reason FROM payments WHERE id = :id")
                .param("id", pagoId).query(Pago.class).single();
        jdbc.sql("""
                UPDATE payments SET status = 'REFUNDED', refunded_at = :ahora, mp_refund_id = :rid,
                       refund_requested_at = COALESCE(refund_requested_at, :ahora),
                       refund_reason = COALESCE(refund_reason, :motivo), updated_at = now()
                WHERE id = :id
                """).param("ahora", utc(reloj.instant())).param("rid", reintegroId)
                .param("motivo", REINTEGRO_EN_MERCADO_PAGO).param("id", pagoId).update();
        if (pago.shareId() != null) {
            int partes = jdbc.sql("""
                    UPDATE payment_shares SET status = 'REFUNDED', updated_at = now()
                    WHERE id = :s AND status = 'REFUND_PENDING'
                    """).param("s", pago.shareId()).update();
            if (partes > 0) {
                jdbc.sql("""
                        UPDATE booking_players SET payment_status = 'REFUNDED'
                        WHERE booking_id = :b AND user_id = (SELECT holder_user_id FROM payment_shares WHERE id = :s)
                        """).param("b", pago.bookingId()).param("s", pago.shareId()).update();
            }
        }
        log.info("Reintegro hecho: pago {}", pagoId);
    }
}
