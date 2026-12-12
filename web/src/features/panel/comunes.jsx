import React, { createContext, useContext, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { resorte } from '../reservas/HoldSheet';
import { useAuthOpcional } from '../../context/AuthContext';
import ActivarDobleVerificacion from '../../sesion/ActivarDobleVerificacion';

/** Hoja que sube desde abajo (en pantallas anchas queda centrada). */
export function Hoja({ abierta, titulo, onCerrar, children }) {
  return (
    <AnimatePresence>
      {abierta && (
        <motion.div key="pc-velo" className="rv-velo" initial={{ opacity: 0 }} animate={{ opacity: 1 }}
          exit={{ opacity: 0, pointerEvents: 'none' }} onClick={onCerrar}>
          <motion.section className="rv-hoja pc-hoja" role="dialog" aria-modal="true" aria-label={titulo}
            initial={{ y: '100%' }} animate={{ y: 0 }} exit={{ y: '100%' }} transition={resorte}
            onClick={(e) => e.stopPropagation()}>
            <div className="rv-hoja__asa" aria-hidden="true" />
            <div className="rv-hoja__cuerpo">
              <h2 className="rv-hoja__titulo">{titulo}</h2>
              {children}
            </div>
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

/** Cómo cerrar sesión desde cualquier pantalla del panel (lo da quien monta el panel). */
export const SalirContext = createContext(null);

/** El backend pide el segundo factor de Firebase para todo el panel. */
export function AvisoDobleVerificacion() {
  const salir = useContext(SalirContext);
  const auth = useAuthOpcional();
  const [activando, setActivando] = useState(false);
  const puedeActivar = Boolean(auth && !auth.modoPrueba);
  if (activando && puedeActivar) {
    return (
      <div className="pc-candado" role="region" aria-label="Activar la verificación en dos pasos">
        <p className="rv-sobretitulo">Verificación en dos pasos</p>
        <h2>Activala en dos minutos</h2>
        <ActivarDobleVerificacion auth={auth} onCancelar={() => setActivando(false)} />
      </div>
    );
  }
  return (
    <div className="pc-candado" role="alert">
      <p className="rv-sobretitulo">Verificación en dos pasos</p>
      <h2>Falta tu segundo paso para entrar al panel</h2>
      <p>
        El panel maneja cobros y reservas del club, así que pide verificación en dos pasos. Si ya la tenés, salí
        y volvé a entrar con el código de tu app de autenticación.
      </p>
      {puedeActivar
        ? <button type="button" className="rv-boton rv-boton--primario pc-candado__salir" onClick={() => setActivando(true)}>Activarla ahora</button>
        : <p className="pc-candado__nota">En modo prueba no hay segundo paso: entrá con Firebase configurado para activarlo.</p>}
      {salir && <button type="button" className="rv-boton pc-candado__salir" onClick={salir}>Salir y volver a entrar</button>}
    </div>
  );
}

/** Un error del panel: el de doble verificación tiene su pantalla; el resto, el mensaje del backend. */
export function ErrorDelPanel({ error, onReintentar }) {
  if (!error) return null;
  if (error.codigo === 'DOBLE_VERIFICACION_REQUERIDA') return <AvisoDobleVerificacion />;
  return (
    <div className="rv-aviso" role="alert">
      <p>{error.message}</p>
      {onReintentar && <button type="button" className="rv-boton rv-boton--chico" onClick={onReintentar}>Reintentar</button>}
    </div>
  );
}

/** YYYY-MM-DD más n días (las fechas viajan sin hora). */
export function sumarDias(fecha, n) {
  const d = new Date(`${fecha}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

/**
 * Instante UTC de una hora local del club en una fecha. Se calcula con la zona del club, no con
 * la del dispositivo (el encargado puede tener el teléfono en otra zona).
 */
export function instanteLocal(fecha, horaMinutos, zona) {
  const [y, m, d] = fecha.split('-').map(Number);
  const [h, mi] = horaMinutos.split(':').map(Number);
  const supuesto = Date.UTC(y, m - 1, d, h, mi);
  const partes = new Intl.DateTimeFormat('en-US', {
    timeZone: zona, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
  }).formatToParts(new Date(supuesto));
  const v = (t) => Number(partes.find((p) => p.type === t).value);
  const comoLocal = Date.UTC(v('year'), v('month') - 1, v('day'), v('hour'), v('minute'));
  return new Date(supuesto - (comoLocal - supuesto)).toISOString();
}
