import React from 'react';
import { motion } from 'framer-motion';

/** Estado vacío con personalidad: una pelota que pica sobre su sombra. */
export default function Vacio({ titulo, texto, accion, onAccion }) {
  return (
    <div className="rv-vacio">
      <svg className="rv-vacio__arte" viewBox="0 0 120 120" aria-hidden="true">
        <motion.ellipse
          cx="60" cy="104" rx="18" ry="4" className="rv-vacio__sombra"
          animate={{ rx: [18, 9, 18], opacity: [0.35, 0.12, 0.35] }}
          transition={{ duration: 1.1, repeat: Infinity, ease: 'easeInOut' }}
        />
        <motion.g
          animate={{ y: [0, -46, 0] }}
          transition={{ duration: 1.1, repeat: Infinity, ease: [0.33, 0, 0.67, 1] }}
        >
          <circle cx="60" cy="82" r="18" className="rv-vacio__pelota" />
          <path d="M44 74 C 54 80, 54 88, 44 94" className="rv-vacio__costura" />
          <path d="M76 70 C 66 76, 66 88, 76 94" className="rv-vacio__costura" />
        </motion.g>
      </svg>
      <h3>{titulo}</h3>
      <p>{texto}</p>
      {accion && <button type="button" className="rv-boton rv-boton--primario" onClick={onAccion}>{accion}</button>}
    </div>
  );
}
