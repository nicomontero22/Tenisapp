import React, { useEffect, useRef, useState } from 'react';
import { diaLargo, hora } from '../reservas/formato';
import { modoDemo, panelApi } from './api';
import { ErrorDelPanel } from './comunes';
import { CODIGO_DEMO } from './demo';

/** El navegador lee QR solo (Chrome en Android, por ejemplo). Si no, queda el código corto. */
export const puedeEscanear = () => typeof window !== 'undefined' && 'BarcodeDetector' in window
  && Boolean(navigator.mediaDevices?.getUserMedia);

/** Registro de llegada: prender o apagar el check-in, escanear el QR o tipear el código corto. */
export default function Ingreso({ club, zona, checkin, onCheckin }) {
  const [codigo, setCodigo] = useState('');
  const [resultado, setResultado] = useState(null); // { ok: ingreso } | { error }
  const [ocupado, setOcupado] = useState(false);
  const [escaneando, setEscaneando] = useState(false);
  const [cambiando, setCambiando] = useState(false);
  const [errorAjuste, setErrorAjuste] = useState(null);

  const registrar = async (texto) => {
    const limpio = String(texto || '').trim();
    if (!limpio || ocupado) return;
    setOcupado(true);
    try {
      setResultado({ ok: await panelApi.registrarIngreso(club.id, limpio) });
      setCodigo('');
    } catch (e) {
      setResultado({ error: e });
    } finally {
      setOcupado(false);
    }
  };

  const alternar = async () => {
    setCambiando(true);
    setErrorAjuste(null);
    try {
      onCheckin(await panelApi.definirCheckin(club.id, !checkin.enabled));
    } catch (e) {
      setErrorAjuste(e);
    } finally {
      setCambiando(false);
    }
  };

  return (
    <div className="pc-ingreso">
      <section className="pc-tarjeta pc-ajuste">
        <div>
          <h3>Registro de llegada</h3>
          <p>
            {checkin.enabled
              ? `Prendido desde el ${diaLargo(checkin.since, zona)}. Quien no registra su llegada en un turno reservado por la app queda ausente y baja su puntaje de asistencia.`
              : 'Apagado. Si lo prendés, quien no registre su llegada queda ausente y baja su puntaje. Vale para los turnos que empiecen desde ese momento.'}
          </p>
        </div>
        <button type="button" role="switch" aria-checked={checkin.enabled} aria-label="Registro de llegada"
          className={`pc-interruptor ${checkin.enabled ? 'is-prendido' : ''}`} disabled={cambiando} onClick={alternar}>
          <span />
        </button>
        <ErrorDelPanel error={errorAjuste} />
      </section>

      <section className="pc-tarjeta">
        <h3>Registrar una llegada</h3>
        {puedeEscanear() && !escaneando && (
          <button type="button" className="rv-boton rv-boton--primario rv-boton--grande pc-ingreso__escanear" onClick={() => setEscaneando(true)}>
            Escanear QR
          </button>
        )}
        {escaneando && <Escaner onLeido={(t) => { setEscaneando(false); registrar(t); }} onCerrar={() => setEscaneando(false)} />}
        <form className="pc-codigo" onSubmit={(e) => { e.preventDefault(); registrar(codigo); }}>
          <label className="pc-etiqueta">Código corto del jugador
            <input className="pc-campo pc-codigo__campo" value={codigo} maxLength={8} autoCapitalize="characters"
              autoComplete="off" spellCheck={false} placeholder="K7PM2Q"
              onChange={(e) => setCodigo(e.target.value.toUpperCase())} />
          </label>
          <button type="submit" className="rv-boton rv-boton--primario" disabled={!codigo.trim() || ocupado}>
            {ocupado ? 'Registrando…' : 'Registrar'}
          </button>
        </form>
        {modoDemo && <p className="pc-demo-nota">Demo: probá con el código {CODIGO_DEMO}.</p>}
        <div aria-live="polite">
          {resultado?.ok && (
            <div className="pc-llegada" role="status">
              <strong>¡Llegó {resultado.ok.playerName}!</strong>
              <span>{resultado.ok.courtName} · {hora(resultado.ok.startAt, zona)}</span>
            </div>
          )}
          {resultado?.error && <ErrorDelPanel error={resultado.error} />}
        </div>
      </section>
    </div>
  );
}

/** Cámara trasera + BarcodeDetector. Se apaga sola al leer un código o al cerrar. */
function Escaner({ onLeido, onCerrar }) {
  const video = useRef(null);
  const leido = useRef(onLeido);
  leido.current = onLeido;
  const [error, setError] = useState(null);
  useEffect(() => {
    let flujo = null;
    let vivo = true;
    let timer = null;
    const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
    const buscar = async () => {
      if (!vivo) return;
      try {
        const [hallado] = await detector.detect(video.current);
        if (hallado?.rawValue) { leido.current(hallado.rawValue); return; }
      } catch (e) { /* cuadro todavía vacío: se reintenta */ }
      timer = setTimeout(buscar, 250);
    };
    navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false })
      .then((s) => {
        flujo = s;
        if (!vivo) { s.getTracks().forEach((t) => t.stop()); return; }
        video.current.srcObject = s;
        video.current.play().catch(() => {});
        buscar();
      })
      .catch(() => setError('No pudimos abrir la cámara. Revisá el permiso o tipeá el código corto.'));
    return () => {
      vivo = false;
      clearTimeout(timer);
      flujo?.getTracks().forEach((t) => t.stop());
    };
  }, []);
  return (
    <div className="pc-escaner">
      {error ? <p className="rv-aviso">{error}</p> : <video ref={video} muted playsInline aria-label="Cámara para leer el QR" />}
      <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" onClick={onCerrar}>Cerrar cámara</button>
    </div>
  );
}
