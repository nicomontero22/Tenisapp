// Sesión (Fase 1): login con Google por Firebase Auth y perfil desde Spring Boot (/api/me).
// El rol y el perfil salen siempre del backend; el front nunca los decide.
// Sin la configuración de Firebase corre en "modo prueba": un login simulado que vive en este
// navegador y no llama a nadie.
import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { firebaseConfigurado, iniciarFirebase } from '../sesion/firebase';
import { empezarAlta, mensajeDeSegundoPaso, resolverIngreso, terminarAlta } from '../sesion/dobleVerificacion';
import { configurarSesion, crearPerfilDemo, perfilReal } from '../sesion/apiPerfil';
import { configurarAppCheck, configurarToken } from '../features/reservas/api';
import { registrarFuenteEnVivo } from '../features/reservas/enVivo';

const AuthContext = createContext();

/** Para piezas que también se usan fuera de la sesión (por ejemplo, el panel en los tests). */
export const useAuthOpcional = () => useContext(AuthContext);

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth debe usarse dentro de AuthProvider');
  return context;
};

const CLAVE_PRUEBA = 'tenis_sesion_prueba';
const ROLES = { PLAYER: 'player', CLUB_ADMIN: 'club_admin' };

const extrasDe = (uid) => JSON.parse(localStorage.getItem(`tenis_extras_${uid}`) || '{}');
const guardarExtras = (uid, extras) => localStorage.setItem(`tenis_extras_${uid}`, JSON.stringify(extras));

/** Une la cuenta de Google con el perfil del backend en la forma que ya usan las pantallas. */
function armarUsuario(cuenta, perfil) {
  const extras = extrasDe(cuenta.uid);
  return {
    id: perfil.id,
    uid: cuenta.uid,
    email: perfil.email || cuenta.email,
    name: perfil.name || cuenta.displayName || 'Jugador',
    avatar: extras.avatar || cuenta.photoURL || null,
    provider: 'google',
    role: ROLES[perfil.role] || 'player',
    perfil,
    profile: {
      ...extras.profile,
      phone: perfil.phone,
      skillLevel: perfil.skillLevel,
      elo: perfil.elo,
      attendanceScore: perfil.attendanceScore,
      isProfileComplete: perfil.profileComplete,
    },
  };
}

function mensajeDeError(e) {
  const codigo = e?.code || '';
  if (codigo === 'auth/popup-closed-by-user' || codigo === 'auth/cancelled-popup-request') return null;
  if (codigo === 'auth/network-request-failed') return 'No hay conexión. Revisá tu internet.';
  if (codigo === 'auth/unauthorized-domain') return 'Este dominio no está habilitado en Firebase.';
  if (e?.codigo === 'SIN_SESION') return 'No pudimos validar tu cuenta. Probá de nuevo.';
  return e?.message && e?.codigo ? e.message : 'No pudimos entrar. Probá de nuevo.';
}

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [entrando, setEntrando] = useState(false);
  const [error, setError] = useState(null);
  const [segundoPaso, setSegundoPaso] = useState(null); // error de Firebase que pide el código
  const cuentaRef = useRef(null); // cuenta de Google (o simulada) activa
  const fb = useRef(null);

  // De dónde sale el perfil: el backend real, o uno guardado en el navegador.
  const perfiles = useMemo(
    () => perfilReal && firebaseConfigurado ? perfilReal : crearPerfilDemo(() => cuentaRef.current),
    []
  );

  const cargarPerfil = useCallback(async (cuenta) => {
    cuentaRef.current = cuenta;
    const perfil = await perfiles.obtener();
    setUser(armarUsuario(cuenta, perfil));
  }, [perfiles]);

  // ---------- Modo Firebase ----------
  useEffect(() => {
    if (!firebaseConfigurado) {
      const guardada = JSON.parse(localStorage.getItem(CLAVE_PRUEBA) || 'null');
      (guardada ? cargarPerfil(guardada) : Promise.resolve()).finally(() => setLoading(false));
      return undefined;
    }
    let cortar = () => {};
    let vivo = true;
    iniciarFirebase()
      .then((f) => {
        fb.current = f;
        const token = () => f.auth.currentUser?.getIdToken() ?? null;
        configurarToken(token);
        configurarAppCheck(f.tokenAppCheck);
        configurarSesion({ token, appCheck: f.tokenAppCheck });
        if (f.escucharDoc) registrarFuenteEnVivo(f.escucharDoc);
        // Si el navegador bloqueó la ventana y se entró por redirección, acá vuelve el resultado.
        f.m.getRedirectResult(f.auth).catch((e) => {
          if (!vivo) return;
          if (e?.code === 'auth/multi-factor-auth-required') setSegundoPaso(e);
          else setError(mensajeDeError(e));
        });
        cortar = f.m.onAuthStateChanged(f.auth, async (cuenta) => {
          try {
            if (cuenta) await cargarPerfil(cuenta);
            else { cuentaRef.current = null; setUser(null); }
          } catch (e) {
            // Sin perfil no hay sesión: se cierra para no dejar a nadie en un estado a medias.
            if (vivo) setError(mensajeDeError(e));
            await f.m.signOut(f.auth);
          } finally {
            if (vivo) { setLoading(false); setEntrando(false); }
          }
        });
      })
      .catch(() => { setError('No se pudo cargar el login. Recargá la página.'); setLoading(false); });
    return () => { vivo = false; cortar(); };
  }, [cargarPerfil]);

  const loginWithGoogle = useCallback(async ({ rolDePrueba } = {}) => {
    setError(null);
    setEntrando(true);
    try {
      if (!firebaseConfigurado) {
        const cuenta = {
          uid: `prueba-${rolDePrueba === 'CLUB_ADMIN' ? 'club' : 'jugador'}`,
          displayName: rolDePrueba === 'CLUB_ADMIN' ? 'Club de prueba' : 'Jugadora de prueba',
          email: 'prueba@tenisreserve.local',
          photoURL: null,
          rol: rolDePrueba || 'PLAYER',
        };
        await new Promise((r) => setTimeout(r, 900)); // que se vea prender la luz
        localStorage.setItem(CLAVE_PRUEBA, JSON.stringify(cuenta));
        await cargarPerfil(cuenta);
        setEntrando(false);
        return { success: true };
      }
      const f = fb.current || (await iniciarFirebase());
      try {
        await f.m.signInWithPopup(f.auth, f.proveedor);
      } catch (e) {
        if (e?.code === 'auth/popup-blocked') return f.m.signInWithRedirect(f.auth, f.proveedor);
        if (e?.code === 'auth/multi-factor-auth-required') {
          // La cuenta tiene verificación en dos pasos: el login sigue con el código de la app.
          setSegundoPaso(e);
          setEntrando(false);
          return { success: false, segundoPaso: true };
        }
        throw e;
      }
      // onAuthStateChanged carga el perfil y apaga "entrando".
      return { success: true };
    } catch (e) {
      setEntrando(false);
      const msj = mensajeDeError(e);
      setError(msj);
      return { success: false, error: msj };
    }
  }, [cargarPerfil]);

  const logout = useCallback(async () => {
    setUser(null);
    cuentaRef.current = null;
    if (!firebaseConfigurado) localStorage.removeItem(CLAVE_PRUEBA);
    else if (fb.current) await fb.current.m.signOut(fb.current.auth);
  }, []);

  /** Guarda nombre, teléfono y nivel en el backend (PUT /api/me). */
  const completeProfile = useCallback(async ({ name, phone, skillLevel }) => {
    try {
      const perfil = await perfiles.guardar({ name, phone, skillLevel });
      setUser(armarUsuario(cuentaRef.current, perfil));
      return { success: true };
    } catch (e) {
      return { success: false, error: e.message || 'No se pudo guardar.' };
    }
  }, [perfiles]);

  // Campos que todavía no existen en el backend (bio, estadísticas de la maqueta, foto): quedan
  // en este navegador hasta su fase. Nombre, teléfono y nivel siempre van a /api/me.
  const updateProfile = useCallback(async (cambios = {}) => {
    const cuenta = cuentaRef.current;
    if (!cuenta || !user) return { success: false };
    const { name, phone, skillLevel, ...resto } = cambios;
    const extras = extrasDe(cuenta.uid);
    guardarExtras(cuenta.uid, { ...extras, profile: { ...extras.profile, ...resto } });
    if (name !== undefined || phone !== undefined || skillLevel !== undefined) {
      return completeProfile({
        name: name ?? user.name, phone: phone ?? user.profile.phone, skillLevel: skillLevel ?? user.profile.skillLevel,
      });
    }
    setUser(armarUsuario(cuenta, user.perfil));
    return { success: true };
  }, [user, completeProfile]);

  const updateAvatar = useCallback(async (avatar) => {
    const cuenta = cuentaRef.current;
    if (!cuenta || !user) return { success: false };
    guardarExtras(cuenta.uid, { ...extrasDe(cuenta.uid), avatar });
    setUser(armarUsuario(cuenta, user.perfil));
    return { success: true };
  }, [user]);

  /** Termina el login con el código de la app de autenticación. */
  const confirmarSegundoPaso = useCallback(async (codigo) => {
    if (!segundoPaso) return { success: false };
    setEntrando(true);
    try {
      await resolverIngreso(fb.current || (await iniciarFirebase()), segundoPaso, codigo);
      setSegundoPaso(null);
      return { success: true }; // onAuthStateChanged carga el perfil
    } catch (e) {
      setEntrando(false);
      return { success: false, error: mensajeDeSegundoPaso(e) };
    }
  }, [segundoPaso]);

  const cancelarSegundoPaso = useCallback(() => { setSegundoPaso(null); setError(null); }, []);

  /** Alta del segundo paso (encargados del club). Paso 1: secreto y QR. */
  const empezarDobleVerificacion = useCallback(async () => {
    if (!firebaseConfigurado) return { success: false, error: 'En modo prueba no hay verificación en dos pasos.' };
    try {
      return { success: true, ...(await empezarAlta(fb.current || (await iniciarFirebase()))) };
    } catch (e) {
      return { success: false, error: mensajeDeSegundoPaso(e) };
    }
  }, []);

  /** Paso 2: confirma con el código. El token actual no trae el segundo paso, así que se vuelve a entrar. */
  const terminarDobleVerificacion = useCallback(async (secreto, codigo) => {
    try {
      await terminarAlta(fb.current || (await iniciarFirebase()), secreto, codigo);
      await logout();
      return { success: true };
    } catch (e) {
      return { success: false, error: mensajeDeSegundoPaso(e) };
    }
  }, [logout]);

  const value = {
    user,
    loading,
    entrando,
    error,
    modoPrueba: !firebaseConfigurado,
    loginWithGoogle,
    logout,
    segundoPaso: Boolean(segundoPaso),
    confirmarSegundoPaso,
    cancelarSegundoPaso,
    empezarDobleVerificacion,
    terminarDobleVerificacion,
    completeProfile,
    completeClubProfile: updateProfile,
    updateProfile,
    updateAvatar,
    isAuthenticated: !!user,
    userRole: user?.role || null,
    needsProfileSetup: user ? !user.profile?.isProfileComplete : false,
    hasCompletedProfile: user?.profile?.isProfileComplete || false,
  };

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};
