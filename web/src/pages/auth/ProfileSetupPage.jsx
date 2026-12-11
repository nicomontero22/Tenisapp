// Primer ingreso: la ficha del jugador (nombre, teléfono y nivel) contra /api/me.
import FichaDeJugador from '../../sesion/FichaDeJugador';

export default function ProfileSetupPage() {
  return <FichaDeJugador modo="primera" />;
}
