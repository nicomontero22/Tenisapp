package com.tenisreserve.pagos;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Solo en modo de prueba (sin MP_ACCESS_TOKEN): el checkout simulado del front llama acá para
 * "pagar" y el pago sigue exactamente el mismo camino que un aviso real de Mercado Pago. Con la
 * API real este endpoint responde 404. Solo quien tiene el link puede pagarlo.
 */
@RestController
public class PagoDePruebaController {

    private final PasarelaDePagos pasarela;
    private final PagosService pagos;
    private final JdbcClient jdbc;

    PagoDePruebaController(PasarelaDePagos pasarela, PagosService pagos, JdbcClient jdbc) {
        this.pasarela = pasarela;
        this.pagos = pagos;
        this.jdbc = jdbc;
    }

    public record Simulacion(@NotNull @Pattern(regexp = "approved|rejected") String result) {
    }

    public record Resultado(String paymentId, String status) {
    }

    @PostMapping("/api/test-payments/{intentId}")
    public Resultado pagar(Authentication auth, @PathVariable UUID intentId, @Valid @RequestBody Simulacion s) {
        if (!(pasarela instanceof PasarelaDePrueba prueba)) {
            throw new ErrorDePago(HttpStatus.NOT_FOUND, "NO_DISPONIBLE", "No disponible.");
        }
        boolean mio = jdbc.sql("""
                SELECT count(*) FROM payment_intents i JOIN users u ON u.id = i.payer_user_id
                WHERE i.id = :i AND u.firebase_uid = :uid
                """).param("i", intentId).param("uid", auth.getName()).query(Integer.class).single() > 0;
        if (!mio || !prueba.existeLink(intentId)) {
            throw new ErrorDePago(HttpStatus.NOT_FOUND, "LINK_INEXISTENTE", "Ese link de pago no existe.");
        }
        String id = prueba.cobrar(intentId, s.result(), null);
        pagos.procesarPago(id);
        return new Resultado(id, s.result());
    }
}
