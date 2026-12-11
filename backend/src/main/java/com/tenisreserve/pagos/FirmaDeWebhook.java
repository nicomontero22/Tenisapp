package com.tenisreserve.pagos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Valida el header x-signature de Mercado Pago ("ts=...,v1=..."): HMAC-SHA256 con la clave secreta
 * del webhook sobre el manifiesto "id:{data.id};request-id:{x-request-id};ts:{ts};" (las partes que
 * falten se omiten, y un data.id alfanumérico va en minúsculas). Rechaza avisos más viejos que la
 * ventana permitida, para que no se pueda reenviar un aviso capturado.
 */
class FirmaDeWebhook {

    private final byte[] clave;
    private final Clock reloj;
    private final Duration ventana;

    FirmaDeWebhook(String claveSecreta, Clock reloj, Duration ventana) {
        this.clave = claveSecreta == null ? new byte[0] : claveSecreta.getBytes(StandardCharsets.UTF_8);
        this.reloj = reloj;
        this.ventana = ventana;
    }

    enum Resultado { VALIDA, SIN_CLAVE, MAL_FORMADA, INVALIDA, VIEJA }

    Resultado validar(String xSignature, String xRequestId, String dataId) {
        if (clave.length == 0) {
            return Resultado.SIN_CLAVE;
        }
        if (xSignature == null || xSignature.isBlank()) {
            return Resultado.MAL_FORMADA;
        }
        String ts = null;
        String v1 = null;
        for (String parte : xSignature.split(",")) {
            String[] kv = parte.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if (kv[0].trim().equals("ts")) {
                ts = kv[1].trim();
            } else if (kv[0].trim().equals("v1")) {
                v1 = kv[1].trim();
            }
        }
        if (ts == null || v1 == null || !ts.matches("\\d{1,16}") || !v1.matches("[0-9a-fA-F]{64}")) {
            return Resultado.MAL_FORMADA;
        }
        String esperada = HexFormat.of().formatHex(hmac(manifiesto(dataId, xRequestId, ts)));
        if (!MessageDigest.isEqual(esperada.getBytes(StandardCharsets.US_ASCII),
                v1.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
            return Resultado.INVALIDA;
        }
        long valor = Long.parseLong(ts);
        // Mercado Pago manda segundos; por las dudas aceptamos también milisegundos.
        Instant enviado = valor > 100_000_000_000L ? Instant.ofEpochMilli(valor) : Instant.ofEpochSecond(valor);
        Duration edad = Duration.between(enviado, reloj.instant()).abs();
        return edad.compareTo(ventana) > 0 ? Resultado.VIEJA : Resultado.VALIDA;
    }

    static String manifiesto(String dataId, String xRequestId, String ts) {
        StringBuilder m = new StringBuilder();
        if (dataId != null && !dataId.isBlank()) {
            String id = dataId.matches("[A-Za-z0-9]+") ? dataId.toLowerCase(Locale.ROOT) : dataId;
            m.append("id:").append(id).append(';');
        }
        if (xRequestId != null && !xRequestId.isBlank()) {
            m.append("request-id:").append(xRequestId).append(';');
        }
        m.append("ts:").append(ts).append(';');
        return m.toString();
    }

    byte[] hmac(String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
            return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
