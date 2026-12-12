// Fase 8 · Borrar mi cuenta (derecho de supresión, Ley 25.326). Pide confirmar dos veces: primero
// en esta caja, después con la cuenta de Google. El backend frena si hay reservas por jugar.
import React, { useState } from 'react';
import { useAuth } from '../context/AuthContext';
import './sesion.css';

export default function BorrarCuenta() {
  const { borrarCuenta } = useAuth();
  const [abierto, setAbierto] = useState(false);
  const [borrando, setBorrando] = useState(false);
  const [error, setError] = useState(null);

  const confirmar = async () => {
    setBorrando(true);
    setError(null);
    const r = await borrarCuenta();
    setBorrando(false);
    if (!r.success && r.error) setError(r.error);
  };

  if (!abierto) {
    return (
      <button type="button" className="ss-link ss-peligro" onClick={() => setAbierto(true)}>
        Borrar mi cuenta
      </button>
    );
  }
  return (
    <section className="ss-borrar" role="alertdialog" aria-labelledby="ss-borrar-titulo" aria-describedby="ss-borrar-texto">
      <h2 id="ss-borrar-titulo">¿Borrar tu cuenta?</h2>
      <p id="ss-borrar-texto">
        Se borran tu nombre, email, celular y avisos, y salís de la lista de espera. Tus reservas ya jugadas
        quedan sin tus datos. No se puede deshacer. Te vamos a pedir que confirmes con tu cuenta de Google.
      </p>
      {error && <p className="ss-error" role="alert">{error}</p>}
      <div className="ss-acciones">
        <button type="button" className="ss-saque ss-saque-peligro" onClick={confirmar} disabled={borrando}>
          {borrando ? 'Borrando…' : 'Sí, borrar mi cuenta'}
        </button>
        <button type="button" className="ss-link" onClick={() => { setAbierto(false); setError(null); }} disabled={borrando}>
          Cancelar
        </button>
      </div>
    </section>
  );
}
