package com.tenisreserve.reservas;

import com.tenisreserve.config.AdminConDobleVerificacion;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tenisreserve.reservas.ReservasService.MisReservas;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Fase 3: reservas con HOLD y lista de espera. Todo con token; solo el dueño (o el admin del club,
 * para reservas) ve y toca cada cosa. Errores de regla: problema JSON con "code" y un "detail" claro.
 */
@RestController
@RequestMapping("/api")
public class ReservasController {

    private final ReservasService reservas;
    private final ListaDeEsperaService lista;

    public ReservasController(ReservasService reservas, ListaDeEsperaService lista) {
        this.reservas = reservas;
        this.lista = lista;
    }

    /** Pedido de turno: cancha, inicio (UTC, como lo da la disponibilidad) y duración. Nada de precio. */
    public record PedidoDeReserva(@NotNull UUID courtId, @NotNull Instant startAt,
            @NotNull @Min(60) @Max(150) Integer durationMinutes) {
    }

    public record PedidoDeEspera(@NotNull Instant startAt, @NotNull @Min(60) @Max(150) Integer durationMinutes) {
    }

    @PostMapping("/bookings")
    public ResponseEntity<Reserva> reservar(Authentication auth, @Valid @RequestBody PedidoDeReserva pedido) {
        Reserva r = reservas.crear(auth.getName(), pedido.courtId(), pedido.startAt(), pedido.durationMinutes());
        return ResponseEntity.created(URI.create("/api/bookings/" + r.id())).body(r);
    }

    @GetMapping("/bookings/mine")
    public MisReservas mias(Authentication auth) {
        return reservas.mias(auth.getName());
    }

    @GetMapping("/bookings/{id}")
    public Reserva ver(Authentication auth, @PathVariable UUID id) {
        return reservas.ver(auth.getName(), id);
    }

    @PostMapping("/bookings/{id}/cancel")
    public Reserva cancelar(Authentication auth, @PathVariable UUID id) {
        return reservas.cancelar(auth.getName(), id, AdminConDobleVerificacion.conSegundoFactor(auth));
    }

    @PostMapping("/courts/{courtId}/waitlist")
    public ResponseEntity<Espera> anotarse(Authentication auth, @PathVariable UUID courtId,
            @Valid @RequestBody PedidoDeEspera pedido) {
        Espera e = lista.anotarse(auth.getName(), courtId, pedido.startAt(), pedido.durationMinutes());
        return ResponseEntity.created(URI.create("/api/waitlist/" + e.id())).body(e);
    }

    @GetMapping("/waitlist/mine")
    public List<Espera> misEsperas(Authentication auth) {
        return lista.mias(auth.getName());
    }

    @DeleteMapping("/waitlist/{id}")
    public ResponseEntity<Void> salir(Authentication auth, @PathVariable UUID id) {
        lista.salir(auth.getName(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/waitlist/{id}/accept")
    public Reserva aceptar(Authentication auth, @PathVariable UUID id) {
        return lista.aceptar(auth.getName(), id);
    }
}
