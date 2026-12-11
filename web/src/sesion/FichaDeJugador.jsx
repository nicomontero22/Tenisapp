// Fase 1 · Tu ficha. Nombre, teléfono y nivel de juego, guardados en PUT /api/me.
// El nivel se elige sobre una cancha: la pelota pica en la franja que elegís.
// Sirve para el primer ingreso y para editar después (modo "editar").
import React, { useState } from 'react';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import { useAuth } from '../context/AuthContext';
import { NIVELES, TELEFONO_VALIDO } from './apiPerfil';
import './sesion.css';

const resorte = { type: 'spring', stiffness: 420, damping: 26 };

function SelectorDeNivel({ valor, onChange, quieto }) {
  const elegir = (i) => onChange(NIVELES[i].valor);
  const actual = NIVELES.findIndex((n) => n.valor === valor);
  const teclas = (e, i) => {
    if (e.key === 'ArrowRight' || e.key === 'ArrowDown') { e.preventDefault(); elegir(Math.min(i + 1, 3)); }
    if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') { e.preventDefault(); elegir(Math.max(i - 1, 0)); }
  };
  return (
    <div className="ss-nivel">
      <div className="ss-mini-cancha" role="radiogroup" aria-label="Nivel de juego">
        <span className="ss-mini-red" aria-hidden="true" />
        {NIVELES.map((n, i) => {
          const activo = n.valor === valor;
          return (
            <button
              key={n.valor}
              type="button"
              role="radio"
              aria-checked={activo}
              tabIndex={activo || (actual === -1 && i === 0) ? 0 : -1}
              className={`ss-franja${activo ? ' activa' : ''}`}
              onClick={() => elegir(i)}
              onKeyDown={(e) => teclas(e, i)}
            >
              {activo && (
                <motion.span
                  className="ss-pelota"
                  layoutId="ss-pelota"
                  transition={quieto ? { duration: 0 } : resorte}
                  aria-hidden="true"
                >
                  {!quieto && (
                    <motion.span
                      className="ss-pique"
                      initial={{ scale: 0.4, opacity: 0.9 }}
                      animate={{ scale: 2.6, opacity: 0 }}
                      transition={{ duration: 0.6 }}
                    />
                  )}
                </motion.span>
              )}
              <span className="ss-franja-n">{String(i + 1).padStart(2, '0')}</span>
              <span className="ss-franja-nombre">{n.nombre}</span>
            </button>
          );
        })}
      </div>
      <div className="ss-nivel-texto" aria-live="polite">
        <AnimatePresence mode="wait" initial={false}>
          <motion.p
            key={valor || 'nada'}
            initial={quieto ? false : { opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            exit={quieto ? undefined : { opacity: 0, y: -6 }}
            transition={{ duration: 0.18 }}
          >
            {actual >= 0
              ? <><strong>{NIVELES[actual].linea}.</strong> {NIVELES[actual].golpe}.</>
              : 'Tocá la franja que más se parece a tu juego. Lo podés cambiar cuando quieras.'}
          </motion.p>
        </AnimatePresence>
      </div>
    </div>
  );
}

export default function FichaDeJugador({ modo = 'primera', onListo }) {
  const { user, completeProfile, logout } = useAuth();
  const quieto = useReducedMotion();
  const [nombre, setNombre] = useState(user?.name || '');
  const [telefono, setTelefono] = useState(user?.profile?.phone || '');
  const [nivel, setNivel] = useState(user?.profile?.skillLevel || null);
  const [tocado, setTocado] = useState({});
  const [guardando, setGuardando] = useState(false);
  const [error, setError] = useState(null);

  const telefonoLimpio = telefono.trim();
  const errores = {
    nombre: !nombre.trim() ? 'Poné cómo te llaman.' : nombre.trim().length > 120 ? 'Muy largo.' : null,
    telefono: !TELEFONO_VALIDO.test(telefonoLimpio) ? 'Entre 8 y 20 números; puede empezar con +.' : null,
  };
  const valido = !errores.nombre && !errores.telefono && nivel;
  const primerNombre = (user?.name || '').split(' ')[0];

  const enviar = async (e) => {
    e.preventDefault();
    setTocado({ nombre: true, telefono: true });
    if (!valido) return;
    setGuardando(true);
    setError(null);
    const r = await completeProfile({ name: nombre.trim(), phone: telefonoLimpio, skillLevel: nivel });
    setGuardando(false);
    if (!r.success) setError(r.error);
    else if (onListo) onListo();
  };

  return (
    <main className={`ss-papel${modo === 'editar' ? ' ss-papel-hoja' : ''}`}>
      <motion.form
        className="ss-ficha"
        onSubmit={enviar}
        noValidate
        initial={quieto ? false : { opacity: 0, y: 18 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ type: 'spring', stiffness: 170, damping: 22 }}
      >
        <header className="ss-ficha-cabeza">
          <div className="ss-avatar">
            {user?.avatar ? <img src={user.avatar} alt="" referrerPolicy="no-referrer" /> : <span>{(nombre || 'J').charAt(0).toUpperCase()}</span>}
          </div>
          <div>
            <p className="ss-sobre">{modo === 'editar' ? 'Tu ficha' : 'Último paso'}</p>
            <h1 className="ss-ficha-titulo">
              {modo === 'editar' ? 'Ajustá tu ficha' : <>Hola{primerNombre ? `, ${primerNombre}` : ''}.<br />Armemos tu ficha.</>}
            </h1>
          </div>
        </header>

        <label className="ss-campo">
          <span>Cómo te llaman en la cancha</span>
          <input
            value={nombre} onChange={(e) => setNombre(e.target.value)} onBlur={() => setTocado((t) => ({ ...t, nombre: true }))}
            autoComplete="name" maxLength={120} aria-invalid={Boolean(tocado.nombre && errores.nombre)}
          />
          {tocado.nombre && errores.nombre && <em>{errores.nombre}</em>}
        </label>

        <label className="ss-campo">
          <span>Tu celular</span>
          <input
            value={telefono} onChange={(e) => setTelefono(e.target.value)} onBlur={() => setTocado((t) => ({ ...t, telefono: true }))}
            inputMode="tel" autoComplete="tel" placeholder="+54 9 11 5555 5555" maxLength={20}
            aria-invalid={Boolean(tocado.telefono && errores.telefono)}
          />
          {tocado.telefono && errores.telefono
            ? <em>{errores.telefono}</em>
            : <small>El club lo usa solo si cambia algo de tu turno.</small>}
        </label>

        <fieldset className="ss-campo ss-sin-borde">
          <legend>Tu nivel de juego</legend>
          <SelectorDeNivel valor={nivel} onChange={setNivel} quieto={quieto} />
        </fieldset>

        {error && <p className="ss-error" role="alert">{error}</p>}

        <div className="ss-acciones">
          <motion.button type="submit" className="ss-saque" disabled={guardando} whileTap={{ scale: 0.97 }} aria-disabled={!valido}>
            {guardando ? 'Guardando…' : modo === 'editar' ? 'Guardar' : 'Saltar a la cancha'}
          </motion.button>
          {modo === 'editar'
            ? <button type="button" className="ss-link" onClick={onListo}>Cancelar</button>
            : <button type="button" className="ss-link" onClick={logout}>Entrar con otra cuenta</button>}
        </div>
      </motion.form>
    </main>
  );
}
