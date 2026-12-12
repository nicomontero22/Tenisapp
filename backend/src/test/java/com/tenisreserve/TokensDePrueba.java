package com.tenisreserve;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.tenisreserve.config.FirebaseJwtConfig;

/**
 * Firma tokens como los de Firebase con una clave de prueba, y reemplaza el decoder para que
 * los valide con las mismas reglas que producción (emisor, audiencia, vencimiento).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TokensDePrueba {

    public static final String PROYECTO = "tenisreserve-test";
    private static final KeyPair CLAVE = generar();
    private static final KeyPair OTRA_CLAVE = generar();

    @Bean
    @Primary
    JwtDecoder jwtDecoderDePrueba() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) CLAVE.getPublic()).build();
        decoder.setJwtValidator(FirebaseJwtConfig.firebaseValidator(PROYECTO));
        return decoder;
    }

    /** Token válido para el uid, con email verificado. */
    public static String token(String uid) {
        return token(uid, c -> { });
    }

    /** Token válido que se puede modificar (por ejemplo, otro emisor o vencido). */
    public static String token(String uid, Consumer<JWTClaimsSet.Builder> cambios) {
        return firmar(uid, cambios, CLAVE);
    }

    /** Token de un login hecho con segundo factor (lo que pide el panel del club). */
    public static String conDobleVerificacion(String uid) {
        return token(uid, c -> c.claim("firebase", java.util.Map.of("sign_in_provider", "google.com",
                "sign_in_second_factor", "totp")));
    }

    /** Token con todo bien pero firmado con otra clave. */
    public static String tokenConOtraClave(String uid) {
        return firmar(uid, c -> { }, OTRA_CLAVE);
    }

    private static String firmar(String uid, Consumer<JWTClaimsSet.Builder> cambios, KeyPair clave) {
        Instant ahora = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer("https://securetoken.google.com/" + PROYECTO)
                .audience(List.of(PROYECTO))
                .subject(uid)
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plusSeconds(3600)))
                .claim("email", uid + "@example.com")
                .claim("email_verified", true)
                .claim("name", "Jugador " + uid);
        cambios.accept(claims);
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(), claims.build());
            jwt.sign(new RSASSASigner((RSAPrivateKey) clave.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair generar() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
