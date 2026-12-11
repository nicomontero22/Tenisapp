// Fase 5 · Activar los avisos push en este dispositivo.
// El token sale del SDK de Firebase Messaging, que entra con el login (Fase 1). Ese código registra acá
// cómo conseguirlo, por ejemplo:
//   configurarPush({ obtenerToken: () => getToken(messaging, { vapidKey, serviceWorkerRegistration }) })
// El service worker está en public/firebase-messaging-sw.js. En modo demo (sin API) se simula todo.
import { api, modoDemo } from '../reservas/api';

const CLAVE = 'tenisreserve:push';
let proveedor = null;

export function configurarPush(p) {
  proveedor = p;
}

const soportado = () => typeof window !== 'undefined' && 'Notification' in window;

/** 'activo' | 'pedir' | 'denegado' | 'no-disponible' */
export function estadoPush() {
  if (modoDemo) return sessionStorage.getItem(CLAVE) ? 'activo' : 'pedir';
  if (!soportado() || !proveedor) return 'no-disponible';
  if (Notification.permission === 'denied') return 'denegado';
  return Notification.permission === 'granted' && localStorage.getItem(CLAVE) ? 'activo' : 'pedir';
}

export async function activarPush() {
  if (modoDemo) {
    await api.registrarDispositivo(`demo-token-${Date.now().toString(36)}-0123456789`, 'WEB');
    sessionStorage.setItem(CLAVE, '1');
    return 'activo';
  }
  if (!soportado() || !proveedor) return 'no-disponible';
  const permiso = await Notification.requestPermission();
  if (permiso !== 'granted') return permiso === 'denied' ? 'denegado' : 'pedir';
  const token = await proveedor.obtenerToken();
  if (!token) return 'pedir';
  await api.registrarDispositivo(token, proveedor.plataforma || 'WEB');
  localStorage.setItem(CLAVE, token);
  return 'activo';
}

/** Al cerrar sesión: este dispositivo deja de recibir avisos de esta cuenta. */
export async function desactivarPush() {
  const token = modoDemo ? null : localStorage.getItem(CLAVE);
  sessionStorage.removeItem(CLAVE);
  localStorage.removeItem(CLAVE);
  if (token) await api.borrarDispositivo(token).catch(() => {});
}
