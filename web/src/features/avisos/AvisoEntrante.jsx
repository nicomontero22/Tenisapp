import React, { useEffect } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import IconoAviso from './IconoAviso';
import { useAhora } from '../reservas/enVivo';
import { mmss } from '../reservas/formato';

const PARTICULAS = [-48, -30, -14, 14, 30, 48];

/**
 * El push dentro de la app: cae desde arriba como una pelota que pica sobre polvo de ladrillo.
 * Con la app abierta es lo que se ve en lugar de la notificación del sistema.
 */
export default function AvisoEntrante({ aviso, onAbrir, onCerrar }) {
  const ahora = useAhora(1000, Boolean(aviso?.expiresAt));
  useEffect(() => {
    if (!aviso) return undefined;
    const t = setTimeout(onCerrar, aviso.kind === 'WAITLIST_OFFER' ? 12000 : 7000);
    return () => clearTimeout(t);
  }, [aviso, onCerrar]);

  const vence = aviso?.expiresAt ? Date.parse(aviso.expiresAt) : null;
  return (
    <AnimatePresence>
      {aviso && (
        <motion.div key={aviso.id} className={`av-entrante av-entrante--${aviso.kind}`} role="status" aria-live="polite"
          initial={{ y: -140, x: '-50%', opacity: 0 }}
          animate={{ y: [-140, 0, -16, 0], x: '-50%', opacity: 1 }}
          exit={{ y: -140, x: '-50%', opacity: 0, transition: { duration: 0.25 } }}
          transition={{ duration: 0.75, times: [0, 0.5, 0.72, 1], ease: 'easeOut' }}>
          <span className="av-entrante__polvo" aria-hidden="true">
            {PARTICULAS.map((dx) => (
              <motion.i key={dx} initial={{ x: 0, y: 0, opacity: 0, scale: 0.4 }}
                animate={{ x: dx, y: [-2, -10, 4], opacity: [0, 0.9, 0], scale: [0.4, 1, 0.6] }}
                transition={{ delay: 0.36, duration: 0.7, ease: 'easeOut' }} />
            ))}
          </span>
          <button type="button" className="av-entrante__toque" onClick={() => onAbrir(aviso)}>
            <IconoAviso kind={aviso.kind} fraccion={vence ? (vence - ahora) / (5 * 60 * 1000) : null} />
            <span className="av-entrante__texto">
              <strong>{aviso.title}</strong>
              <span>{aviso.body}</span>
            </span>
            {vence && vence > ahora && <span className="av-entrante__plazo">{mmss(vence - ahora)}</span>}
          </button>
          <button type="button" className="av-entrante__cerrar" onClick={onCerrar} aria-label="Cerrar aviso">×</button>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
