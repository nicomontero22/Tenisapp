import React from 'react';
import { render, screen } from '@testing-library/react';
import ReservasHub from '../ReservasHub';

test('el hub de reservas muestra las tres secciones y la grilla del club de demo', async () => {
  render(<ReservasHub />);
  expect(screen.getByRole('tab', { name: 'Reservar' })).toBeInTheDocument();
  expect(screen.getByRole('tab', { name: 'Mis reservas' })).toBeInTheDocument();
  expect(screen.getByRole('tab', { name: /En espera/ })).toBeInTheDocument();
  expect(await screen.findByRole('tab', { name: /Cancha 1/ }, { timeout: 3000 })).toBeInTheDocument();
});
