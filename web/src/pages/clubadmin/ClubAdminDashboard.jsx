import React from 'react';
import { useAuth } from '../../context/AuthContext';
import PanelDelClub from '../../features/panel/PanelDelClub';

/**
 * Fase 6: el panel del encargado ahora trabaja contra el backend (agenda, bloqueos, precios,
 * reservas a mano, cobros, historial y llegadas). La maqueta anterior quedó reemplazada.
 */
const ClubAdminDashboard = () => {
    const { logout } = useAuth();
    return <PanelDelClub onSalir={logout} />;
};

export default ClubAdminDashboard;
