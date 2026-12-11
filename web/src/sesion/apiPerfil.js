// Perfil del usuario logueado: GET y PUT /api/me (Spring Boot, Fase 1).
// El rol nunca se manda: lo decide el backend. Sin REACT_APP_API_URL guarda el perfil en este
// navegador, para poder probar el flujo completo sin levantar nada.
import axios from 'axios';
import { ErrorDeReserva } from '../features/reservas/errores';

const BASE = process.env.REACT_APP_API_URL;

let obtenerToken = null;
let obtenerAppCheck = null;

export function configurarSesion({ token, appCheck }) {
  obtenerToken = token || null;
  obtenerAppCheck = appCheck || null;
}

/** Niveles que acepta el backend (enum NivelDeJuego), con su nombre en la pantalla. */
export const NIVELES = [
  { valor: 'BEGINNER', nombre: 'Principiante', linea: 'Peloteo y ganas', golpe: 'Saque de abajo, sin vergüenza' },
  { valor: 'INTERMEDIATE', nombre: 'Intermedio', linea: 'Ya hay puntos', golpe: 'Sostenés el peloteo y sumás' },
  { valor: 'ADVANCED', nombre: 'Avanzado', linea: 'Se juega en serio', golpe: 'Torneos de club, saque con intención' },
  { valor: 'PROFESSIONAL', nombre: 'Profesional', linea: 'Nivel federado', golpe: 'Ranking, entrenador y cancha' },
];

/** Versión de los términos y la política de privacidad que se muestran (igual que TERMINOS_VERSION del backend). */
export const VERSION_TERMINOS = '2026-12-11';

/** Mismo formato que valida el backend: +, dígitos y espacios, entre 8 y 20. */
export const TELEFONO_VALIDO = /^\+?[0-9 ]{8,20}$/;

function crearHttp() {
  const http = axios.create({ baseURL: `${BASE.replace(/\/$/, '')}/api`, timeout: 15000 });
  http.interceptors.request.use(async (config) => {
    const token = obtenerToken ? await obtenerToken() : null;
    if (!token) throw new ErrorDeReserva('SIN_SESION', 'Entrá con tu cuenta de Google.', 401);
    config.headers.Authorization = `Bearer ${token}`;
    const ac = obtenerAppCheck ? await obtenerAppCheck() : null;
    if (ac) config.headers['X-Firebase-AppCheck'] = ac;
    return config;
  });
  http.interceptors.response.use(
    (res) => res.data,
    (err) => {
      if (err instanceof ErrorDeReserva) throw err;
      const estado = err.response?.status;
      const problema = err.response?.data;
      // Reglas del backend con código propio (409 TIENE_RESERVAS_PROXIMAS, 503 BORRADO_NO_TERMINADO...).
      if (problema?.code && problema?.detail && estado !== 401 && estado !== 400) {
        throw new ErrorDeReserva(problema.code, problema.detail, estado);
      }
      if (estado === 401) throw new ErrorDeReserva('SIN_SESION', 'Tu sesión venció. Volvé a entrar.', 401);
      if (estado === 400) throw new ErrorDeReserva('DATOS_INVALIDOS', 'Revisá el nombre y el teléfono.', 400);
      if (!err.response) throw new ErrorDeReserva('SIN_CONEXION', 'No hay conexión. Revisá tu internet.', 0);
      throw new ErrorDeReserva('ERROR', 'Algo salió mal. Probá de nuevo en un rato.', estado);
    }
  );
  return {
    obtener: () => http.get('/me'),
    guardar: (cambio) => http.put('/me', cambio),
    // Fase 8: términos aceptados (versión y fecha) y borrar mi cuenta.
    terminos: () => http.get('/me/terms'),
    aceptarTerminos: (version) => http.put('/me/terms', { version }),
    borrarCuenta: () => http.delete('/me'),
  };
}

/** Backend de prueba: un perfil por usuario simulado, guardado en localStorage. */
export function crearPerfilDemo(usuarioDemo) {
  const clave = () => `tenis_perfil_${usuarioDemo().uid}`;
  const leer = () => {
    const u = usuarioDemo();
    const guardado = JSON.parse(localStorage.getItem(clave()) || 'null');
    return guardado || {
      id: u.uid, name: u.displayName, email: u.email, phone: null, phoneVerified: false,
      role: u.rol || 'PLAYER', skillLevel: null, elo: 1200, attendanceScore: 100, profileComplete: false,
    };
  };
  const espera = () => new Promise((r) => setTimeout(r, 350));
  return {
    obtener: async () => { await espera(); return leer(); },
    guardar: async ({ name, phone, skillLevel }) => {
      await espera();
      if (!name?.trim() || !TELEFONO_VALIDO.test(phone || '') || !NIVELES.some((n) => n.valor === skillLevel)) {
        throw new ErrorDeReserva('DATOS_INVALIDOS', 'Revisá el nombre y el teléfono.', 400);
      }
      const p = { ...leer(), name: name.trim(), phone, skillLevel, profileComplete: true };
      localStorage.setItem(clave(), JSON.stringify(p));
      return p;
    },
    terminos: async () => {
      const t = JSON.parse(localStorage.getItem(`${clave()}_terminos`) || 'null');
      return {
        currentVersion: VERSION_TERMINOS, acceptedVersion: t?.version || null, acceptedAt: t?.fecha || null,
        accepted: t?.version === VERSION_TERMINOS,
      };
    },
    aceptarTerminos: async (version) => {
      await espera();
      if (version !== VERSION_TERMINOS) {
        throw new ErrorDeReserva('TERMINOS_DESACTUALIZADOS', 'Los términos cambiaron. Recargá la página.', 409);
      }
      localStorage.setItem(`${clave()}_terminos`, JSON.stringify({ version, fecha: new Date().toISOString() }));
      return { currentVersion: version, acceptedVersion: version, acceptedAt: new Date().toISOString(), accepted: true };
    },
    borrarCuenta: async () => {
      await espera();
      const uid = usuarioDemo().uid;
      [clave(), `${clave()}_terminos`, `tenis_extras_${uid}`].forEach((k) => localStorage.removeItem(k));
    },
  };
}

export const hayBackend = Boolean(BASE);
export const perfilReal = BASE ? crearHttp() : null;
