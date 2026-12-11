import React, { useCallback, useEffect, useState } from 'react';
import { fechaLocal, hora, numeroDia, mesCorto, precio } from '../reservas/formato';
import { panelApi } from './api';
import { ErrorDelPanel } from './comunes';
import { ESTADOS_COBRO } from './textos';

/** Cobros online del período (por defecto, el mes en curso), con lo devuelto y el neto. */
export default function Cobros({ club, zona }) {
  const hoy = fechaLocal(0, zona);
  const [desde, setDesde] = useState(`${hoy.slice(0, 8)}01`);
  const [hasta, setHasta] = useState(hoy);
  const [datos, setDatos] = useState(null);
  const [error, setError] = useState(null);

  const cargar = useCallback(() => {
    if (!desde || !hasta) return;
    setDatos(null);
    panelApi.cobros(club.id, desde, hasta).then((d) => { setDatos(d); setError(null); }).catch(setError);
  }, [club.id, desde, hasta]);
  useEffect(() => { cargar(); }, [cargar]);

  return (
    <div className="pc-cobros">
      <div className="pc-fila">
        <label className="pc-etiqueta">Desde
          <input className="pc-campo" type="date" value={desde} max={hasta} onChange={(e) => setDesde(e.target.value)} />
        </label>
        <label className="pc-etiqueta">Hasta
          <input className="pc-campo" type="date" value={hasta} min={desde} onChange={(e) => setHasta(e.target.value)} />
        </label>
      </div>
      <ErrorDelPanel error={error} onReintentar={cargar} />
      {!datos && !error && <div className="rv-cargando" aria-busy="true">Sumando cobros…</div>}
      {datos && (
        <>
          <dl className="pc-totales">
            <div><dt>Cobrado</dt><dd>{precio(datos.collected)}</dd></div>
            <div><dt>Devuelto</dt><dd>{precio(datos.refunded)}</dd></div>
            <div className="pc-totales__neto"><dt>Neto</dt><dd>{precio(datos.net)}</dd></div>
          </dl>
          <p className="pc-cobros__nota">Solo lo cobrado por la app con Mercado Pago. Lo que se paga en el club no aparece acá.</p>
          {datos.items.length === 0 ? (
            <p className="pc-libre">No hubo cobros en este período.</p>
          ) : (
            <ul className="pc-lista">
              {datos.items.map((c) => (
                <li key={c.id} className="pc-cobro">
                  <span className="pc-cobro__fecha">{numeroDia(c.bookingStartAt, zona)} {mesCorto(c.bookingStartAt, zona)}</span>
                  <span className="pc-cobro__que">
                    <strong>{c.payerName}</strong>
                    <span>{c.courtName} · {hora(c.bookingStartAt, zona)}{c.deposit ? ' · seña' : ''}</span>
                  </span>
                  <span className="pc-cobro__monto">
                    {precio(c.amount)}
                    <small className={`pc-cobro__estado pc-cobro__estado--${c.status.toLowerCase()}`}>{ESTADOS_COBRO[c.status] || c.status}</small>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </div>
  );
}
