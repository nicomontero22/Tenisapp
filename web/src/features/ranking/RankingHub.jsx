import React, { useCallback, useEffect, useState } from 'react';
import { AnimatePresence, LayoutGroup, motion } from 'framer-motion';
import { resorte } from '../reservas/HoldSheet';
import { apiRanking, modoDemo } from './api';
import { porCargar } from './logica';
import Partidos from './Partidos';
import MiElo from './MiElo';
import RankingDelClub from './RankingDelClub';
import '../reservas/reservas.css';
import './ranking.css';

const PESTANAS = [
  { id: 'partidos', texto: 'Partidos' },
  { id: 'elo', texto: 'Mi ELO' },
  { id: 'ranking', texto: 'Ranking' },
];

/** Datos de partidos que comparten la pestaña y la insignia: se refrescan solos cada 15 segundos. */
function usePartidos() {
  const [datos, setDatos] = useState(null);
  const [error, setError] = useState(null);
  const recargar = useCallback(async () => {
    try {
      const [reservas, partidos] = await Promise.all([apiRanking.reservas(), apiRanking.partidos()]);
      setDatos({ partidos, pendientes: porCargar(reservas.past, partidos) });
      setError(null);
    } catch (e) {
      setError(e);
    }
  }, []);
  useEffect(() => {
    recargar();
    const t = setInterval(recargar, 15000);
    return () => clearInterval(t);
  }, [recargar]);
  return { datos, error, recargar };
}

/** Fase 7: cargar resultados, confirmar los del rival, tu ELO y el ranking del club. */
export default function RankingHub() {
  const [pestana, setPestana] = useState('partidos');
  const [aviso, setAviso] = useState(null);
  const [versionElo, setVersionElo] = useState(0);
  const { datos, error, recargar } = usePartidos();
  const porHacer = datos ? datos.pendientes.length + datos.partidos.filter((p) => p.waitingForMe).length : 0;

  useEffect(() => {
    if (!aviso) return undefined;
    const t = setTimeout(() => setAviso(null), 6000);
    return () => clearTimeout(t);
  }, [aviso]);

  const alCambiar = async (mensaje) => {
    await recargar();
    setVersionElo((v) => v + 1);
    if (mensaje) setAviso(mensaje);
  };

  return (
    <div className="rv-raiz rk-raiz">
      <header className="rv-encabezado">
        <svg className="rv-encabezado__arte" viewBox="0 0 400 160" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
          <path d="M-20 140 L 120 20 L 420 20 L 420 140 Z" />
          <path d="M40 132 L 150 96 L 230 110 L 320 58 L 420 40" className="rk-encabezado__curva" />
          <circle cx="320" cy="58" r="9" className="rv-encabezado__pelota" />
        </svg>
        <div className="rv-encabezado__texto">
          <p className="rv-sobretitulo">Tu juego</p>
          <h1>Cada partido <em>suma</em>.<br />Subí en el ranking.</h1>
        </div>
        {modoDemo && <span className="rv-demo" title="Sin REACT_APP_API_URL: datos de prueba en memoria">modo demo</span>}
      </header>

      <LayoutGroup id="rk-pestanas">
        <nav className="rv-pestanas" role="tablist" aria-label="Ranking">
          {PESTANAS.map((p) => (
            <button key={p.id} type="button" role="tab" aria-selected={pestana === p.id}
              className={`rv-pestana ${pestana === p.id ? 'is-activa' : ''}`} onClick={() => setPestana(p.id)}>
              {pestana === p.id && <motion.span layoutId="rk-pestana-pastilla" className="rv-pestana__pastilla" transition={resorte} />}
              <span className="rv-pestana__texto">{p.texto}</span>
              {p.id === 'partidos' && porHacer > 0 && (
                <motion.span className="rv-insignia" initial={{ scale: 0 }} animate={{ scale: 1 }}
                  aria-label={porHacer === 1 ? '1 partido por resolver' : `${porHacer} partidos por resolver`}>
                  {porHacer}
                </motion.span>
              )}
            </button>
          ))}
        </nav>
      </LayoutGroup>

      <AnimatePresence mode="wait">
        <motion.main key={pestana} className="rv-contenido"
          initial={{ opacity: 0, y: 14 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -10 }}
          transition={{ duration: 0.22 }}>
          {pestana === 'partidos' && <Partidos datos={datos} error={error} recargar={recargar} onCambio={alCambiar} />}
          {pestana === 'elo' && <MiElo version={versionElo} onVerPartidos={() => setPestana('partidos')} />}
          {pestana === 'ranking' && <RankingDelClub />}
        </motion.main>
      </AnimatePresence>

      <AnimatePresence>
        {aviso && (
          <motion.div className={`rv-tostada rv-tostada--${aviso.tono}`} role="status"
            initial={{ y: 40, opacity: 0, x: '-50%' }} animate={{ y: 0, opacity: 1, x: '-50%' }} exit={{ y: 40, opacity: 0, x: '-50%' }}
            transition={resorte}>
            <span>{aviso.texto}</span>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
