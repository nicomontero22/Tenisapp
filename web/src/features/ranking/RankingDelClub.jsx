import React, { useCallback, useEffect, useState } from 'react';
import { motion } from 'framer-motion';
import { resorte } from '../reservas/HoldSheet';
import Vacio from '../reservas/Vacio';
import { apiRanking } from './api';

/** El ranking de un club: quienes jugaron ahí partidos rankeados, por ELO. Solo nombre, sin contactos. */
export default function RankingDelClub() {
  const [clubes, setClubes] = useState(null);
  const [clubId, setClubId] = useState(null);
  const [puestos, setPuestos] = useState(null);
  const [error, setError] = useState(null);

  const cargarClubes = useCallback(() => apiRanking.clubes().then((c) => {
    setClubes(c);
    setClubId((actual) => actual || c[0]?.id || null);
    setError(null);
  }).catch(setError), []);
  useEffect(() => { cargarClubes(); }, [cargarClubes]);

  const [intento, setIntento] = useState(0);
  useEffect(() => {
    if (!clubId) return undefined;
    let vigente = true;
    setPuestos(null);
    apiRanking.ranking(clubId)
      .then((p) => { if (vigente) { setPuestos(p); setError(null); } })
      .catch((e) => { if (vigente) setError(e); });
    return () => { vigente = false; };
  }, [clubId, intento]);

  // Si falló la lista de clubes se vuelve a pedir; si falló el ranking, se reintenta el del club elegido.
  const reintentar = () => {
    setError(null);
    if (clubes) setIntento((n) => n + 1);
    else cargarClubes();
  };

  if (error && !puestos) return <Vacio titulo="No pudimos traer el ranking" texto={error.message} accion="Reintentar" onAccion={reintentar} />;
  if (clubes && clubes.length === 0) return <Vacio titulo="Todavía no hay clubes" texto="Cuando se sume el primer club, su ranking aparece acá." />;
  if (!clubes || !puestos) return <div className="rv-cargando" aria-busy="true">Cargando el ranking…</div>;

  return (
    <div className="rk-ranking">
      {clubes.length > 1 && (
        <div className="rv-chips" role="tablist" aria-label="Club">
          {clubes.map((c) => (
            <button key={c.id} type="button" role="tab" aria-selected={c.id === clubId}
              className={`rv-chip ${c.id === clubId ? 'is-activo' : ''}`} onClick={() => setClubId(c.id)}>{c.name}</button>
          ))}
        </div>
      )}

      {puestos.length === 0 ? (
        <Vacio titulo="El ranking arranca con el primer partido" texto="Jugá, cargá el resultado y que tu rival lo confirme. El primero en hacerlo queda arriba." />
      ) : (
        <ol className="rk-tabla" aria-label={`Ranking de ${clubes.find((c) => c.id === clubId)?.name || 'el club'}`}>
          {puestos.map((p, i) => (
            <motion.li key={`${p.position}-${p.name}`} className={`rk-puesto ${p.position <= 3 ? `rk-puesto--podio rk-puesto--${p.position}` : ''}`}
              initial={{ opacity: 0, x: -12 }} animate={{ opacity: 1, x: 0 }} transition={{ ...resorte, delay: Math.min(i, 10) * 0.03 }}>
              <span className="rk-puesto__pos" aria-label={`Puesto ${p.position}`}>{p.position}</span>
              <span className="rk-puesto__nombre">{p.name}</span>
              <span className="rk-puesto__partidos">{p.matches} {p.matches === 1 ? 'partido' : 'partidos'}</span>
              <span className="rk-puesto__elo">{p.elo}</span>
            </motion.li>
          ))}
        </ol>
      )}
    </div>
  );
}
