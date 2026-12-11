package com.tenisreserve.pagos;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Lo que el backend necesita de Mercado Pago. Hay dos implementaciones: la API real
 * (MercadoPagoApi, con MP_ACCESS_TOKEN) y una pasarela de prueba en memoria para probar todo el
 * circuito sin credenciales. Los datos de tarjeta nunca pasan por acá: los carga el jugador en
 * Checkout Pro.
 */
public interface PasarelaDePagos {

    /** Pedido de un link de Checkout Pro. La referencia externa es el id del intento de pago. */
    record PedidoDePreferencia(UUID referencia, UUID reservaId, String titulo, BigDecimal monto, String moneda,
            String emailDelPagador, Instant venceEn) {
    }

    record Preferencia(String id, String urlDePago) {
    }

    /** Un pago tal como lo informa Mercado Pago (nunca tal como lo cuenta el aviso). */
    record PagoInformado(String id, String estado, BigDecimal monto, String moneda, String referenciaExterna) {
    }

    Preferencia crearPreferencia(PedidoDePreferencia pedido);

    PagoInformado consultarPago(String mpPaymentId);

    /**
     * Pide el reintegro total del pago. La clave de idempotencia evita un doble reintegro si se
     * reintenta. Devuelve el id del reintegro en Mercado Pago.
     */
    String reintegrar(String mpPaymentId, BigDecimal monto, String claveDeIdempotencia);

    /** true en la pasarela de prueba: el front muestra un checkout simulado. */
    boolean esDePrueba();
}
