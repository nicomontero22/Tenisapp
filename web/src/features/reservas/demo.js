// Backend de demostración en memoria: imita las reglas de Spring Boot (HOLD de 10 minutos, máximo 2
// HOLD, lista de espera con oferta de 5 minutos al primero de la fila) para probar la experiencia
// sin servidor. Solo se usa cuando no hay REACT_APP_API_URL. Nada de esto es fuente de verdad.
import { ErrorDeReserva } from './errores';

const MIN = 60 * 1000;
const ZONA = 'America/Argentina/Buenos_Aires';
const OFFSET_HORAS = 3; // Argentina: UTC-3 todo el año.

const CLUB = {
  id: 'demo-club', name: 'Club de Tenis Ejemplo', address: 'Av. Siempre Viva 742, Córdoba',
  phone: '+54 351 555 0000', timezone: ZONA,
};
const CANCHAS = [
  { id: 'demo-c1', name: 'Cancha 1', surface: 'CLAY', covered: false, hasLights: true },
  { id: 'demo-c2', name: 'Cancha 2', surface: 'CLAY', covered: false, hasLights: true },
  { id: 'demo-c3', name: 'Cancha 3 (techada)', surface: 'HARD', covered: true, hasLights: true },
];

const franjas = (canchaId) => (canchaId === 'demo-c3'
  ? [{ desde: 8, hasta: 23, min: 90, precio: 24000 }]
  : [{ desde: 8, hasta: 18, min: 60, precio: 15000 }, { desde: 18, hasta: 23, min: 60, precio: 20000 }]);

const localAUtc = (fecha, minutos) => {
  const [y, m, d] = fecha.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d, OFFSET_HORAS, 0) + minutos * MIN);
};

/** Turnos ocupados "por otros", fijos por día y cancha para que la grilla se vea viva. */
const ocupadoPorOtro = (fecha, canchaId, minutos) => {
  let h = 0;
  for (const c of `${fecha}${canchaId}${minutos}`) h = (h * 31 + c.charCodeAt(0)) % 1000;
  return h % 4 === 0;
};

let secuencia = 0;
const nuevoId = (prefijo) => `${prefijo}-${Date.now().toString(36)}-${(secuencia++).toString(36)}`;

export function crearDemo({ latencia = 280, reloj = () => Date.now(), liberarEsperaEn = 12000 } = {}) {
  const reservas = new Map();
  const esperas = new Map();
  const ajenas = new Map(); // turnos de "otro jugador" que se van a liberar para mostrar la lista de espera
  const liberados = new Set();

  const esperar = (valor) => new Promise((ok, mal) => setTimeout(
    () => (valor instanceof Error ? mal(valor) : ok(valor)), latencia));
  const error = (codigo, mensaje, estado = 409) => new ErrorDeReserva(codigo, mensaje, estado);

  const cancha = (id) => CANCHAS.find((c) => c.id === id);
  const activa = (r) => r.status === 'HOLD' || r.status === 'CONFIRMED';

  function vista(r) {
    const ahora = reloj();
    const c = cancha(r.courtId);
    const inicio = Date.parse(r.startAt);
    const libreHasta = inicio - 24 * 60 * MIN;
    const cancelable = activa(r) && ahora < inicio;
    return {
      ...r,
      clubId: CLUB.id, clubName: CLUB.name, clubTimezone: ZONA, courtName: c.name, surface: c.surface,
      durationMinutes: (Date.parse(r.endAt) - inicio) / MIN,
      freeCancellationUntil: new Date(libreHasta).toISOString(),
      cancellable: cancelable,
      lateIfCancelledNow: cancelable && r.status === 'CONFIRMED' && ahora >= libreHasta,
      paymentRequirement: 'DEPOSIT_WAIVABLE',
    };
  }

  function vistaEspera(e) {
    const fila = [...esperas.values()].filter((o) => o.courtId === e.courtId && o.startAt === e.startAt
      && (o.status === 'WAITING' || o.status === 'OFFERED'));
    const activaE = e.status === 'WAITING' || e.status === 'OFFERED';
    return {
      ...e, clubId: CLUB.id, clubName: CLUB.name, clubTimezone: ZONA, courtName: cancha(e.courtId).name,
      position: activaE ? fila.filter((o) => o.position < e.position).length + 1 : null,
      waitingCount: fila.length,
    };
  }

  function ofrecer(courtId, startAt, endAt, precio) {
    const ahora = reloj();
    const siguiente = [...esperas.values()]
      .filter((e) => e.courtId === courtId && e.startAt === startAt && e.status === 'WAITING')
      .sort((a, b) => a.position - b.position)[0];
    if (!siguiente) return;
    // La oferta cuenta para el máximo de 2 HOLD: con 2 sin pagar, en el servidor pasa al siguiente.
    if ([...reservas.values()].filter((r) => r.status === 'HOLD').length >= 2) return;
    const ocupado = [...reservas.values()].some((r) => activa(r) && r.courtId === courtId && r.startAt === startAt);
    if (ocupado) return;
    const plazo = new Date(Math.min(ahora + 5 * MIN, Date.parse(startAt))).toISOString();
    const r = {
      id: nuevoId('res'), courtId, startAt, endAt, status: 'HOLD', holdExpiresAt: plazo, price: precio,
      fromWaitlist: true, createdAt: new Date(ahora).toISOString(),
    };
    reservas.set(r.id, r);
    Object.assign(siguiente, { status: 'OFFERED', offeredUntil: plazo, offeredBookingId: r.id });
  }

  /** Lo que en el servidor hace la tarea programada. */
  function procesar() {
    const ahora = reloj();
    for (const r of reservas.values()) {
      if (r.status === 'HOLD' && Date.parse(r.holdExpiresAt) <= ahora) {
        r.status = 'EXPIRED';
        const oferta = [...esperas.values()].find((e) => e.offeredBookingId === r.id && e.status === 'OFFERED');
        if (oferta) oferta.status = 'EXPIRED';
        ofrecer(r.courtId, r.startAt, r.endAt, r.price);
      }
    }
    for (const [clave, a] of ajenas) {
      if (a.liberaEn <= ahora) {
        ajenas.delete(clave);
        liberados.add(clave);
        ofrecer(a.courtId, a.startAt, a.endAt, a.price);
      }
    }
  }

  function turnos(courtId, fecha) {
    const ahora = reloj();
    const lista = [];
    for (const f of franjas(courtId)) {
      for (let m = f.desde * 60; m + f.min <= f.hasta * 60; m += f.min) {
        const inicio = localAUtc(fecha, m);
        const fin = new Date(inicio.getTime() + f.min * MIN);
        const startAt = inicio.toISOString();
        const nuestra = [...reservas.values()].some((r) => r.courtId === courtId && activa(r)
          && Date.parse(r.startAt) < fin.getTime() && inicio.getTime() < Date.parse(r.endAt));
        const ajena = ocupadoPorOtro(fecha, courtId, m) && !liberados.has(`${courtId}|${startAt}`);
        let status = 'FREE';
        if (inicio.getTime() < ahora) status = 'PAST';
        else if (nuestra || ajena) status = 'BOOKED';
        lista.push({ startAt, endAt: fin.toISOString(), durationMinutes: f.min, price: f.precio, status, available: status === 'FREE' });
      }
    }
    return lista;
  }

  function get(url) {
    procesar();
    let m;
    if (url === '/clubs') return esperar([CLUB]);
    if ((m = url.match(/^\/clubs\/([^/]+)\/courts$/))) return esperar(m[1] === CLUB.id ? CANCHAS : error('NO', 'Club inexistente', 404));
    if ((m = url.match(/^\/courts\/([^/]+)\/availability\?date=(\d{4}-\d{2}-\d{2})$/))) {
      return esperar({ courtId: m[1], date: m[2], timezone: ZONA, slots: turnos(m[1], m[2]) });
    }
    if (url === '/bookings/mine') {
      const ahora = reloj();
      const todas = [...reservas.values()].map(vista);
      const upcoming = todas.filter((r) => activa(r) && Date.parse(r.endAt) > ahora)
        .sort((a, b) => a.startAt.localeCompare(b.startAt));
      const past = todas.filter((r) => !upcoming.includes(r)).sort((a, b) => b.startAt.localeCompare(a.startAt));
      return esperar({ upcoming, past });
    }
    if ((m = url.match(/^\/bookings\/([^/]+)$/))) {
      const r = reservas.get(m[1]);
      return esperar(r ? vista(r) : error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
    }
    if (url === '/waitlist/mine') {
      return esperar([...esperas.values()].map(vistaEspera).sort((a, b) => a.startAt.localeCompare(b.startAt)));
    }
    return esperar(error('ERROR', 'Ruta desconocida', 404));
  }

  function post(url, body) {
    procesar();
    const ahora = reloj();
    let m;
    if (url === '/bookings') {
      const t = buscarTurno(body);
      if (t instanceof Error) return esperar(t);
      if (t.status === 'BOOKED') return esperar(error('TURNO_TOMADO', 'Ese turno lo acaba de tomar otra persona. Podés anotarte en la lista de espera.'));
      if (t.status === 'PAST') return esperar(error('TURNO_PASADO', 'Ese turno ya pasó.', 400));
      const holds = [...reservas.values()].filter((r) => r.status === 'HOLD').length;
      if (holds >= 2) return esperar(error('MAXIMO_DE_HOLDS', 'Ya tenés 2 turnos esperando pago. Pagá o soltá uno para tomar otro.'));
      const r = {
        id: nuevoId('res'), courtId: body.courtId, startAt: t.startAt, endAt: t.endAt, status: 'HOLD',
        holdExpiresAt: new Date(ahora + 10 * MIN).toISOString(), price: t.price, fromWaitlist: false,
        createdAt: new Date(ahora).toISOString(),
      };
      reservas.set(r.id, r);
      return esperar(vista(r));
    }
    if ((m = url.match(/^\/bookings\/([^/]+)\/cancel$/))) {
      const r = reservas.get(m[1]);
      if (!r) return esperar(error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
      if (!activa(r)) return esperar(error('NO_CANCELABLE', 'Esta reserva ya no está activa.'));
      r.status = 'CANCELLED';
      r.cancelledAt = new Date(ahora).toISOString();
      const oferta = [...esperas.values()].find((e) => e.offeredBookingId === r.id && e.status === 'OFFERED');
      if (oferta) oferta.status = 'LEFT';
      ofrecer(r.courtId, r.startAt, r.endAt, r.price);
      return esperar(vista(r));
    }
    if ((m = url.match(/^\/courts\/([^/]+)\/waitlist$/))) {
      const t = buscarTurno({ ...body, courtId: m[1] });
      if (t instanceof Error) return esperar(t);
      if (t.status === 'FREE') return esperar(error('TURNO_LIBRE', '¡Ese turno está libre! Reservalo directamente.'));
      const mias = [...esperas.values()].filter((e) => e.status === 'WAITING' || e.status === 'OFFERED');
      if (mias.length >= 3) return esperar(error('MAXIMO_EN_LISTA', 'Ya estás esperando 3 turnos. Salí de alguno para anotarte en otro.'));
      if ([...reservas.values()].some((r) => activa(r) && r.courtId === m[1] && r.startAt === t.startAt)) {
        return esperar(error('YA_ES_TUYO', 'Ese turno ya es tuyo.'));
      }
      if (mias.some((e) => e.courtId === m[1] && e.startAt === t.startAt)) {
        return esperar(error('YA_ANOTADO', 'Ya estás en la lista de espera de este turno.'));
      }
      // En la demo, quien tiene el turno lo suelta a los pocos segundos: así se ve la oferta llegar.
      const fila = [...esperas.values()].filter((e) => e.courtId === m[1] && e.startAt === t.startAt);
      const e = {
        id: nuevoId('esp'), courtId: m[1], startAt: t.startAt, endAt: t.endAt, status: 'WAITING',
        position: fila.length + 1, offeredUntil: null, offeredBookingId: null, createdAt: new Date(ahora).toISOString(),
      };
      esperas.set(e.id, e);
      if (!ajenas.has(`${m[1]}|${t.startAt}`)) {
        ajenas.set(`${m[1]}|${t.startAt}`, { courtId: m[1], startAt: t.startAt, endAt: t.endAt, price: t.price, liberaEn: ahora + liberarEsperaEn });
      }
      return esperar(vistaEspera(e));
    }
    if ((m = url.match(/^\/waitlist\/([^/]+)\/accept$/))) {
      const e = esperas.get(m[1]);
      if (!e) return esperar(error('NO_ENCONTRADA', 'No encontramos ese lugar en la lista de espera.', 404));
      if (e.status !== 'OFFERED') return esperar(error('SIN_OFERTA', 'Todavía no se liberó este turno para vos.'));
      if (Date.parse(e.offeredUntil) <= ahora) return esperar(error('OFERTA_VENCIDA', 'Se venció el plazo para tomar este turno.'));
      const r = reservas.get(e.offeredBookingId);
      r.holdExpiresAt = new Date(ahora + 10 * MIN).toISOString();
      e.status = 'ACCEPTED';
      return esperar(vista(r));
    }
    return esperar(error('ERROR', 'Ruta desconocida', 404));
  }

  function del(url) {
    procesar();
    const m = url.match(/^\/waitlist\/([^/]+)$/);
    const e = m && esperas.get(m[1]);
    if (!e) return esperar(error('NO_ENCONTRADA', 'No encontramos ese lugar en la lista de espera.', 404));
    if (e.status !== 'WAITING' && e.status !== 'OFFERED') return esperar(error('NO_ACTIVA', 'Ya no estás en esa fila.'));
    if (e.status === 'OFFERED') {
      const r = reservas.get(e.offeredBookingId);
      if (r && r.status === 'HOLD') r.status = 'CANCELLED';
    }
    e.status = 'LEFT';
    return esperar(null);
  }

  function buscarTurno({ courtId, startAt, durationMinutes }) {
    if (!cancha(courtId)) return error('CANCHA_NO_ENCONTRADA', 'No encontramos esa cancha.', 404);
    const fecha = new Date(Date.parse(startAt) - OFFSET_HORAS * 60 * MIN).toISOString().slice(0, 10);
    const t = turnos(courtId, fecha).find((x) => Date.parse(x.startAt) === Date.parse(startAt) && x.durationMinutes === durationMinutes);
    return t || error('TURNO_INEXISTENTE', 'Ese horario no es un turno de esta cancha.', 400);
  }

  return { get, post, del, procesar };
}
