import React from 'react';
import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { crearDemo } from '../../reservas/demo';
import { fechaLocal } from '../../reservas/formato';
import Bandeja from '../Bandeja';
import AvisoEntrante from '../AvisoEntrante';

const MIN = 60000;
const INICIO = Date.parse('2026-12-15T12:00:00Z');

function armar(opciones = {}) {
  let ahora = INICIO;
  const demo = crearDemo({ latencia: 0, reloj: () => ahora, origen: () => 'http://localhost', liberarEsperaEn: 10000, ...opciones });
  return { demo, avanzar: (ms) => { ahora += ms; } };
}

async function turno(demo, estado) {
  const fecha = fechaLocal(1, 'America/Argentina/Buenos_Aires', INICIO);
  const { slots } = await demo.get(`/courts/demo-c1/availability?date=${fecha}`);
  return slots.find((s) => s.status === estado);
}

describe('avisos en la demo (mismas reglas que Spring)', () => {
  test('al pagar queda "turno confirmado" en la bandeja, una sola vez, y se marca leído', async () => {
    const { demo } = armar();
    const t = await turno(demo, 'FREE');
    const r = await demo.post('/bookings', { courtId: 'demo-c1', startAt: t.startAt, durationMinutes: 60 });
    expect((await demo.get('/me/notifications')).items).toHaveLength(0);
    const link = await demo.post(`/bookings/${r.id}/checkout`);
    await demo.post(`/test-payments/${link.intentId}`, { result: 'approved' });

    const b = await demo.get('/me/notifications');
    expect(b.unread).toBe(1);
    expect(b.items[0]).toMatchObject({ kind: 'BOOKING_CONFIRMED', title: '¡Turno confirmado!', link: '/?ver=mis', bookingId: r.id });
    expect(b.items[0].body).toMatch(/mañana a las \d\d:\d\d en Cancha 1/);

    expect(await demo.post('/me/notifications/read', { ids: [b.items[0].id] })).toEqual({ read: 1 });
    expect((await demo.get('/me/notifications')).unread).toBe(0);
  });

  test('la oferta de la lista de espera llega como aviso que vence con la oferta', async () => {
    const { demo, avanzar } = armar();
    const t = await turno(demo, 'BOOKED');
    await demo.post('/courts/demo-c1/waitlist', { startAt: t.startAt, durationMinutes: 60 });
    avanzar(13000);
    const [oferta] = await demo.get('/waitlist/mine');
    const { items } = await demo.get('/me/notifications');
    expect(items[0]).toMatchObject({ kind: 'WAITLIST_OFFER', link: '/?ver=espera', expiresAt: oferta.offeredUntil });
    expect(Date.parse(items[0].expiresAt) - Date.parse(items[0].createdAt)).toBe(5 * MIN);
  });

  test('registrar y dar de baja el dispositivo', async () => {
    const { demo } = armar();
    expect(await demo.post('/me/devices', { token: 'x'.repeat(30), platform: 'WEB' })).toHaveProperty('id');
    expect(await demo.del('/me/devices', { token: 'x'.repeat(30) })).toBeNull();
  });
});

describe('la bandeja', () => {
  const ahora = Date.now();
  const bandeja = (items, extra = {}) => ({
    items, unread: items.filter((a) => !a.readAt).length, cargando: false, error: null, marcarLeidos: jest.fn(), ...extra,
  });
  const aviso = (extra) => ({
    id: `a-${Math.random()}`, kind: 'BOOKING_CONFIRMED', title: '¡Turno confirmado!', body: 'Jugás mañana a las 19:00 en Cancha 1.',
    link: '/?ver=mis', createdAt: new Date(ahora - 2 * MIN).toISOString(), expiresAt: null, readAt: null, ...extra,
  });

  test('vacía: invita a activar los avisos y muestra la cancha en silencio', () => {
    render(<Bandeja abierta onCerrar={() => {}} onIr={() => {}} bandeja={bandeja([])} />);
    expect(screen.getByRole('dialog', { name: 'Todo al día' })).toBeInTheDocument();
    expect(screen.getByText('Silencio en la cancha')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Activar avisos' })).toBeInTheDocument();
  });

  test('agrupa por día, cuenta los no leídos y marca todo leído', () => {
    const b = bandeja([
      aviso({ title: 'Nuevo' }),
      aviso({ title: 'Viejo', createdAt: new Date(ahora - 10 * 86400000).toISOString(), readAt: new Date().toISOString() }),
    ]);
    render(<Bandeja abierta onCerrar={() => {}} onIr={() => {}} bandeja={b} />);
    expect(screen.getByRole('dialog', { name: /1 sin leer/ })).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'Hoy' })).getByText('Nuevo')).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'Antes' })).getByText('Viejo')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Marcar todo leído' }));
    expect(b.marcarLeidos).toHaveBeenCalledWith(null);
  });

  test('la oferta de lista de espera muestra el plazo y lleva a tomarla', () => {
    const onIr = jest.fn();
    const oferta = aviso({ kind: 'WAITLIST_OFFER', title: '¡Se liberó tu turno!', link: '/?ver=espera', expiresAt: new Date(Date.now() + 4 * MIN).toISOString() });
    const b = bandeja([oferta]);
    render(<Bandeja abierta onCerrar={() => {}} onIr={onIr} bandeja={b} />);
    expect(screen.getByText(/quedan 0[34]:\d\d/)).toBeInTheDocument();
    fireEvent.click(screen.getByText('Tomarlo'));
    expect(b.marcarLeidos).toHaveBeenCalledWith([oferta.id]);
    expect(onIr).toHaveBeenCalledWith(oferta);
  });

  test('el aviso entrante se abre al tocarlo y se va solo', () => {
    jest.useFakeTimers();
    const onAbrir = jest.fn();
    const onCerrar = jest.fn();
    const a = aviso({});
    render(<AvisoEntrante aviso={a} onAbrir={onAbrir} onCerrar={onCerrar} />);
    fireEvent.click(screen.getByText('¡Turno confirmado!'));
    expect(onAbrir).toHaveBeenCalledWith(a);
    act(() => { jest.advanceTimersByTime(7500); });
    expect(onCerrar).toHaveBeenCalled();
    jest.useRealTimers();
  });
});

describe('useBandeja', () => {
  test('el contador usa el total de no leídos del servidor, aunque haya avisos fuera de la página', async () => {
    const { api } = require('../../reservas/api');
    const { useBandeja } = require('../useBandeja');
    const espia = jest.spyOn(api, 'bandeja').mockResolvedValue({
      items: [{ id: 'n1', kind: 'BOOKING_CONFIRMED', title: 't', body: 'b', link: '/?ver=mis', createdAt: new Date().toISOString(), readAt: null }],
      unread: 7,
    });
    jest.spyOn(api, 'marcarLeidos').mockResolvedValue({ read: 1 });
    let ultimo;
    function Sonda() {
      ultimo = useBandeja({ cadaMs: 60000 });
      return null;
    }
    render(<Sonda />);
    await act(async () => {});
    expect(ultimo.unread).toBe(7);
    await act(async () => { await ultimo.marcarLeidos(['n1']); });
    expect(ultimo.unread).toBe(6);
    await act(async () => { await ultimo.marcarLeidos(null); });
    expect(ultimo.unread).toBe(0);
    espia.mockRestore();
  });
});
