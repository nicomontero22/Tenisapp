// Reglas de Firestore contra el emulador (npm run test:emulador): cada usuario lee solo lo suyo y
// ningún cliente escribe.
const test = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const { initializeTestEnvironment, assertFails, assertSucceeds } = require('@firebase/rules-unit-testing');
const { doc, getDoc, getDocs, setDoc, updateDoc, deleteDoc, collection } = require('firebase/firestore');

let entorno;

test.before(async () => {
  const [host, port] = process.env.FIRESTORE_EMULATOR_HOST.split(':');
  entorno = await initializeTestEnvironment({
    projectId: 'demo-tenisreserve',
    firestore: { host, port: Number(port), rules: fs.readFileSync(path.join(__dirname, '../../firebase/firestore.rules'), 'utf8') },
  });
  await entorno.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users/ana/notifications/n1'), { kind: 'BOOKING_CONFIRMED', title: 't', readAt: null });
    await setDoc(doc(db, 'users/ana/fcmTokens/h1'), { token: 'secreto', platform: 'WEB' });
    await setDoc(doc(db, 'enviosPush/n1'), { uid: 'ana' });
    await setDoc(doc(db, 'bookings/b1'), { ownerUid: 'ana', status: 'HOLD' });
  });
});

test.after(async () => {
  await entorno?.cleanup();
});

test('cada usuario lee y escucha solo su bandeja', async () => {
  const ana = entorno.authenticatedContext('ana').firestore();
  const beto = entorno.authenticatedContext('beto').firestore();
  const nadie = entorno.unauthenticatedContext().firestore();
  await assertSucceeds(getDoc(doc(ana, 'users/ana/notifications/n1')));
  await assertSucceeds(getDocs(collection(ana, 'users/ana/notifications')));
  await assertFails(getDoc(doc(beto, 'users/ana/notifications/n1')));
  await assertFails(getDocs(collection(beto, 'users/ana/notifications')));
  await assertFails(getDoc(doc(nadie, 'users/ana/notifications/n1')));
});

test('ningún cliente escribe la bandeja, ni siquiera para marcarla leída', async () => {
  const ana = entorno.authenticatedContext('ana').firestore();
  await assertFails(updateDoc(doc(ana, 'users/ana/notifications/n1'), { readAt: new Date() }));
  await assertFails(setDoc(doc(ana, 'users/ana/notifications/falso'), { kind: 'WAITLIST_OFFER' }));
  await assertFails(deleteDoc(doc(ana, 'users/ana/notifications/n1')));
});

test('los tokens de push y las marcas de envío no los lee ni escribe ningún cliente', async () => {
  const ana = entorno.authenticatedContext('ana').firestore();
  await assertFails(getDoc(doc(ana, 'users/ana/fcmTokens/h1')));
  await assertFails(setDoc(doc(ana, 'users/ana/fcmTokens/h2'), { token: 'x' }));
  await assertFails(getDoc(doc(ana, 'enviosPush/n1')));
  await assertFails(getDoc(doc(ana, 'pruebaPush/n1')));
  await assertFails(getDoc(doc(ana, 'users/ana')));
});

test('las reglas de la Fase 3 siguen igual', async () => {
  const ana = entorno.authenticatedContext('ana').firestore();
  const beto = entorno.authenticatedContext('beto').firestore();
  await assertSucceeds(getDoc(doc(ana, 'bookings/b1')));
  await assertFails(getDoc(doc(beto, 'bookings/b1')));
  await assertFails(setDoc(doc(ana, 'bookings/b1'), { status: 'CONFIRMED' }));
});
