// Cliente de la API de reservas y pagos (Fases 2, 3 y 4). Todo pasa por Spring Boot: el front nunca decide
// precios, horarios ni quién gana un turno. Sin REACT_APP_API_URL corre contra un backend de
// demostración en memoria (demo.js) para poder probar el flujo completo sin levantar nada.
import axios from 'axios';
import { crearDemo } from './demo';
import { ErrorDeReserva } from './errores';

export { ErrorDeReserva };

const BASE = process.env.REACT_APP_API_URL;

let obtenerToken = null;

/**
 * El login (Fase 1) registra acá cómo conseguir el ID token de Firebase, por ejemplo:
 *   configurarToken(() => auth.currentUser?.getIdToken())
 */
export function configurarToken(fn) {
  obtenerToken = fn;
}

let obtenerAppCheck = null;

/** El login registra acá el token de App Check, que viaja en X-Firebase-AppCheck. */
export function configurarAppCheck(fn) {
  obtenerAppCheck = fn;
}


/** Diferencia entre el reloj del servidor y el del dispositivo, para que el contador no mienta. */
let desfase = 0;
export const ahoraServidor = () => Date.now() + desfase;

function crearHttp() {
  const http = axios.create({ baseURL: `${BASE.replace(/\/$/, '')}/api`, timeout: 15000 });
  http.interceptors.request.use(async (config) => {
    // Sin token no tiene sentido llamar: el backend contestaría 401 a todo. Cortamos acá con un
    // error claro hasta que el login (Fase 1) llame a configurarToken.
    const token = obtenerToken ? await obtenerToken() : null;
    if (!token) throw new ErrorDeReserva('SIN_SESION', 'Entrá con tu cuenta para ver y reservar turnos.', 401);
    config.headers.Authorization = `Bearer ${token}`;
    const appCheck = obtenerAppCheck ? await obtenerAppCheck() : null;
    if (appCheck) config.headers['X-Firebase-AppCheck'] = appCheck;
    return config;
  });
  http.interceptors.response.use(
    (res) => {
      const fecha = res.headers?.date && Date.parse(res.headers.date);
      if (fecha) desfase = fecha - Date.now();
      return res.data;
    },
    (err) => {
      if (err instanceof ErrorDeReserva) throw err; // ya viene armado (por ejemplo, SIN_SESION)
      const datos = err.response?.data;
      const estado = err.response?.status;
      if (datos?.code) throw new ErrorDeReserva(datos.code, datos.detail, estado);
      if (estado === 401) throw new ErrorDeReserva('SIN_SESION', 'Tu sesión venció. Volvé a entrar.', estado);
      if (estado === 429) throw new ErrorDeReserva('DEMASIADOS_INTENTOS', 'Vas muy rápido. Esperá un minuto.', estado);
      if (!err.response) throw new ErrorDeReserva('SIN_CONEXION', 'No hay conexión. Revisá tu internet.', 0);
      throw new ErrorDeReserva('ERROR', 'Algo salió mal. Probá de nuevo en un rato.', estado);
    }
  );
  return {
    get: (url) => http.get(url),
    post: (url, body) => http.post(url, body),
    put: (url, body) => http.put(url, body),
    del: (url, body) => http.delete(url, body === undefined ? undefined : { data: body }),
  };
}

const cliente = BASE ? crearHttp() : crearDemo();

/** El mismo cliente con token, para otras pantallas (ranking). En modo demo cada una trae el suyo. */
export const clienteApi = BASE ? cliente : null;

export const modoDemo = !BASE;

export const api = {
  clubes: () => cliente.get('/clubs'),
  canchas: (clubId) => cliente.get(`/clubs/${clubId}/courts`),
  disponibilidad: (courtId, fecha) => cliente.get(`/courts/${courtId}/availability?date=${fecha}`),

  reservar: (courtId, startAt, durationMinutes) =>
    cliente.post('/bookings', { courtId, startAt, durationMinutes }),
  misReservas: () => cliente.get('/bookings/mine'),
  reserva: (id) => cliente.get(`/bookings/${id}`),
  cancelar: (id) => cliente.post(`/bookings/${id}/cancel`),

  anotarse: (courtId, startAt, durationMinutes) =>
    cliente.post(`/courts/${courtId}/waitlist`, { startAt, durationMinutes }),
  misEsperas: () => cliente.get('/waitlist/mine'),
  salir: (id) => cliente.del(`/waitlist/${id}`),
  aceptar: (id) => cliente.post(`/waitlist/${id}/accept`),

  // Fase 4: pagos. Nunca se mandan montos: el servidor calcula el precio y cada parte.
  estadoPago: (id) => cliente.get(`/bookings/${id}/payment`),
  pagarTodo: (id) => cliente.post(`/bookings/${id}/checkout`),
  dividir: (id) => cliente.post(`/bookings/${id}/split`),
  pagarParte: (id, userId) => cliente.post(`/bookings/${id}/players/${userId}/checkout`),
  cubrir: (id) => cliente.post(`/bookings/${id}/cover`),
  /** Con puntaje alto y si el club lo permite: confirma sin pagar online (todo se paga en el club). */
  eximirSena: (id) => cliente.post(`/bookings/${id}/waive-deposit`),
  invitacion: (codigo) => cliente.get(`/split-invites/${encodeURIComponent(codigo)}`),
  sumarse: (codigo) => cliente.post(`/split-invites/${encodeURIComponent(codigo)}/join`),
  /** Solo en modo de prueba (sin Mercado Pago real): el checkout simulado "cobra". */
  pagoDePrueba: (intentId, result) => cliente.post(`/test-payments/${intentId}`, { result }),

  // Fase 5: avisos. La bandeja es de solo lectura para el cliente, salvo marcar como leído.
  bandeja: () => cliente.get('/me/notifications'),
  marcarLeidos: (ids) => cliente.post('/me/notifications/read', ids && ids.length ? { ids } : {}),
  registrarDispositivo: (token, platform = 'WEB') => cliente.post('/me/devices', { token, platform }),
  borrarDispositivo: (token) => cliente.del('/me/devices', { token }),
};
