import React, { useCallback, useEffect, useState } from 'react';
import { AnimatePresence, LayoutGroup, motion } from 'framer-motion';
import { api } from './api';
import CanchaReloj from './CanchaReloj';
import { useAhora } from './enVivo';
import { cuandoRelativo, diaLargo, ESTADOS, hora, mesCorto, mmss, numeroDia, precio } from './formato';
import { AvisoError, resorte } from './HoldSheet';
import Vacio from './Vacio';
import PaseDeIngreso from '../panel/PaseDeIngreso';

/** Próximas (como entradas de un partido) y pasadas. Tocar una abre su detalle o su reloj. */
export default function MisReservas({ onAbrir, onIrAReservar, version }) {
  const [datos, setDatos] = useState(null);
  const [error, setError] = useState(null);
  const [vista, setVista] = useState('proximas');
  const [detalle, setDetalle] = useState(null);

  const cargar = useCallback(() => api.misReservas().then((d) => { setDatos(d); setError(null); }).catch(setError), []);
  useEffect(() => { cargar(); }, [cargar, version]);
  useEffect(() => {
    const t = setInterval(cargar, 10000);
    return () => clearInterval(t);
  }, [cargar]);

  if (error && !datos) return <Vacio titulo="No pudimos traer tus reservas" texto={error.message} accion="Reintentar" onAccion={cargar} />;
  if (!datos) return <div className="rv-cargando" aria-busy="true">Cargando tus reservas…</div>;

  const lista = vista === 'proximas' ? datos.upcoming : datos.past;

  return (
    <div className="rv-mis">
      <LayoutGroup id="rv-mis-vista">
        <div className="rv-segmento" role="tablist" aria-label="Qué reservas ver">
          {[['proximas', `Próximas · ${datos.upcoming.length}`], ['pasadas', `Pasadas · ${datos.past.length}`]].map(([id, texto]) => (
            <button key={id} type="button" role="tab" aria-selected={vista === id}
              className={`rv-segmento__opcion ${vista === id ? 'is-activa' : ''}`} onClick={() => setVista(id)}>
              {vista === id && <motion.span layoutId="rv-mis-pastilla" className="rv-segmento__pastilla" transition={resorte} />}
              <span>{texto}</span>
            </button>
          ))}
        </div>
      </LayoutGroup>

      {lista.length === 0 ? (
        vista === 'proximas'
          ? <Vacio titulo="La cancha te está esperando" texto="No tenés turnos por delante. Elegí uno y salí a jugar." accion="Reservar un turno" onAccion={onIrAReservar} />
          : <Vacio titulo="Todavía sin historia" texto="Acá vas a ver los partidos que jugaste y los turnos que soltaste." />
      ) : (
        <motion.ul className={vista === 'proximas' ? 'rv-entradas' : 'rv-historial'} layout>
          <AnimatePresence initial={false}>
            {lista.map((r, i) => (
              <motion.li key={r.id} layout initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, x: -40 }} transition={{ ...resorte, delay: i * 0.04 }}>
                {vista === 'proximas'
                  ? <Entrada reserva={r} onClick={() => (r.status === 'HOLD' ? onAbrir(r) : setDetalle(r))} />
                  : <FilaPasada reserva={r} />}
              </motion.li>
            ))}
          </AnimatePresence>
        </motion.ul>
      )}

      <Detalle reserva={detalle} onCerrar={() => setDetalle(null)} onCambio={() => { setDetalle(null); cargar(); }} />
    </div>
  );
}

function Entrada({ reserva, onClick }) {
  const enHold = reserva.status === 'HOLD';
  const ahora = useAhora(1000, enHold);
  const zona = reserva.clubTimezone;
  const falta = enHold ? Date.parse(reserva.holdExpiresAt) - ahora : 0;
  const estado = ESTADOS[reserva.status];
  return (
    <motion.button type="button" className={`rv-entrada rv-entrada--${estado.tono}`} onClick={onClick}
      whileHover={{ y: -3, rotate: -0.3 }} whileTap={{ scale: 0.98 }} transition={resorte}>
      <span className="rv-entrada__talon">
        <span className="rv-entrada__num">{numeroDia(reserva.startAt, zona)}</span>
        <span className="rv-entrada__mes">{mesCorto(reserva.startAt, zona)}</span>
        <span className="rv-entrada__hora">{hora(reserva.startAt, zona)}</span>
      </span>
      <span className="rv-entrada__cuerpo">
        <span className={`rv-estado rv-estado--${estado.tono}`}>{estado.texto}</span>
        <strong>{reserva.clubName}</strong>
        <span>{reserva.courtName} · {reserva.durationMinutes} min · {precio(reserva.price)}</span>
        <span className="rv-entrada__cuando">{cuandoRelativo(reserva.startAt, ahora, zona)}</span>
      </span>
      {enHold && (
        <span className="rv-entrada__reloj">
          <CanchaReloj fraccion={falta / (reserva.fromWaitlist ? 300000 : 600000)} urgente={falta < 60000} size={64} />
          <span>{mmss(falta)}</span>
        </span>
      )}
    </motion.button>
  );
}

function FilaPasada({ reserva }) {
  const zona = reserva.clubTimezone;
  const estado = ESTADOS[reserva.status];
  return (
    <div className="rv-fila-pasada">
      <span className="rv-fila-pasada__fecha">{numeroDia(reserva.startAt, zona)} {mesCorto(reserva.startAt, zona)}</span>
      <span className="rv-fila-pasada__que">{reserva.clubName} · {reserva.courtName} · {hora(reserva.startAt, zona)}</span>
      <span className={`rv-estado rv-estado--${estado.tono}`}>
        {reserva.status === 'CONFIRMED' ? 'Jugado' : estado.texto}{reserva.lateCancellation ? ' (tarde)' : ''}
      </span>
    </div>
  );
}

/** Detalle de una confirmada, con la cancelación según la política del club. */
function Detalle({ reserva, onCerrar, onCambio }) {
  const [paso, setPaso] = useState('ver');
  const [error, setError] = useState(null);
  const [ocupado, setOcupado] = useState(false);
  useEffect(() => { setPaso('ver'); setError(null); }, [reserva]);

  const cancelar = async () => {
    setOcupado(true);
    try {
      await api.cancelar(reserva.id);
      onCambio();
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(false);
    }
  };

  return (
    <AnimatePresence>
      {reserva && (
        <motion.div key="rv-velo-detalle" className="rv-velo" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0, pointerEvents: 'none' }} onClick={onCerrar}>
          <motion.section className="rv-hoja" role="dialog" aria-modal="true" aria-label="Detalle de la reserva"
            initial={{ y: '100%' }} animate={{ y: 0 }} exit={{ y: '100%' }} transition={resorte}
            onClick={(e) => e.stopPropagation()}>
            <div className="rv-hoja__asa" aria-hidden="true" />
            <div className="rv-hoja__cuerpo">
              <p className="rv-sobretitulo">{ESTADOS[reserva.status].texto}</p>
              <h2 className="rv-hoja__hora">{hora(reserva.startAt, reserva.clubTimezone)}<span>– {hora(reserva.endAt, reserva.clubTimezone)}</span></h2>
              <p className="rv-hoja__dia">{diaLargo(reserva.startAt, reserva.clubTimezone)}</p>
              <dl className="rv-datos">
                <div><dt>Club</dt><dd>{reserva.clubName}</dd></div>
                <div><dt>Cancha</dt><dd>{reserva.courtName}</dd></div>
                <div><dt>Precio</dt><dd className="rv-datos__precio">{precio(reserva.price)}</dd></div>
                <div><dt>Cancelás gratis hasta</dt><dd>{diaLargo(reserva.freeCancellationUntil, reserva.clubTimezone)}, {hora(reserva.freeCancellationUntil, reserva.clubTimezone)}</dd></div>
              </dl>
              <PaseDeIngreso reserva={reserva} />
              <AvisoError error={error} />
              {reserva.cancellable && (paso === 'ver' ? (
                <div className="rv-acciones">
                  <button type="button" className="rv-boton rv-boton--fantasma" onClick={onCerrar}>Cerrar</button>
                  <button type="button" className="rv-boton rv-boton--peligro" onClick={() => setPaso('confirmar')}>Cancelar turno</button>
                </div>
              ) : (
                <>
                  <p className={`rv-nota ${reserva.lateIfCancelledNow ? 'rv-nota--full' : ''}`}>
                    {reserva.lateIfCancelledNow
                      ? 'Estás dentro del plazo del club: cuenta como cancelación tardía y baja tu puntaje de asistencia.'
                      : 'Estás a tiempo: cancelás sin penalidad. Si alguien espera este turno, le llega a él.'}
                  </p>
                  <div className="rv-acciones">
                    <button type="button" className="rv-boton rv-boton--fantasma" onClick={() => setPaso('ver')}>Mejor no</button>
                    <button type="button" className="rv-boton rv-boton--peligro" disabled={ocupado} onClick={cancelar}>
                      {ocupado ? 'Cancelando…' : 'Sí, cancelar'}
                    </button>
                  </div>
                </>
              ))}
            </div>
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
