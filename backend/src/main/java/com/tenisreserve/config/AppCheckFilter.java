package com.tenisreserve.config;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fase 1 (seguridad): App Check. Cuando está exigido, cada pedido a /api tiene que traer en
 * X-Firebase-AppCheck un token emitido para nuestra web; si falta o no valida, 401 sin cuerpo.
 * Va antes del token de usuario: un script suelto con un ID token robado igual queda afuera.
 * Las rutas libres (el webhook de Mercado Pago, que valida su propia firma) no lo piden.
 */
public class AppCheckFilter extends OncePerRequestFilter {

    public static final String CABECERA = "X-Firebase-AppCheck";
    static final String JWK_SET_URI = "https://firebaseappcheck.googleapis.com/v1/jwks";

    private final JwtDecoder decoder;
    private final List<String> rutasLibres;
    private final AntPathMatcher rutas = new AntPathMatcher();

    public AppCheckFilter(JwtDecoder decoder, List<String> rutasLibres) {
        this.decoder = decoder;
        this.rutasLibres = List.copyOf(rutasLibres);
    }

    /** Decoder real: firma RS256 con las claves públicas de App Check, emisor y audiencia del proyecto. */
    public static JwtDecoder decoderDeFirebase(String numeroDeProyecto) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(JWK_SET_URI)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(validador(numeroDeProyecto));
        return decoder;
    }

    public static OAuth2TokenValidator<Jwt> validador(String numeroDeProyecto) {
        if (numeroDeProyecto == null || !numeroDeProyecto.matches("\\d+")) {
            throw new IllegalStateException(
                    "APP_CHECK_EXIGIR=true necesita FIREBASE_PROJECT_NUMBER (el número, no el id del proyecto)");
        }
        String audiencia = "projects/" + numeroDeProyecto;
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("https://firebaseappcheck.googleapis.com/" + numeroDeProyecto),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null && aud.contains(audiencia)));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        if (!rutas.match("/api/**", ruta) && !ruta.equals("/api")) return true;
        if (HttpMethod.OPTIONS.matches(request.getMethod())) return true; // el preflight lo resuelve CORS
        return rutasLibres.stream().anyMatch(libre -> rutas.match(libre, ruta));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = request.getHeader(CABECERA);
        if (token == null || token.isBlank() || token.length() > 4096) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }
        try {
            decoder.decode(token);
        } catch (JwtException e) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }
        chain.doFilter(request, response);
    }
}
