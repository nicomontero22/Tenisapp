import React, { useCallback, useEffect, useState } from 'react';
import { diaLargo, fechaLocal, hora, mediodia, precio } from '../reservas/formato';
import { panelApi } from './api';
import { ErrorDelPanel, Hoja, instanteLocal, sumarDias } from './comunes';
import { MOTIVOS } from './textos';

/** Agenda del día por cancha: reservas (de la app y a mano) y bloqueos, con sus acciones. */
export default function Agenda({ club, zona, checkinPrendido, onCambio }) {
  const [fecha, setFecha] = useState(() => fechaLocal(0, zona));
  const [agenda, setAgenda] = useState(null);
  const [error, setError] = useState(null);
  const [hoja, setHoja] = useState(null); // { tipo: 'manual' | 'bloqueo' | 'reserva', cancha, reserva }

  const cargar = useCallback(() => panelApi.agenda(club.id, fecha)
    .then((a) => { setAgenda(a); setError(null); })
    .catch(setError), [club.id, fecha]);
  useEffect(() => { setAgenda(null); cargar(); }, [cargar]);
  useEffect(() => {
    const t = setInterval(cargar, 30000);
    return () => clearInterval(t);
  }, [cargar]);

  const listo = () => { setHoja(null); cargar(); onCambio?.(); };
  const zonaDelClub = agenda?.timezone || zona;

  return (
    <div className="pc-agenda">
      <div className="pc-dia" role="group" aria-label="Día de la agenda">
        <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" aria-label="Día anterior"
          onClick={() => setFecha(sumarDias(fecha, -1))}>‹</button>
        <div className="pc-dia__texto">
          <strong>{diaLargo(mediodia(fecha), zonaDelClub)}</strong>
          {fecha !== fechaLocal(0, zonaDelClub) && (
            <button type="button" className="pc-enlace" onClick={() => setFecha(fechaLocal(0, zonaDelClub))}>Volver a hoy</button>
          )}
        </div>
        <input type="date" className="pc-campo pc-dia__fecha" aria-label="Elegir día" value={fecha}
          onChange={(e) => e.target.value && setFecha(e.target.value)} />
        <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" aria-label="Día siguiente"
          onClick={() => setFecha(sumarDias(fecha, 1))}>›</button>
      </div>

      <ErrorDelPanel error={error} onReintentar={cargar} />
      {!agenda && !error && <div className="rv-cargando" aria-busy="true">Cargando la agenda…</div>}

      {agenda && (
        <div className="pc-canchas">
          {agenda.courts.map((c) => (
            <section key={c.courtId} className="pc-cancha" aria-label={c.courtName}>
              <header className="pc-cancha__cabeza">
                <h3>{c.courtName}</h3>
                <span>{c.bookings.length === 1 ? '1 reserva' : `${c.bookings.length} reservas`}</span>
              </header>
              <Linea cancha={c} zona={zonaDelClub} checkinPrendido={checkinPrendido}
                onReserva={(r) => setHoja({ tipo: 'reserva', cancha: c, reserva: r })}
                onQuitarBloqueo={async (b) => {
                  try { await panelApi.desbloquear(club.id, b.id); listo(); } catch (e) { setError(e); }
                }} />
              <div className="pc-cancha__acciones">
                <button type="button" className="rv-boton rv-boton--primario rv-boton--chico"
                  onClick={() => setHoja({ tipo: 'manual', cancha: c })}>Reservar a mano</button>
                <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico"
                  onClick={() => setHoja({ tipo: 'bloqueo', cancha: c })}>Bloquear</button>
              </div>
            </section>
          ))}
        </div>
      )}

      <Hoja abierta={hoja?.tipo === 'manual'} titulo={`Reserva a mano · ${hoja?.cancha?.courtName || ''}`} onCerrar={() => setHoja(null)}>
        {hoja?.tipo === 'manual' && <ReservaManual club={club} cancha={hoja.cancha} fecha={fecha} zona={zonaDelClub} onListo={listo} />}
      </Hoja>
      <Hoja abierta={hoja?.tipo === 'bloqueo'} titulo={`Bloquear · ${hoja?.cancha?.courtName || ''}`} onCerrar={() => setHoja(null)}>
        {hoja?.tipo === 'bloqueo' && <NuevoBloqueo club={club} cancha={hoja.cancha} fecha={fecha} zona={zonaDelClub} onListo={listo} />}
      </Hoja>
      <Hoja abierta={hoja?.tipo === 'reserva'} titulo="Reserva" onCerrar={() => setHoja(null)}>
        {hoja?.tipo === 'reserva' && <DetalleDeReserva reserva={hoja.reserva} cancha={hoja.cancha} zona={zonaDelClub}
          checkinPrendido={checkinPrendido} onCerrar={() => setHoja(null)} onListo={listo} />}
      </Hoja>
    </div>
  );
}

function Linea({ cancha, zona, checkinPrendido, onReserva, onQuitarBloqueo }) {
  const items = [
    ...cancha.bookings.map((r) => ({ tipo: 'reserva', inicio: r.startAt, r })),
    ...cancha.blocks.map((b) => ({ tipo: 'bloqueo', inicio: b.startsAt, b })),
  ].sort((x, y) => x.inicio.localeCompare(y.inicio));
  if (items.length === 0) return <p className="pc-libre">Libre todo el día.</p>;
  return (
    <ul className="pc-linea">
      {items.map((it) => (it.tipo === 'reserva' ? (
        <li key={it.r.id}>
          <button type="button" className={`pc-turno pc-turno--${it.r.source === 'MANUAL' ? 'manual' : 'app'}`} onClick={() => onReserva(it.r)}>
            <span className="pc-turno__hora">{hora(it.r.startAt, zona)}<small>{hora(it.r.endAt, zona)}</small></span>
            <span className="pc-turno__cuerpo">
              <strong>{it.r.holderName}</strong>
              <span>{it.r.source === 'MANUAL' ? 'Por teléfono' : 'Por la app'} · {pagoTexto(it.r)}</span>
              {checkinPrendido && it.r.source === 'APP' && (
                <span className="pc-turno__llegada">{it.r.checkedIn}/{it.r.players} llegaron</span>
              )}
            </span>
          </button>
        </li>
      ) : (
        <li key={it.b.id} className="pc-bloqueo">
          <span className="pc-turno__hora">{hora(it.b.startsAt, zona)}<small>{hora(it.b.endsAt, zona)}</small></span>
          <span className="pc-turno__cuerpo">
            <strong>{MOTIVOS[it.b.reason] || it.b.reason}</strong>
            {it.b.note && <span>{it.b.note}</span>}
          </span>
          <button type="button" className="rv-boton rv-boton--fantasma rv-boton--chico" onClick={() => onQuitarBloqueo(it.b)}>Quitar</button>
        </li>
      )))}
    </ul>
  );
}

function pagoTexto(r) {
  const pagado = Number(r.paid);
  if (pagado >= Number(r.price)) return `Pagó ${precio(r.price)}`;
  if (pagado > 0) return `Pagó ${precio(pagado)} de ${precio(r.price)}`;
  return `Paga ${precio(r.price)} en el club`;
}

function DetalleDeReserva({ reserva, cancha, zona, checkinPrendido, onCerrar, onListo }) {
  const [confirmar, setConfirmar] = useState(false);
  const [ocupado, setOcupado] = useState(false);
  const [error, setError] = useState(null);
  const cancelar = async () => {
    setOcupado(true);
    try {
      await panelApi.cancelar(reserva.id);
      onListo();
    } catch (e) {
      setError(e);
      setOcupado(false);
    }
  };
  return (
    <>
      <p className="rv-hoja__dia">{cancha.courtName} · {hora(reserva.startAt, zona)} a {hora(reserva.endAt, zona)}</p>
      <dl className="rv-datos">
        <div><dt>Quién</dt><dd>{reserva.holderName}</dd></div>
        <div><dt>Cómo</dt><dd>{reserva.source === 'MANUAL' ? 'Por teléfono' : 'Por la app'}</dd></div>
        <div><dt>Precio</dt><dd className="rv-datos__precio">{precio(reserva.price)}</dd></div>
        <div><dt>Pagado online</dt><dd>{precio(reserva.paid)}</dd></div>
        {reserva.customerPhone && (
          <div><dt>Teléfono</dt><dd><a href={`tel:${reserva.customerPhone.replace(/\s/g, '')}`}>{reserva.customerPhone}</a></dd></div>
        )}
        {checkinPrendido && reserva.source === 'APP' && (
          <div><dt>Llegaron</dt><dd>{reserva.checkedIn} de {reserva.players}</dd></div>
        )}
      </dl>
      <ErrorDelPanel error={error} />
      {!confirmar ? (
        <div className="rv-acciones">
          <button type="button" className="rv-boton rv-boton--fantasma" onClick={onCerrar}>Cerrar</button>
          <button type="button" className="rv-boton rv-boton--peligro" onClick={() => setConfirmar(true)}>Cancelar reserva</button>
        </div>
      ) : (
        <>
          <p className="rv-nota rv-nota--full">
            {reserva.source === 'MANUAL'
              ? 'Se libera el turno. Avisale a quien llamó.'
              : 'Se libera el turno para que otro lo pueda reservar. Avisale al jugador si hace falta.'}
          </p>
          <div className="rv-acciones">
            <button type="button" className="rv-boton rv-boton--fantasma" onClick={() => setConfirmar(false)}>Mejor no</button>
            <button type="button" className="rv-boton rv-boton--peligro" disabled={ocupado} onClick={cancelar}>
              {ocupado ? 'Cancelando…' : 'Sí, cancelar'}
            </button>
          </div>
        </>
      )}
    </>
  );
}

function ReservaManual({ club, cancha, fecha, zona, onListo }) {
  const [turnos, setTurnos] = useState(null);
  const [elegido, setElegido] = useState(null);
  const [nombre, setNombre] = useState('');
  const [telefono, setTelefono] = useState('');
  const [error, setError] = useState(null);
  const [ocupado, setOcupado] = useState(false);

  useEffect(() => {
    panelApi.turnos(cancha.courtId, fecha).then((d) => setTurnos(d.slots)).catch(setError);
  }, [cancha.courtId, fecha]);

  const libres = (turnos || []).filter((t) => t.status === 'FREE');
  const guardar = async (e) => {
    e.preventDefault();
    setOcupado(true);
    setError(null);
    try {
      await panelApi.reservaManual(club.id, {
        courtId: cancha.courtId, startAt: elegido.startAt, durationMinutes: elegido.durationMinutes,
        customerName: nombre.trim(), customerPhone: telefono.trim() || null,
      });
      onListo();
    } catch (err) {
      setError(err);
      setOcupado(false);
    }
  };

  return (
    <form className="pc-form" onSubmit={guardar}>
      <p className="rv-hoja__dia">{diaLargo(mediodia(fecha), zona)}</p>
      {!turnos && !error && <p className="rv-cargando" aria-busy="true">Buscando turnos libres…</p>}
      {turnos && libres.length === 0 && <p className="rv-nota">No quedan turnos libres en esta cancha para este día.</p>}
      {libres.length > 0 && (
        <fieldset className="pc-turnos">
          <legend>Turno</legend>
          {libres.map((t) => (
            <label key={`${t.startAt}-${t.durationMinutes}`} className={`pc-opcion ${elegido === t ? 'is-elegida' : ''}`}>
              <input type="radio" name="turno" checked={elegido === t} onChange={() => setElegido(t)} />
              <span>{hora(t.startAt, zona)}</span>
              <small>{t.durationMinutes} min · {precio(t.price)}</small>
            </label>
          ))}
        </fieldset>
      )}
      <label className="pc-etiqueta">Nombre de quien reserva
        <input className="pc-campo" value={nombre} maxLength={120} onChange={(e) => setNombre(e.target.value)} required />
      </label>
      <label className="pc-etiqueta">Teléfono (opcional)
        <input className="pc-campo" type="tel" inputMode="tel" value={telefono} maxLength={20} onChange={(e) => setTelefono(e.target.value)} />
      </label>
      <ErrorDelPanel error={error} />
      <div className="rv-acciones">
        <button type="submit" className="rv-boton rv-boton--primario" disabled={!elegido || !nombre.trim() || ocupado}>
          {ocupado ? 'Guardando…' : 'Guardar reserva'}
        </button>
      </div>
    </form>
  );
}

function NuevoBloqueo({ club, cancha, fecha, zona, onListo }) {
  const [desde, setDesde] = useState('08:00');
  const [hasta, setHasta] = useState('10:00');
  const [motivo, setMotivo] = useState('MAINTENANCE');
  const [nota, setNota] = useState('');
  const [error, setError] = useState(null);
  const [ocupado, setOcupado] = useState(false);

  const guardar = async (e) => {
    e.preventDefault();
    setOcupado(true);
    setError(null);
    try {
      // "Hasta 00:00" es la medianoche del final del día.
      const fin = hasta === '00:00' ? instanteLocal(sumarDias(fecha, 1), '00:00', zona) : instanteLocal(fecha, hasta, zona);
      await panelApi.bloquear(club.id, {
        courtId: cancha.courtId, startsAt: instanteLocal(fecha, desde, zona), endsAt: fin, reason: motivo, note: nota.trim() || null,
      });
      onListo();
    } catch (err) {
      setError(err);
      setOcupado(false);
    }
  };

  return (
    <form className="pc-form" onSubmit={guardar}>
      <p className="rv-hoja__dia">{diaLargo(mediodia(fecha), zona)}</p>
      <div className="pc-fila">
        <label className="pc-etiqueta">Desde
          <input className="pc-campo" type="time" step="1800" value={desde} onChange={(e) => setDesde(e.target.value)} required />
        </label>
        <label className="pc-etiqueta">Hasta
          <input className="pc-campo" type="time" step="1800" value={hasta} onChange={(e) => setHasta(e.target.value)} required />
        </label>
      </div>
      <label className="pc-etiqueta">Motivo
        <select className="pc-campo" value={motivo} onChange={(e) => setMotivo(e.target.value)}>
          {Object.entries(MOTIVOS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </label>
      <label className="pc-etiqueta">Nota (opcional)
        <input className="pc-campo" value={nota} maxLength={200} onChange={(e) => setNota(e.target.value)} />
      </label>
      <p className="rv-nota">Si en ese horario hay reservas, no se puede bloquear: primero hay que cancelarlas.</p>
      <ErrorDelPanel error={error} />
      <div className="rv-acciones">
        <button type="submit" className="rv-boton rv-boton--primario" disabled={ocupado}>{ocupado ? 'Bloqueando…' : 'Bloquear'}</button>
      </div>
    </form>
  );
}
