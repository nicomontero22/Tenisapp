package com.tenisreserve.pagos;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mercado Pago de mentira, en memoria, para probar el circuito completo sin credenciales: crea
 * links que abren un checkout simulado del front, "cobra" cuando se lo pide el
 * PagoDePruebaController y registra los reintegros. Se usa solo si no hay MP_ACCESS_TOKEN.
 */
public class PasarelaDePrueba implements PasarelaDePagos {

    private final String urlDelFront;
    private final Map<UUID, PedidoDePreferencia> preferencias = new ConcurrentHashMap<>();
    private final Map<String, PagoInformado> pagos = new ConcurrentHashMap<>();
    private final Map<String, String> reintegros = new ConcurrentHashMap<>();
    private final AtomicLong siguiente = new AtomicLong(90_000_000L);
    private volatile boolean reintegrosCaidos = false;

    public PasarelaDePrueba(String urlDelFront) {
        this.urlDelFront = urlDelFront;
    }

    @Override
    public Preferencia crearPreferencia(PedidoDePreferencia pedido) {
        preferencias.put(pedido.referencia(), pedido);
        return new Preferencia("prueba-" + pedido.referencia(),
                urlDelFront + "/pagos/prueba/" + pedido.referencia() + "?reserva=" + pedido.reservaId());
    }

    /**
     * Simula que el jugador pagó en el checkout: guarda el pago y devuelve su id, como el aviso
     * que mandaría Mercado Pago. Se puede forzar otro monto para probar la validación.
     */
    public String cobrar(UUID referencia, String estado, BigDecimal montoForzado) {
        PedidoDePreferencia pedido = preferencias.get(referencia);
        BigDecimal monto = montoForzado != null ? montoForzado : pedido == null ? BigDecimal.ONE : pedido.monto();
        String moneda = pedido == null ? "ARS" : pedido.moneda();
        String id = String.valueOf(siguiente.incrementAndGet());
        pagos.put(id, new PagoInformado(id, estado, monto, moneda, referencia.toString()));
        return id;
    }

    /** Cambia el estado de un pago ya hecho (por ejemplo, un reintegro desde el panel de MP). */
    public void cambiarEstado(String mpPaymentId, String estado) {
        pagos.computeIfPresent(mpPaymentId,
                (k, p) -> new PagoInformado(p.id(), estado, p.monto(), p.moneda(), p.referenciaExterna()));
    }

    public boolean existeLink(UUID referencia) {
        return preferencias.containsKey(referencia);
    }

    @Override
    public PagoInformado consultarPago(String mpPaymentId) {
        PagoInformado p = pagos.get(mpPaymentId);
        if (p == null) {
            throw new IllegalArgumentException("Pago de prueba inexistente");
        }
        return p;
    }

    @Override
    public String reintegrar(String mpPaymentId, BigDecimal monto, String claveDeIdempotencia) {
        if (reintegrosCaidos) {
            throw new IllegalStateException("Mercado Pago de prueba caído");
        }
        String id = reintegros.computeIfAbsent(claveDeIdempotencia, k -> "reintegro-" + mpPaymentId);
        cambiarEstado(mpPaymentId, "refunded");
        return id;
    }

    /** Simula que Mercado Pago no responde a los reintegros (para los tests). */
    public void caerReintegros(boolean caidos) {
        this.reintegrosCaidos = caidos;
    }

    /** Cuántos reintegros distintos se pidieron (para los tests). */
    public int reintegrosPedidos() {
        return reintegros.size();
    }

    @Override
    public boolean esDePrueba() {
        return true;
    }
}
