import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { irA } from './navegacion';
import { api } from '../reservas/api';
import { precio } from '../reservas/formato';
import { AvisoError } from '../reservas/HoldSheet';

/**
 * "Pago": con el turno en HOLD, elegir pagar todo o dividir con el rival. Dos cartas con su
 * dibujito: una cancha entera de ladrillo, o partida por la red.
 */
export default function EleccionDePago({ reserva, pago, puedeDividir = true, modoPrueba, onDividida, onSinSena }) {
  const [ocupado, setOcupado] = useState(null);
  const [error, setError] = useState(null);
  // Lo que se cobra online lo dice el servidor: el turno completo o la seña del club.
  const online = Number(pago?.onlineAmount ?? reserva.price);
  const sena = !!pago?.deposit;
  const mitad = Math.ceil(online * 100 / 2) / 100;

  const pagarTodo = async () => {
    setOcupado('todo');
    setError(null);
    try {
      const c = await api.pagarTodo(reserva.id);
      irA(c.checkoutUrl);
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(null);
    }
  };

  const sinSena = async () => {
    setOcupado('sinSena');
    setError(null);
    try {
      onSinSena?.(await api.eximirSena(reserva.id));
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(null);
    }
  };

  const dividir = async () => {
    setOcupado('dividir');
    setError(null);
    try {
      onDividida(await api.dividir(reserva.id));
    } catch (e) {
      setError(e);
    } finally {
      setOcupado(null);
    }
  };

  return (
    <div className="pg-eleccion" role="group" aria-label="Cómo querés pagar">
      {pago?.canWaiveDeposit && (
        <motion.button type="button" className="pg-carta pg-carta--pase" whileTap={{ scale: 0.98 }} whileHover={{ y: -3 }}
          disabled={!!ocupado} onClick={sinSena} initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }}>
          <svg className="pg-carta__arte pg-pase__arte" viewBox="0 0 84 40" aria-hidden="true">
            <rect x="2" y="6" width="60" height="28" rx="2" className="pg-pase__cancha" />
            <path d="M32 6 V34 M2 12 H62 M2 28 H62" className="pg-pase__lineas" />
            {/* La puerta del alambrado abierta: por tu asistencia, entrás sin seña. */}
            <path d="M62 14 L76 8 L76 32 L62 26" className="pg-pase__puerta" />
            <circle cx="47" cy="20" r="3.4" className="is-pelota" />
          </svg>
          <span className="pg-pase__texto">
            <span className="pg-carta__titulo">{ocupado === 'sinSena' ? 'Confirmando…' : 'Entro sin seña'}</span>
            <span className="pg-carta__monto">$0 ahora · {precio(reserva.price)} en el club</span>
            <small>Tu asistencia te abrió la puerta</small>
          </span>
        </motion.button>
      )}
      <motion.button type="button" className="pg-carta pg-carta--todo" whileTap={{ scale: 0.97 }} whileHover={{ y: -3 }}
        disabled={!!ocupado} onClick={pagarTodo}>
        <svg className="pg-carta__arte" viewBox="0 0 60 30" aria-hidden="true">
          <rect x="2" y="2" width="56" height="26" rx="2" className="is-llena" />
          <path d="M30 2 V28 M2 8 H58 M2 22 H58" />
        </svg>
        <span className="pg-carta__titulo">{ocupado === 'todo' ? 'Abriendo…' : sena ? 'Pago la seña yo' : 'Pago todo yo'}</span>
        <span className="pg-carta__monto">{precio(online)}</span>
        <small>{modoPrueba ? 'Checkout de prueba' : 'Mercado Pago'}</small>
      </motion.button>
      {puedeDividir && (
        <motion.button type="button" className="pg-carta pg-carta--mitad" whileTap={{ scale: 0.97 }} whileHover={{ y: -3 }}
          disabled={!!ocupado} onClick={dividir}>
          <svg className="pg-carta__arte" viewBox="0 0 60 30" aria-hidden="true">
            <rect x="2" y="2" width="28" height="26" rx="2" className="is-llena" />
            <rect x="30" y="2" width="28" height="26" rx="2" className="is-vacia" />
            <path d="M30 0 V30" className="is-red" />
            <circle cx="44" cy="15" r="2.6" className="is-pelota" />
          </svg>
          <span className="pg-carta__titulo">{ocupado === 'dividir' ? 'Partiendo…' : 'Dividimos'}</span>
          <span className="pg-carta__monto">{precio(mitad)} <small>c/u</small></span>
          <small>El turno se guarda 30 min</small>
        </motion.button>
      )}
      {sena && (
        <p className="pg-sena">
          <strong>Seña de {precio(online)}</strong>: el resto ({precio(pago.balanceAtClub)}) se paga en el club.
          La seña no se devuelve si cancelás.
        </p>
      )}
      <AvisoError error={error} />
    </div>
  );
}
