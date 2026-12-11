import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { AnimatePresence, LayoutGroup, motion } from 'framer-motion';
import { api } from './api';
import { diaCorto, fechaLocal, hora, mediodia, mesCorto, numeroDia, precio, SUPERFICIES } from './formato';
import { resorte } from './HoldSheet';
import Vacio from './Vacio';

const DIAS = 14;
const FRANJAS = [
  { id: 'manana', nombre: 'Mañana', desde: 0, hasta: 12, icono: '◐' },
  { id: 'tarde', nombre: 'Tarde', desde: 12, hasta: 18, icono: '◑' },
  { id: 'noche', nombre: 'Noche', desde: 18, hasta: 24, icono: '●' },
];

const horaNum = (iso, zona) => Number(hora(iso, zona).slice(0, 2));

/** Elegir club, día, cancha y turno. Un turno libre abre "Confirmar turno"; uno ocupado ofrece la espera. */
export default function GrillaDeTurnos({ onElegir, onEsperar, version }) {
  const [clubes, setClubes] = useState(null);
  const [club, setClub] = useState(null);
  const [canchas, setCanchas] = useState([]);
  const [cancha, setCancha] = useState(null);
  const [fecha, setFecha] = useState(null);
  const [turnos, setTurnos] = useState(null);
  const [error, setError] = useState(null);
  const [recarga, setRecarga] = useState(0);

  useEffect(() => {
    api.clubes().then((c) => { setClubes(c); setClub(c[0] || null); }).catch(setError);
  }, []);

  useEffect(() => {
    if (!club) return;
    setFecha(fechaLocal(0, club.timezone));
    api.canchas(club.id).then((c) => { setCanchas(c); setCancha(c[0] || null); }).catch(setError);
  }, [club]);

  const cargarTurnos = useCallback(() => {
    if (!cancha || !fecha) return;
    setTurnos(null);
    api.disponibilidad(cancha.id, fecha).then((d) => setTurnos(d.slots)).catch(setError);
  }, [cancha, fecha]);

  useEffect(cargarTurnos, [cargarTurnos, recarga, version]);

  // La grilla se refresca sola cada 20 s: los turnos de otros aparecen y desaparecen.
  useEffect(() => {
    const t = setInterval(() => setRecarga((n) => n + 1), 20000);
    return () => clearInterval(t);
  }, []);

  const dias = useMemo(() => (club ? Array.from({ length: DIAS }, (_, i) => fechaLocal(i, club.timezone)) : []), [club]);

  const porFranja = useMemo(() => FRANJAS.map((f) => ({
    ...f,
    turnos: (turnos || []).filter((t) => {
      const h = horaNum(t.startAt, club?.timezone);
      return h >= f.desde && h < f.hasta;
    }),
  })).filter((f) => f.turnos.length > 0), [turnos, club]);

  const libres = (turnos || []).filter((t) => t.status === 'FREE').length;

  if (error) {
    return <Vacio titulo="No pudimos traer las canchas" texto={error.message} accion="Reintentar" onAccion={() => window.location.reload()} />;
  }
  if (clubes && clubes.length === 0) {
    return <Vacio titulo="Todavía no hay clubes" texto="Cuando un club se sume, vas a ver sus canchas acá." />;
  }

  return (
    <div className="rv-grilla">
      {clubes && clubes.length > 1 && (
        <div className="rv-chips" role="tablist" aria-label="Club">
          {clubes.map((c) => (
            <button key={c.id} type="button" role="tab" aria-selected={club?.id === c.id}
              className={`rv-chip ${club?.id === c.id ? 'is-activo' : ''}`} onClick={() => setClub(c)}>
              {c.name}
            </button>
          ))}
        </div>
      )}

      <LayoutGroup id="rv-dias">
        <div className="rv-dias" role="tablist" aria-label="Día">
          {dias.map((d, i) => {
            const activo = d === fecha;
            const iso = mediodia(d);
            return (
              <button key={d} type="button" role="tab" aria-selected={activo}
                className={`rv-dia ${activo ? 'is-activo' : ''}`} onClick={() => setFecha(d)}>
                {activo && <motion.span layoutId="rv-dia-marca" className="rv-dia__marca" transition={resorte} />}
                <span className="rv-dia__nombre">{i === 0 ? 'hoy' : diaCorto(iso, 'UTC')}</span>
                <span className="rv-dia__numero">{numeroDia(iso, 'UTC')}</span>
                <span className="rv-dia__mes">{mesCorto(iso, 'UTC')}</span>
              </button>
            );
          })}
        </div>
      </LayoutGroup>

      <LayoutGroup id="rv-canchas">
        <div className="rv-canchas" role="tablist" aria-label="Cancha">
          {canchas.map((c) => {
            const activa = cancha?.id === c.id;
            const sup = SUPERFICIES[c.surface] || SUPERFICIES.CLAY;
            return (
              <motion.button key={c.id} type="button" role="tab" aria-selected={activa}
                className={`rv-cancha-card ${sup.clase} ${activa ? 'is-activa' : ''}`}
                whileHover={{ y: -3 }} whileTap={{ scale: 0.97 }} transition={resorte}
                onClick={() => setCancha(c)}>
                {activa && <motion.span layoutId="rv-cancha-marca" className="rv-cancha-card__marca" transition={resorte} />}
                <span className="rv-cancha-card__lineas" aria-hidden="true" />
                <strong>{c.name}</strong>
                <span className="rv-cancha-card__sup">{sup.nombre}</span>
                <span className="rv-cancha-card__extras">
                  {c.covered && <span title="Techada">⌂ techada</span>}
                  {c.hasLights && <span title="Con luz">✦ luz</span>}
                </span>
              </motion.button>
            );
          })}
        </div>
      </LayoutGroup>

      <div className="rv-resumen-dia" aria-live="polite">
        {turnos === null ? 'Buscando turnos…'
          : libres === 0 ? 'Día completo. Anotate en la espera de un turno y te avisamos si se libera.'
            : <><strong>{libres}</strong> {libres === 1 ? 'turno libre' : 'turnos libres'} en {cancha?.name}</>}
      </div>

      {turnos === null ? (
        <div className="rv-turnos rv-turnos--cargando" aria-hidden="true">
          {Array.from({ length: 8 }, (_, i) => <span key={i} className="rv-turno rv-turno--esqueleto" />)}
        </div>
      ) : turnos.length === 0 ? (
        <Vacio titulo="Sin turnos este día" texto="El club no abre esta cancha ese día. Probá con otro." />
      ) : (
        <AnimatePresence mode="popLayout">
          <motion.div key={`${cancha?.id}-${fecha}`} className="rv-franjas"
            initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -12 }} transition={resorte}>
            {porFranja.map((f) => (
              <section key={f.id} className={`rv-franja rv-franja--${f.id}`}>
                <h3><span aria-hidden="true">{f.icono}</span> {f.nombre}</h3>
                <div className="rv-turnos">
                  {f.turnos.map((t, i) => (
                    <Turno key={t.startAt + t.durationMinutes} turno={t} indice={i} zona={club.timezone}
                      onElegir={() => onElegir({ slot: t, cancha, club, courtId: cancha.id })}
                      onEsperar={() => onEsperar({ slot: t, cancha, club, courtId: cancha.id }, () => setRecarga((n) => n + 1))} />
                  ))}
                </div>
              </section>
            ))}
          </motion.div>
        </AnimatePresence>
      )}
    </div>
  );
}

function Turno({ turno, indice, zona, onElegir, onEsperar }) {
  const etiqueta = {
    FREE: 'Libre', BOOKED: 'Ocupado', BLOCKED: 'Bloqueado', PAST: 'Pasó',
  }[turno.status];
  const opacidad = { PAST: 0.4, BLOCKED: 0.65 }[turno.status] ?? 1;
  const comun = {
    initial: { opacity: 0, scale: 0.92 },
    animate: { opacity: opacidad, scale: 1 },
    transition: { ...resorte, delay: Math.min(indice, 10) * 0.025 },
  };
  if (turno.status === 'FREE') {
    return (
      <motion.button type="button" className="rv-turno rv-turno--libre" {...comun}
        whileHover={{ y: -4 }} whileTap={{ scale: 0.95 }} onClick={onElegir}
        aria-label={`${hora(turno.startAt, zona)}, ${turno.durationMinutes} minutos, ${precio(turno.price)}. Libre`}>
        <span className="rv-turno__hora">{hora(turno.startAt, zona)}</span>
        <span className="rv-turno__precio">{precio(turno.price)}</span>
        <span className="rv-turno__dur">{turno.durationMinutes}′</span>
      </motion.button>
    );
  }
  if (turno.status === 'BOOKED') {
    return (
      <motion.button type="button" className="rv-turno rv-turno--ocupado" {...comun}
        whileHover={{ y: -2 }} whileTap={{ scale: 0.96 }} onClick={onEsperar}
        aria-label={`${hora(turno.startAt, zona)}. Ocupado. Anotarme en la lista de espera`}>
        <span className="rv-turno__hora">{hora(turno.startAt, zona)}</span>
        <span className="rv-turno__estado">Ocupado</span>
        <span className="rv-turno__esperar">⧖ esperar</span>
      </motion.button>
    );
  }
  return (
    <motion.div className={`rv-turno rv-turno--${turno.status === 'PAST' ? 'pasado' : 'bloqueado'}`} {...comun}
      aria-label={`${hora(turno.startAt, zona)}. ${etiqueta}`}>
      <span className="rv-turno__hora">{hora(turno.startAt, zona)}</span>
      <span className="rv-turno__estado">{etiqueta}</span>
    </motion.div>
  );
}
