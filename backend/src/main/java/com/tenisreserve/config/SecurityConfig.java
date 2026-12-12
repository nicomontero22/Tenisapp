package com.tenisreserve.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Todo cerrado salvo el health check. Cada pedido a /api trae el ID token de Firebase
 * (ver FirebaseJwtConfig) y el rol sale de la base (FirebaseAuthenticationConverter). El panel del
 * club pide además la verificación en dos pasos (AdminConDobleVerificacion).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            FirebaseAuthenticationConverter firebaseConverter,
            @Value("${app.admin.exigir-doble-verificacion:true}") boolean exigirDobleVerificacion,
            @Value("${app.app-check.exigir:false}") boolean exigirAppCheck,
            @Value("${app.app-check.project-number:}") String numeroDeProyecto,
            @Value("${app.app-check.rutas-libres:}") List<String> rutasLibres) throws Exception {
        AdminConDobleVerificacion panelDelClub = new AdminConDobleVerificacion(exigirDobleVerificacion);
        if (exigirAppCheck) {
            // Fase 1: sin token de App Check válido, ningún pedido a /api llega a validar el usuario.
            http.addFilterBefore(new AppCheckFilter(AppCheckFilter.decoderDeFirebase(numeroDeProyecto), rutasLibres),
                    BearerTokenAuthenticationFilter.class);
        }
        http
                .csrf(csrf -> csrf.disable()) // API sin sesión ni cookies: el token viaja en el header
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/club-admin/**").access(panelDelClub)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(firebaseConverter))
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler(panelDelClub));
        return http.build();
    }

    /** Sin usuarios en memoria: evita que Spring genere una contraseña por defecto. */
    @Bean
    UserDetailsService userDetailsService() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origenesPermitidos(allowedOrigins));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", AppCheckFilter.CABECERA));
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    /**
     * CORS cerrado: solo orígenes exactos con esquema (https://tenisreserve.app). Un comodín, un
     * valor vacío o un origen http:// (salvo localhost o 127.0.0.1, para desarrollo) frena el arranque,
     * para que nadie abra la API a cualquier sitio, o a uno sin cifrar, por error.
     */
    static List<String> origenesPermitidos(List<String> configurados) {
        List<String> origenes = configurados == null ? List.of()
                : configurados.stream().map(String::trim).filter(o -> !o.isEmpty()).toList();
        if (origenes.isEmpty()) {
            throw new IllegalStateException("CORS_ALLOWED_ORIGINS está vacío: poné el dominio del front");
        }
        for (String origen : origenes) {
            if (origen.contains("*") || !origen.matches("^https?://[^/\\s]+$")) {
                throw new IllegalStateException("CORS_ALLOWED_ORIGINS solo acepta orígenes exactos (https://dominio), no: " + origen);
            }
            if (origen.startsWith("http://") && !origen.matches("^http://(localhost|127\\.0\\.0\\.1)(:\\d{1,5})?$")) {
                throw new IllegalStateException("CORS_ALLOWED_ORIGINS solo acepta http:// para localhost: usá https://, no: " + origen);
            }
        }
        return origenes;
    }
}
