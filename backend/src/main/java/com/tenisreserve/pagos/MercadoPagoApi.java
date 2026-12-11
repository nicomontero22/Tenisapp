package com.tenisreserve.pagos;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Cliente de la API de Mercado Pago (Checkout Pro, pagos y reintegros). El access token sale de
 * MP_ACCESS_TOKEN y nunca se loguea. Checkout Pro con binary_mode: el pago queda aprobado o
 * rechazado al instante, sin "pendiente" que deje el HOLD colgado.
 */
class MercadoPagoApi implements PasarelaDePagos {

    private static final DateTimeFormatter ISO_MP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    private final RestClient http;
    private final String urlDeAvisos;
    private final String urlDelFront;

    MercadoPagoApi(RestClient.Builder builder, String baseUrl, String accessToken, String urlDeAvisos,
            String urlDelFront) {
        this.http = builder.baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + accessToken)
                .build();
        this.urlDeAvisos = urlDeAvisos;
        this.urlDelFront = urlDelFront;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RespuestaPreferencia(String id, @JsonProperty("init_point") String initPoint) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RespuestaPago(String id, String status, @JsonProperty("transaction_amount") BigDecimal transactionAmount,
            @JsonProperty("currency_id") String currencyId, @JsonProperty("external_reference") String externalReference) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RespuestaReintegro(String id) {
    }

    @Override
    public Preferencia crearPreferencia(PedidoDePreferencia pedido) {
        String resultado = urlDelFront + "/pagos/resultado?reserva=" + pedido.reservaId();
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("items", List.of(Map.of(
                "id", pedido.reservaId().toString(),
                "title", pedido.titulo(),
                "quantity", 1,
                "currency_id", pedido.moneda(),
                "unit_price", pedido.monto())));
        if (pedido.emailDelPagador() != null) {
            cuerpo.put("payer", Map.of("email", pedido.emailDelPagador()));
        }
        cuerpo.put("external_reference", pedido.referencia().toString());
        cuerpo.put("notification_url", urlDeAvisos);
        cuerpo.put("back_urls", Map.of("success", resultado, "pending", resultado, "failure", resultado));
        cuerpo.put("auto_return", "approved");
        cuerpo.put("binary_mode", true);
        cuerpo.put("statement_descriptor", "TENISRESERVE");
        if (pedido.venceEn() != null) {
            cuerpo.put("expires", true);
            cuerpo.put("expiration_date_to", ISO_MP.format(pedido.venceEn().atOffset(ZoneOffset.UTC)));
        }
        RespuestaPreferencia r = http.post().uri("/checkout/preferences")
                .header("X-Idempotency-Key", pedido.referencia().toString())
                .contentType(MediaType.APPLICATION_JSON).body(cuerpo)
                .retrieve().body(RespuestaPreferencia.class);
        if (r == null || r.id() == null || r.initPoint() == null) {
            throw new IllegalStateException("Mercado Pago no devolvió la preferencia");
        }
        return new Preferencia(r.id(), r.initPoint());
    }

    @Override
    public PagoInformado consultarPago(String mpPaymentId) {
        RespuestaPago r = http.get().uri("/v1/payments/{id}", mpPaymentId).retrieve().body(RespuestaPago.class);
        if (r == null) {
            throw new IllegalStateException("Mercado Pago no devolvió el pago");
        }
        return new PagoInformado(String.valueOf(r.id()), r.status(), r.transactionAmount(), r.currencyId(),
                r.externalReference());
    }

    @Override
    public String reintegrar(String mpPaymentId, BigDecimal monto, String claveDeIdempotencia) {
        RespuestaReintegro r = http.post().uri("/v1/payments/{id}/refunds", mpPaymentId)
                .header("X-Idempotency-Key", claveDeIdempotencia)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("amount", monto))
                .retrieve().body(RespuestaReintegro.class);
        return r == null ? null : String.valueOf(r.id());
    }

    @Override
    public boolean esDePrueba() {
        return false;
    }
}
