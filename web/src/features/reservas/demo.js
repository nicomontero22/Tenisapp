// Backend de demostración en memoria: imita las reglas de Spring Boot (HOLD de 10 minutos, máximo 2
// HOLD, lista de espera con oferta de 5 minutos al primero de la fila, pagos y "Pagá tu mitad") para probar la experiencia
// sin servidor. Solo se usa cuando no hay REACT_APP_API_URL. Nada de esto es fuente de verdad.
import { ErrorDeReserva } from './errores';
import { cuandoRelativo, hora } from './formato';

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

const YO = { id: 'demo-yo', name: 'Vos' };
const RIVAL = { id: 'demo-rival', name: 'Martina' };

export function crearDemo({
  latencia = 280, reloj = () => Date.now(), liberarEsperaEn = 12000,
  rivalSeSumaEn = 6000, rivalPagaEn = 16000, origen = () => (typeof window !== 'undefined' ? window.location.origin : ''),
} = {}) {
  const reservas = new Map();
  const pagos = new Map(); // reservaId -> { split, partes, inviteCode, refunds, rival... }
  const intentos = new Map(); // intentId -> { reservaId, parteId, amount }
  const esperas = new Map();
  const ajenas = new Map(); // turnos de "otro jugador" que se van a liberar para mostrar la lista de espera
  const liberados = new Set();
  // Fase 5: la bandeja. En el servidor la arma Spring con una clave por aviso; acá, igual.
  const bandeja = [];
  const dispositivos = new Set();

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


  // ---------- Fase 4: pagos (imita PagosService) ----------

  function pagoDe(r) {
    if (!pagos.has(r.id)) {
      pagos.set(r.id, {
        split: false, inviteCode: null, refunds: [],
        partes: [{ id: nuevoId('parte'), position: 1, holderId: YO.id, holderName: YO.name, amount: r.price, status: 'PENDING', paidBy: null }],
      });
    }
    return pagos.get(r.id);
  }

  const vivo = (r) => r.status === 'HOLD' && Date.parse(r.holdExpiresAt) > reloj();

  function vistaPago(r) {
    const p = pagoDe(r);
    const v = vista(r);
    const rivalPendiente = p.partes.some((x) => x.position === 2 && x.status === 'PENDING');
    return {
      bookingId: r.id, bookingStatus: r.status, holdExpiresAt: r.holdExpiresAt, price: r.price, currency: 'ARS',
      split: p.split, owner: true, clubName: v.clubName, courtName: v.courtName, clubTimezone: ZONA,
      startAt: r.startAt, endAt: r.endAt,
      shares: p.partes.map((x) => ({
        id: x.id, position: x.position, holderId: x.holderId, holderName: x.holderName, amount: x.amount,
        status: x.status, mine: x.holderId === YO.id, paidByMe: x.paidBy === YO.id,
        paidByName: x.paidBy === YO.id ? YO.name : x.paidBy === RIVAL.id ? RIVAL.name : null,
      })),
      inviteCode: p.split && vivo(r) ? p.inviteCode : null,
      canSplit: !p.split && vivo(r) && p.partes.every((x) => x.status === 'PENDING'),
      canCover: p.split && vivo(r) && rivalPendiente,
      refunds: p.refunds, testMode: true,
      // El club de la demo cobra el turno completo (100%): no hay saldo en el club.
      // y exime de la seña a quien tiene buen puntaje (el jugador de la demo lo tiene).
      onlineAmount: p.sinSena ? 0 : r.price, deposit: false, balanceAtClub: p.sinSena ? r.price : 0,
      canWaiveDeposit: !p.split && !p.sinSena && vivo(r) && p.partes.every((x) => x.status === 'PENDING'),
      depositWaived: !!p.sinSena,
      ...(p.sinSena ? { shares: [] } : {}),
    };
  }

  function linkDePago(r, parte, pagador) {
    const id = nuevoId('link');
    intentos.set(id, { reservaId: r.id, parteId: parte.id, amount: parte.amount, pagador });
    return {
      intentId: id, checkoutUrl: `${origen()}/pagos/prueba/${id}?reserva=${r.id}`, amount: parte.amount,
      currency: 'ARS', expiresAt: r.holdExpiresAt, testMode: true,
    };
  }

  function avisar(kind, r, title, body, link, expiresAt = null) {
    const clave = `${kind}:${r.id}`;
    if (bandeja.some((a) => a.clave === clave)) return;
    bandeja.unshift({
      id: nuevoId('aviso'), clave, kind, title, body, link, bookingId: r.id,
      createdAt: new Date(reloj()).toISOString(), expiresAt, readAt: null,
    });
  }

  const cuando = (r) => `${cuandoRelativo(r.startAt, reloj(), ZONA).toLowerCase()} a las ${hora(r.startAt, ZONA)}`;
  const donde = (r) => `${cancha(r.courtId).name} · ${CLUB.name}`;

  function pagarParteDemo(r, parte, pagador) {
    parte.status = 'PAID';
    parte.paidBy = pagador;
    if (pagoDe(r).partes.every((x) => x.status === 'PAID') && r.status === 'HOLD') {
      r.status = 'CONFIRMED';
      avisar('BOOKING_CONFIRMED', r, '¡Turno confirmado!', `Jugás ${cuando(r)} en ${donde(r)}.`, '/?ver=mis');
    }
  }

  function reintegrar(r, motivo) {
    const p = pagos.get(r.id);
    if (!p) return;
    for (const x of p.partes) {
      if (x.status === 'PAID') {
        x.status = 'REFUNDED';
        if (x.paidBy === YO.id) {
          const ahora = new Date(reloj()).toISOString();
          p.refunds.push({ amount: x.amount, status: 'REFUNDED', reason: motivo, requestedAt: ahora, refundedAt: ahora });
        }
      }
    }
  }

  /** En la demo, el rival se suma y paga solo a los pocos segundos, para ver la cancha pintarse. */
  function moverRival() {
    const ahora = reloj();
    for (const [id, p] of pagos) {
      const r = reservas.get(id);
      const parte = p.partes.find((x) => x.position === 2);
      if (!p.split || !parte || !vivo(r)) continue;
      if (!parte.holderId && ahora >= p.rivalSeSuma) {
        Object.assign(parte, { holderId: RIVAL.id, holderName: RIVAL.name });
        p.inviteCode = null;
      }
      if (parte.holderId === RIVAL.id && parte.status === 'PENDING' && ahora >= p.rivalPaga) {
        pagarParteDemo(r, parte, RIVAL.id);
      }
    }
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
    avisar('WAITLIST_OFFER', r, '¡Se liberó tu turno!',
      `El de ${cuando(r)} en ${donde(r)} es tuyo si lo tomás en los próximos 5 minutos.`, '/?ver=espera', plazo);
  }

  /** Lo que en el servidor hace la tarea programada. */
  function procesar() {
    moverRival();
    const ahora = reloj();
    for (const r of reservas.values()) {
      if (r.status === 'HOLD' && Date.parse(r.holdExpiresAt) <= ahora) {
        r.status = 'EXPIRED';
        if (pagos.get(r.id)?.partes.some((x) => x.status === 'PAID' && x.paidBy === YO.id)) {
          avisar('BOOKING_RELEASED', r, 'No llegó la otra mitad', `Se liberó el turno de ${cuando(r)}. Te devolvemos lo que pagaste.`, '/?ver=mis');
        }
        reintegrar(r, 'FALTO_EL_OTRO_PAGO');
        const oferta = [...esperas.values()].find((e) => e.offeredBookingId === r.id && e.status === 'OFFERED');
        if (oferta) oferta.status = 'EXPIRED';
        ofrecer(r.courtId, r.startAt, r.endAt, r.price);
      }
    }
    for (const r of reservas.values()) {
      const falta = Date.parse(r.startAt) - ahora;
      if (r.status === 'CONFIRMED' && falta > 0 && falta <= 120 * MIN) {
        avisar('BOOKING_REMINDER', r, 'Hoy se juega', `Tu turno es ${cuando(r)} en ${donde(r)}. ¡Buen partido!`, '/?ver=mis');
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
    if ((m = url.match(/^\/bookings\/([^/]+)\/payment$/))) {
      const r = reservas.get(m[1]);
      return esperar(r ? vistaPago(r) : error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
    }
    if ((m = url.match(/^\/split-invites\/([^/]+)$/))) {
      const [id, p] = [...pagos].find(([, x]) => x.inviteCode === decodeURIComponent(m[1])) || [];
      if (!p) return esperar(error('INVITACION_INVALIDA', 'Este link de invitación no existe o ya se usó.', 404));
      const r = reservas.get(id);
      const v = vista(r);
      return esperar({
        bookingId: id, ownerName: 'Juan', clubName: v.clubName, courtName: v.courtName, clubTimezone: ZONA,
        startAt: r.startAt, endAt: r.endAt, amount: p.partes[1].amount, holdExpiresAt: r.holdExpiresAt,
        state: vivo(r) ? 'OPEN' : 'EXPIRED',
      });
    }
    if (url === '/me/notifications' || url.startsWith('/me/notifications?')) {
      return esperar({ items: bandeja.map(({ clave, ...a }) => ({ ...a })), unread: bandeja.filter((a) => !a.readAt).length });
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
      const tarde = r.status === 'CONFIRMED' && ahora >= Date.parse(r.startAt) - 24 * 60 * MIN;
      r.status = 'CANCELLED';
      r.cancelledAt = new Date(ahora).toISOString();
      if (!tarde) reintegrar(r, 'CANCELACION_EN_PLAZO');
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
    if ((m = url.match(/^\/bookings\/([^/]+)\/waive-deposit$/))) {
      const r = reservas.get(m[1]);
      if (!r) return esperar(error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
      const p = pagoDe(r);
      if (!p.sinSena) {
        if (!vivo(r)) return esperar(error('HOLD_VENCIDO', 'Se venció el tiempo para pagar y el turno se liberó.'));
        if (p.split) return esperar(error('RESERVA_DIVIDIDA', 'Esta reserva está dividida: cada uno paga su parte.'));
        p.sinSena = true;
        r.status = 'CONFIRMED';
      }
      return esperar(vistaPago(r));
    }
    if ((m = url.match(/^\/bookings\/([^/]+)\/(checkout|split|cover)$/)) || (m = url.match(/^\/bookings\/([^/]+)\/players\/([^/]+)\/checkout$/))) {
      const r = reservas.get(m[1]);
      if (!r) return esperar(error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
      if (r.status === 'CONFIRMED') return esperar(error('YA_CONFIRMADA', 'Esta reserva ya está confirmada.'));
      if (!vivo(r)) return esperar(error('HOLD_VENCIDO', 'Se venció el tiempo para pagar y el turno se liberó.'));
      const p = pagoDe(r);
      const accion = m[2];
      if (accion === 'split') {
        if (!p.split) {
          const suya = Math.ceil((r.price * 100) / 2) / 100;
          p.partes[0].amount = suya;
          p.partes.push({ id: nuevoId('parte'), position: 2, holderId: null, holderName: null, amount: Math.round((r.price - suya) * 100) / 100, status: 'PENDING', paidBy: null });
          p.split = true;
          p.inviteCode = nuevoId('inv').replace(/[^A-Za-z0-9]/g, '').padEnd(24, 'x');
          p.rivalSeSuma = ahora + rivalSeSumaEn;
          p.rivalPaga = ahora + rivalPagaEn;
          const vence = Math.max(Date.parse(r.holdExpiresAt), Date.parse(r.createdAt) + 30 * MIN);
          r.holdExpiresAt = new Date(Math.min(vence, Date.parse(r.startAt))).toISOString();
        }
        return esperar(vistaPago(r));
      }
      let parte;
      if (accion === 'checkout') {
        if (p.split) return esperar(error('RESERVA_DIVIDIDA', 'Esta reserva está dividida: cada uno paga su parte.'));
        [parte] = p.partes;
      } else if (accion === 'cover') {
        parte = p.partes.find((x) => x.position === 2);
      } else {
        parte = p.partes.find((x) => x.holderId === m[2]);
      }
      if (!parte) return esperar(error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
      if (parte.status !== 'PENDING') return esperar(error('PARTE_PAGADA', 'Esta parte ya está paga.'));
      return esperar(linkDePago(r, parte, YO.id));
    }
    if ((m = url.match(/^\/split-invites\/([^/]+)\/join$/))) {
      return esperar(error('ES_TU_RESERVA', 'En la demo vos sos quien reservó: este link es para tu rival.'));
    }
    if (url === '/me/notifications/read') {
      const ids = body?.ids?.length ? new Set(body.ids) : null;
      let leidos = 0;
      for (const a of bandeja) {
        if (!a.readAt && (!ids || ids.has(a.id))) {
          a.readAt = new Date(ahora).toISOString();
          leidos += 1;
        }
      }
      return esperar({ read: leidos });
    }
    if (url === '/me/devices') {
      dispositivos.add(body?.token);
      return esperar({ id: `demo-${dispositivos.size}` });
    }
    if ((m = url.match(/^\/test-payments\/([^/]+)$/))) {
      const i = intentos.get(m[1]);
      if (!i) return esperar(error('LINK_INEXISTENTE', 'Ese link de pago no existe.', 404));
      const r = reservas.get(i.reservaId);
      const parte = pagoDe(r).partes.find((x) => x.id === i.parteId);
      if (body?.result === 'approved' && parte.status === 'PENDING' && vivo(r)) pagarParteDemo(r, parte, i.pagador);
      return esperar({ paymentId: nuevoId('mp'), status: body?.result });
    }
    return esperar(error('ERROR', 'Ruta desconocida', 404));
  }

  function del(url, body) {
    procesar();
    if (url === '/me/devices') {
      dispositivos.delete(body?.token);
      return esperar(null);
    }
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
