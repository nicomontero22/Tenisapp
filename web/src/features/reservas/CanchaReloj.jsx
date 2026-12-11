import React, { useEffect, useMemo, useRef, useState } from 'react';

// Cancha vista desde arriba (medidas reales, en metros: 23,77 x 10,97). Las líneas de cal se van
// borrando a medida que corre el HOLD: lo que queda dibujado es el tiempo que te queda.
const L = 23.77;
const A = 10.97;
const S = 8.23; // ancho de singles
const SERV = 6.4; // línea de saque desde la red
const M = 1.6; // margen

const x0 = M;
const y0 = M;
const x1 = M + A;
const y1 = M + L;
const ms = (A - S) / 2;
const red = y0 + L / 2;

/** Todas las líneas en un solo trazo continuo (se puede "borrar" de punta a punta). */
const TRAZO = [
  `M ${x0} ${y0} H ${x1} V ${y1} H ${x0} Z`,
  `M ${x0 + ms} ${y0} V ${y1}`,
  `M ${x1 - ms} ${y1} V ${y0}`,
  `M ${x0 + ms} ${red - SERV} H ${x1 - ms}`,
  `M ${x0 + ms} ${red + SERV} H ${x1 - ms}`,
  `M ${x0 + A / 2} ${red - SERV} V ${red + SERV}`,
  `M ${x0 + A / 2} ${y0} v 0.4`,
  `M ${x0 + A / 2} ${y1} v -0.4`,
].join(' ');

/**
 * fraccion: lo que queda (1 = recién tomado, 0 = vencido). tono: 'clay' | 'hard' | 'grass'.
 * Si `vivo` es false se dibuja quieta (por ejemplo, en una tarjeta).
 */
export default function CanchaReloj({ fraccion = 1, tono = 'clay', urgente = false, size = 220, apagada = false }) {
  const trazoRef = useRef(null);
  const [pelota, setPelota] = useState(null);
  const f = Math.min(1, Math.max(0, fraccion));
  const idTextura = useMemo(() => `rv-textura-${Math.random().toString(36).slice(2, 8)}`, []);

  useEffect(() => {
    const p = trazoRef.current;
    if (!p || typeof p.getTotalLength !== 'function') return;
    try {
      const largo = p.getTotalLength();
      const punto = p.getPointAtLength(largo * f);
      setPelota({ x: punto.x, y: punto.y });
    } catch (e) {
      setPelota(null);
    }
  }, [f]);

  return (
    <svg
      className={`rv-cancha rv-cancha--${tono} ${urgente ? 'is-urgente' : ''} ${apagada ? 'is-apagada' : ''}`}
      viewBox={`0 0 ${A + 2 * M} ${L + 2 * M}`}
      width={size * ((A + 2 * M) / (L + 2 * M))}
      height={size}
      role="img"
      aria-label={apagada ? 'Cancha sin turno' : `Te queda el ${Math.round(f * 100)}% del tiempo`}
    >
      <defs>
        <filter id={idTextura}>
          <feTurbulence type="fractalNoise" baseFrequency="2.2" numOctaves="2" seed="7" />
          <feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 0.16 0" />
          <feComposite in2="SourceGraphic" operator="in" />
        </filter>
      </defs>
      <rect className="rv-cancha__piso" x="0" y="0" width={A + 2 * M} height={L + 2 * M} rx="1.2" />
      <rect x="0" y="0" width={A + 2 * M} height={L + 2 * M} rx="1.2" filter={`url(#${idTextura})`} />
      <path className="rv-cancha__fantasma" d={TRAZO} />
      <path
        ref={trazoRef}
        className="rv-cancha__cal"
        d={TRAZO}
        pathLength="1"
        strokeDasharray="1"
        strokeDashoffset={1 - f}
      />
      <line className="rv-cancha__red" x1={x0 - 0.6} x2={x1 + 0.6} y1={red} y2={red} />
      {pelota && f > 0 && f < 1 && !apagada && (
        <circle className="rv-cancha__pelota" cx={pelota.x} cy={pelota.y} r="0.55" />
      )}
    </svg>
  );
}
