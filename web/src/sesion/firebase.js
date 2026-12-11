// Firebase en el front (Fase 1): solo login con Google, App Check y, si se pide, Firestore en vivo.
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
  const app = initializeApp(config);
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

  return { auth, proveedor, m, tokenAppCheck, escucharDoc };
}
