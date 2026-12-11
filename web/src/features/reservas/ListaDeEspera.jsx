import React, { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { api } from './api';
import { useAhora } from './enVivo';
import { diaLargo, hora, mmss } from './formato';
import { AvisoError, resorte } from './HoldSheet';
import Vacio from './Vacio';

const ACTIVAS = ['WAITING', 'OFFERED'];

/** Tus filas: tu lugar como una pelota en la fila, y la oferta cuando se libera el turno. */
export default function ListaDeEspera({ esperas, error, recargar, onAceptada, onIrAReservar }) {
  if (esperas === null && error) {
    return (
      <Vacio titulo="No pudimos ver tu fila" texto={error.message}
        accion="Probar de nuevo" onAccion={recargar} />
    );
  }
  if (esperas === null) return <div className="rv-cargando" aria-busy="true">Mirando la fila…</div>;
  const ordenadas = [...esperas].sort((a, b) => (a.status === 'OFFERED' ? -1 : b.status === 'OFFERED' ? 1 : 0));
  const activas = esperas.filter((e) => ACTIVAS.includes(e.status)).length;
  if (esperas.length === 0) {
    return (
      <Vacio titulo="No estás esperando ningún turno"
        texto="Si un horario está ocupado, tocalo y anotate: si se libera, sos el primero en enterarte."
        accion="Buscar un turno" onAccion={onIrAReservar} />
    );
  }
  return (
    <div className="rv-espera">
      <p className="rv-espera__cupo">Esperás <strong>{activas}</strong> de 3 turnos posibles</p>
      <ul className="rv-espera__lista">
        <AnimatePresence initial={false}>
          {ordenadas.map((e) => (
            <motion.li key={e.id} layout initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.95 }} transition={resorte}>
              {e.status === 'OFFERED'
                ? <Oferta espera={e} onAceptada={onAceptada} recargar={recargar} />
                : <Fila espera={e} recargar={recargar} />}
            </motion.li>
          ))}
        </AnimatePresence>
      </ul>
    </div>
  );
}

function Fila({ espera, recargar }) {
  const [saliendo, setSaliendo] = useState(false);
  const [error, setError] = useState(null);
  const zona = espera.clubTimezone;
  const activa = espera.status === 'WAITING';
  const salir = async () => {
    setSaliendo(true);
    try { await api.salir(espera.id); await recargar(); } catch (e) { setError(e); setSaliendo(false); }
  };
  const total = Math.max(espera.waitingCount, espera.position || 0);
  return (
    <article className={`rv-fila ${activa ? '' : 'is-resuelta'}`}>
      <header>
        <span className="rv-fila__hora">{hora(espera.startAt, zona)}</span>
        <span className="rv-fila__donde">
          <strong>{diaLargo(espera.startAt, zona)}</strong>
          <span>{espera.clubName} · {espera.courtName}</span>
        </span>
      </header>
      {activa ? (
        <>
          <div className="rv-fila__pelotas" aria-label={`Sos el número ${espera.position} de ${total} en la fila`}>
            <span className="rv-fila__red" aria-hidden="true" />
            {Array.from({ length: Math.min(total, 8) }, (_, i) => (
              <motion.span key={i}
                className={`rv-fila__pelota ${i + 1 === espera.position ? 'is-tuya' : ''}`}
                initial={{ scale: 0 }} animate={{ scale: 1 }} transition={{ ...resorte, delay: i * 0.05 }}
              />
            ))}
            {total > 8 && <span className="rv-fila__mas">+{total - 8}</span>}
          </div>
          <p className="rv-fila__lugar">
            {espera.position === 1 ? <>Sos <strong>el próximo</strong>. Si se libera, te llega a vos.</> : <>Sos el <strong>#{espera.position}</strong> de la fila.</>}
          </p>
          <AvisoError error={error} />
          <button type="button" className="rv-boton rv-boton--chico rv-boton--fantasma" disabled={saliendo} onClick={salir}>
            {saliendo ? 'Saliendo…' : 'Salir de la fila'}
          </button>
        </>
      ) : (
        <p className="rv-fila__lugar">
          {{ EXPIRED: 'Se liberó pero no llegaste a tomarlo: pasó al siguiente.', ACCEPTED: 'Lo tomaste desde la espera. 🎾', LEFT: 'Saliste de esta fila.' }[espera.status]}
        </p>
      )}
    </article>
  );
}

function Oferta({ espera, onAceptada, recargar }) {
  const ahora = useAhora(250);
  const [ocupado, setOcupado] = useState(false);
  const [error, setError] = useState(null);
  const falta = Date.parse(espera.offeredUntil) - ahora;
  const zona = espera.clubTimezone;
  const aceptar = async () => {
    setOcupado(true);
    try {
      const r = await api.aceptar(espera.id);
      await recargar();
      onAceptada(r);
    } catch (e) {
      setError(e);
      recargar();
    } finally {
      setOcupado(false);
    }
  };
  return (
    <motion.article className="rv-oferta" initial={{ scale: 0.96 }} animate={{ scale: 1 }} transition={resorte}>
      <div className="rv-oferta__brillo" aria-hidden="true" />
      <p className="rv-sobretitulo">¡Se liberó tu turno!</p>
      <h3>{hora(espera.startAt, zona)} · {diaLargo(espera.startAt, zona)}</h3>
      <p>{espera.clubName} · {espera.courtName}</p>
      <div className="rv-oferta__cuenta" aria-live="polite">
        <span>{mmss(falta)}</span>
        <small>para tomarlo antes de que pase al siguiente</small>
      </div>
      <div className="rv-oferta__barra"><motion.span style={{ scaleX: Math.max(0, falta / 300000) }} /></div>
      <AvisoError error={error} />
      <motion.button type="button" className="rv-boton rv-boton--optico rv-boton--grande" whileTap={{ scale: 0.95 }}
        disabled={ocupado || falta <= 0} onClick={aceptar}>
        {ocupado ? 'Tomándolo…' : '¡Lo quiero!'}
      </motion.button>
    </motion.article>
  );
}
