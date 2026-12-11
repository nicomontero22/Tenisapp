import React, { useMemo } from 'react';
import { motion, useReducedMotion } from 'framer-motion';

// La cancha vista desde arriba, acostada, con la red al medio: cada mitad es un jugador y se pinta
// de polvo de ladrillo cuando paga. El perímetro es el reloj del HOLD: la cal se va borrando.
// Medidas reales en metros (23,77 x 10,97), igual que la cancha-reloj de la Fase 3.
const L = 23.77;
const A = 10.97;
const S = 8.23;
const SERV = 6.4;
const M = 1.4;
const x0 = M;
const y0 = M;
const x1 = M + L;
const y1 = M + A;
const red = M + L / 2;
const ms = (A - S) / 2;
const W = L + 2 * M;
const H = A + 2 * M;

const LINEAS = [
  `M ${x0} ${y0 + ms} H ${x1}`,
  `M ${x0} ${y1 - ms} H ${x1}`,
  `M ${red - SERV} ${y0 + ms} V ${y1 - ms}`,
  `M ${red + SERV} ${y0 + ms} V ${y1 - ms}`,
  `M ${red - SERV} ${y0 + A / 2} H ${red + SERV}`,
].join(' ');

const PERIMETRO = `M ${red} ${y0} H ${x1} V ${y1} H ${x0} V ${y0} Z`;

const ESTADO_MITAD = {
  PAID: 'pagada', REFUND_PENDING: 'devuelta', REFUNDED: 'devuelta', PENDING: 'pendiente',
};

function Mitad({ lado, parte, etiqueta, inicial, reducir }) {
  const pagada = parte?.status === 'PAID';
  const vacia = !parte || (!parte.holderId && parte.position === 2);
  const cx = lado === 'izq' ? x0 + L / 4 : red + L / 4;
  return (
    <g className={`pg-mitad pg-mitad--${ESTADO_MITAD[parte?.status] || 'pendiente'} ${vacia ? 'is-vacia' : ''}`}>
      {/* El ladrillo entra desde la red hacia el fondo. */}
      <motion.rect
        className="pg-mitad__ladrillo"
        y={y0} height={A}
        initial={false}
        animate={pagada
          ? { x: lado === 'izq' ? x0 : red, width: L / 2 }
          : { x: red, width: 0 }}
        transition={reducir ? { duration: 0 } : { type: 'spring', stiffness: 90, damping: 18 }}
      />
      <g className="pg-ficha" transform={`translate(${cx} ${y0 + A / 2})`}>
        {!pagada && !reducir && (
          <circle className="pg-ficha__onda" r="1.9" />
        )}
        <circle className="pg-ficha__moneda" r="1.6" />
        <text className="pg-ficha__inicial" textAnchor="middle" dominantBaseline="central">{inicial}</text>
        <text className="pg-ficha__nombre" y="2.9" textAnchor="middle">{etiqueta}</text>
      </g>
    </g>
  );
}

/**
 * partes: las dos partes del estado del pago. fraccion: lo que queda del HOLD (1 a 0).
 * confirmada: la pelota se queda quieta arriba de la red y brilla.
 */
export default function CanchaDividida({ partes = [], fraccion = 1, confirmada = false, apagada = false, nombres = {} }) {
  const reducir = useReducedMotion();
  const p1 = partes.find((p) => p.position === 1);
  const p2 = partes.find((p) => p.position === 2);
  const f = Math.min(1, Math.max(0, fraccion));
  const pagadas = partes.filter((p) => p.status === 'PAID').length;
  const id = useMemo(() => Math.random().toString(36).slice(2, 8), []);
  const inicial = (n, otra) => (n ? n.trim().charAt(0).toUpperCase() : otra);

  const descripcion = confirmada
    ? 'Las dos mitades de la cancha están pagas'
    : `${pagadas} de 2 mitades pagas`;

  return (
    <svg className={`pg-cancha ${apagada ? 'is-apagada' : ''} ${confirmada ? 'is-confirmada' : ''}`}
      viewBox={`0 0 ${W} ${H}`} role="img" aria-label={descripcion}>
      <defs>
        <filter id={`pg-tex-${id}`}>
          <feTurbulence type="fractalNoise" baseFrequency="2.4" numOctaves="2" seed="11" />
          <feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 0.18 0" />
          <feComposite in2="SourceGraphic" operator="in" />
        </filter>
      </defs>
      <rect className="pg-cancha__piso" x="0" y="0" width={W} height={H} rx="1.2" />
      <Mitad lado="izq" parte={p1} etiqueta={nombres.izq || p1?.holderName || 'Vos'}
        inicial={inicial(p1?.holderName, 'V')} reducir={reducir} />
      <Mitad lado="der" parte={p2} etiqueta={nombres.der || p2?.holderName || '¿Tu rival?'}
        inicial={inicial(p2?.holderName, '?')} reducir={reducir} />
      <rect x="0" y="0" width={W} height={H} rx="1.2" filter={`url(#pg-tex-${id})`} pointerEvents="none" />
      <path className="pg-cancha__lineas" d={LINEAS} />
      <path className="pg-cancha__fantasma" d={PERIMETRO} />
      <path className="pg-cancha__reloj" d={PERIMETRO} pathLength="1" strokeDasharray="1" strokeDashoffset={1 - f} />
      <line className="pg-cancha__red" x1={red} x2={red} y1={y0 - 0.7} y2={y1 + 0.7} />
      {!apagada && (confirmada || reducir ? (
        <circle className="pg-cancha__pelota is-quieta" cx={red} cy={y0 - 0.2} r="0.6" />
      ) : (
        <motion.circle
          className="pg-cancha__pelota" r="0.6"
          animate={{ cx: [x0 + 2, red, x1 - 2, red, x0 + 2], cy: [y1 - 0.7, y1 - 2.4, y1 - 0.7, y1 - 2.4, y1 - 0.7] }}
          transition={{ duration: 2.6, repeat: Infinity, ease: 'easeInOut' }}
        />
      ))}
    </svg>
  );
}
