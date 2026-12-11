// Fase 1 · Entrar. Una cancha de polvo de ladrillo de noche: al tocar "Seguir con Google" se
// prenden los reflectores uno por uno y la pelota empieza a pelotear. Solo Google, sin contraseñas.
import React, { useState } from 'react';
import { motion, useReducedMotion } from 'framer-motion';
import { useAuth } from '../../context/AuthContext';
import CodigoDeSegundoPaso from '../../sesion/CodigoDeSegundoPaso';
import '../../sesion/sesion.css';

const LogoGoogle = () => (
  <svg viewBox="0 0 48 48" width="22" height="22" aria-hidden="true">
    <path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z" />
    <path fill="#FF3D00" d="M6.3 14.7l6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z" />
    <path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z" />
    <path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z" />
  </svg>
);

/** Cancha vista desde la tribuna, con cuatro reflectores. `luz` va de 0 (apagada) a 1. */
function CanchaDeNoche({ luz, quieto }) {
  const reflectores = [
    { x: 40, y: 70, d: 0, a: [170, 300], b: [380, 300] }, { x: 360, y: 70, d: 0.15, a: [20, 300], b: [230, 300] },
    { x: 6, y: 250, d: 0.3, a: [200, 92], b: [290, 300] }, { x: 394, y: 250, d: 0.45, a: [110, 300], b: [200, 92] },
  ];
  return (
    <svg className="ss-cancha" viewBox="0 0 400 320" aria-hidden="true" preserveAspectRatio="xMidYMax meet">
      <defs>
        <linearGradient id="ss-ladrillo" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#7a3a22" />
          <stop offset="1" stopColor="#c4572f" />
        </linearGradient>
        <radialGradient id="ss-cono" cx="0.5" cy="0" r="1">
          <stop offset="0" stopColor="#fff6d6" stopOpacity="0.75" />
          <stop offset="1" stopColor="#fff6d6" stopOpacity="0" />
        </radialGradient>
        <filter id="ss-grano">
          <feTurbulence type="fractalNoise" baseFrequency="1.4" numOctaves="2" seed="7" />
          <feColorMatrix values="0 0 0 0 0.95  0 0 0 0 0.6  0 0 0 0 0.45  0 0 0 0.22 0" />
          <feComposite in2="SourceGraphic" operator="in" />
        </filter>
      </defs>

      {/* Polvo de ladrillo en perspectiva */}
      <motion.g animate={{ opacity: 0.35 + luz * 0.65 }} transition={{ duration: 0.8 }}>
        <polygon points="110,92 290,92 380,310 20,310" fill="url(#ss-ladrillo)" />
        <polygon points="110,92 290,92 380,310 20,310" filter="url(#ss-grano)" />
        <g stroke="#f7efe2" strokeWidth="2.2" fill="none" strokeLinejoin="round" opacity="0.92">
          <polygon points="122,100 278,100 360,300 40,300" />
          <line x1="142" y1="100" x2="88" y2="300" />
          <line x1="258" y1="100" x2="312" y2="300" />
          <line x1="132" y1="148" x2="268" y2="148" />
          <line x1="104" y1="236" x2="296" y2="236" />
          <line x1="200" y1="148" x2="200" y2="236" />
        </g>
        {/* Red */}
        <g>
          <line x1="98" y1="178" x2="302" y2="178" stroke="#10261f" strokeWidth="9" opacity="0.55" />
          <line x1="98" y1="174" x2="302" y2="174" stroke="#f7efe2" strokeWidth="2.5" />
          <line x1="98" y1="158" x2="98" y2="182" stroke="#e8e1d2" strokeWidth="3" />
          <line x1="302" y1="158" x2="302" y2="182" stroke="#e8e1d2" strokeWidth="3" />
        </g>
      </motion.g>

      {/* Conos de luz */}
      {reflectores.map((r, i) => (
        <g key={i}>
          <motion.polygon
            points={`${r.x},${r.y} ${r.a.join(',')} ${r.b.join(',')}`}
            fill="url(#ss-cono)"
            initial={{ opacity: 0 }}
            animate={{ opacity: luz ? 0.55 : 0 }}
            transition={{ delay: quieto ? 0 : r.d, duration: quieto ? 0 : 0.35 }}
            style={{ mixBlendMode: 'screen' }}
          />
          <line x1={r.x} y1={r.y} x2={r.x} y2={r.y - 60} stroke="#1d3a31" strokeWidth="3" />
          <motion.circle
            cx={r.x} cy={r.y} r="6"
            initial={false}
            animate={{ fill: luz ? '#fffbe6' : '#2c4a40', filter: luz ? 'drop-shadow(0 0 10px #fff6d6)' : 'none' }}
            transition={{ delay: quieto ? 0 : r.d, duration: 0.2 }}
          />
        </g>
      ))}

      {/* Pelota peloteando de fondo a fondo */}
      {!quieto && (
        <motion.circle
          r="5.5" fill="#d8f34a"
          style={{ filter: 'drop-shadow(0 0 6px rgba(216,243,74,.8))' }}
          animate={{ cx: [150, 245, 150], cy: [120, 280, 120], r: [4, 7, 4] }}
          transition={{ duration: luz ? 1.6 : 3.2, repeat: Infinity, ease: 'easeInOut' }}
        />
      )}
    </svg>
  );
}

const LoginPage = () => {
  const { loginWithGoogle, entrando, error, modoPrueba, segundoPaso, confirmarSegundoPaso, cancelarSegundoPaso } = useAuth();
  const quieto = useReducedMotion();
  const [rolDePrueba, setRolDePrueba] = useState('PLAYER');
  const [encima, setEncima] = useState(false);

  const luz = entrando ? 1 : encima ? 0.6 : 0;

  return (
    <main className="ss-noche">

      <motion.section
        className="ss-entrada"
        initial={quieto ? false : { opacity: 0, y: 24 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ type: 'spring', stiffness: 160, damping: 22 }}
      >
        <p className="ss-marca">TenisReserve</p>
        <h1 className="ss-titulo">
          Prendé la <span className="ss-optico">luz</span>.<br />La cancha es tuya.
        </h1>
        <p className="ss-bajada">
          Entrá con Google y reservá en segundos. Mientras pagás, el turno queda a tu nombre.
        </p>

        {segundoPaso ? (
          <CodigoDeSegundoPaso
            textoBoton="Entrar"
            ayuda="Tu cuenta tiene verificación en dos pasos."
            onConfirmar={confirmarSegundoPaso}
            onCancelar={cancelarSegundoPaso}
          />
        ) : (
        <motion.button
          type="button"
          className="ss-google"
          onClick={() => loginWithGoogle({ rolDePrueba })}
          onHoverStart={() => setEncima(true)}
          onHoverEnd={() => setEncima(false)}
          onFocus={() => setEncima(true)}
          onBlur={() => setEncima(false)}
          whileTap={{ scale: 0.97 }}
          disabled={entrando}
          aria-busy={entrando}
        >
          <LogoGoogle />
          <span>{entrando ? 'Prendiendo las luces…' : 'Seguir con Google'}</span>
        </motion.button>
        )}

        {error && <p className="ss-error" role="alert">{error}</p>}

        {modoPrueba && (
          <div className="ss-prueba">
            <span className="ss-chip">Modo prueba</span>
            <span>Sin Firebase configurado. Entrás con una cuenta simulada como</span>
            <div className="ss-segmento" role="radiogroup" aria-label="Probar como">
              {[['PLAYER', 'jugador'], ['CLUB_ADMIN', 'club']].map(([valor, nombre]) => (
                <button
                  key={valor} type="button" role="radio" aria-checked={rolDePrueba === valor}
                  className={rolDePrueba === valor ? 'activo' : ''}
                  onClick={() => setRolDePrueba(valor)}
                >{nombre}</button>
              ))}
            </div>
          </div>
        )}

        <p className="ss-letra-chica">De tu cuenta de Google solo usamos tu nombre, tu email y tu foto.</p>
      </motion.section>

      <CanchaDeNoche luz={luz} quieto={quieto} />
    </main>
  );
};

export default LoginPage;
