// Reglas de pantalla de la Fase 7. Las reglas de verdad (quién puede cargar, plazos, ELO, tope
// semanal) viven en Spring Boot; acá solo se decide qué mostrar y se valida el formulario antes de
// mandarlo, para no gastar un viaje en un error obvio.

const DIA = 24 * 60 * 60 * 1000;

/** Días que hay para cargar el resultado después de jugar (app.ranking.plazo-para-cargar). */
export const PLAZO_DIAS = 7;

/** Mismo formato que valida el servidor: sets separados por espacio, tie-break opcional. */
export const MARCADOR = /^\d{1,2}-\d{1,2}(\(\d{1,2}\))?( \d{1,2}-\d{1,2}(\(\d{1,2}\))?){0,4}$/;

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** "6-4,  3-6 / 10-8" -> "6-4 3-6 10-8". */
export function normalizarMarcador(texto) {
  return (texto || '').replace(/[,/;]+/g, ' ').replace(/\s+/g, ' ').trim();
}

/**
 * Reservas jugadas que todavía no tienen resultado: confirmadas, ya terminadas, dentro del plazo y
 * sin un partido activo (un resultado rechazado se puede volver a cargar).
 */
export function porCargar(pasadas, partidos, ahora = Date.now()) {
  const conResultado = new Set((partidos || []).filter((p) => p.status !== 'REJECTED').map((p) => p.bookingId));
  return (pasadas || [])
    .filter((r) => r.status === 'CONFIRMED')
    .filter((r) => {
      const fin = Date.parse(r.endAt);
      return fin <= ahora && ahora - fin <= PLAZO_DIAS * DIA;
    })
    .filter((r) => !conResultado.has(r.id));
}

/** Días enteros que quedan para cargar el resultado de una reserva (0 = último día). */
export function diasParaCargar(reserva, ahora = Date.now()) {
  return Math.max(0, Math.floor((Date.parse(reserva.endAt) + PLAZO_DIAS * DIA - ahora) / DIA));
}

/** Devuelve el primer problema del formulario, o null si se puede mandar. */
export function validarCarga({ won, rivalEmail, score }) {
  if (won !== true && won !== false) return 'Contanos si ganaste o perdiste.';
  const email = (rivalEmail || '').trim();
  if (email && !EMAIL.test(email)) return 'Ese email no parece válido.';
  const marcador = normalizarMarcador(score);
  if (marcador && !MARCADOR.test(marcador)) return 'El marcador va por sets, por ejemplo 6-4 3-6 10-8.';
  return null;
}

/** El cuerpo tal como lo espera POST /bookings/{id}/result (los campos vacíos no viajan). */
export function cuerpoDeCarga({ won, rivalEmail, score }) {
  const email = (rivalEmail || '').trim();
  const marcador = normalizarMarcador(score);
  return { won, rivalEmail: email || null, score: marcador || null };
}

/** El historial llega del más nuevo al más viejo; para el gráfico va al revés, desde el arranque. */
export function serieElo(historial, eloActual) {
  const orden = [...(historial || [])].sort((a, b) => Date.parse(a.at) - Date.parse(b.at));
  if (orden.length === 0) return [{ at: null, elo: eloActual }];
  return [{ at: null, elo: orden[0].eloBefore }, ...orden.map((m) => ({ at: m.at, elo: m.eloAfter }))];
}

/**
 * El marcador se guarda como lo escribió quien lo cargó, desde su lado. Si lo cargó el rival, se
 * dan vuelta los games de cada set para leerlo desde el lado de quien mira ("4-6" pasa a "6-4").
 */
export function marcadorDesdeMi(partido) {
  if (!partido.score || partido.reportedByMe) return partido.score;
  return partido.score.split(' ').map((set) => set.replace(/^(\d{1,2})-(\d{1,2})/, '$2-$1')).join(' ');
}

/** "+16", "−8", "±0". */
export function textoCambio(n) {
  if (n === null || n === undefined) return '';
  if (n > 0) return `+${n}`;
  if (n < 0) return `−${Math.abs(n)}`;
  return '±0';
}

/** Cómo contar en una línea dónde está un partido. */
export function estadoDePartido(p) {
  if (p.status === 'REJECTED') return { texto: 'Rechazado', tono: 'off' };
  if (p.status === 'PENDING') {
    return p.waitingForMe ? { texto: 'Te toca confirmar', tono: 'hold' } : { texto: 'Esperando al rival', tono: 'hold' };
  }
  if (!p.ranked) return { texto: 'No suma al ranking', tono: 'off' };
  return { texto: 'Confirmado', tono: 'ok' };
}

/** Mensaje para el jugador según el código de error del servidor. */
export function mensajeDeError(error) {
  if (!error) return null;
  const porCodigo = {
    FALTA_RIVAL: 'Pasanos el email de tu rival para que pueda confirmarlo.',
    RIVAL_NO_ENCONTRADO: 'No hay nadie con ese email en TenisReserve. Pedile que se registre y probá de nuevo.',
    RIVAL_NO_COINCIDE: 'En esta reserva pagaron dividido: el rival es quien pagó la otra mitad.',
    RIVAL_INVALIDO: 'No podés jugar contra vos mismo.',
    PLAZO_VENCIDO: `Pasaron más de ${PLAZO_DIAS} días: ese partido ya no se puede cargar.`,
    RESULTADO_YA_CARGADO: 'Ese partido ya tiene un resultado cargado.',
  };
  return porCodigo[error.codigo] || error.message;
}
