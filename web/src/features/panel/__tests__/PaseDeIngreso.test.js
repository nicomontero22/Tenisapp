import React from 'react';
import { fireEvent, render, screen } from '@testing-library/react';
import PaseDeIngreso from '../PaseDeIngreso';

const reserva = (extra) => ({
  id: 'r1', status: 'CONFIRMED', startAt: new Date(Date.now() + 10 * 60000).toISOString(),
  clubTimezone: 'America/Argentina/Buenos_Aires', ...extra,
});

test('una reserva confirmada muestra el QR y el código corto', async () => {
  render(<PaseDeIngreso reserva={reserva()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Mostrar mi QR de ingreso' }));
  expect(await screen.findByRole('img', { name: 'QR de ingreso' })).toBeInTheDocument();
  expect(screen.getByText(/^[A-HJ-NP-Z2-9]{6}$/)).toBeInTheDocument();
  expect(screen.getByText('Mostralo en la entrada del club.')).toBeInTheDocument();
});

test('una reserva que no está confirmada no tiene pase', () => {
  const { container } = render(<PaseDeIngreso reserva={reserva({ status: 'HOLD' })} />);
  expect(container).toBeEmptyDOMElement();
});
