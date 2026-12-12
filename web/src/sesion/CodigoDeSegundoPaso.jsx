// Campo para el código de 6 dígitos de la app de autenticación (al entrar y al activar).
import React, { useState } from 'react';

export default function CodigoDeSegundoPaso({ onConfirmar, onCancelar, textoBoton = 'Confirmar', ayuda }) {
  const [codigo, setCodigo] = useState('');
  const [enviando, setEnviando] = useState(false);
  const [error, setError] = useState(null);
  const limpio = codigo.replace(/\D/g, '');

  const enviar = async (e) => {
    e.preventDefault();
    if (limpio.length !== 6) {
      setError('El código tiene 6 números.');
      return;
    }
    setEnviando(true);
    setError(null);
    const r = await onConfirmar(limpio);
    setEnviando(false);
    if (r && !r.success && r.error) setError(r.error);
  };

  return (
    <form className="ss-segundo-paso" onSubmit={enviar} noValidate>
      <label className="ss-campo">
        <span>Código de tu app de autenticación</span>
        <input
          value={codigo} onChange={(e) => setCodigo(e.target.value)} inputMode="numeric" autoComplete="one-time-code"
          maxLength={7} placeholder="123456" aria-invalid={Boolean(error)} autoFocus
        />
        {ayuda && !error && <small>{ayuda}</small>}
      </label>
      {error && <p className="ss-error" role="alert">{error}</p>}
      <div className="ss-acciones">
        <button type="submit" className="ss-saque" disabled={enviando}>{enviando ? 'Verificando…' : textoBoton}</button>
        {onCancelar && <button type="button" className="ss-link" onClick={onCancelar} disabled={enviando}>Cancelar</button>}
      </div>
    </form>
  );
}
