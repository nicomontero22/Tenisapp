package com.tenisreserve.club;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.tenisreserve.canchas.CanchasService;
import com.tenisreserve.canchas.Turno;
import com.tenisreserve.club.AccesoDeAdmin.Admin;
import com.tenisreserve.espejo.EspejoEnVivo;
import com.tenisreserve.reservas.ConsultaDeReservas;

/**
 * Fase 6: lo que el encargado del club maneja en el día. Toda regla sale de acá; el admin solo
 * toca su club (AccesoDeAdmin) y cada cambio de precios, bloqueos y reservas manuales queda en la
 * auditoría, en la misma transacción.
 */
@Service
public class PanelService {

    static final Set<Integer> DURACIONES = Set.of(60, 90, 120, 150);
    static final Set<String> MOTIVOS = Set.of("MAINTENANCE", "CLASS", "TOURNAMENT", "PRIVATE_EVENT");
    private static final BigDecimal PRECIO_MAXIMO = new BigDecimal("10000000");

    // ---------- lo que devuelve ----------

    public record Agenda(LocalDate date, String timezone, List<CanchaDelDia> courts) {
    }

    public record CanchaDelDia(UUID courtId, String courtName, List<ReservaDelDia> bookings, List<Bloqueo> blocks) {
    }

    /** holderName: el jugador que reservó, o el cliente de una reserva manual. */
    public record ReservaDelDia(UUID id, Instant startAt, Instant endAt, String status, String source,
            String holderName, String customerPhone, BigDecimal price, BigDecimal paid, int players,
            int checkedIn) {
    }

    public record Bloqueo(UUID id, UUID courtId, Instant startsAt, Instant endsAt, String reason, String note) {
    }

    public record Franja(int dayOfWeek, LocalTime startTime, LocalTime endTime, int durationMinutes, BigDecimal price) {
    }

    public record Cobro(UUID id, Instant receivedAt, UUID bookingId, String courtName, Instant bookingStartAt,
            String payerName, BigDecimal amount, String status, boolean deposit) {
    }

    /** collected: todo lo cobrado en el período; refunded: lo ya devuelto; net: la diferencia. */
    public record Cobros(LocalDate from, LocalDate to, List<Cobro> items, BigDecimal collected,
            BigDecimal refunded, BigDecimal net) {
    }

    public record Checkin(boolean enabled, Instant since) {
    }

    // ---------- pedidos ----------

    public record PedidoDeBloqueo(UUID courtId, Instant startsAt, Instant endsAt, String reason, String note) {
    }

    public record PedidoDeReservaManual(UUID courtId, Instant startAt, Integer durationMinutes, String customerName,
            String customerPhone) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final CanchasService canchas;
    private final AccesoDeAdmin acceso;
    private final Auditoria auditoria;
    private final ConsultaDeReservas consulta;
    private final EspejoEnVivo espejo;

    public PanelService(JdbcClient jdbc, Clock reloj, CanchasService canchas, AccesoDeAdmin acceso,
            Auditoria auditoria, ConsultaDeReservas consulta, EspejoEnVivo espejo) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.canchas = canchas;
        this.acceso = acceso;
        this.auditoria = auditoria;
        this.consulta = consulta;
        this.espejo = espejo;
    }

    // ---------- agenda ----------

    /** Reservas activas y bloqueos de cada cancha en un día (fecha local del club). */
    @Transactional(readOnly = true)
    public Agenda agenda(Admin admin, LocalDate fecha) {
        LocalDate hoy = LocalDate.ofInstant(reloj.instant(), admin.zona());
        if (fecha.isBefore(hoy.minusDays(366)) || fecha.isAfter(hoy.plusDays(366))) {
            throw invalido("FECHA_FUERA_DE_RANGO", "Elegí una fecha dentro del último año o del próximo.");
        }
        OffsetDateTime desde = utc(fecha.atStartOfDay(admin.zona()).toInstant());
        OffsetDateTime hasta = utc(fecha.plusDays(1).atStartOfDay(admin.zona()).toInstant());

        Map<UUID, CanchaDelDia> porCancha = new LinkedHashMap<>();
        jdbc.sql("SELECT id, name FROM courts WHERE club_id = :club AND active ORDER BY name")
                .param("club", admin.clubId())
                .query((rs, n) -> new CanchaDelDia(rs.getObject(1, UUID.class), rs.getString(2), new ArrayList<>(),
                        new ArrayList<>()))
                .list().forEach(c -> porCancha.put(c.courtId(), c));

        jdbc.sql("""
                SELECT b.id, b.court_id, b.start_at, b.end_at, b.status, b.source,
                       CASE WHEN b.source = 'MANUAL' THEN b.customer_name ELSE u.name END AS holder,
                       b.customer_phone, b.price,
                       COALESCE((SELECT sum(p.amount) FROM payments p
                                 WHERE p.booking_id = b.id AND p.status = 'APPROVED'), 0) AS paid,
                       (SELECT count(*) FROM booking_players bp WHERE bp.booking_id = b.id) AS players,
                       (SELECT count(*) FROM checkins ci WHERE ci.booking_id = b.id) AS checked_in
                FROM bookings b JOIN courts co ON co.id = b.court_id JOIN users u ON u.id = b.user_id
                WHERE co.club_id = :club AND co.active AND b.status IN ('HOLD', 'CONFIRMED')
                  AND b.start_at < :hasta AND b.end_at > :desde
                ORDER BY b.start_at
                """).param("club", admin.clubId()).param("desde", desde).param("hasta", hasta)
                .query(rs -> {
                    CanchaDelDia c = porCancha.get(rs.getObject("court_id", UUID.class));
                    if (c != null) {
                        c.bookings().add(new ReservaDelDia(rs.getObject("id", UUID.class), instante(rs, "start_at"),
                                instante(rs, "end_at"), rs.getString("status"), rs.getString("source"),
                                rs.getString("holder"), rs.getString("customer_phone"), rs.getBigDecimal("price"),
                                rs.getBigDecimal("paid"), rs.getInt("players"), rs.getInt("checked_in")));
                    }
                });

        bloqueos(admin, desde, hasta).forEach(b -> {
            CanchaDelDia c = porCancha.get(b.courtId());
            if (c != null) {
                c.blocks().add(b);
            }
        });
        return new Agenda(fecha, admin.zona().getId(), List.copyOf(porCancha.values()));
    }

    private List<Bloqueo> bloqueos(Admin admin, OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.sql("""
                SELECT bl.id, bl.court_id, bl.starts_at, bl.ends_at, bl.reason, bl.note
                FROM court_blocks bl JOIN courts co ON co.id = bl.court_id
                WHERE co.club_id = :club AND bl.starts_at < :hasta AND bl.ends_at > :desde
                ORDER BY bl.starts_at
                """).param("club", admin.clubId()).param("desde", desde).param("hasta", hasta)
                .query((rs, n) -> new Bloqueo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        instante(rs, "starts_at"), instante(rs, "ends_at"), rs.getString(5), rs.getString(6)))
                .list();
    }

    // ---------- bloqueos ----------

    /** Bloquea la cancha en un horario. Si ya hay reservas activas ahí, primero hay que cancelarlas. */
    @Transactional
    public Bloqueo bloquear(Admin admin, PedidoDeBloqueo p) {
        if (p.courtId() == null || p.startsAt() == null || p.endsAt() == null || p.reason() == null) {
            throw invalido("DATOS_INCOMPLETOS", "Falta la cancha, el horario o el motivo.");
        }
        acceso.canchaDelClub(admin, p.courtId());
        if (!MOTIVOS.contains(p.reason())) {
            throw invalido("MOTIVO_INVALIDO", "El motivo tiene que ser mantenimiento, clase, torneo o evento privado.");
        }
        if (!p.endsAt().isAfter(p.startsAt()) || Duration.between(p.startsAt(), p.endsAt()).toDays() > 31) {
            throw invalido("HORARIO_INVALIDO", "El bloqueo tiene que terminar después de empezar y durar hasta 31 días.");
        }
        String nota = recortar(p.note(), 255);
        // Ordena los cambios de la misma cancha (otro bloqueo o una reserva manual en paralelo).
        jdbc.sql("SELECT id FROM courts WHERE id = :id FOR UPDATE").param("id", p.courtId()).query(UUID.class).single();
        int reservas = jdbc.sql("""
                SELECT count(*) FROM bookings WHERE court_id = :c AND status IN ('HOLD', 'CONFIRMED')
                  AND start_at < :hasta AND end_at > :desde
                """).param("c", p.courtId()).param("desde", utc(p.startsAt())).param("hasta", utc(p.endsAt()))
                .query(Integer.class).single();
        if (reservas > 0) {
            throw new ErrorDeClub(HttpStatus.CONFLICT, "HAY_RESERVAS",
                    "Hay reservas en ese horario. Cancelalas primero o elegí otro horario.");
        }
        UUID id = jdbc.sql("""
                INSERT INTO court_blocks (court_id, starts_at, ends_at, reason, note, created_by)
                VALUES (:c, :desde, :hasta, :motivo, :nota, :admin) RETURNING id
                """).param("c", p.courtId()).param("desde", utc(p.startsAt())).param("hasta", utc(p.endsAt()))
                .param("motivo", p.reason()).param("nota", nota).param("admin", admin.id()).query(UUID.class).single();
        Map<String, Object> detalles = new LinkedHashMap<>();
        detalles.put("courtId", p.courtId());
        detalles.put("startsAt", p.startsAt().toString());
        detalles.put("endsAt", p.endsAt().toString());
        detalles.put("reason", p.reason());
        auditoria.registrar(admin.clubId(), admin.id(), Auditoria.BLOQUEO_CREADO, id, detalles);
        return new Bloqueo(id, p.courtId(), p.startsAt(), p.endsAt(), p.reason(), nota);
    }

    @Transactional
    public void desbloquear(Admin admin, UUID bloqueoId) {
        Bloqueo b = jdbc.sql("""
                DELETE FROM court_blocks bl USING courts co
                WHERE bl.id = :id AND co.id = bl.court_id AND co.club_id = :club
                RETURNING bl.id, bl.court_id, bl.starts_at, bl.ends_at, bl.reason, bl.note
                """).param("id", bloqueoId).param("club", admin.clubId())
                .query((rs, n) -> new Bloqueo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        instante(rs, "starts_at"), instante(rs, "ends_at"), rs.getString(5), rs.getString(6)))
                .optional().orElseThrow(() -> ErrorDeClub.noEncontrado("ese bloqueo"));
        Map<String, Object> detalles = new LinkedHashMap<>();
        detalles.put("courtId", b.courtId());
        detalles.put("startsAt", b.startsAt().toString());
        detalles.put("endsAt", b.endsAt().toString());
        detalles.put("reason", b.reason());
        auditoria.registrar(admin.clubId(), admin.id(), Auditoria.BLOQUEO_BORRADO, b.id(), detalles);
    }

    // ---------- precios ----------

    @Transactional(readOnly = true)
    public List<Franja> precios(Admin admin, UUID canchaId) {
        acceso.canchaDelClub(admin, canchaId);
        return franjas(canchaId);
    }

    private List<Franja> franjas(UUID canchaId) {
        return jdbc.sql("""
                SELECT day_of_week, start_time, end_time, duration_minutes, price FROM price_rules
                WHERE court_id = :c ORDER BY day_of_week, start_time, duration_minutes
                """).param("c", canchaId)
                .query((rs, n) -> new Franja(rs.getInt(1), rs.getObject(2, LocalTime.class),
                        rs.getObject(3, LocalTime.class), rs.getInt(4), rs.getBigDecimal(5)))
                .list();
    }

    /**
     * Reemplaza todas las franjas de precio de la cancha. Los turnos ya reservados mantienen su
     * precio; lo nuevo aplica a lo que se reserve desde ahora.
     */
    @Transactional
    public List<Franja> definirPrecios(Admin admin, UUID canchaId, List<Franja> nuevas) {
        acceso.canchaDelClub(admin, canchaId);
        validar(nuevas);
        jdbc.sql("SELECT id FROM courts WHERE id = :id FOR UPDATE").param("id", canchaId).query(UUID.class).single();
        List<Franja> antes = franjas(canchaId);
        jdbc.sql("DELETE FROM price_rules WHERE court_id = :c").param("c", canchaId).update();
        for (Franja f : nuevas) {
            jdbc.sql("""
                    INSERT INTO price_rules (court_id, day_of_week, start_time, end_time, duration_minutes, price)
                    VALUES (:c, :dia, :desde, :hasta, :duracion, :precio)
                    """).param("c", canchaId).param("dia", f.dayOfWeek()).param("desde", f.startTime())
                    .param("hasta", f.endTime()).param("duracion", f.durationMinutes()).param("precio", f.price())
                    .update();
        }
        List<Franja> despues = franjas(canchaId);
        Map<String, Object> detalles = new LinkedHashMap<>();
        detalles.put("courtId", canchaId);
        detalles.put("before", texto(antes));
        detalles.put("after", texto(despues));
        auditoria.registrar(admin.clubId(), admin.id(), Auditoria.PRECIOS, canchaId, detalles);
        return despues;
    }

    private static void validar(List<Franja> franjas) {
        if (franjas == null || franjas.size() > 200) {
            throw invalido("PRECIOS_INVALIDOS", "Mandá hasta 200 franjas de precio.");
        }
        for (int i = 0; i < franjas.size(); i++) {
            Franja f = franjas.get(i);
            if (f == null || f.startTime() == null || f.endTime() == null || f.price() == null
                    || f.dayOfWeek() < 1 || f.dayOfWeek() > 7 || !f.endTime().isAfter(f.startTime())
                    || !DURACIONES.contains(f.durationMinutes())
                    || f.price().signum() < 0 || f.price().compareTo(PRECIO_MAXIMO) > 0 || f.price().scale() > 2) {
                throw invalido("PRECIOS_INVALIDOS", "La franja " + (i + 1)
                        + " no es válida: día de 1 a 7, fin después del inicio, duración de 60, 90, 120 o 150 minutos y precio positivo.");
            }
            for (int j = 0; j < i; j++) {
                Franja o = franjas.get(j);
                if (o.dayOfWeek() == f.dayOfWeek() && o.durationMinutes() == f.durationMinutes()
                        && o.startTime().isBefore(f.endTime()) && f.startTime().isBefore(o.endTime())) {
                    throw invalido("PRECIOS_SUPERPUESTOS", "Las franjas " + (j + 1) + " y " + (i + 1)
                            + " se pisan: mismo día, misma duración y horarios cruzados.");
                }
            }
        }
    }

    private static List<String> texto(List<Franja> franjas) {
        return franjas.stream().map(f -> f.dayOfWeek() + " " + f.startTime() + "-" + f.endTime() + " "
                + f.durationMinutes() + "min $" + f.price().toPlainString()).toList();
    }

    // ---------- reserva manual ----------

    /**
     * Reserva para quien llama por teléfono: queda confirmada (paga en el club). El precio y el
     * horario salen de la disponibilidad, igual que en la app.
     */
    @Transactional
    public UUID reservaManual(Admin admin, PedidoDeReservaManual p) {
        if (p.courtId() == null || p.startAt() == null || p.durationMinutes() == null) {
            throw invalido("DATOS_INCOMPLETOS", "Falta la cancha, el horario o la duración.");
        }
        String nombre = recortar(p.customerName(), 120);
        if (nombre == null) {
            throw invalido("FALTA_EL_NOMBRE", "Poné el nombre de quien reserva.");
        }
        String telefono = recortar(p.customerPhone(), 32);
        if (telefono != null && !telefono.matches("[+0-9 ()-]{6,32}")) {
            throw invalido("TELEFONO_INVALIDO", "El teléfono solo puede tener números, espacios, +, - y paréntesis.");
        }
        acceso.canchaDelClub(admin, p.courtId());
        jdbc.sql("SELECT id FROM courts WHERE id = :id FOR UPDATE").param("id", p.courtId()).query(UUID.class).single();
        Turno turno = turno(admin, p.courtId(), p.startAt(), p.durationMinutes());
        switch (turno.status()) {
            case FREE -> { }
            case BOOKED -> throw tomado();
            case BLOCKED -> throw new ErrorDeClub(HttpStatus.CONFLICT, "TURNO_BLOQUEADO",
                    "La cancha está bloqueada en ese horario.");
            case PAST -> throw invalido("TURNO_PASADO", "Ese turno ya pasó.");
        }
        UUID id;
        try {
            id = jdbc.sql("""
                    INSERT INTO bookings (court_id, user_id, start_at, end_at, status, price, source,
                                          customer_name, customer_phone, online_amount)
                    VALUES (:c, :admin, :inicio, :fin, 'CONFIRMED', :precio, 'MANUAL', :nombre, :tel, 0)
                    RETURNING id
                    """).param("c", p.courtId()).param("admin", admin.id()).param("inicio", utc(turno.startAt()))
                    .param("fin", utc(turno.endAt())).param("precio", turno.price()).param("nombre", nombre)
                    .param("tel", telefono).query(UUID.class).single();
        } catch (DataAccessException e) {
            if ("23P01".equals(sqlState(e))) {
                throw tomado();
            }
            throw e;
        }
        Map<String, Object> detalles = new LinkedHashMap<>();
        detalles.put("courtId", p.courtId());
        detalles.put("startAt", turno.startAt().toString());
        detalles.put("durationMinutes", turno.durationMinutes());
        detalles.put("price", turno.price().toPlainString());
        detalles.put("customerName", nombre);
        auditoria.registrar(admin.clubId(), admin.id(), Auditoria.RESERVA_MANUAL, id, detalles);
        alConfirmar(() -> consulta.porId(id).ifPresent(f -> espejo.publicar(f.enVivo())));
        return id;
    }

    private Turno turno(Admin admin, UUID canchaId, Instant inicio, int duracion) {
        LocalDate fecha = LocalDate.ofInstant(inicio, admin.zona());
        CanchasService.Disponibilidad dia;
        try {
            dia = canchas.disponibilidad(canchaId, fecha).orElseThrow(() -> ErrorDeClub.noEncontrado("esa cancha"));
        } catch (ResponseStatusException e) {
            throw invalido("FECHA_FUERA_DE_RANGO", "Esa fecha todavía no se puede reservar.");
        }
        return dia.slots().stream().filter(t -> t.startAt().equals(inicio) && t.durationMinutes() == duracion)
                .findFirst().orElseThrow(() -> invalido("TURNO_INEXISTENTE", "Ese horario no es un turno de esta cancha."));
    }

    private static ErrorDeClub tomado() {
        return new ErrorDeClub(HttpStatus.CONFLICT, "TURNO_TOMADO", "Ese turno ya está reservado.");
    }

    // ---------- cobros ----------

    /** Lo cobrado online entre dos fechas (locales del club, inclusive), hasta 93 días. */
    @Transactional(readOnly = true)
    public Cobros cobros(Admin admin, LocalDate desde, LocalDate hasta) {
        if (hasta.isBefore(desde) || desde.plusDays(93).isBefore(hasta)) {
            throw invalido("PERIODO_INVALIDO", "Elegí un período de hasta 93 días.");
        }
        OffsetDateTime desdeUtc = utc(desde.atStartOfDay(admin.zona()).toInstant());
        OffsetDateTime hastaUtc = utc(hasta.plusDays(1).atStartOfDay(admin.zona()).toInstant());
        List<Cobro> items = jdbc.sql("""
                SELECT p.id, p.received_at, b.id AS booking_id, co.name AS court_name, b.start_at, u.name AS payer,
                       p.amount, p.status, b.deposit
                FROM payments p
                JOIN bookings b ON b.id = p.booking_id
                JOIN courts co ON co.id = b.court_id
                JOIN users u ON u.id = p.user_id
                WHERE co.club_id = :club AND p.status IN ('APPROVED', 'REFUND_PENDING', 'REFUNDED')
                  AND p.received_at >= :desde AND p.received_at < :hasta
                ORDER BY p.received_at, p.id
                LIMIT 5000
                """).param("club", admin.clubId()).param("desde", desdeUtc).param("hasta", hastaUtc)
                .query((rs, n) -> new Cobro(rs.getObject("id", UUID.class), instante(rs, "received_at"),
                        rs.getObject("booking_id", UUID.class), rs.getString("court_name"), instante(rs, "start_at"),
                        rs.getString("payer"), rs.getBigDecimal("amount"), rs.getString("status"),
                        rs.getBoolean("deposit")))
                .list();
        // Los totales salen de todo el período, aunque la lista se corte en 5000 filas.
        BigDecimal[] totales = jdbc.sql("""
                SELECT COALESCE(sum(p.amount), 0), COALESCE(sum(p.amount) FILTER (WHERE p.status = 'REFUNDED'), 0)
                FROM payments p JOIN bookings b ON b.id = p.booking_id JOIN courts co ON co.id = b.court_id
                WHERE co.club_id = :club AND p.status IN ('APPROVED', 'REFUND_PENDING', 'REFUNDED')
                  AND p.received_at >= :desde AND p.received_at < :hasta
                """).param("club", admin.clubId()).param("desde", desdeUtc).param("hasta", hastaUtc)
                .query((rs, n) -> new BigDecimal[] {rs.getBigDecimal(1), rs.getBigDecimal(2)}).single();
        return new Cobros(desde, hasta, items, totales[0], totales[1], totales[0].subtract(totales[1]));
    }

    // ---------- check-in del club ----------

    @Transactional(readOnly = true)
    public Checkin checkin(Admin admin) {
        Instant desde = jdbc.sql("SELECT checkin_enabled_at FROM clubs WHERE id = :id").param("id", admin.clubId())
                .query((rs, n) -> instante(rs, "checkin_enabled_at")).optional().orElse(null);
        return new Checkin(desde != null, desde);
    }

    /**
     * Prende o apaga el check-in del club. Prendido, al cerrar cada turno quien no hizo check-in
     * queda ausente; solo cuenta para los turnos que empiezan después de prenderlo.
     */
    @Transactional
    public Checkin definirCheckin(Admin admin, boolean prendido) {
        jdbc.sql("""
                UPDATE clubs SET checkin_enabled_at = CASE WHEN :prendido THEN COALESCE(checkin_enabled_at, :ahora) END,
                       updated_at = now()
                WHERE id = :id
                """).param("prendido", prendido).param("ahora", utc(reloj.instant())).param("id", admin.clubId())
                .update();
        auditoria.registrar(admin.clubId(), admin.id(), Auditoria.CHECKIN_ACTIVADO, admin.clubId(),
                Map.of("enabled", prendido));
        return checkin(admin);
    }

    // ---------- ayudas ----------

    static ErrorDeClub invalido(String codigo, String mensaje) {
        return new ErrorDeClub(HttpStatus.BAD_REQUEST, codigo, mensaje);
    }

    private static String recortar(String texto, int maximo) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        String limpio = texto.strip().replaceAll("\\p{Cntrl}", "");
        return limpio.length() > maximo ? limpio.substring(0, maximo) : limpio;
    }

    static OffsetDateTime utc(Instant instante) {
        return instante == null ? null : instante.atOffset(ZoneOffset.UTC);
    }

    static Instant instante(java.sql.ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    private static String sqlState(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private static void alConfirmar(Runnable accion) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accion.run();
                }
            });
        } else {
            accion.run();
        }
    }
}
