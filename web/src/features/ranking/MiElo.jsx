import React, { useCallback, useEffect, useState } from 'react';
import { motion } from 'framer-motion';
import { diaLargo } from '../reservas/formato';
import Vacio from '../reservas/Vacio';
import { apiRanking } from './api';
import { serieElo, textoCambio } from './logica';

const ANCHO = 320;
const ALTO = 120;

/** La curva del ELO en el tiempo, con la escala ajustada a tu rango para que se note el cambio. */
function Curva({ serie }) {
  const valores = serie.map((p) => p.elo);
  const min = Math.min(...valores) - 10;
  const max = Math.max(...valores) + 10;
  const x = (i) => (serie.length === 1 ? ANCHO / 2 : 8 + (i * (ANCHO - 16)) / (serie.length - 1));
  const y = (v) => ALTO - 10 - ((v - min) * (ALTO - 20)) / (max - min || 1);
  const linea = serie.map((p, i) => `${i === 0 ? 'M' : 'L'}${x(i).toFixed(1)} ${y(p.elo).toFixed(1)}`).join(' ');
  const area = `${linea} L${x(serie.length - 1).toFixed(1)} ${ALTO} L${x(0).toFixed(1)} ${ALTO} Z`;
  const ultimo = serie.length - 1;
  return (
    <svg className="rk-curva" viewBox={`0 0 ${ANCHO} ${ALTO}`} role="img"
      aria-label={`Evolución del ELO: de ${valores[0]} a ${valores[ultimo]} en ${ultimo} ${ultimo === 1 ? 'partido' : 'partidos'}`}>
      <path d={area} className="rk-curva__area" />
      <motion.path d={linea} className="rk-curva__linea" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ duration: 0.9, ease: 'easeOut' }} />
      <circle cx={x(ultimo)} cy={y(valores[ultimo])} r="6" className="rk-curva__punto" />
    </svg>
  );
}

export default function MiElo({ version, onVerPartidos }) {
  const [datos, setDatos] = useState(null);
  const [error, setError] = useState(null);
  const cargar = useCallback(() => apiRanking.miElo().then((d) => { setDatos(d); setError(null); }).catch(setError), []);
  useEffect(() => { cargar(); }, [cargar, version]);

  if (error && !datos) return <Vacio titulo="No pudimos traer tu ELO" texto={error.message} accion="Reintentar" onAccion={cargar} />;
  if (!datos) return <div className="rv-cargando" aria-busy="true">Cargando tu ELO…</div>;

  const serie = serieElo(datos.history, datos.elo);
  const total = datos.history.reduce((suma, m) => suma + (m.eloAfter - m.eloBefore), 0);

  return (
    <div className="rk-elo">
      <section className="rk-elo__tarjeta" aria-label="Tu ELO">
        <p className="rv-sobretitulo">Tu ELO</p>
        <p className="rk-elo__numero">{datos.elo}</p>
        {datos.history.length > 0
          ? <p className="rk-elo__bajada">{textoCambio(total)} en tus últimos {datos.history.length} partidos rankeados</p>
          : <p className="rk-elo__bajada">Arrancás en 1200. Se mueve con cada partido que confirma tu rival.</p>}
        {serie.length > 1 && <Curva serie={serie} />}
      </section>

      {datos.history.length === 0 ? (
        <Vacio titulo="Tu curva empieza con el primer partido" texto="Cargá un resultado y, cuando tu rival lo confirme, aparece acá." accion="Ir a mis partidos" onAccion={onVerPartidos} />
      ) : (
        <ul className="rk-lista rk-lista--apretada" aria-label="Movimientos del ELO">
          {datos.history.map((m) => {
            const d = m.eloAfter - m.eloBefore;
            return (
              <li key={m.matchId || m.at} className="rk-mov">
                <span>{diaLargo(m.at)}</span>
                <span className="rk-mov__elo">{m.eloBefore} → <strong>{m.eloAfter}</strong></span>
                <span className={`rk-cambio ${d >= 0 ? 'rk-cambio--sube' : 'rk-cambio--baja'}`}>{textoCambio(d)}</span>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
