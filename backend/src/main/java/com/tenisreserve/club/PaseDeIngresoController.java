package com.tenisreserve.club;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** El jugador pide su pase de ingreso (QR y código corto) para una reserva confirmada en la que juega. */
@RestController
public class PaseDeIngresoController {

    private final CheckinService checkins;

    public PaseDeIngresoController(CheckinService checkins) {
        this.checkins = checkins;
    }

    @GetMapping("/api/bookings/{id}/pass")
    public CheckinService.Pase pase(Authentication auth, @PathVariable UUID id) {
        return checkins.pase(auth.getName(), id);
    }
}
