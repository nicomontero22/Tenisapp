import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion, useIsPresent } from 'framer-motion';
import CanchaReloj from './CanchaReloj';
import { useAhora, useReservaEnVivo } from './enVivo';
import { api, modoDemo } from './api';
import EleccionDePago from '../pagos/EleccionDePago';
import { PagoCompartidoEnVivo } from '../pagos/PagoCompartido';
import { diaLargo, hora, mmss, precio, SUPERFICIES } from './formato';

export const resorte = { type: 'spring', stiffness: 300, damping: 30, mass: 1 };

const TONO = { CLAY: 'clay', HARD: 'hard', GRASS: 'grass' };
const PAGO = {
  FULL: 'Por tu historial de asistencia, este turno se paga completo por adelantado.',
};

/** Hoja con el turno: confirmar, reloj del HOLD en vivo, y qué pasa cuando vence o se suelta. */
export default function HoldSheet({ abierta, pedido, reservaInicial, onCerrar, onCambio }) {
  return (
    <AnimatePresence>
      {abierta && (
        <motion.div
          key="rv-velo-hoja"
          className="rv-velo"
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0, pointerEvents: 'none' }}
          onClick={() => onCerrar()}
        >
          <motion.section
            className="rv-hoja"
            role="dialog" aria-modal="true" aria-labelledby="rv-hoja-titulo"
            initial={{ y: '100%', opacity: 0.6 }} animate={{ y: 0, opacity: 1 }} exit={{ y: '100%', opacity: 0 }}
            transition={resorte}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="rv-hoja__asa" aria-hidden="true" />
            <Contenido pedido={pedido} reservaInicial={reservaInicial} onCerrar={onCerrar} onCambio={onCambio} />
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

function Contenido({ pedido, reservaInicial, onCerrar, onCambio }) {
  const [reservaBase, setReservaBase] = useState(reservaInicial || null);
  const [reserva] = useReservaEnVivo(reservaBase);
  const [ocupado, setOcupado] = useState(false);
  const [error, setError] = useState(null);
  const [confirmarSoltar, setConfirmarSoltar] = useState(false);
  // Fase 4: si la reserva ya está dividida, se muestra el pago compartido en vez del reloj.
  const [compartido, setCompartido] = useState(null);
  const [pago, setPago] = useState(null);

  useEffect(() => { if (reserva && onCambio) onCambio(reserva); }, [reserva?.status]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!reserva?.id || reserva.status !== 'HOLD') return undefined;
    let vivo = true;
    api.estadoPago(reserva.id).then((e) => {
      if (!vivo || !e) return;
      setPago(e);
      if (e.split) setCompartido(e);
    }).catch(() => {});
    return () => { vivo = false; };
  }, [reserva?.id]); // eslint-disable-line react-hooks/exhaustive-deps

  const tomar = async () => {
    setOcupado(true);
    setError(null);
    try {
      const r = await api.reservar(pedido.courtId, pedido.slot.startAt, pedido.slot.durationMinutes);
      setReservaBase(r);
      onCambio?.(r);
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(false);
    }
  };

  const anotarme = async () => {
    setOcupado(true);
    try {
      await api.anotarse(pedido.courtId, pedido.slot.startAt, pedido.slot.durationMinutes);
      onCerrar('espera');
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(false);
    }
  };

  const soltar = async () => {
    setOcupado(true);
    try {
      const r = await api.cancelar(reserva.id);
      setReservaBase(r);
      onCambio?.(r);
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(false);
      setConfirmarSoltar(false);
    }
  };

  // 1) Todavía no se tomó: resumen y "Tomar el turno".
  if (!reserva) {
    const { slot, cancha, club } = pedido;
    return (
      <div className="rv-hoja__cuerpo">
        <p className="rv-sobretitulo">Confirmar turno</p>
        <h2 id="rv-hoja-titulo" className="rv-hoja__hora">{hora(slot.startAt, club.timezone)}<span>– {hora(slot.endAt, club.timezone)}</span></h2>
        <p className="rv-hoja__dia">{diaLargo(slot.startAt, club.timezone)}</p>
        <dl className="rv-datos">
          <div><dt>Club</dt><dd>{club.name}</dd></div>
          <div><dt>Cancha</dt><dd>{cancha.name} · {SUPERFICIES[cancha.surface]?.nombre}</dd></div>
          <div><dt>Duración</dt><dd>{slot.durationMinutes} min</dd></div>
          <div><dt>Precio</dt><dd className="rv-datos__precio">{precio(slot.price)}</dd></div>
        </dl>
        <p className="rv-nota">Al tomarlo, el turno queda a tu nombre por 10 minutos mientras pagás. Nadie más lo puede agarrar.</p>
        <AvisoError error={error} onAnotarme={anotarme} />
        <div className="rv-acciones">
          <button type="button" className="rv-boton rv-boton--fantasma" onClick={() => onCerrar()}>Volver</button>
          <motion.button
            type="button" className="rv-boton rv-boton--primario rv-boton--grande"
            whileTap={{ scale: 0.96 }} disabled={ocupado} onClick={tomar}
          >
            {ocupado ? 'Tomando…' : 'Tomar el turno'}
          </motion.button>
        </div>
      </div>
    );
  }

  if (compartido) {
    return <PagoCompartidoEnVivo reservaId={reserva.id} inicial={compartido} onCerrar={onCerrar} />;
  }

  return (
    <EstadoDeReserva
      reserva={reserva} pago={pago} ocupado={ocupado} error={error} onDividida={setCompartido}
      onSinSena={(e) => { setPago(e); setReservaBase({ ...reserva, status: e.bookingStatus }); }}
      confirmarSoltar={confirmarSoltar} setConfirmarSoltar={setConfirmarSoltar}
      onSoltar={soltar} onCerrar={onCerrar}
    />
  );
}

function EstadoDeReserva({ reserva, pago, ocupado, error, confirmarSoltar, setConfirmarSoltar, onSoltar, onCerrar, onDividida, onSinSena }) {
  // Mientras la hoja se va, el reloj se detiene: no re-renderizar durante la salida.
  const presente = useIsPresent();
  const ahora = useAhora(250, presente && reserva.status === 'HOLD');
  const zona = reserva.clubTimezone;
  const total = reserva.fromWaitlist ? 5 * 60000 : 10 * 60000;
  const falta = reserva.holdExpiresAt ? Date.parse(reserva.holdExpiresAt) - ahora : 0;
  const enHold = reserva.status === 'HOLD';
  const vencido = reserva.status === 'EXPIRED' || (enHold && falta <= 0);
  const fraccion = enHold ? Math.min(1, falta / Math.max(total, falta)) : 0;
  const urgente = enHold && falta < 60000;
  const tono = TONO[reserva.surface] || 'clay';

  let titulo;
  let bajada;
  if (vencido) {
    titulo = 'Se borró la cancha';
    bajada = 'Pasaron los minutos y el turno volvió a quedar libre (o pasó al primero de la lista de espera).';
  } else if (reserva.status === 'CANCELLED') {
    titulo = 'Soltaste el turno';
    bajada = reserva.lateCancellation
      ? 'Fue dentro del plazo sin penalidad del club: tu puntaje de asistencia bajó un poco.'
      : 'Listo, sin costo. Si había alguien esperando, ya le llegó.';
  } else if (reserva.status === 'CONFIRMED') {
    titulo = '¡Turno confirmado!';
    bajada = pago?.depositWaived
      ? `Sin seña, por tu asistencia. Pagás ${precio(reserva.price)} en el club. Nos vemos en la cancha.`
      : 'Nos vemos en la cancha.';
  } else {
    titulo = 'El turno es tuyo';
    bajada = pago?.canWaiveDeposit
      ? 'Por tu asistencia, el club te deja entrar sin seña. Si preferís, pagalo entero o dividido con tu rival antes de que se borren las líneas.'
      : 'Pagalo entero o dividilo con tu rival antes de que se borren las líneas.';
  }

  return (
    <motion.div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold" initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} transition={resorte}>
      <div className={`rv-reloj ${urgente ? 'is-urgente' : ''}`}>
        <CanchaReloj fraccion={vencido ? 0 : fraccion} tono={tono} urgente={urgente} apagada={!enHold || vencido} size={260} />
        {enHold && !vencido && (
          <div className="rv-reloj__cifra">
            <motion.span key={mmss(falta).slice(0, 2)} initial={{ y: -8, opacity: 0 }} animate={{ y: 0, opacity: 1 }}>
              {mmss(falta)}
            </motion.span>
            <small>para pagar</small>
          </div>
        )}
        {reserva.status === 'CONFIRMED' && <Festejo />}
      </div>
      <div aria-live="polite" className="rv-solo-lectores">
        {enHold && !vencido ? `Quedan ${Math.ceil(falta / 60000)} minutos` : titulo}
      </div>
      <h2 id="rv-hoja-titulo" className="rv-hoja__titulo">{titulo}</h2>
      <p className="rv-hoja__bajada">{bajada}</p>
      <div className="rv-ticket">
        <div className="rv-ticket__hora">{hora(reserva.startAt, zona)}</div>
        <div className="rv-ticket__info">
          <strong>{diaLargo(reserva.startAt, zona)}</strong>
          <span>{reserva.clubName} · {reserva.courtName}</span>
        </div>
        <div className="rv-ticket__precio">{precio(reserva.price)}</div>
      </div>
      {enHold && !vencido && PAGO[reserva.paymentRequirement] && (
        <p className={`rv-nota rv-nota--${reserva.paymentRequirement.toLowerCase()}`}>{PAGO[reserva.paymentRequirement]}</p>
      )}
      <AvisoError error={error} />
      {enHold && !vencido ? (
        <>
          {!confirmarSoltar && <EleccionDePago reserva={reserva} pago={pago} modoPrueba={modoDemo || pago?.testMode} onDividida={onDividida} onSinSena={onSinSena} />}
          <div className="rv-acciones">
            {confirmarSoltar ? (
              <>
                <button type="button" className="rv-boton rv-boton--fantasma" onClick={() => setConfirmarSoltar(false)}>Mejor no</button>
                <button type="button" className="rv-boton rv-boton--peligro" disabled={ocupado} onClick={onSoltar}>
                  {ocupado ? 'Soltando…' : 'Sí, soltar'}
                </button>
              </>
            ) : (
              <button type="button" className="rv-boton rv-boton--chico pg-soltar" onClick={() => setConfirmarSoltar(true)}>Soltar turno</button>
            )}
          </div>
        </>
      ) : (
        <div className="rv-acciones">
          <button type="button" className="rv-boton rv-boton--primario" onClick={() => onCerrar(vencido ? 'otro' : undefined)}>
            {vencido ? 'Elegir otro turno' : 'Listo'}
          </button>
        </div>
      )}
    </motion.div>
  );
}

/** Mensaje de error de una regla, con la salida que corresponda. */
export function AvisoError({ error, onAnotarme }) {
  if (!error) return null;
  return (
    <motion.div className="rv-aviso" role="alert" initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }}>
      <p>{error.message}</p>
      {error.codigo === 'TURNO_TOMADO' && onAnotarme && (
        <button type="button" className="rv-boton rv-boton--chico" onClick={onAnotarme}>Anotarme en la espera</button>
      )}
    </motion.div>
  );
}

function Festejo() {
  const pelotas = Array.from({ length: 10 }, (_, i) => i);
  return (
    <div className="rv-festejo" aria-hidden="true">
      {pelotas.map((i) => {
        const ang = (i / pelotas.length) * Math.PI * 2;
        return (
          <motion.span
            key={i}
            initial={{ x: 0, y: 0, scale: 0.4, opacity: 1 }}
            animate={{ x: Math.cos(ang) * 120, y: Math.sin(ang) * 120, scale: 1, opacity: 0 }}
            transition={{ duration: 1.1, ease: 'easeOut', delay: i * 0.02 }}
          />
        );
      })}
    </div>
  );
}
