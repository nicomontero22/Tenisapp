import React, { useMemo } from 'react';
import { generarQR } from './qr';

/** Dibuja un QR como SVG nítido, con el margen blanco que piden los lectores. */
export default function CodigoQR({ texto, tamano = 220, etiqueta = 'Código QR' }) {
  const { n, camino } = useMemo(() => {
    const m = generarQR(texto);
    const partes = [];
    m.forEach((fila, y) => fila.forEach((oscuro, x) => { if (oscuro) partes.push(`M${x + 4} ${y + 4}h1v1h-1z`); }));
    return { n: m.length + 8, camino: partes.join('') };
  }, [texto]);
  return (
    <svg className="pc-qr" role="img" aria-label={etiqueta} viewBox={`0 0 ${n} ${n}`} width={tamano} height={tamano}
      shapeRendering="crispEdges">
      <rect width={n} height={n} fill="#fff" />
      <path d={camino} fill="#10261f" />
    </svg>
  );
}
