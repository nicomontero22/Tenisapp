// Cliente del panel del club (Fase 6). Todo lo decide Spring Boot: el panel solo muestra y pide.
// Sin REACT_APP_API_URL usa el panel de demostración en memoria (demo.js).
import { clienteApi, modoDemo } from '../reservas/api';
import { crearDemoPanel } from './demo';

let cliente = clienteApi || crearDemoPanel();

/** Solo para los tests: un panel de demo nuevo, con su reloj y sin espera. */
export function reiniciarDemoPanel(opciones) {
  if (!clienteApi) cliente = crearDemoPanel(opciones);
}

export { modoDemo };

const club = (id) => `/club-admin/clubs/${encodeURIComponent(id)}`;

export const panelApi = {
  misClubes: () => cliente.get('/club-admin/clubs'),
  agenda: (clubId, fecha) => cliente.get(`${club(clubId)}/agenda?date=${fecha}`),
  turnos: (courtId, fecha) => cliente.get(`/courts/${encodeURIComponent(courtId)}/availability?date=${fecha}`),

  bloquear: (clubId, pedido) => cliente.post(`${club(clubId)}/blocks`, pedido),
  desbloquear: (clubId, id) => cliente.del(`${club(clubId)}/blocks/${encodeURIComponent(id)}`),

  precios: (clubId, courtId) => cliente.get(`${club(clubId)}/courts/${encodeURIComponent(courtId)}/prices`),
  definirPrecios: (clubId, courtId, rules) =>
    cliente.put(`${club(clubId)}/courts/${encodeURIComponent(courtId)}/prices`, { rules }),

  reservaManual: (clubId, pedido) => cliente.post(`${club(clubId)}/bookings`, pedido),
  /** La cancelación del club usa el mismo endpoint que el jugador; el backend sabe que es el club. */
  cancelar: (bookingId) => cliente.post(`/bookings/${encodeURIComponent(bookingId)}/cancel`),

  cobros: (clubId, desde, hasta) => cliente.get(`${club(clubId)}/payments?from=${desde}&to=${hasta}`),
  historial: (clubId, limite = 50) => cliente.get(`${club(clubId)}/audit?limit=${limite}`),

  checkin: (clubId) => cliente.get(`${club(clubId)}/checkin`),
  definirCheckin: (clubId, enabled) => cliente.put(`${club(clubId)}/checkin`, { enabled }),
  registrarIngreso: (clubId, code) => cliente.post(`${club(clubId)}/checkins`, { code }),
};
