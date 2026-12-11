package com.tenisreserve.reservas;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Bloqueo corto en Redis por turno (cancha + inicio) mientras se crea un HOLD: el segundo que llega
 * recibe enseguida un error claro, sin esperar a la base. La garantía final es la exclusión
 * anti doble reserva de PostgreSQL; si Redis no responde, se sigue solo con ella.
 */
@Component
class CandadoDeTurno {

    private static final Logger log = LoggerFactory.getLogger(CandadoDeTurno.class);
    private static final Duration DURACION = Duration.ofSeconds(10);
    /** Borra la clave solo si sigue siendo nuestra (no libera el candado de otro). */
    private static final RedisScript<Long> LIBERAR = RedisScript.of(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;

    CandadoDeTurno(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Un candado tomado (o uno vacío si Redis no respondió). */
    record Candado(String clave, String valor) {
    }

    /** El candado si se pudo tomar; vacío si otro lo tiene. */
    Optional<Candado> tomar(UUID canchaId, Instant inicio) {
        String clave = "lock:turno:" + canchaId + ":" + inicio.getEpochSecond();
        String valor = UUID.randomUUID().toString();
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(clave, valor, DURACION);
            return Boolean.TRUE.equals(ok) ? Optional.of(new Candado(clave, valor)) : Optional.empty();
        } catch (RuntimeException e) {
            log.warn("Redis no respondió al tomar el candado del turno; sigue la base: {}", e.getMessage());
            return Optional.of(new Candado(null, null));
        }
    }

    void soltar(Candado candado) {
        if (candado.clave() == null) {
            return;
        }
        try {
            redis.execute(LIBERAR, List.of(candado.clave()), candado.valor());
        } catch (RuntimeException e) {
            log.warn("No se pudo soltar el candado del turno (vence solo): {}", e.getMessage());
        }
    }
}
