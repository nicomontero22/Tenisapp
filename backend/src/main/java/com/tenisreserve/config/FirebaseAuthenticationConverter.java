package com.tenisreserve.config;

import java.util.List;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.tenisreserve.usuario.Usuario;
import com.tenisreserve.usuario.UsuarioService;

/**
 * Convierte un token válido en un usuario de la base. El primer login crea el usuario;
 * el rol sale siempre de la base, nunca de lo que manda el cliente.
 */
@Component
public class FirebaseAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final UsuarioService usuarios;

    public FirebaseAuthenticationConverter(UsuarioService usuarios) {
        this.usuarios = usuarios;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        String email = jwt.getClaimAsString("email");
        if (email == null || email.isBlank() || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
            throw new DisabledException("El token no trae un email verificado");
        }
        Usuario usuario = usuarios.obtenerOCrear(jwt.getSubject(), email, jwt.getClaimAsString("name"),
                jwt.getClaimAsInstant("auth_time"));
        return new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + usuario.role())), jwt.getSubject());
    }
}
