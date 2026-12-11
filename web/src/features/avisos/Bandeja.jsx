import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import IconoAviso from './IconoAviso';
import { activarPush, estadoPush } from './push';
import { useAhora } from '../reservas/enVivo';
import { hora, mmss } from '../reservas/formato';

const ZONA = 'America/Argentina/Buenos_Aires';
const DIA = 86400000;
const resorte = { type: 'spring', stiffness: 380, damping: 34 };

function grupo(iso, ahora) {
  const fecha = (t) => new Intl.DateTimeFormat('en-CA', { timeZone: ZONA }).format(new Date(t));
  const dias = Math.round((Date.parse(`${fecha(ahora)}T00:00:00Z`) - Date.parse(`${fecha(Date.parse(iso))}T00:00:00Z`)) / DIA);
  if (dias <= 0) return 'Hoy';
  if (dias === 1) return 'Ayer';
  if (dias < 7) return 'Esta semana';
  return 'Antes';
}

function hace(iso, ahora) {
  const min = Math.max(0, Math.round((ahora - Date.parse(iso)) / 60000));
  if (min < 1) return 'recién';
  if (min < 60) return `hace ${min} min`;
  if (min < 24 * 60) return `a las ${hora(iso, ZONA)}`;
  return new Intl.DateTimeFormat('es-AR', { timeZone: ZONA, day: 'numeric', month: 'short' }).format(new Date(iso)).replace('.', '');
}

const ACCION = {
  WAITLIST_OFFER: 'Tomarlo',
  SPLIT_PAYMENT_REMINDER: 'Ver el pago',
};

function Tarjeta({ aviso, ahora, onIr }) {
  const vence = aviso.expiresAt ? Date.parse(aviso.expiresAt) : null;
  const viva = aviso.kind === 'WAITLIST_OFFER' && vence && vence > ahora;
  const fraccion = viva ? (vence - ahora) / (5 * 60 * 1000) : null;
  const vencida = aviso.expiresAt && vence <= ahora;
  return (
    <motion.li layout initial={{ opacity: 0, y: -12 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, x: 40 }} transition={resorte}
      className={`av-tarjeta av-tarjeta--${aviso.kind} ${aviso.readAt ? '' : 'is-nueva'} ${vencida ? 'is-vencida' : ''}`}>
      <button type="button" className="av-tarjeta__toque" onClick={() => onIr(aviso)}>
        <IconoAviso kind={aviso.kind} fraccion={fraccion} />
        <span className="av-tarjeta__texto">
          <span className="av-tarjeta__titulo">{aviso.title}</span>
          <span className="av-tarjeta__cuerpo">{aviso.body}</span>
          <span className="av-tarjeta__pie">
            <time dateTime={aviso.createdAt}>{hace(aviso.createdAt, ahora)}</time>
            {viva && <span className="av-tarjeta__plazo" aria-live="off">quedan {mmss(vence - ahora)}</span>}
            {vencida && <span>ya venció</span>}
          </span>
        </span>
        {ACCION[aviso.kind] && !vencida && <span className="av-tarjeta__accion">{ACCION[aviso.kind]}</span>}
        {!aviso.readAt && <span className="av-tarjeta__punto" aria-label="sin leer" />}
      </button>
    </motion.li>
  );
}

function ActivarPush() {
  const [estado, setEstado] = useState(estadoPush);
  const [ocupado, setOcupado] = useState(false);
  if (estado === 'activo' || estado === 'no-disponible') return null;
  const activar = async () => {
    setOcupado(true);
    try {
      setEstado(await activarPush());
    } catch (e) {
      setEstado('pedir');
    } finally {
      setOcupado(false);
    }
  };
  return (
    <div className="av-activar">
      <svg viewBox="0 0 64 40" aria-hidden="true" className="av-activar__arte">
        <path d="M2 38 L18 4 H62 V38 Z" />
        <path d="M18 4 L10 38 M40 4 V38" />
        <circle cx="50" cy="16" r="5" />
      </svg>
      <div>
        <p className="av-activar__titulo">Que la cancha te avise</p>
        <p className="av-activar__texto">
          {estado === 'denegado'
            ? 'Bloqueaste los avisos en este navegador. Podés habilitarlos desde el candado de la barra de direcciones.'
            : 'Confirmaciones, el recordatorio antes de jugar y, sobre todo, cuando se libera un turno que esperabas.'}
        </p>
      </div>
      {estado !== 'denegado' && (
        <button type="button" className="av-activar__boton" onClick={activar} disabled={ocupado}>
          {ocupado ? 'Activando…' : 'Activar avisos'}
        </button>
      )}
    </div>
  );
}

/** La bandeja: un tablero de cancha de noche que baja desde arriba. */
export default function Bandeja({ abierta, onCerrar, bandeja, onIr }) {
  const ahora = useAhora(1000, abierta);
  const cerrar = useRef(null);
  const { items, unread, cargando, error, marcarLeidos } = bandeja;

  useEffect(() => {
    if (!abierta) return undefined;
    cerrar.current?.focus();
    const tecla = (e) => e.key === 'Escape' && onCerrar();
    window.addEventListener('keydown', tecla);
    return () => window.removeEventListener('keydown', tecla);
  }, [abierta, onCerrar]);

  const grupos = [];
  for (const a of items) {
    const g = grupo(a.createdAt, ahora);
    if (!grupos.length || grupos[grupos.length - 1].nombre !== g) grupos.push({ nombre: g, avisos: [] });
    grupos[grupos.length - 1].avisos.push(a);
  }

  const ir = (aviso) => {
    if (!aviso.readAt) marcarLeidos([aviso.id]);
    onIr(aviso);
  };

  return (
    <AnimatePresence>
      {abierta && (
        <>
          <motion.div className="av-velo" onClick={onCerrar} initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} />
          <motion.section className="av-bandeja" role="dialog" aria-modal="true" aria-labelledby="av-bandeja-titulo"
            initial={{ y: '-105%' }} animate={{ y: 0 }} exit={{ y: '-105%' }} transition={resorte}>
            <header className="av-bandeja__tablero">
              <svg className="av-bandeja__lineas" viewBox="0 0 400 120" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
                <path d="M-10 118 L 90 10 H 410" />
                <path d="M200 10 V 118" />
                <path d="M40 64 H 410" />
              </svg>
              <div>
                <p className="av-bandeja__sobretitulo">Avisos</p>
                <h2 id="av-bandeja-titulo">
                  {unread > 0 ? <><span className="av-bandeja__numero">{unread}</span> sin leer</> : 'Todo al día'}
                </h2>
              </div>
              <div className="av-bandeja__acciones">
                {unread > 0 && (
                  <button type="button" className="av-bandeja__leer" onClick={() => marcarLeidos(null)}>Marcar todo leído</button>
                )}
                <button type="button" ref={cerrar} className="av-bandeja__cerrar" onClick={onCerrar} aria-label="Cerrar avisos">
                  <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6 L18 18 M18 6 L6 18" /></svg>
                </button>
              </div>
            </header>

            <div className="av-bandeja__cuerpo">
              <ActivarPush />
              {error && !items.length && <p className="av-bandeja__error">{error.message}</p>}
              {!cargando && !error && items.length === 0 && (
                <div className="av-vacio">
                  <svg viewBox="0 0 200 110" aria-hidden="true">
                    <path d="M10 104 L 60 14 H 190 V 104 Z" className="av-vacio__polvo" />
                    <path d="M60 14 L 35 104 M125 14 V 104 M47 59 H 190" className="av-vacio__cal" />
                    <circle cx="160" cy="36" r="6" className="av-vacio__pelota" />
                  </svg>
                  <p className="av-vacio__titulo">Silencio en la cancha</p>
                  <p>Cuando confirmes un turno o se libere uno que esperás, te avisamos acá.</p>
                </div>
              )}
              {grupos.map((g) => (
                <section key={g.nombre} className="av-grupo" aria-label={g.nombre}>
                  <h3 className="av-grupo__titulo">{g.nombre}</h3>
                  <ul className="av-lista">
                    <AnimatePresence initial={false}>
                      {g.avisos.map((a) => <Tarjeta key={a.id} aviso={a} ahora={ahora} onIr={ir} />)}
                    </AnimatePresence>
                  </ul>
                </section>
              ))}
            </div>
          </motion.section>
        </>
      )}
    </AnimatePresence>
  );
}
