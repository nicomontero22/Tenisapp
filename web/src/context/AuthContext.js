// Sesión (Fase 1): login con Google por Firebase Auth y perfil desde Spring Boot (/api/me).
// El rol y el perfil salen siempre del backend; el front nunca los decide.
// Sin la configuración de Firebase corre en "modo prueba": un login simulado que vive en este
// navegador y no llama a nadie.
import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { firebaseConfigurado, iniciarFirebase } from '../sesion/firebase';
import { VERSION_TERMINOS, configurarSesion, crearPerfilDemo, perfilReal } from '../sesion/apiPerfil';
import { configurarAppCheck, configurarToken } from '../features/reservas/api';
import { registrarFuenteEnVivo } from '../features/reservas/enVivo';

const AuthContext = createContext();

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth debe usarse dentro de AuthProvider');
  return context;
};

const CLAVE_PRUEBA = 'tenis_sesion_prueba';
const CLAVE_BORRAR_AL_VOLVER = 'tenis_borrar_al_volver';
const ROLES = { PLAYER: 'player', CLUB_ADMIN: 'club_admin' };

const extrasDe = (uid) => JSON.parse(localStorage.getItem(`tenis_extras_${uid}`) || '{}');
const guardarExtras = (uid, extras) => localStorage.setItem(`tenis_extras_${uid}`, JSON.stringify(extras));

/** Une la cuenta de Google con el perfil del backend en la forma que ya usan las pantallas. */
function armarUsuario(cuenta, perfil, terminos) {
  const extras = extrasDe(cuenta.uid);
  return {
    terminosAceptados: Boolean(terminos?.accepted),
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
  const cuentaRef = useRef(null); // cuenta de Google (o simulada) activa
  const fb = useRef(null);
  const terminosRef = useRef(null);
  // Si el navegador bloqueó el popup al borrar la cuenta, se reconfirma por redirección y al volver se termina.
  const [borradoAlVolver, setBorradoAlVolver] = useState(false);

  // De dónde sale el perfil: el backend real, o uno guardado en el navegador.
  const perfiles = useMemo(
    () => perfilReal && firebaseConfigurado ? perfilReal : crearPerfilDemo(() => cuentaRef.current),
    []
  );

  const cargarPerfil = useCallback(async (cuenta) => {
    cuentaRef.current = cuenta;
    const [perfil, terminos] = await Promise.all([perfiles.obtener(), perfiles.terminos()]);
    terminosRef.current = terminos;
    setUser(armarUsuario(cuenta, perfil, terminos));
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
        f.m.getRedirectResult(f.auth)
          .then((r) => {
            if (r?.operationType === 'reauthenticate' && sessionStorage.getItem(CLAVE_BORRAR_AL_VOLVER) && vivo) {
              setBorradoAlVolver(true);
            }
          })
          .catch((e) => vivo && setError(mensajeDeError(e)))
          .finally(() => sessionStorage.removeItem(CLAVE_BORRAR_AL_VOLVER));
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
      setUser(armarUsuario(cuentaRef.current, perfil, terminosRef.current));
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
    setUser(armarUsuario(cuenta, user.perfil, terminosRef.current));
    return { success: true };
  }, [user, completeProfile]);

  const updateAvatar = useCallback(async (avatar) => {
    const cuenta = cuentaRef.current;
    if (!cuenta || !user) return { success: false };
    guardarExtras(cuenta.uid, { ...extrasDe(cuenta.uid), avatar });
    setUser(armarUsuario(cuenta, user.perfil, terminosRef.current));
    return { success: true };
  }, [user]);

  /** Fase 8: acepta la versión vigente de los términos y la política de privacidad (PUT /api/me/terms). */
  const aceptarTerminos = useCallback(async () => {
    try {
      const terminos = await perfiles.aceptarTerminos(VERSION_TERMINOS);
      terminosRef.current = terminos;
      setUser((u) => (u ? { ...u, terminosAceptados: Boolean(terminos.accepted) } : u));
      return { success: true };
    } catch (e) {
      return { success: false, error: e.message || 'No se pudo guardar.' };
    }
  }, [perfiles]);

  /**
   * Fase 8: borrar mi cuenta. El backend pide un login de hace menos de 5 minutos, así que con Firebase
   * primero se vuelve a confirmar la cuenta de Google y se pide un token nuevo.
   */
  const terminarBorrado = useCallback(async () => {
    await perfiles.borrarCuenta();
    const uid = cuentaRef.current?.uid;
    if (uid) localStorage.removeItem(`tenis_extras_${uid}`);
    terminosRef.current = null;
    await logout();
  }, [perfiles, logout]);

  const borrarCuenta = useCallback(async () => {
    try {
      if (firebaseConfigurado) {
        const f = fb.current || (await iniciarFirebase());
        try {
          await f.m.reauthenticateWithPopup(f.auth.currentUser, f.proveedor);
        } catch (e) {
          if (e?.code !== 'auth/popup-blocked') throw e;
          // Sin popup: se reconfirma por redirección y el borrado se termina al volver a la app.
          sessionStorage.setItem(CLAVE_BORRAR_AL_VOLVER, '1');
          await f.m.reauthenticateWithRedirect(f.auth.currentUser, f.proveedor);
          return { success: false, error: null };
        }
        await f.auth.currentUser.getIdToken(true);
      }
      await terminarBorrado();
      return { success: true };
    } catch (e) {
      const msj = e?.code?.startsWith?.('auth/') ? mensajeDeError(e) : e?.message;
      return { success: false, error: msj === null ? null : msj || 'No pudimos borrar tu cuenta. Probá de nuevo.' };
    }
  }, [terminarBorrado]);

  // Vuelta de la redirección: con la sesión ya cargada, token nuevo y se borra.
  useEffect(() => {
    if (!borradoAlVolver || !user || !fb.current) return;
    setBorradoAlVolver(false);
    fb.current.auth.currentUser.getIdToken(true)
      .then(terminarBorrado)
      .catch((e) => setError(e?.message || 'No pudimos borrar tu cuenta. Probá de nuevo.'));
  }, [borradoAlVolver, user, terminarBorrado]);

  const value = {
    user,
    loading,
    entrando,
    error,
    modoPrueba: !firebaseConfigurado,
    loginWithGoogle,
    logout,
    aceptarTerminos,
    borrarCuenta,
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
