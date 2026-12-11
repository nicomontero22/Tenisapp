import React, { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import CanchaDividida from './CanchaDividida';
import { useEstadoPago } from './enVivo';
import { irA, linkDeInvitacion } from './navegacion';
import { useAhora } from '../reservas/enVivo';
import { api } from '../reservas/api';
import { diaLargo, hora, mmss, precio } from '../reservas/formato';
import { AvisoError, resorte } from '../reservas/HoldSheet';
import { MOTIVOS } from './textos';

const TREINTA_MIN = 30 * 60000;

/**
 * "Dividir con el rival" y "Estado del pago compartido" en una sola pantalla viva: la cancha con
 * la red al medio, cada mitad se pinta cuando su jugador paga, el perímetro es el reloj y abajo
 * están el link para el rival y lo que le toca hacer a cada uno.
 */
export default function PagoCompartido({ estado, recargar, onCerrar, rechazado = false }) {
  const ahora = useAhora(500, estado?.bookingStatus === 'HOLD');
  const [ocupado, setOcupado] = useState(null);
  const [error, setError] = useState(null);
  const [copiado, setCopiado] = useState(false);

  if (!estado) return null;
  const zona = estado.clubTimezone;
  const mia = estado.shares.find((p) => p.mine);
  const rival = estado.shares.find((p) => p.position === 2);
  const falta = estado.holdExpiresAt ? Date.parse(estado.holdExpiresAt) - ahora : 0;
  const enHold = estado.bookingStatus === 'HOLD' && falta > 0;
  const confirmada = estado.bookingStatus === 'CONFIRMED';
  const termino = !enHold && !confirmada;
  const urgente = enHold && falta < 3 * 60000;
  const link = estado.inviteCode ? linkDeInvitacion(estado.inviteCode) : null;
  const reintegro = (estado.refunds || [])[0];

  const pagar = async (clave, pedir) => {
    setOcupado(clave);
    setError(null);
    try {
      const c = await pedir();
      irA(c.checkoutUrl);
    } catch (e) {
      setError(e);
      recargar?.();
    } finally {
      setOcupado(null);
    }
  };

  const compartir = async () => {
    const texto = `Te reservé cancha: ${diaLargo(estado.startAt, zona)} a las ${hora(estado.startAt, zona)} en ${estado.clubName}. Pagá tu mitad (${precio(rival.amount)}) acá:`;
    try {
      if (navigator.share) {
        await navigator.share({ title: 'Pagá tu mitad', text: texto, url: link });
        return;
      }
    } catch (e) {
      return; // canceló el menú de compartir
    }
    try {
      await navigator.clipboard.writeText(`${texto} ${link}`);
      setCopiado(true);
      setTimeout(() => setCopiado(false), 2200);
    } catch (e) {
      setCopiado(false);
    }
  };

  let titulo;
  let bajada;
  if (confirmada) {
    titulo = '¡Partido cerrado!';
    bajada = 'Entraron las dos mitades. La cancha es de ustedes.';
  } else if (termino) {
    titulo = 'Se borró la cancha';
    bajada = reintegro
      ? `No llegaron los dos pagos a tiempo. ${reintegro.status === 'REFUNDED' ? 'Ya te devolvimos' : 'Te estamos devolviendo'} ${precio(reintegro.amount)}.`
      : 'No llegaron los dos pagos a tiempo y el turno se liberó.';
  } else if (!rival?.holderId && rival?.status === 'PENDING') {
    titulo = estado.owner ? 'Pasale la pelota' : 'Falta tu rival';
    bajada = estado.owner
      ? 'Mandale el link a tu rival: cada uno paga su mitad y el turno se confirma cuando entran las dos.'
      : 'Esperando que se sume el otro jugador.';
  } else if (mia?.status === 'PENDING') {
    titulo = 'Te toca a vos';
    bajada = 'Pagá tu mitad para pintar tu lado de la cancha.';
  } else {
    titulo = 'Tu mitad está adentro';
    bajada = `Falta que ${estado.owner ? (rival?.holderName || 'tu rival') : 'el otro jugador'} pague. Te avisamos acá mismo.`;
  }

  return (
    <motion.div className="rv-hoja__cuerpo rv-hoja__cuerpo--hold pg-compartido"
      initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} transition={resorte}>
      <p className="rv-sobretitulo">Pagá tu mitad</p>
      <div className={`pg-escenario ${urgente ? 'is-urgente' : ''}`}>
        <CanchaDividida partes={estado.shares} confirmada={confirmada} apagada={termino}
          fraccion={enHold ? Math.min(1, falta / Math.max(TREINTA_MIN, falta)) : 0}
          nombres={{ izq: estado.owner ? 'Vos' : estado.shares[0]?.holderName, der: !estado.owner ? 'Vos' : undefined }} />
        {enHold && (
          <div className="pg-escenario__reloj" aria-hidden="true">
            <span>{mmss(falta)}</span>
          </div>
        )}
      </div>
      <div aria-live="polite" className="rv-solo-lectores">{titulo}</div>
      <h2 id="rv-hoja-titulo" className="rv-hoja__titulo">{titulo}</h2>
      <p className="rv-hoja__bajada">{bajada}</p>
      {rechazado && enHold && (
        <p className="rv-nota pg-rechazado" role="status">El último pago no pasó y no se cobró nada. Podés probar de nuevo con otro medio.</p>
      )}

      <ol className="pg-marcador" aria-label="Las dos mitades">
        {estado.shares.map((p) => (
          <motion.li key={p.position} layout className={`pg-marcador__fila is-${(p.status || '').toLowerCase()}`}>
            <span className="pg-marcador__quien">
              {p.mine ? 'Vos' : p.holderName || (p.position === 2 ? 'Tu rival' : 'Quien reservó')}
              {p.status === 'PAID' && p.paidByName && !p.mine && p.paidByMe && <small> · lo cubriste vos</small>}
            </span>
            <span className="pg-marcador__monto">{precio(p.amount)}</span>
            <span className="pg-marcador__estado">{
              { PAID: 'Pagó', PENDING: p.holderId || p.position === 1 ? 'Falta pagar' : 'Sin sumarse', REFUND_PENDING: 'Devolviendo', REFUNDED: 'Devuelto' }[p.status]
            }</span>
          </motion.li>
        ))}
      </ol>

      <AnimatePresence>
        {link && enHold && (
          <motion.div className="pg-invitacion" initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, height: 0 }}>
            <p className="pg-invitacion__titulo">Link para tu rival</p>
            <code className="pg-invitacion__link">{link}</code>
            <div className="pg-invitacion__acciones">
              <button type="button" className="rv-boton rv-boton--optico" onClick={compartir}>
                {copiado ? '¡Copiado!' : 'Compartir link'}
              </button>
              <a className="rv-boton rv-boton--fantasma" target="_blank" rel="noopener noreferrer"
                href={`https://wa.me/?text=${encodeURIComponent(`Pagá tu mitad de la cancha: ${link}`)}`}>
                WhatsApp
              </a>
            </div>
            <small>Sirve una sola vez: el primero que se suma queda atado a esa mitad.</small>
          </motion.div>
        )}
      </AnimatePresence>

      {estado.deposit && !termino && (
        <p className="pg-sena">
          Se paga online la seña ({precio(estado.onlineAmount)}), mitad cada uno. El resto
          ({precio(estado.balanceAtClub)}) se paga en el club. La seña no se devuelve si se cancela.
        </p>
      )}
      <AvisoError error={error} />
      {reintegro && !termino && (
        <p className="rv-nota">{MOTIVOS[reintegro.reason] || 'Te devolvemos un pago.'} {precio(reintegro.amount)}.</p>
      )}

      <div className="rv-acciones">
        {enHold && mia?.status === 'PENDING' && (
          <motion.button type="button" className="rv-boton rv-boton--primario rv-boton--grande" whileTap={{ scale: 0.96 }}
            disabled={!!ocupado} onClick={() => pagar('mia', () => api.pagarParte(estado.bookingId, mia.holderId))}>
            {ocupado === 'mia' ? 'Abriendo…' : `Pagar mi mitad · ${precio(mia.amount)}`}
            <small>{estado.testMode ? 'Checkout de prueba' : 'Mercado Pago'}</small>
          </motion.button>
        )}
        {enHold && estado.canCover && (
          <button type="button" className="rv-boton rv-boton--fantasma" disabled={!!ocupado}
            onClick={() => pagar('cubrir', () => api.cubrir(estado.bookingId))}>
            {ocupado === 'cubrir' ? 'Abriendo…' : 'Pago yo la otra mitad'}
            <small>para no perder el turno</small>
          </button>
        )}
        {(confirmada || termino || mia?.status !== 'PENDING') && onCerrar && (
          <button type="button" className="rv-boton rv-boton--primario" onClick={() => onCerrar()}>
            {confirmada ? '¡Vamos!' : termino ? 'Elegir otro turno' : 'Listo'}
          </button>
        )}
      </div>
    </motion.div>
  );
}

/** El pago compartido de una reserva, pidiendo su estado en vivo. */
export function PagoCompartidoEnVivo({ reservaId, inicial, onCerrar }) {
  const { estado, recargar } = useEstadoPago(reservaId);
  return <PagoCompartido estado={estado || inicial} recargar={recargar} onCerrar={onCerrar} />;
}
