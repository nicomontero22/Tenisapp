// Alta de la verificación en dos pasos para los encargados del club: QR (o clave) para la app de
// autenticación y el primer código para confirmar. Después hay que volver a entrar.
import React, { useState } from 'react';
import CodigoQR from '../features/panel/CodigoQR';
import { generarQR } from '../features/panel/qr';
import CodigoDeSegundoPaso from './CodigoDeSegundoPaso';

function QRoClave({ uri }) {
  let entra = true;
  try {
    generarQR(uri);
  } catch {
    entra = false; // texto muy largo para el generador propio: queda la clave escrita
  }
  return entra ? <CodigoQR texto={uri} tamano={200} etiqueta="QR para tu app de autenticación" /> : null;
}

export default function ActivarDobleVerificacion({ auth, onCancelar }) {
  const [alta, setAlta] = useState(null);
  const [cargando, setCargando] = useState(false);
  const [error, setError] = useState(null);

  const empezar = async () => {
    setCargando(true);
    setError(null);
    const r = await auth.empezarDobleVerificacion();
    setCargando(false);
    if (r.success) setAlta(r);
    else if (r.error) setError(r.error);
  };

  if (!alta) {
    return (
      <div className="ss-doble">
        <p>
          Necesitás una app de autenticación en el teléfono (Google Authenticator, Microsoft Authenticator o la que
          uses). Te mostramos un QR para cargarla y después te pide un código cada vez que entrás.
        </p>
        {error && <p className="ss-error" role="alert">{error}</p>}
        <div className="ss-acciones">
          <button type="button" className="rv-boton rv-boton--primario" onClick={empezar} disabled={cargando}>
            {cargando ? 'Preparando…' : 'Empezar'}
          </button>
          {onCancelar && <button type="button" className="rv-boton" onClick={onCancelar}>Cancelar</button>}
        </div>
      </div>
    );
  }
  return (
    <div className="ss-doble">
      <p>1. Escaneá el QR con tu app de autenticación.</p>
      <QRoClave uri={alta.uri} />
      <p className="pc-candado__nota">Si no podés escanearlo, cargá esta clave a mano: <code>{alta.clave}</code></p>
      <p>2. Escribí el código que muestra la app. Después vas a volver a entrar, ya con el segundo paso.</p>
      <CodigoDeSegundoPaso
        textoBoton="Activar"
        onConfirmar={(codigo) => auth.terminarDobleVerificacion(alta.secreto, codigo)}
        onCancelar={onCancelar}
      />
    </div>
  );
}
