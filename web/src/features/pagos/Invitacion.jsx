import React, { useEffect, useState } from 'react';
import { motion } from 'framer-motion';
import { irA } from './navegacion';
import { api } from '../reservas/api';
import { diaLargo, hora, mmss, precio } from '../reservas/formato';
import { AvisoError, resorte } from '../reservas/HoldSheet';
import { useAhora } from '../reservas/enVivo';

/**
 * Lo que ve el rival al abrir el link: una entrada con troquel, "Nico te invita a jugar", su mitad
 * y el reloj. Al sumarse, esa mitad queda atada a él y va directo a pagarla.
 */
export default function Invitacion({ codigo, onCerrar, onSumado }) {
  const [inv, setInv] = useState(null);
  const [error, setError] = useState(null);
  const [ocupado, setOcupado] = useState(false);
  const ahora = useAhora(1000, inv?.state === 'OPEN');

  useEffect(() => {
    let vivo = true;
    api.invitacion(codigo).then((i) => vivo && setInv(i)).catch((e) => vivo && setError(e));
    return () => { vivo = false; };
  }, [codigo]);

  const sumarme = async () => {
    setOcupado(true);
    setError(null);
    try {
      const estado = await api.sumarse(codigo);
      const mia = estado.shares.find((p) => p.mine);
      if (mia && mia.status === 'PENDING') {
        const c = await api.pagarParte(estado.bookingId, mia.holderId);
        irA(c.checkoutUrl);
      } else {
        onSumado?.(estado);
      }
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(false);
    }
  };

  if (!inv) {
    return (
      <div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold">
        {error ? <AvisoError error={error} /> : <p className="rv-hoja__bajada">Abriendo la invitación…</p>}
        {error && <div className="rv-acciones"><button type="button" className="rv-boton rv-boton--primario" onClick={() => onCerrar()}>Volver</button></div>}
      </div>
    );
  }

  const zona = inv.clubTimezone;
  const falta = Date.parse(inv.holdExpiresAt) - ahora;
  const abierta = inv.state === 'OPEN' && falta > 0;

  return (
    <motion.div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold pg-invitado"
      initial={{ opacity: 0, rotate: -2, y: 20 }} animate={{ opacity: 1, rotate: 0, y: 0 }} transition={resorte}>
      <div className="pg-entrada">
        <div className="pg-entrada__cuerpo">
          <p className="rv-sobretitulo">{inv.ownerName ? `${inv.ownerName} te invita a jugar` : 'Te invitan a jugar'}</p>
          <h2 id="rv-hoja-titulo" className="pg-entrada__hora">{hora(inv.startAt, zona)}</h2>
          <p className="pg-entrada__dia">{diaLargo(inv.startAt, zona)}</p>
          <p className="pg-entrada__lugar">{inv.clubName} · {inv.courtName}</p>
        </div>
        <div className="pg-entrada__talon" aria-label={`Tu mitad: ${precio(inv.amount)}`}>
          <span>Tu mitad</span>
          <strong>{precio(inv.amount)}</strong>
          {abierta && <small>{mmss(falta)}</small>}
        </div>
      </div>
      <p className="rv-hoja__bajada">
        {abierta
          ? 'Cada uno paga su mitad. El turno se confirma cuando entran los dos pagos; si no llegan a tiempo, se devuelve todo.'
          : inv.state === 'TAKEN' ? 'Otra persona ya se sumó a este partido.' : 'Esta invitación se venció.'}
      </p>
      <AvisoError error={error} />
      <div className="rv-acciones">
        <button type="button" className="rv-boton rv-boton--fantasma" onClick={() => onCerrar()}>Ahora no</button>
        {abierta && (
          <motion.button type="button" className="rv-boton rv-boton--primario rv-boton--grande" whileTap={{ scale: 0.96 }}
            disabled={ocupado} onClick={sumarme}>
            {ocupado ? 'Sumándote…' : 'Me sumo y pago mi mitad'}
          </motion.button>
        )}
      </div>
    </motion.div>
  );
}
