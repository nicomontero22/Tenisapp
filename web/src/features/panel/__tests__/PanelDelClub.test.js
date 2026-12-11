import React from 'react';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import PanelDelClub from '../PanelDelClub';
import { panelApi, reiniciarDemoPanel } from '../api';
import { ErrorDeReserva } from '../../reservas/errores';

beforeEach(() => { reiniciarDemoPanel({ latencia: 0 }); });
afterEach(() => { jest.restoreAllMocks(); });

test('el encargado carga una reserva a mano y queda en la agenda y en el historial', async () => {
  render(<PanelDelClub />);
  expect(await screen.findByRole('heading', { name: 'Club de Tenis Ejemplo' })).toBeInTheDocument();
  await screen.findByRole('region', { name: 'Cancha 1' });
  fireEvent.click(screen.getByRole('button', { name: 'Día siguiente' }));
  fireEvent.click(screen.getByRole('button', { name: 'Día siguiente' }));

  const cancha = await screen.findByRole('region', { name: 'Cancha 1' });
  fireEvent.click(within(cancha).getByRole('button', { name: 'Reservar a mano' }));
  const hoja = await screen.findByRole('dialog', { name: /Reserva a mano/ });
  const turnos = await within(hoja).findAllByRole('radio');
  fireEvent.click(turnos[0]);
  fireEvent.change(within(hoja).getByLabelText('Nombre de quien reserva'), { target: { value: 'Ana Ruiz' } });
  fireEvent.click(within(hoja).getByRole('button', { name: 'Guardar reserva' }));

  expect(await screen.findByText('Ana Ruiz')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('tab', { name: 'Historial' }));
  expect(await screen.findByText(/Cargó una reserva a mano/)).toBeInTheDocument();
});

test('en Llegadas un código corto registra la llegada una vez y la segunda vez se rechaza', async () => {
  render(<PanelDelClub />);
  fireEvent.click(await screen.findByRole('tab', { name: 'Llegadas' }));
  const campo = await screen.findByLabelText('Código corto del jugador');
  fireEvent.change(campo, { target: { value: 'tenis2' } });
  fireEvent.click(screen.getByRole('button', { name: 'Registrar' }));
  expect(await screen.findByText('¡Llegó Lucía Paz!')).toBeInTheDocument();

  fireEvent.change(campo, { target: { value: 'TENIS2' } });
  fireEvent.click(screen.getByRole('button', { name: 'Registrar' }));
  expect(await screen.findByText('Ese código ya se usó.')).toBeInTheDocument();
});

test('el interruptor de registro de llegada se prende', async () => {
  render(<PanelDelClub />);
  fireEvent.click(await screen.findByRole('tab', { name: 'Llegadas' }));
  const interruptor = await screen.findByRole('switch', { name: 'Registro de llegada' });
  expect(interruptor).toHaveAttribute('aria-checked', 'false');
  fireEvent.click(interruptor);
  await waitFor(() => expect(interruptor).toHaveAttribute('aria-checked', 'true'));
  expect(screen.getByText(/Prendido desde el/)).toBeInTheDocument();
});

test('sin el segundo factor el panel explica qué falta y deja salir', async () => {
  jest.spyOn(panelApi, 'misClubes').mockRejectedValue(
    new ErrorDeReserva('DOBLE_VERIFICACION_REQUERIDA', 'Falta la verificación en dos pasos.', 403));
  const salir = jest.fn();
  render(<PanelDelClub onSalir={salir} />);
  expect(await screen.findByText('Falta tu segundo paso para entrar al panel')).toBeInTheDocument();
  expect(screen.queryByRole('tab', { name: 'Agenda' })).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: 'Salir y volver a entrar' }));
  expect(salir).toHaveBeenCalled();
});

test('los precios guardan y avisan cuando dos franjas se pisan', async () => {
  render(<PanelDelClub />);
  fireEvent.click(await screen.findByRole('tab', { name: 'Precios' }));
  const precio = await screen.findByLabelText('Precio, franja 1');
  fireEvent.change(precio, { target: { value: '17000' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar precios' }));
  expect(await screen.findByText('Precios guardados.')).toBeInTheDocument();

  fireEvent.change(screen.getByLabelText('Hasta, franja 1'), { target: { value: '20:00' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar precios' }));
  expect(await screen.findByText(/se pisan el mismo día/)).toBeInTheDocument();
});

test('si la agenda falla al abrir, Reintentar vuelve a mostrar el panel', async () => {
  const original = panelApi.checkin;
  jest.spyOn(panelApi, 'checkin')
    .mockRejectedValueOnce(new ErrorDeReserva('ERROR', 'No se pudo cargar.', 500))
    .mockImplementation((...a) => original(...a));
  render(<PanelDelClub />);
  fireEvent.click(await screen.findByRole('button', { name: 'Reintentar' }));
  expect(await screen.findByRole('tab', { name: 'Agenda' })).toBeInTheDocument();
});
