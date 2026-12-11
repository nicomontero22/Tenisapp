import React, { useEffect, useRef, useState } from 'react';
import { motion, useAnimationControls } from 'framer-motion';

/**
 * El botón de avisos: una pelota que pica cuando llega algo nuevo, con el contador de no leídos
 * como un marcador. Va arriba a la derecha del encabezado de cancha de noche.
 */
export default function Campana({ sinLeer, onAbrir }) {
  const pique = useAnimationControls();
  const antes = useRef(sinLeer);
  const [polvo, setPolvo] = useState(0);

  useEffect(() => {
    if (sinLeer > antes.current) {
      pique.start({ y: [0, -14, 0, -6, 0], transition: { duration: 0.7, times: [0, 0.3, 0.55, 0.75, 1] } });
      setPolvo((p) => p + 1);
    }
    antes.current = sinLeer;
  }, [sinLeer, pique]);

  const etiqueta = sinLeer > 0 ? `Avisos: ${sinLeer} sin leer` : 'Avisos';
  return (
    <button type="button" className="av-campana" onClick={onAbrir} aria-label={etiqueta} title={etiqueta}>
      <motion.svg viewBox="0 0 40 40" className="av-campana__pelota" animate={pique} aria-hidden="true">
        <circle cx="20" cy="20" r="13" />
        <path d="M9 13 C16 18 16 22 9 27 M31 13 C24 18 24 22 31 27" />
      </motion.svg>
      {polvo > 0 && <span key={polvo} className="av-campana__polvo" aria-hidden="true" />}
      {sinLeer > 0 && (
        <motion.span key={sinLeer} className="av-campana__marcador"
          initial={{ rotateX: -90, opacity: 0 }} animate={{ rotateX: 0, opacity: 1 }} transition={{ type: 'spring', stiffness: 500, damping: 24 }}>
          {sinLeer > 9 ? '9+' : sinLeer}
        </motion.span>
      )}
    </button>
  );
}
