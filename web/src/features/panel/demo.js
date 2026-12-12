// Panel del club de demostración, en memoria. Imita las reglas del backend (bloqueos que no pisan
// reservas, precios sin franjas superpuestas, reserva manual en turno libre, códigos de ingreso
// de un solo uso) para probar el panel sin servidor. Solo se usa sin REACT_APP_API_URL.
import { ErrorDeReserva } from '../reservas/errores';

const MIN = 60 * 1000;
const ZONA = 'America/Argentina/Buenos_Aires';
const OFFSET_HORAS = 3; // Argentina: UTC-3 todo el año.
export const CODIGO_DEMO = 'TENIS2';

const CLUB = { id: 'demo-club', name: 'Club de Tenis Ejemplo', depositPercent: 50, waiveDepositHighScore: true };
const CANCHAS = [
  { id: 'demo-c1', name: 'Cancha 1' },
  { id: 'demo-c2', name: 'Cancha 2' },
  { id: 'demo-c3', name: 'Cancha 3 (techada)' },
];
const NOMBRES = ['Lucía Paz', 'Martín Gómez', 'Sofi Ruiz', 'Tomás Díaz', 'Caro Medina', 'Juan Pérez', 'Vale Sosa'];
const MOTIVOS = ['MAINTENANCE', 'CLASS', 'TOURNAMENT', 'PRIVATE_EVENT'];
const DURACIONES = [60, 90, 120, 150];

const reglasIniciales = (canchaId) => [1, 2, 3, 4, 5, 6, 7].flatMap((d) => (canchaId === 'demo-c3'
  ? [{ dayOfWeek: d, startTime: '08:00', endTime: '23:00', durationMinutes: 90, price: 24000 }]
  : [{ dayOfWeek: d, startTime: '08:00', endTime: '18:00', durationMinutes: 60, price: 15000 },
    { dayOfWeek: d, startTime: '18:00', endTime: '23:00', durationMinutes: 60, price: 20000 }]));

const aMin = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };
const localAUtc = (fecha, minutos) => {
  const [y, m, d] = fecha.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d, OFFSET_HORAS, 0) + minutos * MIN);
};
const diaIso = (fecha) => { const d = new Date(`${fecha}T12:00:00Z`).getUTCDay(); return d === 0 ? 7 : d; };
const fechaDe = (ms) => new Date(ms - OFFSET_HORAS * 60 * MIN).toISOString().slice(0, 10);
const hash = (texto) => { let h = 0; for (const c of texto) h = (h * 31 + c.charCodeAt(0)) % 9973; return h; };

let secuencia = 0;
const nuevoId = (p) => `${p}-${Date.now().toString(36)}-${(secuencia++).toString(36)}`;

export function crearDemoPanel({ latencia = 250, reloj = () => Date.now() } = {}) {
  const reglas = new Map(CANCHAS.map((c) => [c.id, reglasIniciales(c.id)]));
  const reservas = new Map();
  const bloqueos = new Map();
  const sembrados = new Set();
  const codigos = new Map(); // código -> { bookingId, nombre, usado }
  const auditoria = [];
  let checkin = { enabled: false, since: null };

  const esperar = (v) => new Promise((ok, mal) => setTimeout(() => (v instanceof Error ? mal(v) : ok(v)), latencia));
  const error = (codigo, mensaje, estado = 409) => new ErrorDeReserva(codigo, mensaje, estado);
  const cancha = (id) => CANCHAS.find((c) => c.id === id);
  const activa = (r) => r.status === 'HOLD' || r.status === 'CONFIRMED';
  const auditar = (action, entityId, details) => auditoria.unshift({
    id: nuevoId('au'), actorName: 'Vos (demo)', action, entityId, details, createdAt: new Date(reloj()).toISOString(),
  });

  function turnosDelDia(courtId, fecha) {
    return reglas.get(courtId).filter((r) => r.dayOfWeek === diaIso(fecha)).flatMap((r) => {
      const salida = [];
      for (let m = aMin(r.startTime); m + r.durationMinutes <= aMin(r.endTime); m += r.durationMinutes) {
        salida.push({ inicio: localAUtc(fecha, m), fin: localAUtc(fecha, m + r.durationMinutes), regla: r });
      }
      return salida;
    });
  }

  /** Reservas "de la app" fijas por día, para que la agenda se vea viva. */
  function sembrar(fecha) {
    if (sembrados.has(fecha)) return;
    sembrados.add(fecha);
    CANCHAS.forEach((c) => turnosDelDia(c.id, fecha).forEach((t, i) => {
      if (hash(`${fecha}${c.id}${i}`) % 3 !== 0) return;
      const id = nuevoId('demo-r');
      const precio = t.regla.price;
      reservas.set(id, {
        id, courtId: c.id, startAt: t.inicio.toISOString(), endAt: t.fin.toISOString(), status: 'CONFIRMED',
        source: 'APP', holderName: NOMBRES[hash(id) % NOMBRES.length], customerPhone: null,
        price: precio, paid: hash(`${id}p`) % 2 ? precio : precio / 2, players: 2, checkedIn: 0,
      });
    }));
    if (fecha === fechaDe(reloj()) && ![...codigos.values()].length) {
      // Un turno que arranca en la próxima media hora, con un código para probar el ingreso.
      const inicio = Math.ceil((reloj() + 10 * MIN) / (30 * MIN)) * 30 * MIN;
      const id = nuevoId('demo-r');
      reservas.set(id, {
        id, courtId: 'demo-c2', startAt: new Date(inicio).toISOString(), endAt: new Date(inicio + 60 * MIN).toISOString(),
        status: 'CONFIRMED', source: 'APP', holderName: 'Lucía Paz', customerPhone: null, price: 15000, paid: 15000,
        players: 2, checkedIn: 0,
      });
      codigos.set(CODIGO_DEMO, { bookingId: id, nombre: 'Lucía Paz', usado: false });
    }
  }

  const choca = (courtId, desde, hasta, ignorar) => [...reservas.values()].some((r) => r.courtId === courtId && activa(r)
    && r.id !== ignorar && Date.parse(r.startAt) < hasta && desde < Date.parse(r.endAt));
  const bloqueado = (courtId, desde, hasta) => [...bloqueos.values()].some((b) => b.courtId === courtId
    && Date.parse(b.startsAt) < hasta && desde < Date.parse(b.endsAt));

  function agenda(fecha) {
    sembrar(fecha);
    const desde = localAUtc(fecha, 0).getTime();
    const hasta = desde + 24 * 60 * MIN;
    const enElDia = (a, b) => Date.parse(a) < hasta && desde < Date.parse(b);
    return {
      date: fecha, timezone: ZONA,
      courts: CANCHAS.map((c) => ({
        courtId: c.id, courtName: c.name,
        bookings: [...reservas.values()].filter((r) => r.courtId === c.id && enElDia(r.startAt, r.endAt) && activa(r))
          .sort((a, b) => a.startAt.localeCompare(b.startAt)),
        blocks: [...bloqueos.values()].filter((b) => b.courtId === c.id && enElDia(b.startsAt, b.endsAt))
          .sort((a, b) => a.startsAt.localeCompare(b.startsAt)),
      })),
    };
  }

  function disponibilidad(courtId, fecha) {
    sembrar(fecha);
    const ahora = reloj();
    return {
      courtId, date: fecha, timezone: ZONA,
      slots: turnosDelDia(courtId, fecha).map((t) => {
        const a = t.inicio.getTime(); const b = t.fin.getTime();
        let status = 'FREE';
        if (a <= ahora) status = 'PAST';
        else if (bloqueado(courtId, a, b)) status = 'BLOCKED';
        else if (choca(courtId, a, b)) status = 'BOOKED';
        return { startAt: t.inicio.toISOString(), endAt: t.fin.toISOString(), durationMinutes: t.regla.durationMinutes, price: t.regla.price, status };
      }),
    };
  }

  function bloquear(p) {
    if (!cancha(p.courtId) || !p.startsAt || !p.endsAt || !MOTIVOS.includes(p.reason)) {
      throw error('MOTIVO_INVALIDO', 'Elegí la cancha, el horario y el motivo.', 400);
    }
    const a = Date.parse(p.startsAt); const b = Date.parse(p.endsAt);
    if (!(b > a)) throw error('HORARIO_INVALIDO', 'El bloqueo tiene que terminar después de empezar.', 400);
    sembrar(fechaDe(a));
    if (choca(p.courtId, a, b)) {
      throw error('HAY_RESERVAS', 'Ese horario tiene reservas. Cancelalas primero o elegí otro horario.');
    }
    const id = nuevoId('demo-b');
    const bloque = { id, courtId: p.courtId, startsAt: new Date(a).toISOString(), endsAt: new Date(b).toISOString(), reason: p.reason, note: p.note || null };
    bloqueos.set(id, bloque);
    auditar('BLOCK_CREATED', id, { courtId: p.courtId, reason: p.reason, startsAt: bloque.startsAt, endsAt: bloque.endsAt });
    return bloque;
  }

  function definirPrecios(courtId, nuevas) {
    nuevas.forEach((f, i) => {
      if (!(f.dayOfWeek >= 1 && f.dayOfWeek <= 7) || !DURACIONES.includes(f.durationMinutes)
        || !(aMin(f.endTime) > aMin(f.startTime)) || !(f.price >= 0)) {
        throw error('PRECIOS_INVALIDOS', `La franja ${i + 1} tiene algún dato que no va.`, 400);
      }
      nuevas.slice(0, i).forEach((o, j) => {
        if (o.dayOfWeek === f.dayOfWeek && o.durationMinutes === f.durationMinutes
          && aMin(o.startTime) < aMin(f.endTime) && aMin(f.startTime) < aMin(o.endTime)) {
          throw error('PRECIOS_SUPERPUESTOS', `Las franjas ${j + 1} y ${i + 1} se pisan el mismo día.`, 400);
        }
      });
    });
    reglas.set(courtId, nuevas.map((f) => ({ ...f, startTime: f.startTime.slice(0, 5), endTime: f.endTime.slice(0, 5) })));
    auditar('PRICES_UPDATED', courtId, { courtId });
    return reglas.get(courtId);
  }

  function reservaManual(p) {
    const nombre = (p.customerName || '').trim();
    if (!nombre) throw error('FALTA_EL_NOMBRE', 'Poné el nombre de quien reserva.', 400);
    if (p.customerPhone && !/^\+?[0-9 ]{8,20}$/.test(p.customerPhone)) {
      throw error('TELEFONO_INVALIDO', 'El teléfono no parece válido.', 400);
    }
    const fecha = fechaDe(Date.parse(p.startAt));
    const turno = disponibilidad(p.courtId, fecha).slots
      .find((s) => s.startAt === new Date(p.startAt).toISOString() && s.durationMinutes === p.durationMinutes);
    if (!turno) throw error('TURNO_INEXISTENTE', 'Ese turno no existe en la grilla de la cancha.', 400);
    if (turno.status === 'PAST') throw error('TURNO_PASADO', 'Ese turno ya pasó.');
    if (turno.status === 'BLOCKED') throw error('TURNO_BLOQUEADO', 'Ese horario está bloqueado.');
    if (turno.status === 'BOOKED') throw error('TURNO_TOMADO', 'Alguien tomó ese turno recién.');
    const id = nuevoId('demo-m');
    const r = {
      id, courtId: p.courtId, startAt: turno.startAt, endAt: turno.endAt, status: 'CONFIRMED', source: 'MANUAL',
      holderName: nombre, customerPhone: p.customerPhone || null, price: turno.price, paid: 0, players: 0, checkedIn: 0,
    };
    reservas.set(id, r);
    auditar('MANUAL_BOOKING_CREATED', id, { courtId: p.courtId, startAt: turno.startAt, customerName: nombre });
    return { ...r, courtName: cancha(p.courtId).name };
  }

  function cobros(desde, hasta) {
    const items = [];
    for (let t = Date.parse(`${desde}T12:00:00Z`); t <= Date.parse(`${hasta}T12:00:00Z`); t += 24 * 60 * MIN) {
      sembrar(new Date(t).toISOString().slice(0, 10));
    }
    const a = localAUtc(desde, 0).getTime();
    const b = localAUtc(hasta, 24 * 60).getTime();
    [...reservas.values()].filter((r) => r.source === 'APP' && r.paid > 0 && Date.parse(r.startAt) >= a && Date.parse(r.startAt) < b)
      .forEach((r) => items.push({
        id: `pago-${r.id}`, receivedAt: new Date(Date.parse(r.startAt) - 26 * 60 * MIN).toISOString(), bookingId: r.id,
        courtName: cancha(r.courtId).name, bookingStartAt: r.startAt, payerName: r.holderName, amount: r.paid,
        status: hash(r.id) % 11 === 0 ? 'REFUNDED' : 'APPROVED', deposit: r.paid < r.price,
      }));
    items.sort((x, y) => y.receivedAt.localeCompare(x.receivedAt));
    const collected = items.reduce((s, i) => s + i.amount, 0);
    const refunded = items.filter((i) => i.status === 'REFUNDED').reduce((s, i) => s + i.amount, 0);
    return { from: desde, to: hasta, items, collected, refunded, net: collected - refunded };
  }

  function registrar(codigo) {
    const c = String(codigo || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
    const pase = codigos.get(c);
    if (!pase) throw error('CODIGO_INVALIDO', 'Ese código no es de una reserva de este club.', 404);
    if (pase.usado) throw error('CODIGO_USADO', 'Ese código ya se usó.');
    const r = reservas.get(pase.bookingId);
    if (!r || r.status !== 'CONFIRMED') throw error('RESERVA_NO_ACTIVA', 'La reserva ya no está activa.');
    pase.usado = true;
    r.checkedIn += 1;
    return {
      bookingId: r.id, courtName: cancha(r.courtId).name, startAt: r.startAt, playerName: pase.nombre,
      method: c.length > 8 ? 'QR' : 'CODE', checkedInAt: new Date(reloj()).toISOString(),
    };
  }

  const rutas = [
    ['GET', /^\/club-admin\/clubs$/, () => [CLUB]],
    ['GET', /^\/club-admin\/clubs\/[^/]+\/agenda\?date=(\d{4}-\d{2}-\d{2})$/, (m) => agenda(m[1])],
    ['POST', /^\/club-admin\/clubs\/[^/]+\/blocks$/, (m, b) => bloquear(b)],
    ['DELETE', /^\/club-admin\/clubs\/[^/]+\/blocks\/([^/]+)$/, (m) => {
      const bl = bloqueos.get(m[1]);
      if (!bl) throw error('NO_ENCONTRADO', 'Ese bloqueo ya no existe.', 404);
      bloqueos.delete(m[1]);
      auditar('BLOCK_DELETED', m[1], { courtId: bl.courtId, reason: bl.reason, startsAt: bl.startsAt });
      return null;
    }],
    ['GET', /^\/club-admin\/clubs\/[^/]+\/courts\/([^/]+)\/prices$/, (m) => reglas.get(m[1])],
    ['PUT', /^\/club-admin\/clubs\/[^/]+\/courts\/([^/]+)\/prices$/, (m, b) => definirPrecios(m[1], b.rules || [])],
    ['POST', /^\/club-admin\/clubs\/[^/]+\/bookings$/, (m, b) => reservaManual(b)],
    ['GET', /^\/club-admin\/clubs\/[^/]+\/payments\?from=([\d-]+)&to=([\d-]+)$/, (m) => cobros(m[1], m[2])],
    ['GET', /^\/club-admin\/clubs\/[^/]+\/audit\?limit=(\d+)$/, (m) => auditoria.slice(0, Number(m[1]))],
    ['GET', /^\/club-admin\/clubs\/[^/]+\/checkin$/, () => checkin],
    ['PUT', /^\/club-admin\/clubs\/[^/]+\/checkin$/, (m, b) => {
      checkin = b.enabled ? { enabled: true, since: checkin.since || new Date(reloj()).toISOString() } : { enabled: false, since: null };
      auditar('CHECKIN_SETTINGS_UPDATED', CLUB.id, { enabled: Boolean(b.enabled) });
      return checkin;
    }],
    ['POST', /^\/club-admin\/clubs\/[^/]+\/checkins$/, (m, b) => registrar(b.code)],
    ['GET', /^\/courts\/([^/]+)\/availability\?date=([\d-]+)$/, (m) => disponibilidad(m[1], m[2])],
    ['POST', /^\/bookings\/([^/]+)\/cancel$/, (m) => {
      const r = reservas.get(m[1]);
      if (!r || !activa(r)) throw error('NO_ENCONTRADO', 'Esa reserva ya no está activa.', 404);
      r.status = 'CANCELLED';
      auditar('BOOKING_CANCELLED_BY_CLUB', r.id, { courtId: r.courtId, startAt: r.startAt });
      return { ...r };
    }],
  ];

  function llamar(metodo, url, body) {
    try {
      const ruta = rutas.find(([m, re]) => m === metodo && re.test(url));
      if (!ruta) throw error('NO_ENCONTRADO', 'No existe.', 404);
      return esperar(ruta[2](url.match(ruta[1]), body || {}));
    } catch (e) {
      return esperar(e);
    }
  }

  return {
    get: (url) => llamar('GET', url),
    post: (url, body) => llamar('POST', url, body),
    put: (url, body) => llamar('PUT', url, body),
    del: (url) => llamar('DELETE', url),
  };
}
