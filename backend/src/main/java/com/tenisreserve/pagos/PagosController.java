package com.tenisreserve.pagos;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tenisreserve.pagos.PagosService.Checkout;
import com.tenisreserve.pagos.PagosService.EstadoDelPago;
import com.tenisreserve.pagos.PagosService.Invitacion;

/**
 * Fase 4: pagos. Todo con token. Nadie manda montos: el servidor calcula el precio y cada parte.
 * Solo el que reservó y el rival que se sumó ven el estado; cada uno recibe solo su propio link.
 */
@RestController
@RequestMapping("/api")
public class PagosController {

    private final PagosService pagos;

    public PagosController(PagosService pagos) {
        this.pagos = pagos;
    }

    /** Estado del pago (también el del pago compartido). */
    @GetMapping("/bookings/{id}/payment")
    public EstadoDelPago estado(Authentication auth, @PathVariable UUID id) {
        return pagos.estado(auth.getName(), id);
    }

    /** Pagar todo: link de Checkout Pro por el precio completo. */
    @PostMapping("/bookings/{id}/checkout")
    public Checkout pagarTodo(Authentication auth, @PathVariable UUID id) {
        return pagos.pagarTodo(auth.getName(), id);
    }

    /** Dividir con el rival: dos partes, HOLD de 30 minutos y código de invitación. */
    @PostMapping("/bookings/{id}/split")
    public EstadoDelPago dividir(Authentication auth, @PathVariable UUID id) {
        return pagos.dividir(auth.getName(), id);
    }

    /** Link de pago de la parte de un jugador: el propio, o el del rival si lo cubre quien reservó. */
    @PostMapping("/bookings/{id}/players/{userId}/checkout")
    public Checkout pagarParte(Authentication auth, @PathVariable UUID id, @PathVariable UUID userId) {
        return pagos.pagarParte(auth.getName(), id, userId);
    }

    /** Reservar sin seña: con puntaje alto y si el club lo permite, confirma sin pagar online. */
    @PostMapping("/bookings/{id}/waive-deposit")
    public EstadoDelPago eximirSena(Authentication auth, @PathVariable UUID id) {
        return pagos.eximirSena(auth.getName(), id);
    }

    /** Quien reservó paga la mitad que falta, aunque el rival todavía no se haya sumado. */
    @PostMapping("/bookings/{id}/cover")
    public Checkout cubrir(Authentication auth, @PathVariable UUID id) {
        return pagos.cubrir(auth.getName(), id);
    }

    @GetMapping("/split-invites/{code}")
    public Invitacion invitacion(Authentication auth, @PathVariable String code) {
        return pagos.verInvitacion(auth.getName(), code);
    }

    @PostMapping("/split-invites/{code}/join")
    public EstadoDelPago sumarse(Authentication auth, @PathVariable String code) {
        return pagos.sumarse(auth.getName(), code);
    }
}
