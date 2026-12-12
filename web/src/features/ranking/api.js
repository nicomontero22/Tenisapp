// Cliente de la Fase 7 (partidos y ranking). Usa el mismo cliente con token que reservas; sin
// REACT_APP_API_URL corre contra la demo en memoria (demo.js).
import { clienteApi, modoDemo } from '../reservas/api';
import { crearDemoRanking } from './demo';
import { cuerpoDeCarga } from './logica';

let cliente = modoDemo ? crearDemoRanking() : clienteApi;

/** Solo en modo demo: vuelve a los datos de prueba del arranque. */
export function reiniciarDemo() {
  if (modoDemo) cliente = crearDemoRanking();
}

export { modoDemo };

export const apiRanking = {
  clubes: () => cliente.get('/clubs'),
  reservas: () => cliente.get('/bookings/mine'),
  partidos: () => cliente.get('/matches/mine'),
  cargarResultado: (reservaId, datos) => cliente.post(`/bookings/${reservaId}/result`, cuerpoDeCarga(datos)),
  confirmar: (partidoId) => cliente.post(`/matches/${partidoId}/confirm`),
  rechazar: (partidoId) => cliente.post(`/matches/${partidoId}/reject`),
  miElo: () => cliente.get('/me/elo'),
  ranking: (clubId) => cliente.get(`/clubs/${clubId}/ranking`),
};
