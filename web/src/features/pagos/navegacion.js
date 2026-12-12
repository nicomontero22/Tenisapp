// Rutas de la Fase 4, sin tocar el router de la app: Mercado Pago (o el checkout de prueba) vuelve a
// /pagos/resultado?reserva=..., el checkout de prueba vive en /pagos/prueba/{link} y el rival entra
// por /invitacion/{código}. Netlify y Vercel ya sirven index.html para cualquier ruta.

/** La pantalla de pago que pide la URL actual, o null. */
export function rutaDePago(loc = typeof window !== 'undefined' ? window.location : null) {
  if (!loc) return null;
  const params = new URLSearchParams(loc.search || '');
  const reservaId = params.get('reserva');
  let m;
  if (loc.pathname === '/pagos/resultado' && reservaId) {
    // Mercado Pago agrega status / collection_status: es solo una pista, la verdad la da el servidor.
    return { tipo: 'resultado', reservaId, pista: params.get('status') || params.get('collection_status') };
  }
  if ((m = loc.pathname.match(/^\/pagos\/prueba\/([\w-]+)$/)) && reservaId) {
    return { tipo: 'checkout-prueba', intentId: m[1], reservaId };
  }
  if ((m = loc.pathname.match(/^\/invitacion\/([\w-]{20,64})$/))) {
    return { tipo: 'invitacion', codigo: m[1] };
  }
  return null;
}

const EVENTO = 'tenisreserve:ruta';

/** Solo se sale de la app hacia Mercado Pago (o Mercado Libre, que usa para el login). */
const HOSTS_DE_PAGO = /(^|\.)(mercadopago|mercadolibre)\.com(\.ar)?$/;

/**
 * Ir a un link de pago. Si es de esta misma app (checkout de prueba) se navega sin recargar, así
 * el modo demo no pierde lo que tiene en memoria; si es de Mercado Pago, se va de verdad.
 */
export function irA(url) {
  const destino = new URL(url, window.location.href);
  if (destino.origin === window.location.origin) {
    window.history.pushState({}, '', destino.pathname + destino.search);
    window.dispatchEvent(new Event(EVENTO));
  } else if (destino.protocol === 'https:' && HOSTS_DE_PAGO.test(destino.hostname)) {
    window.location.assign(destino.href);
  } else {
    throw new Error('Ese link de pago no es de Mercado Pago.');
  }
}

export function cerrarRuta() {
  window.history.replaceState({}, '', '/');
  window.dispatchEvent(new Event(EVENTO));
}

export function alCambiarRuta(fn) {
  window.addEventListener(EVENTO, fn);
  window.addEventListener('popstate', fn);
  return () => {
    window.removeEventListener(EVENTO, fn);
    window.removeEventListener('popstate', fn);
  };
}

/** El link que se le manda al rival. */
export const linkDeInvitacion = (codigo) => `${window.location.origin}/invitacion/${codigo}`;
