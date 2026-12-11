// Estado en vivo de una reserva o de la lista de espera.
// Fuente preferida: Firestore (bookings/{id} y waitlist/{id}, que escribe solo Spring Boot).
// Mientras el SDK de Firebase no esté cargado en el front, se consulta la API cada pocos segundos.
// Para conectar Firestore alcanza con registrar la fuente una vez, por ejemplo en el login:
//   registrarFuenteEnVivo((coleccion, id, alCambiar) =>
//     onSnapshot(doc(db, coleccion, id), (s) => s.exists() && alCambiar(s.data())));
import { useEffect, useRef, useState } from 'react';
import { ahoraServidor, api } from './api';

let fuenteEnVivo = null;

export function registrarFuenteEnVivo(fn) {
  fuenteEnVivo = fn;
}

/** Un "tic" por intervalo: re-renderiza para que los contadores avancen. */
export function useAhora(cadaMs = 250, activo = true) {
  const [ahora, setAhora] = useState(ahoraServidor());
  useEffect(() => {
    if (!activo) return undefined;
    const t = setInterval(() => setAhora(ahoraServidor()), cadaMs);
    return () => clearInterval(t);
  }, [cadaMs, activo]);
  return ahora;
}

/**
 * La reserva con su estado al día. Escucha Firestore si hay fuente registrada; si no, pide la reserva
 * a la API cada `cadaMs`. También la vuelve a pedir justo al vencer el HOLD para ver si quedó EXPIRED.
 */
export function useReservaEnVivo(inicial, cadaMs = 4000) {
  const [reserva, setReserva] = useState(inicial);
  const id = inicial?.id;
  const vivo = useRef(true);

  useEffect(() => {
    vivo.current = true;
    setReserva(inicial);
    return () => { vivo.current = false; };
  }, [inicial]);

  useEffect(() => {
    if (!id) return undefined;
    const refrescar = () => api.reserva(id).then((r) => vivo.current && setReserva(r)).catch(() => {});
    if (fuenteEnVivo) {
      // Firestore trae status y holdExpiresAt; el resto ya lo tenemos.
      const cortar = fuenteEnVivo('bookings', id, (doc) => {
        const venc = doc.holdExpiresAt?.toDate ? doc.holdExpiresAt.toDate().toISOString() : doc.holdExpiresAt;
        setReserva((r) => ({ ...r, status: doc.status, holdExpiresAt: venc ?? r.holdExpiresAt }));
      });
      return cortar;
    }
    const t = setInterval(refrescar, cadaMs);
    return () => clearInterval(t);
  }, [id, cadaMs]);

  // Al llegar a cero, preguntar enseguida (y un poco después, por si la tarea del servidor demora).
  useEffect(() => {
    if (!id || reserva?.status !== 'HOLD' || !reserva.holdExpiresAt) return undefined;
    const falta = Date.parse(reserva.holdExpiresAt) - ahoraServidor();
    const timers = [falta + 300, falta + 6000].map((ms) => setTimeout(
      () => api.reserva(id).then((r) => vivo.current && setReserva(r)).catch(() => {}), Math.max(0, ms)));
    return () => timers.forEach(clearTimeout);
  }, [id, reserva?.status, reserva?.holdExpiresAt]);

  return [reserva, setReserva];
}

/** Lista de espera del usuario, al día (para ver su lugar y enterarse cuando se libera el turno). */
export function useEsperasEnVivo(cadaMs = 5000) {
  const [esperas, setEsperas] = useState(null);
  const [error, setError] = useState(null);
  useEffect(() => {
    let vivo = true;
    const cargar = () => api.misEsperas()
      .then((e) => { if (vivo) { setEsperas(e); setError(null); } })
      .catch((e) => vivo && setError(e));
    cargar();
    const t = setInterval(cargar, cadaMs);
    return () => { vivo = false; clearInterval(t); };
  }, [cadaMs]);
  const recargar = () => api.misEsperas().then(setEsperas).catch(setError);
  return { esperas, error, recargar };
}
