package com.tenisreserve.reservas;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Límite de intentos de reserva (y de anotarse o aceptar en la lista de espera) por usuario y por
 * minuto, contado en Redis para que valga entre instancias. Si Redis no responde se deja pasar:
 * la base igual impide la doble reserva y el máximo de HOLDs.
 */
@Component
public class LimiteDeReservas {

    private static final Logger log = LoggerFactory.getLogger(LimiteDeReservas.class);

    private final StringRedisTemplate redis;
    private final int porMinuto;

    public LimiteDeReservas(StringRedisTemplate redis,
            @Value("${app.reservas.intentos-por-minuto:10}") int porMinuto) {
        this.redis = redis;
        this.porMinuto = porMinuto;
    }

    public void contar(String firebaseUid) {
        long minuto = Instant.now().getEpochSecond() / 60;
        String clave = "rl:reservas:" + firebaseUid + ":" + minuto;
        Long cuenta = null;
        try {
            cuenta = redis.opsForValue().increment(clave);
            redis.expire(clave, Duration.ofSeconds(90));
        } catch (RuntimeException e) {
            log.warn("No se pudo contar el intento de reserva en Redis; se deja pasar: {}", e.getMessage());
        }
        if (cuenta != null && cuenta > porMinuto) {
            throw new ErrorDeReserva(HttpStatus.TOO_MANY_REQUESTS, "DEMASIADOS_INTENTOS",
                    "Hiciste muchos intentos seguidos. Esperá un minuto y probá de nuevo.");
        }
    }
}
