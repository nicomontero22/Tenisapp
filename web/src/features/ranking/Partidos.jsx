import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { resorte } from '../reservas/HoldSheet';
import { diaLargo, hora, mesCorto, numeroDia } from '../reservas/formato';
import Vacio from '../reservas/Vacio';
import { apiRanking } from './api';
import { diasParaCargar, estadoDePartido, marcadorDesdeMi, mensajeDeError, normalizarMarcador, textoCambio, validarCarga } from './logica';

/** Lo que te toca: confirmar lo que cargó el rival, cargar lo que jugaste, y tu historial. */
export default function Partidos({ datos, error, recargar, onCambio }) {
  const [cargando, setCargando] = useState(null);

  if (error && !datos) {
    return <Vacio titulo="No pudimos traer tus partidos" texto={error.message} accion="Reintentar" onAccion={recargar} />;
  }
  if (!datos) return <div className="rv-cargando" aria-busy="true">Cargando tus partidos…</div>;

  const aConfirmar = datos.partidos.filter((p) => p.waitingForMe);
  const historial = datos.partidos.filter((p) => !p.waitingForMe);

  if (aConfirmar.length === 0 && datos.pendientes.length === 0 && historial.length === 0) {
    return <Vacio titulo="Todavía sin partidos" texto="Después de jugar un turno, cargás el resultado acá y tu rival lo confirma." />;
  }

  return (
    <div className="rk-partidos">
      {aConfirmar.length > 0 && (
        <section aria-labelledby="rk-t-confirmar">
          <h2 id="rk-t-confirmar" className="rk-titulo">Te toca confirmar</h2>
          <ul className="rk-lista">
            {aConfirmar.map((p) => <li key={p.id}><AConfirmar partido={p} onCambio={onCambio} /></li>)}
          </ul>
        </section>
      )}

      {datos.pendientes.length > 0 && (
        <section aria-labelledby="rk-t-cargar">
          <h2 id="rk-t-cargar" className="rk-titulo">¿Cómo te fue?</h2>
          <ul className="rk-lista">
            {datos.pendientes.map((r) => (
              <li key={r.id}>
                <div className="rk-jugado">
                  <span className="rk-jugado__fecha">
                    <strong>{numeroDia(r.startAt, r.clubTimezone)}</strong>
                    <span>{mesCorto(r.startAt, r.clubTimezone)}</span>
                  </span>
                  <span className="rk-jugado__que">
                    <strong>{r.clubName}</strong>
                    <span>{r.courtName} · {hora(r.startAt, r.clubTimezone)}</span>
                    <span className="rk-jugado__plazo">{textoPlazo(diasParaCargar(r))}</span>
                  </span>
                  <button type="button" className="rv-boton rv-boton--primario rv-boton--chico" onClick={() => setCargando(r)}>
                    Cargar resultado
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </section>
      )}

      {historial.length > 0 && (
        <section aria-labelledby="rk-t-historial">
          <h2 id="rk-t-historial" className="rk-titulo">Tus partidos</h2>
          <ul className="rk-lista rk-lista--apretada">
            {historial.map((p) => <li key={p.id}><FilaDePartido partido={p} /></li>)}
          </ul>
        </section>
      )}

      <CargarResultado reserva={cargando} onCerrar={() => setCargando(null)}
        onCargado={(p) => {
          setCargando(null);
          onCambio({ tono: 'ok', texto: `Listo. Cuando ${p.rivalName} lo confirme, se mueve el ranking.` });
        }} />
    </div>
  );
}

const textoPlazo = (dias) => (dias === 0 ? 'Último día para cargarlo' : `Te quedan ${dias} ${dias === 1 ? 'día' : 'días'} para cargarlo`);

function Marcador({ partido }) {
  return (
    <span className={`rk-marcador ${partido.won ? 'rk-marcador--gano' : 'rk-marcador--perdio'}`}>
      <b>{partido.won ? 'G' : 'P'}</b>
      {partido.score && <span>{marcadorDesdeMi(partido)}</span>}
    </span>
  );
}

function AConfirmar({ partido, onCambio }) {
  const [ocupado, setOcupado] = useState(null);
  const [error, setError] = useState(null);

  const resolver = async (accion) => {
    setOcupado(accion);
    setError(null);
    try {
      const p = accion === 'confirmar' ? await apiRanking.confirmar(partido.id) : await apiRanking.rechazar(partido.id);
      if (accion === 'rechazar') onCambio({ tono: 'ok', texto: `Rechazaste el resultado. ${partido.rivalName} puede cargarlo de nuevo.` });
      else if (p.ranked) onCambio({ tono: 'optico', texto: `Confirmado. Tu ELO: ${textoCambio(p.eloChange)}.` });
      else onCambio({ tono: 'ok', texto: 'Confirmado. Ya jugaron 2 partidos rankeados entre ustedes esta semana, así que este no mueve el ELO.' });
    } catch (e) {
      setError(e);
      setOcupado(null);
    }
  };

  return (
    <motion.article className="rk-confirmar" initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={resorte}>
      <p className="rk-confirmar__quien"><strong>{partido.rivalName}</strong> cargó el partido del {diaLargo(partido.playedAt).toLowerCase()}</p>
      <p className="rk-confirmar__resultado">
        Según tu rival, <strong>{partido.won ? 'ganaste' : 'perdiste'}</strong>{partido.score ? ` ${marcadorDesdeMi(partido)}` : ''}.
      </p>
      {error && <p className="rv-aviso" role="alert">{mensajeDeError(error)}</p>}
      <div className="rv-acciones">
        <button type="button" className="rv-boton rv-boton--fantasma" disabled={!!ocupado} onClick={() => resolver('rechazar')}>
          {ocupado === 'rechazar' ? 'Rechazando…' : 'No fue así'}
        </button>
        <button type="button" className="rv-boton rv-boton--primario" disabled={!!ocupado} onClick={() => resolver('confirmar')}>
          {ocupado === 'confirmar' ? 'Confirmando…' : 'Confirmar'}
        </button>
      </div>
    </motion.article>
  );
}

function FilaDePartido({ partido }) {
  const estado = estadoDePartido(partido);
  return (
    <div className="rk-fila">
      <Marcador partido={partido} />
      <span className="rk-fila__que">
        <strong>vs. {partido.rivalName}</strong>
        <span>{diaLargo(partido.playedAt)} · {partido.clubName}</span>
      </span>
      <span className="rk-fila__estado">
        <span className={`rv-estado rv-estado--${estado.tono}`}>{estado.texto}</span>
        {partido.status === 'CONFIRMED' && partido.ranked && (
          <span className={`rk-cambio ${partido.eloChange >= 0 ? 'rk-cambio--sube' : 'rk-cambio--baja'}`}>{textoCambio(partido.eloChange)}</span>
        )}
      </span>
    </div>
  );
}

/** Hoja para cargar el resultado de una reserva jugada. */
function CargarResultado({ reserva, onCerrar, onCargado }) {
  const [won, setWon] = useState(null);
  const [rivalEmail, setRivalEmail] = useState('');
  const [score, setScore] = useState('');
  const [problema, setProblema] = useState(null);
  const [ocupado, setOcupado] = useState(false);

  useEffect(() => {
    setWon(null);
    setRivalEmail('');
    setScore('');
    setProblema(null);
    setOcupado(false);
  }, [reserva]);

  const enviar = async (e) => {
    e.preventDefault();
    const datos = { won, rivalEmail, score };
    const malo = validarCarga(datos);
    if (malo) {
      setProblema(malo);
      return;
    }
    setOcupado(true);
    setProblema(null);
    try {
      onCargado(await apiRanking.cargarResultado(reserva.id, datos));
    } catch (err) {
      setProblema(mensajeDeError(err));
      setOcupado(false);
    }
  };

  return (
    <AnimatePresence>
      {reserva && (
        <motion.div key="rk-velo" className="rv-velo" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0, pointerEvents: 'none' }} onClick={onCerrar}>
          <motion.section className="rv-hoja" role="dialog" aria-modal="true" aria-label="Cargar el resultado"
            initial={{ y: '100%' }} animate={{ y: 0 }} exit={{ y: '100%' }} transition={resorte}
            onClick={(e) => e.stopPropagation()}>
            <div className="rv-hoja__asa" aria-hidden="true" />
            <form className="rv-hoja__cuerpo rk-form" onSubmit={enviar} noValidate>
              <p className="rv-sobretitulo">{reserva.clubName} · {reserva.courtName}</p>
              <h2 className="rv-hoja__titulo">¿Cómo te fue?</h2>
              <p className="rv-hoja__dia">{diaLargo(reserva.startAt, reserva.clubTimezone)}, {hora(reserva.startAt, reserva.clubTimezone)}</p>

              <div className="rk-resultado" role="radiogroup" aria-label="Resultado">
                {[[true, 'Gané'], [false, 'Perdí']].map(([valor, texto]) => (
                  <button key={texto} type="button" role="radio" aria-checked={won === valor}
                    className={`rk-resultado__opcion ${won === valor ? 'is-activa' : ''} ${valor ? 'rk-resultado__opcion--gano' : ''}`}
                    onClick={() => setWon(valor)}>
                    {texto}
                  </button>
                ))}
              </div>

              <label className="rk-campo">
                <span>Email de tu rival</span>
                <input type="email" inputMode="email" autoComplete="off" value={rivalEmail} maxLength={254}
                  onChange={(e) => setRivalEmail(e.target.value)} placeholder="rival@email.com" />
                <small>Si dividieron el pago, dejalo vacío: ya sabemos quién es.</small>
              </label>

              <label className="rk-campo">
                <span>Marcador (opcional)</span>
                <input type="text" inputMode="text" autoComplete="off" value={score} maxLength={64}
                  onChange={(e) => setScore(e.target.value)} onBlur={() => setScore(normalizarMarcador(score))} placeholder="6-4 3-6 10-8" />
                <small>Por sets, desde tu lado. El tie-break va entre paréntesis: 7-6(5).</small>
              </label>

              {problema && <p className="rv-aviso" role="alert">{problema}</p>}
              <p className="rv-nota">Tu rival lo confirma y recién ahí se mueve el ELO de los dos.</p>
              <div className="rv-acciones">
                <button type="button" className="rv-boton rv-boton--fantasma" onClick={onCerrar}>Cancelar</button>
                <button type="submit" className="rv-boton rv-boton--primario" disabled={ocupado}>{ocupado ? 'Enviando…' : 'Enviar resultado'}</button>
              </div>
            </form>
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
