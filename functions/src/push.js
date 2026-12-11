// Arma el mensaje de push de un aviso. Es código puro (sin Firebase) para poder probarlo solo.
//
// Regla de la Fase 5: el push NO lleva datos personales. El título y el cuerpo salen de esta tabla
// fija según el tipo de aviso; el texto con club, cancha y hora se queda en la bandeja, que solo lee
// su dueño. El push lleva además el link (una ruta de la app) y el id del aviso.

const TEXTOS = Object.freeze({
  BOOKING_CONFIRMED: { title: 'Turno confirmado', body: 'Tocá para ver tu reserva.' },
  BOOKING_CANCELLED: { title: 'Se canceló un turno', body: 'Tocá para ver el detalle.' },
  BOOKING_RELEASED: { title: 'Se liberó tu turno', body: 'No llegó la otra mitad del pago. Tocá para ver el detalle.' },
  BOOKING_REMINDER: { title: 'Hoy se juega', body: 'Tu turno empieza pronto. ¡Buen partido!' },
  WAITLIST_OFFER: { title: '¡Se liberó tu turno!', body: 'Tenés unos minutos para tomarlo. Tocá para verlo.' },
  SPLIT_PAYMENT_REMINDER: { title: 'Falta una mitad', body: 'Si no se completa el pago, el turno se libera pronto.' },
});

// Cuánto sirve un push si nadie lo lee: pasado esto, FCM lo descarta en vez de entregarlo tarde.
const VIGENCIA_SEGUNDOS = Object.freeze({
  BOOKING_REMINDER: 2 * 60 * 60,
  SPLIT_PAYMENT_REMINDER: 30 * 60,
  WAITLIST_OFFER: 5 * 60,
});
const VIGENCIA_POR_DEFECTO = 24 * 60 * 60;

/** Solo rutas internas de la app: nada de otro dominio ni esquemas raros. */
const RUTA = /^\/(?!\/)[A-Za-z0-9\-._~/?=&%]{0,199}$/;

function rutaSegura(link) {
  return typeof link === 'string' && RUTA.test(link) ? link : '/';
}

function aMilis(valor) {
  if (valor == null) return null;
  if (typeof valor.toMillis === 'function') return valor.toMillis(); // Timestamp de Firestore
  if (valor instanceof Date) return valor.getTime();
  const n = Date.parse(valor);
  return Number.isNaN(n) ? null : n;
}

/**
 * El mensaje multicast para FCM, o null si no hay que mandar nada (tipo desconocido, sin
 * dispositivos o aviso ya vencido, como una oferta de lista de espera cuyo plazo pasó).
 */
function armarMensaje({ avisoId, aviso, tokens, ahora = Date.now(), appUrl = '' }) {
  const texto = TEXTOS[aviso?.kind];
  if (!texto || !tokens || tokens.length === 0) return null;

  const vence = aMilis(aviso.expiresAt);
  let vigencia = VIGENCIA_SEGUNDOS[aviso.kind] ?? VIGENCIA_POR_DEFECTO;
  if (vence != null) {
    const quedan = Math.floor((vence - ahora) / 1000);
    if (quedan <= 0) return null;
    vigencia = Math.min(vigencia, quedan);
  }

  const link = rutaSegura(aviso.link);
  const base = String(appUrl || '').replace(/\/$/, '');
  const absoluto = base + link;

  return {
    tokens,
    notification: { title: texto.title, body: texto.body },
    data: { avisoId: String(avisoId), kind: aviso.kind, link },
    android: {
      priority: 'high',
      ttl: vigencia * 1000,
      collapseKey: aviso.kind,
      notification: { tag: String(avisoId), color: '#C4572F', channelId: 'avisos' },
    },
    apns: {
      headers: {
        'apns-priority': '10',
        'apns-expiration': String(Math.floor(ahora / 1000) + vigencia),
        'apns-collapse-id': String(avisoId).slice(0, 64),
      },
      payload: { aps: { sound: 'default', 'thread-id': aviso.kind } },
    },
    webpush: {
      headers: { TTL: String(vigencia), Urgency: 'high' },
      notification: { icon: '/logo192.png', badge: '/logo192.png', tag: String(avisoId), lang: 'es-AR' },
      // FCM solo acepta links https en web; en el emulador (http) el front usa data.link.
      ...(absoluto.startsWith('https://') ? { fcmOptions: { link: absoluto } } : {}),
    },
  };
}

/** Errores de FCM que significan "este token ya no sirve": se borra. Los demás se reintentan otro día. */
const TOKEN_MUERTO = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
  'messaging/invalid-argument',
]);

/** De la respuesta de sendEachForMulticast, los índices de tokens a borrar. */
function tokensMuertos(respuesta) {
  return (respuesta?.responses || [])
    .map((r, i) => (!r.success && TOKEN_MUERTO.has(r.error?.code) ? i : -1))
    .filter((i) => i >= 0);
}

module.exports = { TEXTOS, armarMensaje, tokensMuertos, rutaSegura };
