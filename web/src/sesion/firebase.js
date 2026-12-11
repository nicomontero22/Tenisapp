// Firebase en el front (Fase 1): login con Google, App Check y, si se pide, Firestore en vivo y push.
// La configuración web llega por variables REACT_APP_FIREBASE_*; nunca hay claves en el repo.
// Sin esas variables la app corre en "modo prueba": un login simulado que no sale del navegador.
// El SDK se carga con import() para que el modo prueba no lo descargue.

const config = {
  apiKey: process.env.REACT_APP_FIREBASE_API_KEY,
  authDomain: process.env.REACT_APP_FIREBASE_AUTH_DOMAIN,
  projectId: process.env.REACT_APP_FIREBASE_PROJECT_ID,
  appId: process.env.REACT_APP_FIREBASE_APP_ID,
};

/** true cuando están las cuatro variables. Si falta alguna, modo prueba. */
export const firebaseConfigurado = Object.values(config).every((v) => typeof v === 'string' && v.trim() !== '');

const claveRecaptcha = process.env.REACT_APP_RECAPTCHA_ENTERPRISE_KEY;
const firestoreEnVivo = process.env.REACT_APP_FIRESTORE_EN_VIVO === 'true';
// Fase 5: avisos push. Sin estas dos variables, la bandeja dice que el push no está disponible.
const remitentePush = process.env.REACT_APP_FIREBASE_MESSAGING_SENDER_ID;
const clavePush = process.env.REACT_APP_FIREBASE_VAPID_KEY;

let cargando = null;

/**
 * Inicia Firebase una sola vez y devuelve lo que usa la app:
 * { auth, proveedor, m (funciones de firebase/auth), tokenAppCheck(), escucharDoc? }
 */
export function iniciarFirebase() {
  if (!firebaseConfigurado) return Promise.reject(new Error('Firebase no está configurado'));
  if (!cargando) cargando = cargar();
  return cargando;
}

async function cargar() {
  const [{ initializeApp }, m] = await Promise.all([import('firebase/app'), import('firebase/auth')]);
  const app = initializeApp(remitentePush ? { ...config, messagingSenderId: remitentePush } : config);
  const auth = m.getAuth(app);
  auth.languageCode = 'es';
  const proveedor = new m.GoogleAuthProvider();
  proveedor.setCustomParameters({ prompt: 'select_account' });

  // App Check: prueba que el pedido sale de nuestra web y no de un script suelto.
  // En desarrollo se puede usar el token de depuración (REACT_APP_APPCHECK_DEBUG=true).
  let tokenAppCheck = async () => null;
  if (claveRecaptcha) {
    if (process.env.REACT_APP_APPCHECK_DEBUG === 'true' && process.env.NODE_ENV !== 'production') {
      // eslint-disable-next-line no-restricted-globals
      self.FIREBASE_APPCHECK_DEBUG_TOKEN = true;
    }
    const ac = await import('firebase/app-check');
    const appCheck = ac.initializeAppCheck(app, {
      provider: new ac.ReCaptchaEnterpriseProvider(claveRecaptcha),
      isTokenAutoRefreshEnabled: true,
    });
    tokenAppCheck = async () => {
      try {
        return (await ac.getToken(appCheck, false)).token;
      } catch {
        return null; // sin token, el backend decide (si exige App Check, contesta 401)
      }
    };
  }

  // Firestore solo si el espejo del backend está prendido; si no, Reservas sigue consultando la API.
  let escucharDoc = null;
  if (firestoreEnVivo) {
    const fs = await import('firebase/firestore');
    const db = fs.getFirestore(app);
    escucharDoc = (coleccion, id, alCambiar) =>
      fs.onSnapshot(fs.doc(db, coleccion, id), (s) => s.exists() && alCambiar(s.data()), () => {});
  }

  // Push: el service worker y el SDK de Messaging se cargan recién cuando el jugador activa los avisos.
  let tokenPush = null;
  if (remitentePush && clavePush && typeof navigator !== 'undefined' && 'serviceWorker' in navigator) {
    tokenPush = async () => {
      const msj = await import('firebase/messaging');
      if (!(await msj.isSupported())) return null;
      const publica = { ...config, messagingSenderId: remitentePush };
      const registro = await navigator.serviceWorker.register(
        `/firebase-messaging-sw.js?${new URLSearchParams(publica)}`, { scope: '/firebase-cloud-messaging-push-scope' });
      const messaging = msj.getMessaging(app);
      return msj.getToken(messaging, { vapidKey: clavePush, serviceWorkerRegistration: registro });
    };
  }

  return { auth, proveedor, m, tokenAppCheck, escucharDoc, tokenPush };
}
