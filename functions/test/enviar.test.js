// Envío del push contra el emulador de Firestore (npm run test:emulador).
// FCM se reemplaza por un doble: el emulador no tiene credenciales.
const test = require('node:test');
const assert = require('node:assert/strict');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { enviarAviso, limpiar, ReintentarEnvio, ENVIOS, PRUEBA } = require('../src/enviar');

assert.ok(process.env.FIRESTORE_EMULATOR_HOST, 'Correr con npm run test:emulador');
initializeApp({ projectId: 'demo-tenisreserve' });
const db = getFirestore();
const silencio = { info() {} };

function fcmDeMentira(errores = {}) {
  const enviados = [];
  return {
    enviados,
    async sendEachForMulticast(mensaje) {
      enviados.push(mensaje);
      const responses = mensaje.tokens.map((t) => (errores[t] ? { success: false, error: { code: errores[t] } } : { success: true }));
      return { responses, successCount: responses.filter((r) => r.success).length, failureCount: responses.filter((r) => !r.success).length };
    },
  };
}

async function conDispositivos(uid, tokens) {
  await Promise.all(tokens.map((t, i) => db.doc(`users/${uid}/fcmTokens/h${i}`).set({ token: t, platform: 'WEB' })));
}

test('al pagar: el aviso confirmado sale una sola vez a todos los dispositivos y se limpian los tokens muertos', async () => {
  const uid = `u-${Date.now()}`;
  await conDispositivos(uid, ['vivo-1', 'muerto', 'vivo-2']);
  const fcm = fcmDeMentira({ muerto: 'messaging/registration-token-not-registered' });
  const aviso = { kind: 'BOOKING_CONFIRMED', title: '¡Turno confirmado!', body: 'Cancha 3', link: '/?ver=mis' };

  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'av-1', aviso, log: silencio }), 'enviado');
  // El disparador de Firestore puede llegar dos veces: el segundo no manda nada.
  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'av-1', aviso, log: silencio }), 'repetido');

  assert.equal(fcm.enviados.length, 1);
  assert.deepEqual(fcm.enviados[0].tokens.sort(), ['muerto', 'vivo-1', 'vivo-2']);
  const quedan = (await db.collection(`users/${uid}/fcmTokens`).get()).docs.map((d) => d.get('token')).sort();
  assert.deepEqual(quedan, ['vivo-1', 'vivo-2']);
  assert.ok((await db.doc(`${ENVIOS}/av-1`).get()).exists);
});

test('si FCM falla del todo, la marca se suelta para que el reintento lo vuelva a probar', async () => {
  const uid = `u-falla-${Date.now()}`;
  await conDispositivos(uid, ['t']);
  const roto = { async sendEachForMulticast() { throw new Error('FCM caído'); } };
  const aviso = { kind: 'BOOKING_REMINDER', link: '/?ver=mis' };
  await assert.rejects(enviarAviso({ db, messaging: roto, uid, avisoId: 'av-falla', aviso, log: silencio }));
  assert.equal((await db.doc(`${ENVIOS}/av-falla`).get()).get('completo'), false);
  const fcm = fcmDeMentira();
  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'av-falla', aviso, log: silencio }), 'enviado');
});

test('un error pasajero en un dispositivo se reintenta solo para ese dispositivo', async () => {
  const uid = `u-pasajero-${Date.now()}`;
  await conDispositivos(uid, ['ok', 'tambalea']);
  const aviso = { kind: 'BOOKING_CONFIRMED', link: '/?ver=mis' };
  const primero = fcmDeMentira({ tambalea: 'messaging/internal-error' });
  await assert.rejects(enviarAviso({ db, messaging: primero, uid, avisoId: 'av-pasajero', aviso, log: silencio }), ReintentarEnvio);
  const segundo = fcmDeMentira();
  assert.equal(await enviarAviso({ db, messaging: segundo, uid, avisoId: 'av-pasajero', aviso, log: silencio }), 'enviado');
  assert.deepEqual(segundo.enviados[0].tokens, ['tambalea']);
  assert.equal(await enviarAviso({ db, messaging: segundo, uid, avisoId: 'av-pasajero', aviso, log: silencio }), 'repetido');
  assert.equal(segundo.enviados.length, 1);
});

test('lista de espera: se manda mientras dura la oferta y no después', async () => {
  const uid = `u-espera-${Date.now()}`;
  await conDispositivos(uid, ['t']);
  const fcm = fcmDeMentira();
  const ahora = Date.now();
  const viva = { kind: 'WAITLIST_OFFER', link: '/?ver=espera', expiresAt: new Date(ahora + 5 * 60 * 1000) };
  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'of-1', aviso: viva, ahora, log: silencio }), 'enviado');
  assert.ok(fcm.enviados[0].android.ttl <= 5 * 60 * 1000);
  const vencida = { ...viva, expiresAt: new Date(ahora - 1) };
  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'of-2', aviso: vencida, ahora, log: silencio }), 'vencido');
  assert.equal(fcm.enviados.length, 1);
});

test('sin dispositivos no se manda nada; en modo prueba queda escrito en pruebaPush', async () => {
  const fcm = fcmDeMentira();
  const aviso = { kind: 'BOOKING_CANCELLED', link: '/?ver=mis' };
  assert.equal(await enviarAviso({ db, messaging: fcm, uid: 'sin-nada', avisoId: 'x', aviso, log: silencio }), 'sin-dispositivos');
  const uid = `u-prueba-${Date.now()}`;
  await conDispositivos(uid, ['t']);
  assert.equal(await enviarAviso({ db, messaging: fcm, uid, avisoId: 'pr-1', aviso, modoPrueba: true, log: silencio }), 'prueba');
  const escrito = await db.doc(`${PRUEBA}/pr-1`).get();
  assert.equal(escrito.get('mensaje.notification.title'), 'Se canceló un turno');
  assert.equal(fcm.enviados.length, 0);
});

test('la limpieza borra bandeja vieja y marcas viejas, y deja lo reciente', async () => {
  const ahora = Date.now();
  await db.doc('users/limpio/notifications/viejo').set({ kind: 'BOOKING_REMINDER', createdAt: new Date(ahora - 91 * 86400000) });
  await db.doc('users/limpio/notifications/nuevo').set({ kind: 'BOOKING_REMINDER', createdAt: new Date(ahora - 86400000) });
  await db.doc(`${ENVIOS}/marca-vieja`).set({ at: new Date(ahora - 8 * 86400000) });
  await limpiar({ db, ahora });
  assert.equal((await db.doc('users/limpio/notifications/viejo').get()).exists, false);
  assert.equal((await db.doc('users/limpio/notifications/nuevo').get()).exists, true);
  assert.equal((await db.doc(`${ENVIOS}/marca-vieja`).get()).exists, false);
});
