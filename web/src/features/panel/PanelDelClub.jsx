import React, { useCallback, useEffect, useState } from 'react';
import { LayoutGroup, motion } from 'framer-motion';
import { resorte } from '../reservas/HoldSheet';
import { fechaLocal } from '../reservas/formato';
import { modoDemo, panelApi } from './api';
import Agenda from './Agenda';
import Cobros from './Cobros';
import { ErrorDelPanel, SalirContext } from './comunes';
import Historial from './Historial';
import Ingreso from './Ingreso';
import Precios from './Precios';
import '../reservas/reservas.css';
import './panel.css';

const PESTANAS = [
  { id: 'agenda', texto: 'Agenda' },
  { id: 'ingreso', texto: 'Llegadas' },
  { id: 'precios', texto: 'Precios' },
  { id: 'cobros', texto: 'Cobros' },
  { id: 'historial', texto: 'Historial' },
];
const ZONA = 'America/Argentina/Buenos_Aires';

/** Fase 6: el panel del encargado. Cada pantalla pide al backend; acá no se decide nada. */
export default function PanelDelClub({ onSalir }) {
  const [clubes, setClubes] = useState(null);
  const [clubId, setClubId] = useState(null);
  const [base, setBase] = useState(null); // { canchas, zona, checkin }
  const [error, setError] = useState(null);
  const [pestana, setPestana] = useState('agenda');

  const cargarClubes = useCallback(() => {
    setError(null);
    panelApi.misClubes().then((cs) => {
      setClubes(cs);
      setClubId((actual) => actual || cs[0]?.id || null);
    }).catch(setError);
  }, []);
  useEffect(() => { cargarClubes(); }, [cargarClubes]);

  const club = clubes?.find((c) => c.id === clubId);

  const cargarBase = useCallback(() => {
    if (!clubId) return;
    setError(null);
    setBase(null);
    Promise.all([panelApi.agenda(clubId, fechaLocal(0, ZONA)), panelApi.checkin(clubId)])
      .then(([agenda, checkin]) => setBase({
        canchas: agenda.courts.map((c) => ({ courtId: c.courtId, courtName: c.courtName })),
        zona: agenda.timezone || ZONA,
        checkin,
      }))
      .catch(setError);
  }, [clubId]);
  useEffect(() => { cargarBase(); }, [cargarBase]);

  let cuerpo;
  if (error) cuerpo = <ErrorDelPanel error={error} onReintentar={clubes ? cargarBase : cargarClubes} />;
  else if (!clubes) cuerpo = <div className="rv-cargando" aria-busy="true">Abriendo el panel…</div>;
  else if (!club) cuerpo = <p className="rv-nota">Tu cuenta todavía no administra ningún club.</p>;
  else if (!base) cuerpo = <div className="rv-cargando" aria-busy="true">Abriendo el panel…</div>;
  else {
    const props = { club, zona: base.zona, canchas: base.canchas };
    cuerpo = (
      <>
        {pestana === 'agenda' && <Agenda {...props} checkinPrendido={base.checkin.enabled} />}
        {pestana === 'ingreso' && <Ingreso {...props} checkin={base.checkin} onCheckin={(c) => setBase({ ...base, checkin: c })} />}
        {pestana === 'precios' && <Precios {...props} />}
        {pestana === 'cobros' && <Cobros {...props} />}
        {pestana === 'historial' && <Historial {...props} />}
      </>
    );
  }

  return (
    <SalirContext.Provider value={onSalir || null}>
    <div className="rv-raiz pc-raiz">
      <header className="rv-encabezado pc-encabezado">
        <div className="rv-encabezado__texto">
          <p className="rv-sobretitulo">Panel del club</p>
          <h1>{club ? club.name : 'Tu club'}</h1>
          {clubes && clubes.length > 1 && (
            <select className="pc-campo pc-encabezado__club" aria-label="Club" value={clubId || ''}
              onChange={(e) => { setClubId(e.target.value); setPestana('agenda'); }}>
              {clubes.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          )}
        </div>
        {modoDemo && <span className="rv-demo">Demo</span>}
        {onSalir && <button type="button" className="pc-salir" onClick={onSalir}>Salir</button>}
      </header>

      {base && !error && (
        <LayoutGroup id="pc-pestanas">
          <nav className="rv-pestanas pc-pestanas" role="tablist" aria-label="Secciones del panel">
            {PESTANAS.map((p) => (
              <button key={p.id} type="button" role="tab" aria-selected={pestana === p.id}
                className={`rv-pestana ${pestana === p.id ? 'is-activa' : ''}`} onClick={() => setPestana(p.id)}>
                {pestana === p.id && <motion.span layoutId="pc-pastilla" className="rv-pestana__pastilla" transition={resorte} />}
                <span className="rv-pestana__texto">{p.texto}</span>
              </button>
            ))}
          </nav>
        </LayoutGroup>
      )}

      <main className="rv-contenido pc-contenido">{cuerpo}</main>
    </div>
    </SalirContext.Provider>
  );
}
