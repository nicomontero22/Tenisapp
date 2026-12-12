import React, { useCallback, useEffect, useState } from 'react';
import { precio } from '../reservas/formato';
import { panelApi } from './api';
import { ErrorDelPanel } from './comunes';
import { DIAS, DURACIONES, hhmm } from './textos';

let claves = 0;
const conClave = (f) => ({ ...f, clave: claves++, startTime: hhmm(f.startTime), endTime: hhmm(f.endTime) });

/** Precios por cancha: franjas por día, horario y duración. Se guardan todas juntas. */
export default function Precios({ club, canchas }) {
  const [canchaId, setCanchaId] = useState(canchas[0]?.courtId);
  const [franjas, setFranjas] = useState(null);
  const [error, setError] = useState(null);
  const [estado, setEstado] = useState('limpio'); // limpio | sucio | guardando | guardado

  const cargar = useCallback(() => {
    if (!canchaId) return;
    setFranjas(null);
    panelApi.precios(club.id, canchaId)
      .then((f) => { setFranjas(f.map(conClave)); setError(null); setEstado('limpio'); })
      .catch(setError);
  }, [club.id, canchaId]);
  useEffect(() => { cargar(); }, [cargar]);

  if (!canchas.length) return <p className="rv-nota">El club todavía no tiene canchas.</p>;

  const cambiar = (clave, campo, valor) => {
    setFranjas(franjas.map((f) => (f.clave === clave ? { ...f, [campo]: valor } : f)));
    setEstado('sucio');
  };
  const agregar = () => {
    const ultima = franjas[franjas.length - 1];
    setFranjas([...franjas, conClave(ultima ? { ...ultima } : { dayOfWeek: 1, startTime: '08:00', endTime: '23:00', durationMinutes: 60, price: 0 })]);
    setEstado('sucio');
  };
  const quitar = (clave) => { setFranjas(franjas.filter((f) => f.clave !== clave)); setEstado('sucio'); };
  /** Copia las franjas del lunes al resto de la semana (lo más común en un club). */
  const copiarLunes = () => {
    const lunes = franjas.filter((f) => Number(f.dayOfWeek) === 1);
    setFranjas([1, 2, 3, 4, 5, 6, 7].flatMap((d) => lunes.map((f) => conClave({ ...f, dayOfWeek: d }))));
    setEstado('sucio');
  };

  const guardar = async () => {
    setEstado('guardando');
    setError(null);
    try {
      const reglas = franjas.map((f) => ({
        dayOfWeek: Number(f.dayOfWeek), startTime: f.startTime, endTime: f.endTime,
        durationMinutes: Number(f.durationMinutes), price: Number(f.price),
      }));
      const guardadas = await panelApi.definirPrecios(club.id, canchaId, reglas);
      setFranjas(guardadas.map(conClave));
      setEstado('guardado');
    } catch (e) {
      setError(e);
      setEstado('sucio');
    }
  };

  const ordenadas = franjas ? [...franjas].sort((a, b) => a.dayOfWeek - b.dayOfWeek || a.startTime.localeCompare(b.startTime)) : [];

  return (
    <div className="pc-precios">
      <div className="rv-chips" role="tablist" aria-label="Cancha">
        {canchas.map((c) => (
          <button key={c.courtId} type="button" role="tab" aria-selected={c.courtId === canchaId}
            className={`rv-chip ${c.courtId === canchaId ? 'is-activo' : ''}`}
            disabled={estado === 'guardando'}
            onClick={() => setCanchaId(c.courtId)}>{c.courtName}</button>
        ))}
      </div>
      <p className="rv-nota">
        Cada franja arma los turnos de ese día: por ejemplo, de 08:00 a 18:00 en turnos de 60 minutos. Los cambios valen para
        las reservas nuevas; las que ya están hechas mantienen su precio.
      </p>
      <ErrorDelPanel error={error} onReintentar={franjas ? null : cargar} />
      {!franjas && !error && <div className="rv-cargando" aria-busy="true">Cargando precios…</div>}
      {franjas && (
        <>
          {ordenadas.length === 0 && <p className="pc-libre">Sin franjas: esta cancha no tiene turnos para reservar.</p>}
          <ul className="pc-franjas">
            {ordenadas.map((f, i) => (
              <li key={f.clave} className="pc-franja">
                <label className="pc-etiqueta">Día
                  <select className="pc-campo" value={f.dayOfWeek} aria-label={`Día de la franja ${i + 1}`}
                    onChange={(e) => cambiar(f.clave, 'dayOfWeek', Number(e.target.value))}>
                    {DIAS.slice(1).map((d, k) => <option key={d} value={k + 1}>{d}</option>)}
                  </select>
                </label>
                <label className="pc-etiqueta">Desde
                  <input className="pc-campo" type="time" value={f.startTime} aria-label={`Desde, franja ${i + 1}`}
                    onChange={(e) => cambiar(f.clave, 'startTime', e.target.value)} />
                </label>
                <label className="pc-etiqueta">Hasta
                  <input className="pc-campo" type="time" value={f.endTime} aria-label={`Hasta, franja ${i + 1}`}
                    onChange={(e) => cambiar(f.clave, 'endTime', e.target.value)} />
                </label>
                <label className="pc-etiqueta">Turnos de
                  <select className="pc-campo" value={f.durationMinutes} aria-label={`Duración, franja ${i + 1}`}
                    onChange={(e) => cambiar(f.clave, 'durationMinutes', Number(e.target.value))}>
                    {DURACIONES.map((d) => <option key={d} value={d}>{d} min</option>)}
                  </select>
                </label>
                <label className="pc-etiqueta">Precio
                  <input className="pc-campo" type="number" min="0" step="100" inputMode="numeric" value={f.price}
                    aria-label={`Precio, franja ${i + 1}`} onChange={(e) => cambiar(f.clave, 'price', e.target.value)} />
                </label>
                <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" aria-label={`Quitar la franja ${i + 1}`}
                  onClick={() => quitar(f.clave)}>Quitar</button>
              </li>
            ))}
          </ul>
          <div className="pc-precios__acciones">
            <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" onClick={agregar}>Agregar franja</button>
            {franjas.some((f) => Number(f.dayOfWeek) === 1) && (
              <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" onClick={copiarLunes}>Usar el lunes para toda la semana</button>
            )}
            <span className="pc-precios__estado" aria-live="polite">
              {estado === 'guardado' && 'Precios guardados.'}
              {estado === 'sucio' && 'Hay cambios sin guardar.'}
            </span>
            <button type="button" className="rv-boton rv-boton--primario" disabled={estado !== 'sucio'} onClick={guardar}>
              {estado === 'guardando' ? 'Guardando…' : 'Guardar precios'}
            </button>
          </div>
          {ordenadas.length > 0 && (
            <p className="pc-precios__resumen">
              Desde {precio(Math.min(...ordenadas.map((f) => Number(f.price) || 0)))} hasta {precio(Math.max(...ordenadas.map((f) => Number(f.price) || 0)))} por turno.
            </p>
          )}
        </>
      )}
    </div>
  );
}
