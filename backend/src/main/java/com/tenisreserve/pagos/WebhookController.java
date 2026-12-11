package com.tenisreserve.pagos;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Avisos de Mercado Pago. Sin token: solo pasa lo que trae una firma válida y reciente. El aviso
 * solo dice "mirá el pago X": el estado, el monto y la referencia salen de consultar la API.
 * Responde 200 a lo que no es un pago y a lo ya procesado (para que MP deje de reintentar), y 500
 * si no se pudo consultar el pago (para que reintente).
 */
@RestController
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final FirmaDeWebhook firma;
    private final PagosService pagos;

    WebhookController(FirmaDeWebhook firma, PagosService pagos) {
        this.firma = firma;
        this.pagos = pagos;
    }

    @PostMapping("/api/webhooks/mercadopago")
    public ResponseEntity<Void> aviso(
            @RequestHeader(name = "x-signature", required = false) String xSignature,
            @RequestHeader(name = "x-request-id", required = false) String xRequestId,
            @RequestParam(name = "data.id", required = false) String dataIdQuery,
            @RequestParam(name = "type", required = false) String tipoQuery,
            @RequestBody(required = false) Map<String, Object> cuerpo) {
        String dataId = dataIdQuery != null ? dataIdQuery : idDelCuerpo(cuerpo);
        switch (firma.validar(xSignature, xRequestId, dataId)) {
            case VALIDA -> { }
            case SIN_CLAVE -> {
                log.error("Llegó un aviso de Mercado Pago pero falta MP_WEBHOOK_SECRET: no se puede validar");
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            }
            case VIEJA -> {
                log.warn("Aviso de Mercado Pago rechazado: demasiado viejo");
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            }
            default -> {
                log.warn("Aviso de Mercado Pago rechazado: firma inválida");
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            }
        }
        String tipo = tipoQuery != null ? tipoQuery : cuerpo == null ? null : String.valueOf(cuerpo.get("type"));
        if (!"payment".equals(tipo) || dataId == null || !dataId.matches("\\d{1,30}")) {
            return ResponseEntity.ok().build();
        }
        try {
            pagos.procesarPago(dataId);
        } catch (RuntimeException e) {
            log.warn("No se pudo procesar el pago {}: {}", dataId, e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return ResponseEntity.ok().build();
    }

    private static String idDelCuerpo(Map<String, Object> cuerpo) {
        if (cuerpo != null && cuerpo.get("data") instanceof Map<?, ?> data && data.get("id") != null) {
            return String.valueOf(data.get("id"));
        }
        return null;
    }
}
