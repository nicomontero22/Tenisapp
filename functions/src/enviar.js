// Manda el push de un aviso recién creado y limpia los tokens que FCM da por muertos.
// Recibe sus dependencias (Firestore, Messaging, reloj) para poder probarlo contra el emulador.
const { armarMensaje, tokensMuertos } = require('./push');

const ENVIOS = 'enviosPush';
const PRUEBA = 'pruebaPush';

/**
 * Devuelve qué pasó: 'enviado', 'repetido', 'sin-dispositivos', 'vencido' o 'prueba'.
 * Un mismo aviso se manda una sola vez aunque el disparador se repita (enviosPush/{avisoId}).
 */
async function enviarAviso({ db, messaging, uid, avisoId, aviso, ahora = Date.now(), appUrl, modoPrueba = false, log = console }) {
  const tokensSnap = await db.collection(`users/${uid}/fcmTokens`).get();
  const docs = tokensSnap.docs.filter((d) => typeof d.get('token') === 'string');
  const mensaje = armarMensaje({ avisoId, aviso, tokens: docs.map((d) => d.get('token')), ahora, appUrl });
  if (!mensaje) {
    return docs.length === 0 ? 'sin-dispositivos' : 'vencido';
  }

  const marca = db.collection(ENVIOS).doc(avisoId);
  try {
    await marca.create({ uid, kind: aviso.kind, at: new Date(ahora) });
  } catch (e) {
    if (e.code === 6 || /already exists/i.test(e.message)) return 'repetido';
    throw e;
  }

  if (modoPrueba) {
    // Emulador: no hay credenciales de FCM. Se deja el mensaje tal cual se mandaría, para verlo.
    await db.collection(PRUEBA).doc(avisoId).set({ uid, mensaje, enviadoAt: new Date() });
    log.info?.(`Push de prueba ${aviso.kind} a ${docs.length} dispositivo(s)`);
    return 'prueba';
  }

  let respuesta;
  try {
    respuesta = await messaging.sendEachForMulticast(mensaje);
  } catch (e) {
    // Falló todo el envío: se suelta la marca para que el reintento de la Function lo vuelva a probar.
    await marca.delete().catch(() => {});
    throw e;
  }
  const muertos = tokensMuertos(respuesta);
  if (muertos.length > 0) {
    const lote = db.batch();
    muertos.forEach((i) => lote.delete(docs[i].ref));
    await lote.commit();
  }
  log.info?.(`Push ${aviso.kind}: ${respuesta.successCount} ok, ${respuesta.failureCount} con error, ${muertos.length} token(s) borrados`);
  return 'enviado';
}

/** Borra avisos viejos de la bandeja reflejada y las marcas de envío. Devuelve cuántos borró. */
async function limpiar({ db, ahora = Date.now(), diasBandeja = 90, diasMarcas = 7, tanda = 400 }) {
  let borrados = 0;
  const viejos = [
    db.collectionGroup('notifications').where('createdAt', '<', new Date(ahora - diasBandeja * 86400000)),
    db.collection(ENVIOS).where('at', '<', new Date(ahora - diasMarcas * 86400000)),
    db.collection(PRUEBA).where('enviadoAt', '<', new Date(ahora - diasMarcas * 86400000)),
  ];
  for (const consulta of viejos) {
    for (;;) {
      const snap = await consulta.limit(tanda).get();
      if (snap.empty) break;
      const lote = db.batch();
      snap.docs.forEach((d) => lote.delete(d.ref));
      await lote.commit();
      borrados += snap.size;
      if (snap.size < tanda) break;
    }
  }
  return borrados;
}

module.exports = { enviarAviso, limpiar, ENVIOS, PRUEBA };
