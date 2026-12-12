import React, { useCallback, useEffect, useState } from 'react';
import { diaLargo, hora } from '../reservas/formato';
import { panelApi } from './api';
import { ErrorDelPanel } from './comunes';
import { accion, detalle } from './textos';

/** Quién cambió qué en el club: precios, bloqueos, reservas a mano, cancelaciones, check-in. */
export default function Historial({ club, canchas, zona }) {
  const [entradas, setEntradas] = useState(null);
  const [error, setError] = useState(null);
  const cargar = useCallback(() => panelApi.historial(club.id, 100)
    .then((e) => { setEntradas(e); setError(null); }).catch(setError), [club.id]);
  useEffect(() => { cargar(); }, [cargar]);

  const nombres = Object.fromEntries(canchas.map((c) => [c.courtId, c.courtName]));
  const cuando = (iso) => `${diaLargo(iso, zona)} ${hora(iso, zona)}`;

  if (error) return <ErrorDelPanel error={error} onReintentar={cargar} />;
  if (!entradas) return <div className="rv-cargando" aria-busy="true">Cargando el historial…</div>;
  if (entradas.length === 0) return <p className="pc-libre">Todavía no hay cambios registrados.</p>;
  return (
    <ul className="pc-lista pc-historial">
      {entradas.map((e) => (
        <li key={e.id}>
          <span className="pc-historial__cuando">{cuando(e.createdAt)}</span>
          <strong>{e.actorName} · {accion(e.action)}</strong>
          <span>{detalle(e.details, nombres, cuando)}</span>
        </li>
      ))}
    </ul>
  );
}
