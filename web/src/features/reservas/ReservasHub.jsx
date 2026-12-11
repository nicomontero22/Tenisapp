import React, { useEffect, useState } from 'react';
import { AnimatePresence, LayoutGroup, motion } from 'framer-motion';
import { api, modoDemo } from './api';
import GrillaDeTurnos from './GrillaDeTurnos';
import HoldSheet, { resorte } from './HoldSheet';
import ListaDeEspera from './ListaDeEspera';
import MisReservas from './MisReservas';
import { useEsperasEnVivo } from './enVivo';
import PantallaDePago from '../pagos/PantallaDePago';
import { alCambiarRuta, irA, rutaDePago } from '../pagos/navegacion';
import CentroDeAvisos from '../avisos/CentroDeAvisos';
import './reservas.css';

const PESTANAS = [
  { id: 'reservar', texto: 'Reservar' },
  { id: 'mis', texto: 'Mis reservas' },
  { id: 'espera', texto: 'En espera' },
];

/** Pestaña pedida por la URL: los avisos (y sus push) llevan a /?ver=mis o /?ver=espera. */
function pestanaDeLaUrl() {
  if (typeof window === 'undefined') return null;
  const ver = new URLSearchParams(window.location.search).get('ver');
  return PESTANAS.some((p) => p.id === ver) ? ver : null;
}

/** Fases 3, 4 y 5: reservar con HOLD, pagar (entero o a medias), mis reservas, lista de espera y avisos. */
export default function ReservasHub() {
  const [pestana, setPestana] = useState(() => pestanaDeLaUrl() || 'reservar');
  const [hoja, setHoja] = useState({ abierta: false });
  const [aviso, setAviso] = useState(null);
  const [version, setVersion] = useState(0);
  const { esperas, error: errorEsperas, recargar } = useEsperasEnVivo();
  const ofertas = (esperas || []).filter((e) => e.status === 'OFFERED');
  // Una oferta nueva de la lista de espera ya no se anuncia acá: llega como aviso (Fase 5), con su
  // push y su lugar en la bandeja.

  // Al ir al checkout (o volver de él) la hoja del turno se cierra: manda la pantalla de pago.
  useEffect(() => alCambiarRuta(() => {
    if (rutaDePago()) setHoja({ abierta: false });
    const ver = pestanaDeLaUrl();
    if (ver) setPestana(ver);
  }), []);

  /** Abrir el link de un aviso: una pestaña de acá o una pantalla de pago. */
  const irAlAviso = (link) => {
    const destino = new URL(link, window.location.origin);
    const ver = destino.pathname === '/' && destino.searchParams.get('ver');
    if (ver && PESTANAS.some((p) => p.id === ver)) {
      window.history.replaceState({}, '', '/');
      setHoja({ abierta: false });
      if (ver !== 'reservar') recargar();
      setVersion((v) => v + 1);
      setPestana(ver);
    } else {
      irA(destino.pathname + destino.search);
    }
  };

  useEffect(() => {
    if (!aviso) return undefined;
    const t = setTimeout(() => setAviso(null), 6000);
    return () => clearTimeout(t);
  }, [aviso]);

  const esperar = async (pedido, refrescarGrilla) => {
    try {
      const e = await api.anotarse(pedido.courtId, pedido.slot.startAt, pedido.slot.durationMinutes);
      await recargar();
      refrescarGrilla?.();
      setAviso({
        tono: 'ok',
        texto: e.position === 1 ? 'Te anotaste: sos el próximo en la fila.' : `Te anotaste: sos el #${e.position} en la fila.`,
        accion: 'Ver la fila', onAccion: () => setPestana('espera'),
      });
    } catch (err) {
      setAviso({ tono: 'error', texto: err.message });
    }
  };

  const cerrarHoja = (siguiente) => {
    setHoja({ abierta: false });
    setVersion((v) => v + 1);
    if (siguiente === 'espera') {
      recargar();
      setPestana('espera');
    }
  };

  return (
    <div className="rv-raiz">
      <header className="rv-encabezado">
        <svg className="rv-encabezado__arte" viewBox="0 0 400 160" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
          <path d="M-20 140 L 120 20 L 420 20 L 420 140 Z" />
          <path d="M60 140 L 170 40 H 420" />
          <path d="M140 90 H 420" />
          <circle cx="352" cy="40" r="11" className="rv-encabezado__pelota" />
        </svg>
        <div className="rv-encabezado__texto">
          <p className="rv-sobretitulo">Tu próximo partido</p>
          <h1>Reservá en <em>segundos</em>.<br />Jugá sin vueltas.</h1>
        </div>
        <CentroDeAvisos onIr={irAlAviso} />
        {modoDemo && <span className="rv-demo" title="Sin REACT_APP_API_URL: datos de prueba en memoria">modo demo</span>}
      </header>

      <LayoutGroup id="rv-pestanas">
        <nav className="rv-pestanas" role="tablist" aria-label="Reservas">
          {PESTANAS.map((p) => (
            <button key={p.id} type="button" role="tab" aria-selected={pestana === p.id}
              className={`rv-pestana ${pestana === p.id ? 'is-activa' : ''}`} onClick={() => setPestana(p.id)}>
              {pestana === p.id && <motion.span layoutId="rv-pestana-pastilla" className="rv-pestana__pastilla" transition={resorte} />}
              <span className="rv-pestana__texto">{p.texto}</span>
              {p.id === 'espera' && ofertas.length > 0 && (
                <motion.span className="rv-insignia" initial={{ scale: 0 }} animate={{ scale: 1 }} aria-label={`${ofertas.length} turno liberado`}>
                  {ofertas.length}
                </motion.span>
              )}
            </button>
          ))}
        </nav>
      </LayoutGroup>

      <AnimatePresence mode="wait">
        <motion.main key={pestana} className="rv-contenido"
          initial={{ opacity: 0, y: 14 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -10 }}
          transition={{ duration: 0.22 }}>
          {pestana === 'reservar' && (
            <GrillaDeTurnos version={version}
              onElegir={(pedido) => setHoja({ abierta: true, pedido })}
              onEsperar={esperar}
            />
          )}
          {pestana === 'mis' && (
            <MisReservas version={version}
              onAbrir={(r) => setHoja({ abierta: true, reservaInicial: r })}
              onIrAReservar={() => setPestana('reservar')} />
          )}
          {pestana === 'espera' && (
            <ListaDeEspera esperas={esperas} error={errorEsperas} recargar={recargar}
              onAceptada={(r) => setHoja({ abierta: true, reservaInicial: r })}
              onIrAReservar={() => setPestana('reservar')} />
          )}
        </motion.main>
      </AnimatePresence>

      <PantallaDePago onTermino={() => setVersion((v) => v + 1)} />

      <HoldSheet abierta={hoja.abierta} pedido={hoja.pedido} reservaInicial={hoja.reservaInicial}
        onCerrar={cerrarHoja} />

      <AnimatePresence>
        {aviso && !hoja.abierta && (
          <motion.div className={`rv-tostada rv-tostada--${aviso.tono}`} role="status"
            initial={{ y: 40, opacity: 0, x: '-50%' }} animate={{ y: 0, opacity: 1, x: '-50%' }} exit={{ y: 40, opacity: 0, x: '-50%' }}
            transition={resorte}>
            <span>{aviso.texto}</span>
            {aviso.accion && (
              <button type="button" onClick={() => { aviso.onAccion(); setAviso(null); }}>{aviso.accion}</button>
            )}
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
