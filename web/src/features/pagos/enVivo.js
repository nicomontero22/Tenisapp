import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../reservas/api';

/**
 * Estado del pago (también el compartido), al día: lo pide cada `cadaMs` mientras haya algo por
 * pasar (HOLD) y para cuando la reserva ya terminó. Así el que reservó ve pintarse la mitad del
 * rival apenas paga, sin recargar.
 */
export function useEstadoPago(reservaId, cadaMs = 3000) {
  const [estado, setEstado] = useState(null);
  const [error, setError] = useState(null);
  const vivo = useRef(true);

  const recargar = useCallback(() => {
    if (!reservaId) return Promise.resolve();
    return api.estadoPago(reservaId)
      .then((e) => { if (vivo.current) { setEstado(e); setError(null); } return e; })
      .catch((e) => { if (vivo.current) setError(e); });
  }, [reservaId]);

  useEffect(() => {
    vivo.current = true;
    recargar();
    return () => { vivo.current = false; };
  }, [recargar]);

  const seguir = !estado || estado.bookingStatus === 'HOLD'
    || (estado.refunds || []).some((r) => r.status === 'REFUND_PENDING');
  useEffect(() => {
    if (!seguir) return undefined;
    const t = setInterval(recargar, cadaMs);
    return () => clearInterval(t);
  }, [seguir, recargar, cadaMs]);

  return { estado, error, recargar, setEstado };
}
