package com.tenisreserve.club;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.tenisreserve.club.PanelService.Agenda;
import com.tenisreserve.club.PanelService.Bloqueo;
import com.tenisreserve.club.PanelService.Checkin;
import com.tenisreserve.club.PanelService.Cobros;
import com.tenisreserve.club.PanelService.Franja;
import com.tenisreserve.club.PanelService.PedidoDeBloqueo;
import com.tenisreserve.club.PanelService.PedidoDeReservaManual;
import com.tenisreserve.reservas.ConsultaDeReservas;
import com.tenisreserve.reservas.Reserva;

/**
 * Panel del club (Fase 6). SecurityConfig exige el rol CLUB_ADMIN y la verificación en dos pasos
 * para /api/club-admin/**; acá además cada pedido se limita al club del admin (otro club da 404).
 */
@RestController
@RequestMapping("/api/club-admin/clubs/{clubId}")
public class PanelController {

    private final AccesoDeAdmin acceso;
    private final PanelService panel;
    private final CheckinService checkins;
    private final Auditoria auditoria;
    private final ConsultaDeReservas consulta;

    public PanelController(AccesoDeAdmin acceso, PanelService panel, CheckinService checkins, Auditoria auditoria,
            ConsultaDeReservas consulta) {
        this.acceso = acceso;
        this.panel = panel;
        this.checkins = checkins;
        this.auditoria = auditoria;
        this.consulta = consulta;
    }

    @GetMapping("/agenda")
    public Agenda agenda(Authentication auth, @PathVariable UUID clubId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return panel.agenda(acceso.de(auth.getName(), clubId), date);
    }

    @PostMapping("/blocks")
    @ResponseStatus(HttpStatus.CREATED)
    public Bloqueo bloquear(Authentication auth, @PathVariable UUID clubId, @RequestBody PedidoDeBloqueo pedido) {
        return panel.bloquear(acceso.de(auth.getName(), clubId), pedido);
    }

    @DeleteMapping("/blocks/{blockId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desbloquear(Authentication auth, @PathVariable UUID clubId, @PathVariable UUID blockId) {
        panel.desbloquear(acceso.de(auth.getName(), clubId), blockId);
    }

    @GetMapping("/courts/{courtId}/prices")
    public List<Franja> precios(Authentication auth, @PathVariable UUID clubId, @PathVariable UUID courtId) {
        return panel.precios(acceso.de(auth.getName(), clubId), courtId);
    }

    public record PedidoDePrecios(List<Franja> rules) {
    }

    @PutMapping("/courts/{courtId}/prices")
    public List<Franja> definirPrecios(Authentication auth, @PathVariable UUID clubId, @PathVariable UUID courtId,
            @RequestBody PedidoDePrecios pedido) {
        return panel.definirPrecios(acceso.de(auth.getName(), clubId), courtId, pedido.rules());
    }

    /** Reserva manual (paga en el club). Para cancelarla se usa POST /api/bookings/{id}/cancel. */
    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public Reserva reservaManual(Authentication auth, @PathVariable UUID clubId,
            @RequestBody PedidoDeReservaManual pedido) {
        UUID id = panel.reservaManual(acceso.de(auth.getName(), clubId), pedido);
        return consulta.vista(consulta.porId(id).orElseThrow());
    }

    @GetMapping("/payments")
    public Cobros cobros(Authentication auth, @PathVariable UUID clubId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return panel.cobros(acceso.de(auth.getName(), clubId), from, to);
    }

    @GetMapping("/audit")
    public List<Auditoria.Entrada> auditoria(Authentication auth, @PathVariable UUID clubId,
            @RequestParam(defaultValue = "50") int limit) {
        return auditoria.ultimas(acceso.de(auth.getName(), clubId).clubId(), Math.max(1, Math.min(limit, 200)));
    }

    @GetMapping("/checkin")
    public Checkin checkin(Authentication auth, @PathVariable UUID clubId) {
        return panel.checkin(acceso.de(auth.getName(), clubId));
    }

    public record PedidoDeCheckin(boolean enabled) {
    }

    @PutMapping("/checkin")
    public Checkin definirCheckin(Authentication auth, @PathVariable UUID clubId, @RequestBody PedidoDeCheckin pedido) {
        return panel.definirCheckin(acceso.de(auth.getName(), clubId), pedido.enabled());
    }

    /** El encargado escanea el QR del jugador o tipea su código corto. Body: {"code": "..."}. */
    @PostMapping("/checkins")
    public CheckinService.Ingreso registrarIngreso(Authentication auth, @PathVariable UUID clubId,
            @RequestBody Map<String, String> pedido) {
        return checkins.registrar(acceso.de(auth.getName(), clubId), pedido.get("code"));
    }
}
