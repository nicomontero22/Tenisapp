package com.tenisreserve.ranking;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tenisreserve.ranking.PartidosService.MiElo;
import com.tenisreserve.ranking.PartidosService.Puesto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Fase 7: cargar el resultado de un partido, que el rival lo confirme o rechace, y el ranking ELO.
 * Todo con token. El ELO lo calcula solo el servidor.
 */
@RestController
@RequestMapping("/api")
public class RankingController {

    private final PartidosService partidos;

    public RankingController(PartidosService partidos) {
        this.partidos = partidos;
    }

    /**
     * Resultado de una reserva jugada. rivalEmail hace falta solo si la reserva no se pagó dividida.
     * score es opcional, por sets: "6-4 3-6 10-8" o con tie-break "7-6(5) 6-3".
     */
    public record PedidoDeResultado(
            @Email @Size(max = 254) String rivalEmail,
            @NotNull Boolean won,
            @Size(max = 64) @Pattern(regexp = "^\\d{1,2}-\\d{1,2}(\\(\\d{1,2}\\))?( \\d{1,2}-\\d{1,2}(\\(\\d{1,2}\\))?){0,4}$",
                    message = "El marcador va por sets, por ejemplo 6-4 3-6 10-8.") String score) {
    }

    @PostMapping("/bookings/{id}/result")
    public ResponseEntity<Partido> cargar(Authentication auth, @PathVariable UUID id,
            @Valid @RequestBody PedidoDeResultado pedido) {
        Partido p = partidos.reportar(auth.getName(), id, pedido.rivalEmail(), pedido.won(), pedido.score());
        return ResponseEntity.created(URI.create("/api/matches/" + p.id())).body(p);
    }

    @GetMapping("/matches/mine")
    public List<Partido> mios(Authentication auth) {
        return partidos.mios(auth.getName());
    }

    @PostMapping("/matches/{id}/confirm")
    public Partido confirmar(Authentication auth, @PathVariable UUID id) {
        return partidos.confirmar(auth.getName(), id);
    }

    @PostMapping("/matches/{id}/reject")
    public Partido rechazar(Authentication auth, @PathVariable UUID id) {
        return partidos.rechazar(auth.getName(), id);
    }

    @GetMapping("/me/elo")
    public MiElo miElo(Authentication auth) {
        return partidos.miElo(auth.getName());
    }

    @GetMapping("/clubs/{id}/ranking")
    public List<Puesto> ranking(@PathVariable UUID id) {
        return partidos.ranking(id);
    }
}
