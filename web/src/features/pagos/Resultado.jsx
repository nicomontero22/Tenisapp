import React, { useEffect, useState } from 'react';
import { motion, useReducedMotion } from 'framer-motion';
import PagoCompartido from './PagoCompartido';
import { useEstadoPago } from './enVivo';
import { irA } from './navegacion';
import { MOTIVOS } from './textos';
import { api } from '../reservas/api';
import { diaLargo, hora, precio } from '../reservas/formato';
import { AvisoError, resorte } from '../reservas/HoldSheet';

/**
 * La marca de la pelota en el polvo de ladrillo, como cuando el juez baja a mirar: adentro de la
 * línea (aprobado), afuera (rechazado) o todavía en el aire (pendiente).
 */
export function MarcaEnElPolvo({ veredicto }) {
  const reducir = useReducedMotion();
  const enElAire = veredicto === 'pendiente';
  const cx = veredicto === 'afuera' ? 158 : 92;
  return (
    <svg className={`pg-marca pg-marca--${veredicto}`} viewBox="0 0 240 150" role="img"
      aria-label={{ adentro: 'La pelota picó adentro', afuera: 'La pelota picó afuera', pendiente: 'La pelota está en el aire' }[veredicto]}>
      <rect x="0" y="0" width="240" height="150" rx="20" className="pg-marca__polvo" />
      <rect x="120" y="0" width="10" height="150" className="pg-marca__linea" />
      <text x="60" y="138" textAnchor="middle" className="pg-marca__zona">cancha</text>
      <text x="185" y="138" textAnchor="middle" className="pg-marca__zona">afuera</text>
      {enElAire ? (
        <>
          <motion.ellipse className="pg-marca__sombra" cx="125" cy="118" rx="16" ry="4"
            animate={reducir ? {} : { rx: [16, 9, 16], opacity: [0.35, 0.15, 0.35] }}
            transition={{ duration: 1.1, repeat: Infinity, ease: 'easeInOut' }} />
          <motion.circle className="pg-marca__pelota" cx="125" r="12"
            animate={reducir ? { cy: 70 } : { cy: [104, 40, 104] }}
            transition={{ duration: 1.1, repeat: Infinity, ease: 'easeInOut' }} />
        </>
      ) : (
        <>
          <motion.ellipse className="pg-marca__huella" cx={cx} cy="96" rx="22" ry="10"
            initial={{ scale: 0, opacity: 0 }} animate={{ scale: 1, opacity: 1 }}
            transition={{ delay: reducir ? 0 : 0.45, ...resorte }} />
          {/* Viene de un costado, pica en la marca y sigue de largo. */}
          <motion.circle className="pg-marca__pelota" r="12"
            initial={false}
            animate={reducir
              ? { cx: veredicto === 'afuera' ? 214 : 32, cy: 38 }
              : { cx: veredicto === 'afuera' ? [20, cx, 214] : [222, cx, 32], cy: [8, 84, 38] }}
            transition={{ duration: reducir ? 0 : 0.9, times: [0, 0.55, 1], ease: 'easeOut' }} />
        </>
      )}
    </svg>
  );
}

/** "Resultado": a donde vuelve el jugador después de pagar. La verdad la da el servidor, no la URL. */
export default function Resultado({ reservaId, pista, onCerrar }) {
  const { estado, error, recargar } = useEstadoPago(reservaId, 2500);
  const [reintento, setReintento] = useState(null);
  const [ocupado, setOcupado] = useState(false);
  const [paciencia, setPaciencia] = useState(false);

  // Si después de un rato el aviso no llegó, lo decimos sin dramatismo.
  useEffect(() => {
    const t = setTimeout(() => setPaciencia(true), 20000);
    return () => clearTimeout(t);
  }, []);

  if (error && !estado) {
    return (
      <div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold">
        <AvisoError error={error} />
        <div className="rv-acciones"><button type="button" className="rv-boton rv-boton--primario" onClick={() => onCerrar()}>Volver</button></div>
      </div>
    );
  }
  if (!estado) {
    return <div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold"><MarcaEnElPolvo veredicto="pendiente" /><p className="rv-hoja__bajada">Mirando cómo picó…</p></div>;
  }

  // Pago dividido: siempre a la pantalla viva del pago compartido. Ahí están las dos acciones
  // (pagar mi mitad y cubrir la del rival), así que vuelva de la parte que vuelva, lo que sigue es correcto.
  if (estado.split) {
    const rechazado = (pista === 'rejected' || pista === 'failure') && estado.bookingStatus === 'HOLD';
    return <PagoCompartido estado={estado} recargar={recargar} onCerrar={onCerrar} rechazado={rechazado} />;
  }

  const zona = estado.clubTimezone;
  const reintegro = (estado.refunds || [])[0];
  let veredicto;
  let titulo;
  let bajada;
  if (estado.bookingStatus === 'CONFIRMED') {
    veredicto = 'adentro';
    titulo = '¡Adentro!';
    bajada = estado.deposit
      ? `Seña aprobada. El turno es tuyo: el resto (${precio(estado.balanceAtClub)}) se paga en el club.`
      : 'Pago aprobado. El turno es tuyo.';
  } else if (reintegro) {
    veredicto = 'afuera';
    titulo = 'Te devolvemos la plata';
    bajada = `${MOTIVOS[reintegro.reason] || 'Te devolvemos el pago.'} ${precio(reintegro.amount)}${reintegro.status === 'REFUNDED' ? ', ya está hecho.' : ', en camino.'}`;
  } else if (estado.bookingStatus !== 'HOLD' || Date.parse(estado.holdExpiresAt) <= Date.now()) {
    veredicto = 'afuera';
    titulo = 'Se borró la cancha';
    bajada = 'Se venció el tiempo para pagar y el turno se liberó. No se cobró nada.';
  } else if (pista === 'rejected' || pista === 'failure') {
    veredicto = 'afuera';
    titulo = 'Afuera';
    bajada = 'El pago no pasó. No se cobró nada y el turno sigue guardado: probá con otro medio.';
  } else {
    veredicto = 'pendiente';
    titulo = 'En el aire';
    bajada = paciencia
      ? 'Mercado Pago todavía no nos confirmó. Apenas llegue, el turno se confirma solo (podés cerrar esto).'
      : 'Estamos esperando la confirmación de Mercado Pago…';
  }

  const reintentar = async () => {
    setOcupado(true);
    setReintento(null);
    try {
      const c = await api.pagarTodo(estado.bookingId);
      irA(c.checkoutUrl);
    } catch (e) {
      setReintento(e);
      recargar();
    } finally {
      setOcupado(false);
    }
  };

  const puedeReintentar = titulo === 'Afuera';

  return (
    <motion.div className={`rv-hoja__cuerpo rv-hoja__cuerpo--hold pg-resultado pg-resultado--${veredicto}`}
      initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} transition={resorte}>
      <MarcaEnElPolvo veredicto={veredicto} />
      <div aria-live="polite" className="rv-solo-lectores">{titulo}</div>
      <h2 id="rv-hoja-titulo" className="pg-resultado__grito">{titulo}</h2>
      <p className="rv-hoja__bajada">{bajada}</p>
      <div className="rv-ticket">
        <div className="rv-ticket__hora">{hora(estado.startAt, zona)}</div>
        <div className="rv-ticket__info">
          <strong>{diaLargo(estado.startAt, zona)}</strong>
          <span>{estado.clubName} · {estado.courtName}</span>
        </div>
        <div className="rv-ticket__precio">{precio(estado.price)}</div>
      </div>
      <AvisoError error={reintento} />
      <div className="rv-acciones">
        {puedeReintentar && (
          <button type="button" className="rv-boton rv-boton--primario rv-boton--grande" disabled={ocupado} onClick={reintentar}>
            {ocupado ? 'Abriendo…' : 'Probar de nuevo'}
          </button>
        )}
        <button type="button" className={`rv-boton ${puedeReintentar ? 'rv-boton--fantasma' : 'rv-boton--primario'}`} onClick={() => onCerrar()}>
          {veredicto === 'adentro' ? '¡Vamos!' : 'Volver'}
        </button>
      </div>
    </motion.div>
  );
}
