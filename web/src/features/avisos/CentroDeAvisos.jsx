import React, { useCallback, useState } from 'react';
import AvisoEntrante from './AvisoEntrante';
import Bandeja from './Bandeja';
import Campana from './Campana';
import { useBandeja } from './useBandeja';
import './avisos.css';

/**
 * Fase 5: la campana, la bandeja y el aviso que cae cuando llega algo nuevo con la app abierta.
 * `onIr(link)` lleva a la ruta de la app que trae el aviso (la misma que abre el push).
 */
export default function CentroDeAvisos({ onIr }) {
  const [abierta, setAbierta] = useState(() => typeof window !== 'undefined' && window.location.pathname === '/avisos');
  const [entrante, setEntrante] = useState(null);
  const bandeja = useBandeja({ alLlegar: (a) => setEntrante(a) });

  const cerrarEntrante = useCallback(() => setEntrante(null), []);
  const cerrarBandeja = useCallback(() => {
    setAbierta(false);
    if (window.location.pathname === '/avisos') window.history.replaceState({}, '', '/');
  }, []);

  const ir = (aviso) => {
    setAbierta(false);
    setEntrante(null);
    if (!aviso.readAt) bandeja.marcarLeidos([aviso.id]);
    onIr(aviso.link || '/');
  };

  return (
    <>
      <Campana sinLeer={bandeja.unread} onAbrir={() => { setEntrante(null); setAbierta(true); }} />
      <Bandeja abierta={abierta} onCerrar={cerrarBandeja} bandeja={bandeja} onIr={ir} />
      <AvisoEntrante aviso={abierta ? null : entrante} onAbrir={ir} onCerrar={cerrarEntrante} />
    </>
  );
}
