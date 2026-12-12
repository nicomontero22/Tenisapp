
import React from 'react';
import { AuthProvider, useAuth } from './context/AuthContext';
import LoginPage from './pages/auth/LoginPage';
import ProfileSetupPage from './pages/auth/ProfileSetupPage';
import HomePage from './pages/player/HomePage';
import ClubAdminDashboard from './pages/clubadmin/ClubAdminDashboard';
import CEODashboard from './pages/ceo/CEODashboard';
import Consentimiento from './sesion/Consentimiento';
import { paginaLegal } from './sesion/Legal';
import './styles/GlobalStyles.css';
import './sesion/sesion.css';

// Componente interno que maneja la navegación según el rol
const AppContent = () => {
  const { user, loading, needsProfileSetup } = useAuth();

  // Mientras Firebase dice si hay sesión: la noche con la pelota picando
  if (loading) {
    return (
      <main className="ss-noche ss-cargando" aria-busy="true">
        <span className="ss-cargando-pelota" aria-hidden="true" />
        <p>Prendiendo la cancha…</p>
      </main>
    );
  }

  // Sin sesión: entrar con Google
  if (!user) return <LoginPage />;

  // Fase 8: sin aceptar la versión vigente de los términos no se entra.
  if (!user.terminosAceptados) return <Consentimiento />;

  // Needs profile setup (solo para jugadores)
  if (needsProfileSetup && user.role === 'player') {
    return <ProfileSetupPage />;
  }

  // Authenticated - Route según rol
  switch (user.role) {
    case 'player':
      return <HomePage />;
    
    case 'club_admin':
      return <ClubAdminDashboard />;
    
    case 'ceo':
      return <CEODashboard />;
    
    default:
      return <HomePage />;
  }
};

function App() {
  // Términos y privacidad se leen sin entrar (links del login y de los mails).
  const Legal = paginaLegal();
  if (Legal) return <Legal />;
  return (
    <AuthProvider>
      <AppContent />
    </AuthProvider>
  );
}

export default App;