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
export default function EleccionDePago({ reserva, pago, puedeDividir = true, modoPrueba, onDividida }) {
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
