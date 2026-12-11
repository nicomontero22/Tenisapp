// Fase 8 · Antes de usar la app hay que aceptar los términos y la política de privacidad vigentes.
// La aceptación (versión y fecha) la guarda el backend en PUT /api/me/terms.
import React, { useState } from 'react';
import { useAuth } from '../context/AuthContext';
import './sesion.css';

export default function Consentimiento() {
  const { user, aceptarTerminos, logout } = useAuth();
  const [marcado, setMarcado] = useState(false);
  const [guardando, setGuardando] = useState(false);
  const [error, setError] = useState(null);
  const primerNombre = (user?.name || '').split(' ')[0];

  const enviar = async (e) => {
    e.preventDefault();
    if (!marcado) {
      setError('Marcá la casilla para seguir.');
      return;
    }
    setGuardando(true);
    setError(null);
    const r = await aceptarTerminos();
    setGuardando(false);
    if (!r.success) setError(r.error);
  };

  return (
    <main className="ss-papel">
      <form className="ss-ficha" onSubmit={enviar} noValidate>
        <p className="ss-sobre">Antes de jugar</p>
        <h1 className="ss-ficha-titulo">Hola{primerNombre ? `, ${primerNombre}` : ''}. Leé cómo funciona.</h1>
        <p>
          Para reservar necesitamos que aceptes los{' '}
          <a className="ss-link" href="/terminos" target="_blank" rel="noopener noreferrer">términos y condiciones</a> y la{' '}
          <a className="ss-link" href="/privacidad" target="_blank" rel="noopener noreferrer">política de privacidad</a>.
        </p>
        <label className="ss-campo ss-casilla">
          <input type="checkbox" checked={marcado} onChange={(e) => setMarcado(e.target.checked)} />
          <span>Leí y acepto los términos y la política de privacidad.</span>
        </label>
        {error && <p className="ss-error" role="alert">{error}</p>}
        <div className="ss-acciones">
          <button type="submit" className="ss-saque" disabled={guardando}>
            {guardando ? 'Guardando…' : 'Aceptar y seguir'}
          </button>
          <button type="button" className="ss-link" onClick={logout}>Salir</button>
        </div>
      </form>
    </main>
  );
}
