import React from 'react';
import './BottomNavBar.css';

const BottomNavBar = ({ activeTab, onTabChange }) => {
    const tabs = [
        {
            id: 'home',
            label: 'Inicio',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill={active ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth="2">
                    <path d="M3 9l9-7 9 7v11a2 2 0 01-2 2H5a2 2 0 01-2-2z" />
                    <polyline points="9 22 9 12 15 12 15 22" />
                </svg>
            ),
        },
        {
            id: 'reservas',
            label: 'Reservas',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <circle cx="12" cy="12" r="9" fill={active ? 'currentColor' : 'none'} fillOpacity={active ? 0.15 : 0} />
                    <path d="M5.6 5.6c3.2 3.4 3.2 9.4 0 12.8M18.4 5.6c-3.2 3.4-3.2 9.4 0 12.8" />
                </svg>
            ),
        },
        {
            id: 'search',
            label: 'Buscar',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <circle cx="11" cy="11" r="8" />
                    <path d="M21 21l-4.35-4.35" />
                </svg>
            ),
        },
        {
            id: 'bookings',
            label: 'Mensajes',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill={active ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth="2">
                    <path d="M21 15a2 2 0 01-2 2H7l-4 4V5a2 2 0 012-2h14a2 2 0 012 2z" />
                </svg>
            ),
        },
        {
            id: 'ranking',
            label: 'Ranking',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <rect x="3" y="12" width="5" height="9" rx="1" fill={active ? 'currentColor' : 'none'} />
                    <rect x="9.5" y="6" width="5" height="15" rx="1" fill={active ? 'currentColor' : 'none'} />
                    <rect x="16" y="9" width="5" height="12" rx="1" fill={active ? 'currentColor' : 'none'} />
                </svg>
            ),
        },
        {
            id: 'profile',
            label: 'Perfil',
            icon: (active) => (
                <svg width="24" height="24" viewBox="0 0 24 24" fill={active ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth="2">
                    <path d="M20 21v-2a4 4 0 00-4-4H8a4 4 0 00-4 4v2" />
                    <circle cx="12" cy="7" r="4" />
                </svg>
            ),
        },
    ];

    return (
        <nav className="bottom-nav-bar">
            {tabs.map(tab => {
                const isActive = activeTab === tab.id;
                return (
                    <button
                        key={tab.id}
                        className={`bottom-nav-item ${isActive ? 'active' : ''}`}
                        onClick={() => onTabChange(tab.id)}
                    >
                        <span className="bottom-nav-icon">
                            {tab.icon(isActive)}
                        </span>
                        <span className="bottom-nav-label">{tab.label}</span>
                        {isActive && <span className="bottom-nav-indicator" />}
                    </button>
                );
            })}
        </nav>
    );
};

export default BottomNavBar;