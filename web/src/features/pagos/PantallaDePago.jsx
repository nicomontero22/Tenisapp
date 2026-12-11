import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import CheckoutDePrueba from './CheckoutDePrueba';
import Invitacion from './Invitacion';
import { PagoCompartidoEnVivo } from './PagoCompartido';
import Resultado from './Resultado';
import { alCambiarRuta, cerrarRuta, rutaDePago } from './navegacion';
import { resorte } from '../reservas/HoldSheet';
import './pagos.css';

/**
 * Hoja que muestra la pantalla de pago que pide la URL: resultado de Mercado Pago, checkout de
 * prueba o invitación del rival. Se monta una sola vez en el hub de reservas.
 */
export default function PantallaDePago({ onTermino }) {
  const [ruta, setRuta] = useState(() => rutaDePago());
  const [compartido, setCompartido] = useState(null);

  useEffect(() => alCambiarRuta(() => { setRuta(rutaDePago()); setCompartido(null); }), []);

  const cerrar = () => {
    cerrarRuta();
    onTermino?.();
  };

  const clave = ruta ? `${ruta.tipo}:${ruta.reservaId || ruta.codigo}:${ruta.intentId || ''}` : 'nada';

  return (
    <AnimatePresence>
      {ruta && (
        <motion.div key="pg-velo" className="rv-velo" initial={{ opacity: 0 }} animate={{ opacity: 1 }}
          exit={{ opacity: 0, pointerEvents: 'none' }}>
          <motion.section className="rv-hoja" role="dialog" aria-modal="true" aria-labelledby="rv-hoja-titulo"
            initial={{ y: '100%' }} animate={{ y: 0 }} exit={{ y: '100%' }} transition={resorte}>
            <div className="rv-hoja__asa" aria-hidden="true" />
            <AnimatePresence mode="wait">
              <motion.div key={clave + (compartido || '')} initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
                {ruta.tipo === 'resultado' && <Resultado reservaId={ruta.reservaId} pista={ruta.pista} onCerrar={cerrar} />}
                {ruta.tipo === 'checkout-prueba' && (
                  <CheckoutDePrueba intentId={ruta.intentId} reservaId={ruta.reservaId} onCerrar={cerrar} />
                )}
                {ruta.tipo === 'invitacion' && !compartido && (
                  <Invitacion codigo={ruta.codigo} onCerrar={cerrar} onSumado={(e) => setCompartido(e.bookingId)} />
                )}
                {ruta.tipo === 'invitacion' && compartido && <PagoCompartidoEnVivo reservaId={compartido} onCerrar={cerrar} />}
              </motion.div>
            </AnimatePresence>
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
