package com.tenisreserve.config;

import java.io.IOException;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fase 6: el panel del club pide el rol CLUB_ADMIN (de la base) y, además, que el login de Firebase
 * se haya hecho con segundo factor (claim firebase.sign_in_second_factor). Sin segundo factor da
 * 403 con el código DOBLE_VERIFICACION_REQUERIDA, para que el front le pida activarlo.
 */
public class AdminConDobleVerificacion implements AuthorizationManager<RequestAuthorizationContext>, AccessDeniedHandler {

    private static final String FALTA = AdminConDobleVerificacion.class.getName() + ".falta";

    private final boolean exigir;

    AdminConDobleVerificacion(boolean exigir) {
        this.exigir = exigir;
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> autenticacion,
            RequestAuthorizationContext contexto) {
        Authentication auth = autenticacion.get();
        boolean admin = auth != null && auth.isAuthenticated()
                && auth.getAuthorities().stream().anyMatch(a -> "ROLE_CLUB_ADMIN".equals(a.getAuthority()));
        if (!admin) {
            return new AuthorizationDecision(false);
        }
        if (!exigir || conSegundoFactor(auth)) {
            return new AuthorizationDecision(true);
        }
        contexto.getRequest().setAttribute(FALTA, Boolean.TRUE);
        return new AuthorizationDecision(false);
    }

    /** Si el login de Firebase se hizo con segundo factor (lo usa también la cancelación del club). */
    public static boolean conSegundoFactor(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken jwt)) {
            return false;
        }
        Object firebase = jwt.getToken().getClaims().get("firebase");
        return firebase instanceof Map<?, ?> datos && datos.get("sign_in_second_factor") instanceof String factor
                && !factor.isBlank();
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        if (Boolean.TRUE.equals(request.getAttribute(FALTA))) {
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("""
                    {"type":"https://tenisreserve.app/errores/doble-verificacion-requerida","title":"DOBLE_VERIFICACION_REQUERIDA",\
                    "status":403,"detail":"Para entrar al panel del club activá la verificación en dos pasos en tu cuenta.",\
                    "code":"DOBLE_VERIFICACION_REQUERIDA"}""");
        }
    }
}
