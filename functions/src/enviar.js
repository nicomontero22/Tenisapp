// Manda el push de un aviso recién creado y limpia los tokens que FCM da por muertos.
// Recibe sus dependencias (Firestore, Messaging, reloj) para poder probarlo contra el emulador.
const { armarMensaje, tokensMuertos } = require('./push');

const ENVIOS = 'enviosPush';
const PRUEBA = 'pruebaPush';

/** Error que pide a la Function que se reintente: quedaron dispositivos sin recibir el aviso. */
class ReintentarEnvio extends Error {}

const TOMA_MS = 60 * 1000;

/**
 * Devuelve qué pasó: 'enviado', 'repetido', 'sin-dispositivos', 'vencido' o 'prueba'.
 * Un mismo aviso se manda una sola vez a cada dispositivo aunque el disparador se repita: la marca
 * enviosPush/{avisoId} guarda qué dispositivos ya lo recibieron. Si a alguno le falló por un error
 * pasajero, se lanza ReintentarEnvio y el reintento de la Function le manda solo a los que faltan.
 */
async function enviarAviso({ db, messaging, uid, avisoId, aviso, ahora = Date.now(), appUrl, modoPrueba = false, log = console }) {
  const tokensSnap = await db.collection(`users/${uid}/fcmTokens`).get();
  const todos = tokensSnap.docs.filter((d) => typeof d.get('token') === 'string');
  if (todos.length === 0) return 'sin-dispositivos';

  // Se toma el envío por un rato: dos ejecuciones simultáneas del mismo aviso no mandan doble.
  const marca = db.collection(ENVIOS).doc(avisoId);
  const toma = await db.runTransaction(async (tx) => {
    const m = await tx.get(marca);
    if (m.exists && m.get('completo')) return { estado: 'repetido' };
    const enCurso = m.exists ? m.get('enCursoHasta')?.toMillis?.() : null;
    if (enCurso && enCurso > Date.now()) return { estado: 'en-curso' };
    const listos = m.exists ? m.get('listos') || [] : [];
    tx.set(marca, { uid, kind: aviso.kind, at: m.exists ? m.get('at') : new Date(ahora), listos, completo: false,
      enCursoHasta: new Date(Date.now() + TOMA_MS) }, { merge: true });
    return { estado: 'tomado', listos: new Set(listos) };
  });
  // Otra ejecución lo está mandando: se reintenta más tarde (si terminó bien, dará 'repetido').
  if (toma.estado === 'en-curso') throw new ReintentarEnvio('Otra ejecución está mandando este aviso');
  if (toma.estado !== 'tomado') return toma.estado;

  const docs = todos.filter((d) => !toma.listos.has(d.id));
  const mensaje = docs.length && armarMensaje({ avisoId, aviso, tokens: docs.map((d) => d.get('token')), ahora, appUrl });
  if (!mensaje) {
    await marca.set({ completo: true, enCursoHasta: null }, { merge: true });
    return docs.length ? 'vencido' : 'repetido';
  }

  if (modoPrueba) {
    // Emulador: no hay credenciales de FCM. Se deja el mensaje tal cual se mandaría, para verlo.
    await db.collection(PRUEBA).doc(avisoId).set({ uid, mensaje, enviadoAt: new Date() });
    await marca.set({ completo: true, listos: [...toma.listos, ...docs.map((d) => d.id)], enCursoHasta: null }, { merge: true });
    log.info?.(`Push de prueba ${aviso.kind} a ${docs.length} dispositivo(s)`);
    return 'prueba';
  }

  let respuesta;
  try {
    respuesta = await messaging.sendEachForMulticast(mensaje);
  } catch (e) {
    // Falló todo el envío: se suelta la toma para que el reintento de la Function lo vuelva a probar.
    await marca.set({ enCursoHasta: null }, { merge: true }).catch(() => {});
    throw e;
  }
  const muertos = tokensMuertos(respuesta);
  const pasajeros = respuesta.responses.map((r, i) => (!r.success && !muertos.includes(i) ? i : -1)).filter((i) => i >= 0);
  if (muertos.length > 0) {
    const lote = db.batch();
    muertos.forEach((i) => lote.delete(docs[i].ref));
    await lote.commit();
  }
  const listos = [...toma.listos, ...docs.filter((d, i) => !pasajeros.includes(i)).map((d) => d.id)];
  await marca.set({ listos, completo: pasajeros.length === 0, enCursoHasta: null }, { merge: true });
  log.info?.(`Push ${aviso.kind}: ${respuesta.successCount} ok, ${muertos.length} token(s) borrados, ${pasajeros.length} para reintentar`);
  if (pasajeros.length > 0) {
    throw new ReintentarEnvio(`${pasajeros.length} dispositivo(s) con error pasajero: se reintenta solo a ellos`);
  }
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

module.exports = { enviarAviso, limpiar, ReintentarEnvio, ENVIOS, PRUEBA };
