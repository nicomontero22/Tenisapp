import React from 'react';
import { render, screen } from '@testing-library/react';
import PagoCompartido from '../PagoCompartido';

const base = {
  bookingId: 'b1', bookingStatus: 'HOLD', holdExpiresAt: new Date(Date.now() + 20 * 60000).toISOString(),
  price: 15000, currency: 'ARS', split: true, owner: true, clubName: 'Club', courtName: 'Central',
  clubTimezone: 'America/Argentina/Buenos_Aires', startAt: '2026-12-20T13:00:00Z', endAt: '2026-12-20T14:00:00Z',
  inviteCode: 'AbCdEfGhIjKlMnOpQrStUvWx', canSplit: false, canCover: true, refunds: [], testMode: true,
  shares: [
    { id: 's1', position: 1, holderId: 'u1', holderName: 'Nico', amount: 7500, status: 'PENDING', mine: true, paidByMe: false },
    { id: 's2', position: 2, holderId: null, holderName: null, amount: 7500, status: 'PENDING', mine: false, paidByMe: false },
  ],
};

test('sin rival: pide pasarle el link y deja pagar la mitad propia o cubrir la otra', () => {
  render(<PagoCompartido estado={base} />);
  expect(screen.getByRole('heading', { name: 'Pasale la pelota' })).toBeInTheDocument();
  expect(screen.getByText(/invitacion\/AbCdEfGhIjKlMnOpQrStUvWx/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /Pagar mi mitad/ })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /Pago yo la otra mitad/ })).toBeInTheDocument();
  expect(screen.getByRole('img', { name: '0 de 2 mitades pagas' })).toBeInTheDocument();
});

test('con las dos mitades pagas, el partido está cerrado', () => {
  const pagas = base.shares.map((p) => ({ ...p, status: 'PAID', holderId: p.holderId || 'u2', holderName: p.holderName || 'Martina' }));
  render(<PagoCompartido estado={{ ...base, bookingStatus: 'CONFIRMED', inviteCode: null, canCover: false, shares: pagas }} />);
  expect(screen.getByRole('heading', { name: '¡Partido cerrado!' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /Pagar mi mitad/ })).not.toBeInTheDocument();
  expect(screen.getByRole('img', { name: 'Las dos mitades de la cancha están pagas' })).toBeInTheDocument();
});

test('vencida con un solo pago: avisa que se devuelve la plata', () => {
  render(<PagoCompartido estado={{
    ...base, bookingStatus: 'EXPIRED', inviteCode: null, canCover: false,
    refunds: [{ amount: 7500, status: 'REFUNDED', reason: 'FALTO_EL_OTRO_PAGO' }],
  }} />);
  expect(screen.getByRole('heading', { name: 'Se borró la cancha' })).toBeInTheDocument();
  expect(screen.getByText(/Ya te devolvimos/)).toBeInTheDocument();
});

test('con seña, explica que el resto se paga en el club y que no se devuelve', () => {
  render(<PagoCompartido estado={{ ...base, deposit: true, onlineAmount: 4500, balanceAtClub: 10500 }} />);
  expect(screen.getByText(/se paga en el club/)).toHaveTextContent('La seña no se devuelve');
});
