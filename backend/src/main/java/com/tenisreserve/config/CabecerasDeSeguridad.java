package com.tenisreserve.config;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fase 8: cabeceras de seguridad en todas las respuestas, también en los 401 y 403. La API solo devuelve
 * JSON, así que la CSP no deja cargar nada ni meter la respuesta en un iframe. HSTS va siempre: detrás del
 * proxy de Cloud Run el pedido llega por http, y los navegadores la ignoran si no viene por https.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class CabecerasDeSeguridad extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        respuesta.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        respuesta.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        respuesta.setHeader("Referrer-Policy", "no-referrer");
        respuesta.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        respuesta.setHeader("X-Content-Type-Options", "nosniff");
        cadena.doFilter(pedido, respuesta);
    }
}
