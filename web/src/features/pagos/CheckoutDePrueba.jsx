import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { useEstadoPago } from './enVivo';
import { irA } from './navegacion';
import { api } from '../reservas/api';
import { diaLargo, hora, precio } from '../reservas/formato';
import { AvisoError, resorte } from '../reservas/HoldSheet';

/**
 * Checkout simulado: ocupa el lugar de Mercado Pago mientras no haya credenciales. Dice bien
 * grande que es de prueba y no pide ningún dato de tarjeta. "Pagar" sigue el mismo camino que un
 * aviso real de Mercado Pago en el servidor.
 */
export default function CheckoutDePrueba({ intentId, reservaId, onCerrar }) {
  const { estado } = useEstadoPago(reservaId, 60000);
  const [ocupado, setOcupado] = useState(null);
  const [error, setError] = useState(null);

  const resolver = async (resultado) => {
    setOcupado(resultado);
    setError(null);
    try {
      await api.pagoDePrueba(intentId, resultado);
      irA(`/pagos/resultado?reserva=${encodeURIComponent(reservaId)}&status=${resultado}`);
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(null);
    }
  };

  const zona = estado?.clubTimezone;
  const parte = estado?.split ? estado.shares.find((p) => p.status === 'PENDING' && (p.mine || estado.owner)) : null;
  const monto = parte ? parte.amount : (estado?.onlineAmount ?? estado?.price);

  return (
    <motion.div className="rv-hoja__cuerpo pg-prueba" initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={resorte}>
      <div className="pg-prueba__cinta" aria-hidden="true">PRUEBA · PRUEBA · PRUEBA · PRUEBA · PRUEBA · PRUEBA</div>
      <p className="rv-sobretitulo">Checkout de prueba</p>
      <h2 id="rv-hoja-titulo" className="rv-hoja__titulo">No se cobra nada</h2>
      <p className="rv-hoja__bajada">
        Todavía no hay credenciales de Mercado Pago, así que este checkout simula el pago. Elegí cómo
        querés que termine.
      </p>
      {estado && (
        <div className="rv-ticket">
          <div className="rv-ticket__hora">{hora(estado.startAt, zona)}</div>
          <div className="rv-ticket__info">
            <strong>{diaLargo(estado.startAt, zona)}</strong>
            <span>{estado.clubName} · {estado.courtName}{estado.split ? ' · una mitad' : ''}</span>
          </div>
          <div className="rv-ticket__precio">{precio(monto)}</div>
        </div>
      )}
      <AvisoError error={error} />
      <div className="rv-acciones">
        <button type="button" className="rv-boton rv-boton--fantasma" disabled={!!ocupado} onClick={() => resolver('rejected')}>
          {ocupado === 'rejected' ? 'Rechazando…' : 'Rechazar pago'}
        </button>
        <motion.button type="button" className="rv-boton rv-boton--primario rv-boton--grande" whileTap={{ scale: 0.96 }}
          disabled={!!ocupado} onClick={() => resolver('approved')}>
          {ocupado === 'approved' ? 'Pagando…' : 'Aprobar pago'}
        </motion.button>
      </div>
      <button type="button" className="pg-prueba__salir" onClick={() => onCerrar()}>Volver sin pagar</button>
    </motion.div>
  );
}
