import React from 'react';

// Glifos de cada aviso, dibujados con líneas de cancha: el mismo trazo blanco de la cal sobre el
// ladrillo. La pelota (amarillo óptico) es siempre lo que pide atención.
const Cancha = ({ children }) => (
  <>
    <rect x="6" y="9" width="36" height="30" rx="2" className="av-glifo__cal" />
    <path d="M6 24 H42" className="av-glifo__red" />
    {children}
  </>
);

const GLIFOS = {
  BOOKING_CONFIRMED: (
    <Cancha>
      <path d="M15 24 l5 5 l12 -12" className="av-glifo__tilde" />
    </Cancha>
  ),
  BOOKING_CANCELLED: (
    <Cancha>
      <path d="M10 37 L38 11" className="av-glifo__tachado" />
    </Cancha>
  ),
  BOOKING_RELEASED: (
    <Cancha>
      <rect x="6" y="9" width="18" height="30" className="av-glifo__mitad" />
      <path d="M24 9 V39" className="av-glifo__punteada" />
    </Cancha>
  ),
  BOOKING_REMINDER: (
    <>
      <circle cx="24" cy="24" r="13" className="av-glifo__pelota" />
      <path d="M13 17 C20 22 20 26 13 31 M35 17 C28 22 28 26 35 31" className="av-glifo__costura" />
      <path d="M4 12 A22 22 0 0 1 12 5 M44 12 A22 22 0 0 0 36 5" className="av-glifo__vibra" />
    </>
  ),
  WAITLIST_OFFER: (
    <>
      <circle cx="24" cy="24" r="10" className="av-glifo__pelota" />
      <path d="M15 20 C20 23 20 25 15 28 M33 20 C28 23 28 25 33 28" className="av-glifo__costura" />
    </>
  ),
  SPLIT_PAYMENT_REMINDER: (
    <Cancha>
      <rect x="6" y="9" width="18" height="30" className="av-glifo__mitad av-glifo__mitad--paga" />
      <path d="M24 9 V39" className="av-glifo__punteada" />
      <circle cx="33" cy="24" r="4" className="av-glifo__pelota av-glifo__pelota--late" />
    </Cancha>
  ),
};

/** El glifo del tipo. Para la oferta de lista de espera, un anillo que se vacía con el plazo. */
export default function IconoAviso({ kind, fraccion = null }) {
  const r = 20;
  const largo = 2 * Math.PI * r;
  return (
    <svg className={`av-glifo av-glifo--${kind}`} viewBox="0 0 48 48" aria-hidden="true">
      {fraccion != null && (
        <>
          <circle cx="24" cy="24" r={r} className="av-glifo__anillo-fondo" />
          <circle cx="24" cy="24" r={r} className="av-glifo__anillo"
            strokeDasharray={largo} strokeDashoffset={largo * (1 - Math.max(0, Math.min(1, fraccion)))}
            transform="rotate(-90 24 24)" />
        </>
      )}
      {GLIFOS[kind] || GLIFOS.BOOKING_REMINDER}
    </svg>
  );
}
