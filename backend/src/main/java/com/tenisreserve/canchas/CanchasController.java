package com.tenisreserve.canchas;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.tenisreserve.canchas.CanchasService.Cancha;
import com.tenisreserve.canchas.CanchasService.Club;
import com.tenisreserve.canchas.CanchasService.Disponibilidad;

/**
 * Fase 2: clubes, canchas y turnos libres. Solo lectura, con token como todo /api.
 * Los ids son UUID (un id mal formado da 400) y la fecha va como YYYY-MM-DD, en la hora local del club.
 */
@RestController
@RequestMapping("/api")
public class CanchasController {

    private final CanchasService canchas;

    public CanchasController(CanchasService canchas) {
        this.canchas = canchas;
    }

    @GetMapping("/clubs")
    public List<Club> clubes() {
        return canchas.clubes();
    }

    @GetMapping("/clubs/{clubId}/courts")
    public List<Cancha> canchas(@PathVariable UUID clubId) {
        return canchas.canchas(clubId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/courts/{courtId}/availability")
    public Disponibilidad disponibilidad(@PathVariable UUID courtId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return canchas.disponibilidad(courtId, date)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
