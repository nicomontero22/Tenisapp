import React, { useEffect, useState } from 'react';
import { clienteApi } from '../reservas/api';
import { useAhora } from '../reservas/enVivo';
import { hora } from '../reservas/formato';
import CodigoQR from './CodigoQR';
import './panel.css';

const MIN = 60 * 1000;

/** En modo demo el pase se arma acá: no hay servidor que lo guarde ni lo valide. */
function paseDeDemo(reserva) {
  const azar = (n, letras) => Array.from({ length: n }, () => letras[Math.floor(Math.random() * letras.length)]).join('');
  const inicio = Date.parse(reserva.startAt);
  return {
    bookingId: reserva.id,
    qr: `TR1.${azar(43, 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_')}`,
    shortCode: azar(6, 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'),
    validFrom: new Date(inicio - 30 * MIN).toISOString(),
    validUntil: new Date(inicio + 15 * MIN).toISOString(),
    usedAt: null,
  };
}

export const pedirPase = (reserva) => (clienteApi
  ? clienteApi.get(`/bookings/${encodeURIComponent(reserva.id)}/pass`)
  : Promise.resolve(paseDeDemo(reserva)));

/**
 * Fase 6: el pase de ingreso de una reserva confirmada. El QR lleva solo un token al azar que
 * generó el servidor; el código corto sirve si el escáner del club no anda.
 */
export default function PaseDeIngreso({ reserva }) {
  const [abierto, setAbierto] = useState(false);
  const [pase, setPase] = useState(null);
  const [error, setError] = useState(null);
  const ahora = useAhora(30000, abierto);
  const zona = reserva.clubTimezone;

  useEffect(() => { setAbierto(false); setPase(null); setError(null); }, [reserva.id]);

  const mostrar = async () => {
    setAbierto(true);
    setError(null);
    try {
      setPase(await pedirPase(reserva));
    } catch (e) {
      setError(e);
    }
  };

  if (reserva.status !== 'CONFIRMED') return null;
  if (!abierto) {
    return (
      <button type="button" className="rv-boton rv-boton--fantasma pc-pase__abrir" onClick={mostrar}>
        Mostrar mi QR de ingreso
      </button>
    );
  }
  if (error) return <div className="rv-aviso" role="alert"><p>{error.message}</p></div>;
  if (!pase) return <p className="rv-cargando" aria-busy="true">Armando tu pase…</p>;

  const vencido = ahora > Date.parse(pase.validUntil);
  const temprano = ahora < Date.parse(pase.validFrom);
  let estado = 'Mostralo en la entrada del club.';
  if (pase.usedAt) estado = `Ya registraste tu llegada a las ${hora(pase.usedAt, zona)}.`;
  else if (vencido) estado = 'Este pase venció. Si llegaste tarde, avisá en el club.';
  else if (temprano) estado = `Sirve desde las ${hora(pase.validFrom, zona)} hasta las ${hora(pase.validUntil, zona)}.`;

  return (
    <section className={`pc-pase ${pase.usedAt || vencido ? 'is-apagado' : ''}`} aria-label="Pase de ingreso">
      <CodigoQR texto={pase.qr} tamano={208} etiqueta="QR de ingreso" />
      <div className="pc-pase__texto">
        <p className="rv-sobretitulo">Código corto</p>
        <p className="pc-pase__codigo">{pase.shortCode}</p>
        <p className="pc-pase__estado">{estado}</p>
        <p className="pc-pase__nota">Es personal y sirve una sola vez.</p>
      </div>
    </section>
  );
}
