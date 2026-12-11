// Fase 5 · Cloud Functions de TenisReserve.
// Regla: Spring Boot decide estados y escribe en Firestore con el Admin SDK. Estas Functions solo
// avisan (push) y limpian; nunca cambian una reserva ni deciden a quién avisar.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');
const { onDocumentCreated } = require('firebase-functions/v2/firestore');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { defineString } = require('firebase-functions/params');
const logger = require('firebase-functions/logger');
const { enviarAviso, limpiar } = require('./src/enviar');

initializeApp();

// URL pública del front (por ejemplo https://tenisreserve.app). No es un secreto.
const APP_URL = defineString('APP_URL', { default: 'http://localhost:3000' });
const REGION = 'southamerica-east1';

/** Spring dejó un aviso en la bandeja: se manda el push a los dispositivos del usuario. */
exports.avisarPorPush = onDocumentCreated(
  { document: 'users/{uid}/notifications/{avisoId}', region: REGION, retry: true, maxInstances: 20 },
  async (event) => {
    if (!event.data) return;
    const { uid, avisoId } = event.params;
    const resultado = await enviarAviso({
      db: getFirestore(),
      messaging: getMessaging(),
      uid,
      avisoId,
      aviso: event.data.data(),
      appUrl: APP_URL.value(),
      // En el emulador no hay credenciales de FCM: el push queda escrito en pruebaPush/{avisoId}.
      modoPrueba: process.env.FUNCTIONS_EMULATOR === 'true',
      log: logger,
    });
    logger.info('Aviso procesado', { avisoId, resultado });
  }
);

/** Todos los días: borra de Firestore la bandeja de más de 90 días y las marcas de envío viejas. */
exports.limpiarAvisosViejos = onSchedule(
  { schedule: 'every day 04:00', timeZone: 'America/Argentina/Buenos_Aires', region: REGION },
  async () => {
    const borrados = await limpiar({ db: getFirestore() });
    logger.info('Limpieza de avisos', { borrados });
  }
);
