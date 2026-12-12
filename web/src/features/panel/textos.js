// Textos del panel: nombres en castellano para los códigos que manda el backend.

export const MOTIVOS = {
  MAINTENANCE: 'Mantenimiento',
  CLASS: 'Clase',
  TOURNAMENT: 'Torneo',
  PRIVATE_EVENT: 'Evento privado',
};

export const DIAS = ['', 'Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo'];

export const DURACIONES = [60, 90, 120, 150];

export const ESTADOS_COBRO = {
  APPROVED: 'Cobrado',
  REFUND_PENDING: 'Devolviendo',
  REFUNDED: 'Devuelto',
};

const ACCIONES = {
  PRICES_UPDATED: 'Cambió los precios',
  BLOCK_CREATED: 'Bloqueó un horario',
  BLOCK_DELETED: 'Quitó un bloqueo',
  MANUAL_BOOKING_CREATED: 'Cargó una reserva a mano',
  BOOKING_CANCELLED_BY_CLUB: 'Canceló una reserva',
  CHECKIN_SETTINGS_UPDATED: 'Cambió el registro de llegada',
};

export const accion = (codigo) => ACCIONES[codigo] || codigo;

/**
 * Un resumen corto de los detalles de una entrada del historial, sin mostrar ids.
 * canchas: { [courtId]: nombre }; fecha(iso): cómo mostrar un horario.
 */
export function detalle(detalles, canchas = {}, fecha = (iso) => iso) {
  const d = detalles || {};
  const partes = [];
  if (d.courtId) partes.push(canchas[d.courtId] || 'Cancha');
  if (d.reason) partes.push(MOTIVOS[d.reason] || d.reason);
  if (d.customerName) partes.push(d.customerName);
  const inicio = d.startsAt || d.startAt;
  if (inicio) partes.push(fecha(inicio));
  if (d.enabled !== undefined) partes.push(String(d.enabled) === 'true' ? 'Prendido' : 'Apagado');
  return partes.join(' · ');
}

/** "08:00:00" o "08:00" → "08:00". */
export const hhmm = (t) => String(t || '').slice(0, 5);
