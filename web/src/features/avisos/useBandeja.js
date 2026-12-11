// Fase 5 · La bandeja de avisos con su estado al día.
// Fuente preferida: Firestore (users/{uid}/notifications, que escribe solo Spring Boot y que las reglas
// dejan leer solo al dueño). Mientras el SDK de Firebase no esté en el front, se consulta la API cada
// pocos segundos y al volver a la pestaña. Para conectar Firestore alcanza con registrar la fuente
// una vez, por ejemplo en el login:
//   registrarFuenteDeBandeja((alCambiar) => onSnapshot(
//     query(collection(db, 'users', uid, 'notifications'), orderBy('createdAt', 'desc'), limit(50)),
//     (s) => alCambiar(s.docs.map((d) => ({ id: d.id, ...d.data() })))));
import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../reservas/api';

let fuente = null;

export function registrarFuenteDeBandeja(fn) {
  fuente = fn;
}

const aIso = (v) => (v && typeof v.toDate === 'function' ? v.toDate().toISOString() : v ?? null);
const normalizar = (a) => ({ ...a, createdAt: aIso(a.createdAt), expiresAt: aIso(a.expiresAt), readAt: aIso(a.readAt) });

/**
 * { items, unread, cargando, error, recargar, marcarLeidos }. `alLlegar(aviso)` se llama una vez por
 * cada aviso que aparece después de la primera carga: es el "push" dentro de la app.
 */
export function useBandeja({ cadaMs = 8000, alLlegar } = {}) {
  const [estado, setEstado] = useState({ items: [], unread: 0, cargando: true, error: null });
  const vistos = useRef(null);
  const alLlegarRef = useRef(alLlegar);
  alLlegarRef.current = alLlegar;

  // `sinLeerTotal`: lo que cuenta el servidor, que incluye avisos viejos fuera de la página.
  const aplicar = useCallback((items, sinLeerTotal = null) => {
    const lista = items.map(normalizar).sort((a, b) => (b.createdAt || '').localeCompare(a.createdAt || ''));
    if (vistos.current) {
      lista.filter((a) => !vistos.current.has(a.id) && !a.readAt).reverse().forEach((a) => alLlegarRef.current?.(a));
    }
    vistos.current = new Set(lista.map((a) => a.id));
    const sinLeer = lista.filter((a) => !a.readAt).length;
    setEstado({ items: lista, unread: Math.max(sinLeer, sinLeerTotal ?? 0), cargando: false, error: null });
  }, []);

  const recargar = useCallback(async () => {
    try {
      const b = await api.bandeja();
      aplicar(b?.items || [], typeof b?.unread === 'number' ? b.unread : null);
    } catch (e) {
      setEstado((s) => ({ ...s, cargando: false, error: e }));
    }
  }, [aplicar]);

  useEffect(() => {
    if (fuente) return fuente(aplicar);
    recargar();
    const t = setInterval(recargar, cadaMs);
    const alVolver = () => document.visibilityState === 'visible' && recargar();
    document.addEventListener('visibilitychange', alVolver);
    return () => {
      clearInterval(t);
      document.removeEventListener('visibilitychange', alVolver);
    };
  }, [aplicar, recargar, cadaMs]);

  const marcarLeidos = useCallback(async (ids) => {
    const ahora = new Date().toISOString();
    const todos = !ids || ids.length === 0;
    // Optimista: se ve leído al instante; el servidor lo confirma (y Firestore lo refleja).
    setEstado((s) => {
      const items = s.items.map((a) => (!a.readAt && (todos || ids.includes(a.id)) ? { ...a, readAt: ahora } : a));
      const marcados = s.items.filter((a) => !a.readAt).length - items.filter((a) => !a.readAt).length;
      return { ...s, items, unread: todos ? 0 : Math.max(0, s.unread - marcados) };
    });
    try {
      await api.marcarLeidos(todos ? null : ids);
    } catch (e) {
      recargar();
    }
  }, [recargar]);

  return { ...estado, recargar, marcarLeidos };
}
