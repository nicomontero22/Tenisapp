/* Fase 5 · Service worker de avisos push (Firebase Cloud Messaging).
   Se registra desde el login, cuando entre el SDK de Firebase (Fase 1), pasando la configuración
   pública del proyecto en la URL (no son secretos: son los mismos datos que usa el front):
     navigator.serviceWorker.register('/firebase-messaging-sw.js?' + new URLSearchParams(firebaseConfig))
   El push trae solo un texto fijo y un link de la app: nada de datos personales. */
/* global importScripts, firebase */
importScripts('https://www.gstatic.com/firebasejs/12.19.0/firebase-app-compat.js');
importScripts('https://www.gstatic.com/firebasejs/12.19.0/firebase-messaging-compat.js');

const config = Object.fromEntries(new URL(self.location.href).searchParams);
if (config.projectId && config.messagingSenderId && config.appId && config.apiKey) {
  firebase.initializeApp(config);
  // Con "notification" en el mensaje, el navegador muestra el aviso solo; acá no hace falta más.
  firebase.messaging();
}

/** Al tocar el aviso: abre (o enfoca) la app en el link del aviso, que siempre es una ruta propia. */
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const datos = event.notification.data?.FCM_MSG?.data || event.notification.data || {};
  // Misma regla que functions/src/push.js: ruta propia, sin barras invertidas ni otro host.
  const ruta = typeof datos.link === 'string' && /^\/(?!\/)[A-Za-z0-9\-._~/?=&%]{0,199}$/.test(datos.link) ? datos.link : '/';
  const url = new URL(ruta, self.location.origin);
  const destino = url.origin === self.location.origin ? url.href : self.location.origin + '/';
  event.waitUntil((async () => {
    const ventanas = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    const propia = ventanas.find((v) => new URL(v.url).origin === self.location.origin);
    if (propia) {
      await propia.focus();
      return propia.navigate(destino);
    }
    return self.clients.openWindow(destino);
  })());
});
