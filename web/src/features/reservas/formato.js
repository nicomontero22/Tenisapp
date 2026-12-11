// Formatos para mostrar: siempre en la hora del club (los datos llegan en UTC).

const ZONA_POR_DEFECTO = 'America/Argentina/Buenos_Aires';

const fmt = (zona, opciones) => new Intl.DateTimeFormat('es-AR', { timeZone: zona || ZONA_POR_DEFECTO, ...opciones });

export const hora = (iso, zona) => fmt(zona, { hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));

export const diaCorto = (iso, zona) => fmt(zona, { weekday: 'short' }).format(new Date(iso)).replace('.', '');

const mayuscula = (t) => t.charAt(0).toUpperCase() + t.slice(1);

export const diaLargo = (iso, zona) => mayuscula(fmt(zona, { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date(iso)));

export const numeroDia = (iso, zona) => fmt(zona, { day: 'numeric' }).format(new Date(iso));

export const mesCorto = (iso, zona) => fmt(zona, { month: 'short' }).format(new Date(iso)).replace('.', '');

/** Fecha YYYY-MM-DD en la zona del club, n días después de hoy. */
export function fechaLocal(desplazamientoDias = 0, zona = ZONA_POR_DEFECTO, ahora = Date.now()) {
  const partes = fmt(zona, { year: 'numeric', month: '2-digit', day: '2-digit' })
    .formatToParts(new Date(ahora + desplazamientoDias * 86400000));
  const v = (t) => partes.find((p) => p.type === t).value;
  return `${v('year')}-${v('month')}-${v('day')}`;
}

/** Mediodía UTC del día dado (para mostrar el nombre del día sin saltos de zona). */
export const mediodia = (fecha) => `${fecha}T15:00:00Z`;

const pesos = new Intl.NumberFormat('es-AR', { style: 'currency', currency: 'ARS', maximumFractionDigits: 0 });
export const precio = (n) => pesos.format(Number(n));

/** mm:ss para el reloj del HOLD (nunca negativo). */
export function mmss(ms) {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

/** "en 3 días", "mañana", "hoy", "hace 2 días". */
export function cuandoRelativo(iso, ahora = Date.now(), zona = ZONA_POR_DEFECTO) {
  const dia = (t) => Date.parse(`${fechaLocal(0, zona, t)}T00:00:00Z`);
  const dias = Math.round((dia(Date.parse(iso)) - dia(ahora)) / 86400000);
  if (dias === 0) return 'hoy';
  if (dias === 1) return 'mañana';
  if (dias === -1) return 'ayer';
  return dias > 0 ? `en ${dias} días` : `hace ${-dias} días`;
}

export const SUPERFICIES = {
  CLAY: { nombre: 'Polvo de ladrillo', clase: 'sup-clay' },
  HARD: { nombre: 'Cemento', clase: 'sup-hard' },
  GRASS: { nombre: 'Césped', clase: 'sup-grass' },
  SYNTHETIC: { nombre: 'Sintético', clase: 'sup-synth' },
  CARPET: { nombre: 'Carpeta', clase: 'sup-synth' },
};

export const ESTADOS = {
  HOLD: { texto: 'Esperando pago', tono: 'hold' },
  CONFIRMED: { texto: 'Confirmada', tono: 'ok' },
  CANCELLED: { texto: 'Cancelada', tono: 'off' },
  EXPIRED: { texto: 'Venció', tono: 'off' },
};
