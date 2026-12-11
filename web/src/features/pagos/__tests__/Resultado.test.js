import React from 'react';
import { render, screen } from '@testing-library/react';
import Resultado from '../Resultado';

jest.mock('../enVivo', () => ({ useEstadoPago: jest.fn() }));
// eslint-disable-next-line import/first
import { useEstadoPago } from '../enVivo';

const dividida = {
  bookingId: 'b1', bookingStatus: 'HOLD', holdExpiresAt: new Date(Date.now() + 20 * 60000).toISOString(),
  price: 15000, currency: 'ARS', split: true, owner: true, clubName: 'Club', courtName: 'Central',
  clubTimezone: 'America/Argentina/Buenos_Aires', startAt: '2026-12-20T13:00:00Z', endAt: '2026-12-20T14:00:00Z',
  inviteCode: null, canSplit: false, canCover: false, refunds: [], testMode: true,
  shares: [
    { id: 's1', position: 1, holderId: 'u1', holderName: 'Nico', amount: 7500, status: 'PENDING', mine: true, paidByMe: false },
    { id: 's2', position: 2, holderId: null, holderName: null, amount: 7500, status: 'PAID', mine: false, paidByMe: true },
  ],
};

test('vuelve de cubrir la otra mitad (aprobado): sigue en el pago compartido con "Pagar mi mitad"', () => {
  useEstadoPago.mockReturnValue({ estado: dividida, error: null, recargar: jest.fn() });
  render(<Resultado reservaId="b1" pista="approved" onCerrar={() => {}} />);
  expect(screen.queryByRole('heading', { name: 'En el aire' })).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: /Pagar mi mitad/ })).toBeInTheDocument();
});

test('vuelve rechazado de una parte: lo avisa y deja reintentar desde el pago compartido', () => {
  const sinPagar = { ...dividida, canCover: true, shares: dividida.shares.map((p) => ({ ...p, status: 'PENDING', paidByMe: false })) };
  useEstadoPago.mockReturnValue({ estado: sinPagar, error: null, recargar: jest.fn() });
  render(<Resultado reservaId="b1" pista="rejected" onCerrar={() => {}} />);
  expect(screen.getByText(/El último pago no pasó/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /Pago yo la otra mitad/ })).toBeInTheDocument();
});
