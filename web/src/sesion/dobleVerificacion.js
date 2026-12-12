// Verificación en dos pasos con una app de autenticación (TOTP de Firebase / Identity Platform).
// La pide el backend para el panel del club. Acá: dar de alta el segundo paso y resolverlo al entrar.

/** Mensaje para la pantalla según el error de Firebase. */
export function mensajeDeSegundoPaso(e) {
  switch (e?.code) {
    case 'auth/invalid-verification-code':
    case 'auth/invalid-mfa-code':
      return 'Ese código no es correcto o ya venció. Probá con el que aparece ahora.';
    case 'auth/operation-not-allowed':
      return 'La verificación en dos pasos todavía no está habilitada en TenisReserve.';
    case 'auth/popup-closed-by-user':
    case 'auth/cancelled-popup-request':
      return null;
    case 'auth/network-request-failed':
      return 'No hay conexión. Revisá tu internet.';
    default:
      return 'No se pudo completar la verificación. Probá de nuevo.';
  }
}

/**
 * Texto del QR para la app de autenticación. Se omiten los valores por defecto (SHA1, 6 dígitos, 30 s)
 * para que entre en un QR chico; si Firebase usa otros, van en el texto.
 */
export function uriDelSecreto(secreto, emisor = 'TenisReserve') {
  const extras = [];
  const algoritmo = String(secreto.hashingAlgorithm || 'SHA1').toUpperCase();
  if (algoritmo !== 'SHA1') extras.push(`algorithm=${algoritmo}`);
  if (secreto.codeLength && secreto.codeLength !== 6) extras.push(`digits=${secreto.codeLength}`);
  if (secreto.codeIntervalSeconds && secreto.codeIntervalSeconds !== 30) extras.push(`period=${secreto.codeIntervalSeconds}`);
  return `otpauth://totp/${emisor}?secret=${secreto.secretKey}&issuer=${emisor}${extras.map((x) => `&${x}`).join('')}`;
}

/** Paso 1 del alta: un secreto nuevo. Si el login es viejo, Firebase pide volver a confirmar la cuenta. */
export async function empezarAlta(f) {
  const usuario = f.auth.currentUser;
  let sesion;
  try {
    sesion = await f.m.multiFactor(usuario).getSession();
  } catch (e) {
    if (e?.code !== 'auth/requires-recent-login') throw e;
    await f.m.reauthenticateWithPopup(usuario, f.proveedor);
    sesion = await f.m.multiFactor(usuario).getSession();
  }
  const secreto = await f.m.TotpMultiFactorGenerator.generateSecret(sesion);
  return { secreto, uri: uriDelSecreto(secreto), clave: secreto.secretKey };
}

/** Paso 2 del alta: el código de la app confirma que quedó bien cargada. */
export async function terminarAlta(f, secreto, codigo) {
  const asercion = f.m.TotpMultiFactorGenerator.assertionForEnrollment(secreto, codigo);
  await f.m.multiFactor(f.auth.currentUser).enroll(asercion, 'App de autenticación');
}

/** Al entrar con Google, si la cuenta tiene segundo paso, Firebase lo pide: se resuelve con el código. */
export async function resolverIngreso(f, errorDeFirebase, codigo) {
  const resolver = f.m.getMultiFactorResolver(f.auth, errorDeFirebase);
  const pista = resolver.hints.find((h) => h.factorId === f.m.TotpMultiFactorGenerator.FACTOR_ID);
  if (!pista) {
    const e = new Error('Sin app de autenticación');
    e.code = 'auth/operation-not-allowed';
    throw e;
  }
  const asercion = f.m.TotpMultiFactorGenerator.assertionForSignIn(pista.uid, codigo);
  await resolver.resolveSignIn(asercion);
}
