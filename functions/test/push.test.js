// Pruebas del armado del push (sin emulador): node --test test/push.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const { TEXTOS, armarMensaje, tokensMuertos, rutaSegura } = require('../src/push');

const AHORA = Date.parse('2026-12-11T18:00:00Z');
const aviso = (extra = {}) => ({
  kind: 'BOOKING_CONFIRMED',
  title: '¡Turno confirmado!',
  body: 'Jugás mañana a las 19:00 en Cancha 3 · Club Náutico. Nico Pérez te espera.',
  link: '/?ver=mis',
  ...extra,
});

test('el push no lleva el texto de la bandeja: solo el texto fijo del tipo y el link', () => {
  const m = armarMensaje({ avisoId: 'a1', aviso: aviso(), tokens: ['t1'], ahora: AHORA, appUrl: 'https://tenisreserve.app' });
  assert.deepEqual(m.notification, TEXTOS.BOOKING_CONFIRMED);
  assert.deepEqual(m.data, { avisoId: 'a1', kind: 'BOOKING_CONFIRMED', link: '/?ver=mis' });
  const todo = JSON.stringify(m);
  for (const dato of ['Nico', 'Pérez', 'Cancha 3', 'Náutico', '19:00']) {
    assert.ok(!todo.includes(dato), `el push no debería incluir "${dato}"`);
  }
  assert.equal(m.webpush.fcmOptions.link, 'https://tenisreserve.app/?ver=mis');
});

test('cada tipo de aviso tiene su texto fijo y uno desconocido no se manda', () => {
  for (const kind of Object.keys(TEXTOS)) {
    assert.ok(armarMensaje({ avisoId: 'x', aviso: aviso({ kind }), tokens: ['t'], ahora: AHORA }));
  }
  assert.equal(armarMensaje({ avisoId: 'x', aviso: aviso({ kind: 'OTRA_COSA' }), tokens: ['t'], ahora: AHORA }), null);
  assert.equal(armarMensaje({ avisoId: 'x', aviso: aviso(), tokens: [], ahora: AHORA }), null);
});

test('oferta de lista de espera: alta prioridad y vence con la oferta; vencida no se manda', () => {
  const vence = new Date(AHORA + 4 * 60 * 1000 + 30 * 1000);
  const m = armarMensaje({ avisoId: 'o1', aviso: aviso({ kind: 'WAITLIST_OFFER', expiresAt: vence }), tokens: ['t'], ahora: AHORA });
  assert.equal(m.android.priority, 'high');
  assert.equal(m.android.ttl, 270 * 1000);
  assert.equal(m.webpush.headers.TTL, '270');
  assert.equal(m.webpush.headers.Urgency, 'high');
  assert.equal(m.apns.headers['apns-priority'], '10');
  assert.equal(m.apns.headers['apns-expiration'], String(AHORA / 1000 + 270));
  // Timestamp de Firestore (con toMillis) también sirve.
  const conTs = armarMensaje({ avisoId: 'o1', aviso: aviso({ kind: 'WAITLIST_OFFER', expiresAt: { toMillis: () => vence.getTime() } }), tokens: ['t'], ahora: AHORA });
  assert.equal(conTs.android.ttl, 270 * 1000);
  const vencida = armarMensaje({ avisoId: 'o2', aviso: aviso({ kind: 'WAITLIST_OFFER', expiresAt: new Date(AHORA - 1000) }), tokens: ['t'], ahora: AHORA });
  assert.equal(vencida, null);
});

test('el link solo puede ser una ruta de la app', () => {
  assert.equal(rutaSegura('/pagos/resultado?reserva=8a1b-22'), '/pagos/resultado?reserva=8a1b-22');
  for (const malo of ['https://otro.com', '//otro.com/x', 'javascript:alert(1)', '/<script>', null, 42]) {
    assert.equal(rutaSegura(malo), '/', `debería rechazar ${malo}`);
  }
  const m = armarMensaje({ avisoId: 'a', aviso: aviso({ link: '//malo.com' }), tokens: ['t'], ahora: AHORA, appUrl: 'https://tenisreserve.app' });
  assert.equal(m.data.link, '/');
  assert.equal(m.webpush.fcmOptions.link, 'https://tenisreserve.app/');
});

test('en http (emulador) no se pone fcmOptions.link, que FCM rechaza', () => {
  const m = armarMensaje({ avisoId: 'a', aviso: aviso(), tokens: ['t'], ahora: AHORA, appUrl: 'http://localhost:3000' });
  assert.equal(m.webpush.fcmOptions, undefined);
});

test('solo se borran los tokens que FCM da por muertos', () => {
  const respuesta = {
    responses: [
      { success: true },
      { success: false, error: { code: 'messaging/registration-token-not-registered' } },
      { success: false, error: { code: 'messaging/internal-error' } },
      { success: false, error: { code: 'messaging/invalid-registration-token' } },
    ],
  };
  assert.deepEqual(tokensMuertos(respuesta), [1, 3]);
});
