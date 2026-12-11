// Fase 8 · Términos y condiciones y política de privacidad (Ley 25.326). Páginas públicas en
// /terminos y /privacidad. BORRADOR: los datos del responsable y el texto final los revisa Nico
// (y un abogado) antes del lanzamiento.
import React from 'react';
import { VERSION_TERMINOS } from './apiPerfil';
import './sesion.css';

const RESPONSABLE = '[Razón social del responsable], CUIT [número], domicilio en [dirección], Argentina';
const CONTACTO = '[email de contacto]';

function Hoja({ titulo, children }) {
  return (
    <main className="ss-papel ss-papel-hoja">
      <article className="ss-ficha ss-legal">
        <p className="ss-sobre">TenisReserve · versión {VERSION_TERMINOS}</p>
        <h1 className="ss-ficha-titulo">{titulo}</h1>
        {children}
        <p className="ss-letra-chica">
          <a className="ss-link" href="/terminos">Términos</a> · <a className="ss-link" href="/privacidad">Privacidad</a> ·{' '}
          <a className="ss-link" href="/">Volver a la app</a>
        </p>
      </article>
    </main>
  );
}

export function Terminos() {
  return (
    <Hoja titulo="Términos y condiciones">
      <h2>1. Qué es TenisReserve</h2>
      <p>TenisReserve es una app para reservar canchas de tenis en los clubes adheridos, pagar la reserva y anotarte en la lista de espera. La presta {RESPONSABLE}.</p>
      <h2>2. Tu cuenta</h2>
      <p>Entrás con tu cuenta de Google. Tenés que ser mayor de 18 años o usar la app con permiso de tus padres o tutores. Los datos de tu ficha tienen que ser reales.</p>
      <h2>3. Reservas y pagos</h2>
      <p>Al elegir un turno lo guardamos unos minutos mientras pagás. Si no se paga en ese plazo, se libera. Los pagos los procesa Mercado Pago. Las reglas de cada club (precio, seña, cancelación y devoluciones) se muestran antes de pagar.</p>
      <h2>4. Cancelaciones y asistencia</h2>
      <p>Podés cancelar sin costo hasta el plazo que fija cada club. Si no te presentás a un turno sin cancelar, el club puede registrarlo y, después de varias faltas, pedirte el pago completo por adelantado.</p>
      <h2>5. Uso correcto</h2>
      <p>No se puede usar la app para molestar a otros jugadores, reservar turnos que no vas a usar ni intentar acceder a datos de otras personas.</p>
      <h2>6. Cambios</h2>
      <p>Si cambiamos estos términos te los vamos a mostrar de nuevo para que los aceptes antes de seguir usando la app.</p>
      <h2>7. Contacto</h2>
      <p>Por cualquier consulta escribinos a {CONTACTO}.</p>
    </Hoja>
  );
}

export function Privacidad() {
  return (
    <Hoja titulo="Política de privacidad">
      <h2>Quién es responsable de tus datos</h2>
      <p>{RESPONSABLE}. La base de datos está inscripta ante la Agencia de Acceso a la Información Pública: [número de inscripción].</p>
      <h2>Qué datos usamos y para qué</h2>
      <p>De tu cuenta de Google, tu nombre, tu email y tu foto. Además, el celular y el nivel de juego que cargás en tu ficha, tus reservas, pagos, resultados y asistencia. Los usamos para que puedas reservar y pagar, para avisarte de cambios en tus turnos y para armar el ranking del club.</p>
      <h2>Con quién los compartimos</h2>
      <p>El club donde reservás ve tu nombre y tus reservas en ese club. Los otros jugadores solo ven tu nombre y tu ranking. Mercado Pago procesa los pagos y Google (Firebase) el login y los avisos. No vendemos tus datos.</p>
      <h2>Cuánto tiempo los guardamos</h2>
      <p>Mientras tengas la cuenta. Si la borrás, sacamos tu nombre, email y celular; las reservas y pagos quedan sin datos personales porque la ley contable nos pide conservarlos.</p>
      <h2>Tus derechos</h2>
      <p>Podés pedir acceso, rectificación o supresión de tus datos (Ley 25.326). Desde tu perfil podés corregir tu ficha y borrar tu cuenta cuando quieras. También podés escribirnos a {CONTACTO}.</p>
      <p className="ss-letra-chica">La Agencia de Acceso a la Información Pública, órgano de control de la Ley 25.326, atiende las denuncias y reclamos por incumplimiento de las normas sobre protección de datos personales.</p>
    </Hoja>
  );
}

/** Si la dirección es una de las páginas legales, devuelve cuál; si no, null. */
export function paginaLegal(ruta = window.location.pathname) {
  const limpia = ruta.replace(/\/+$/, '');
  if (limpia === '/terminos') return Terminos;
  if (limpia === '/privacidad') return Privacidad;
  return null;
}
