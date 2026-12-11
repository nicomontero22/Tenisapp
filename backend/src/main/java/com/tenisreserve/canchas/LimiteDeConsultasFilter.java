package com.tenisreserve.canchas;

import java.io.IOException;
import java.time.Instant;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Límite de pedidos por IP en los endpoints de consulta (clubes, canchas, disponibilidad):
 * una ventana de un minuto por IP, contada en Redis para que valga entre instancias.
 * Corre antes de Spring Security, así también frena pedidos sin token.
 * Si Redis no responde, deja pasar (la consulta no es crítica) y lo deja en el log.
 */
@Component
@Order(-200)
public class LimiteDeConsultasFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LimiteDeConsultasFilter.class);

    private final StringRedisTemplate redis;
    private final IpDelCliente ipDelCliente;
    private final int porMinuto;

    public LimiteDeConsultasFilter(StringRedisTemplate redis, IpDelCliente ipDelCliente,
            @Value("${app.rate-limit.consultas-por-minuto:120}") int porMinuto) {
        this.redis = redis;
        this.ipDelCliente = ipDelCliente;
        this.porMinuto = porMinuto;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI();
        // HEAD también: Spring MVC lo atiende con el mismo @GetMapping y consulta la base.
        return !("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
                || !(ruta.equals("/api/clubs") || ruta.startsWith("/api/clubs/") || ruta.startsWith("/api/courts/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long minuto = Instant.now().getEpochSecond() / 60;
        String clave = "rl:consultas:" + ipDelCliente.de(request) + ":" + minuto;
        Long cuenta = null;
        try {
            cuenta = redis.opsForValue().increment(clave);
            // Siempre con vencimiento: si una vez falló, la clave no queda para siempre.
            redis.expire(clave, Duration.ofSeconds(90));
        } catch (RuntimeException e) {
            log.warn("No se pudo contar el pedido en Redis; se deja pasar sin límite: {}", e.getMessage());
        }
        if (cuenta != null && cuenta > porMinuto) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(60 - Instant.now().getEpochSecond() % 60));
            return;
        }
        chain.doFilter(request, response);
    }
}
