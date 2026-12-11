import React from 'react';
import { fireEvent, render, screen, within } from '@testing-library/react';
import RankingHub from '../RankingHub';
import { reiniciarDemo } from '../api';

// Sin REACT_APP_API_URL las pantallas corren contra la demo en memoria (demo.js); cada test arranca
// con la demo limpia.
beforeEach(reiniciarDemo);

test('muestra lo que te toca: confirmar el del rival y cargar lo que jugaste', async () => {
  render(<RankingHub />);
  expect(screen.getByRole('tab', { name: /Partidos/ })).toBeInTheDocument();
  const titulo = await screen.findByRole('heading', { name: 'Te toca confirmar' }, { timeout: 3000 });
  const seccion = titulo.closest('section');
  expect(within(seccion).getByText('Joaquín Paz')).toBeInTheDocument();
  expect(within(seccion).getByText(/Según tu rival,/)).toHaveTextContent('Según tu rival, ganaste 6-3 7-6(4).');
  expect(screen.getAllByRole('button', { name: 'Cargar resultado' })).toHaveLength(2);
});

test('confirmar el resultado del rival mueve tu ELO', async () => {
  render(<RankingHub />);
  fireEvent.click(await screen.findByRole('button', { name: 'Confirmar' }, { timeout: 3000 }));
  expect(await screen.findByText(/Confirmado\. Tu ELO: \+/, {}, { timeout: 3000 })).toBeInTheDocument();
  fireEvent.click(screen.getByRole('tab', { name: 'Mi ELO' }));
  expect(await screen.findByText(/en tus últimos 6 partidos rankeados/, {}, { timeout: 3000 })).toBeInTheDocument();
});

test('cargar un resultado valida el marcador y después lo deja esperando al rival', async () => {
  render(<RankingHub />);
  fireEvent.click((await screen.findAllByRole('button', { name: 'Cargar resultado' }, { timeout: 3000 }))[0]);
  const hoja = screen.getByRole('dialog', { name: 'Cargar el resultado' });
  fireEvent.click(within(hoja).getByRole('radio', { name: 'Gané' }));
  fireEvent.change(within(hoja).getByPlaceholderText('rival@email.com'), { target: { value: 'martina@example.com' } });
  fireEvent.change(within(hoja).getByPlaceholderText('6-4 3-6 10-8'), { target: { value: '6-4 seis' } });
  fireEvent.click(within(hoja).getByRole('button', { name: 'Enviar resultado' }));
  expect(within(hoja).getByRole('alert')).toHaveTextContent(/por sets/);

  fireEvent.change(within(hoja).getByPlaceholderText('6-4 3-6 10-8'), { target: { value: '6-4 6-3' } });
  fireEvent.click(within(hoja).getByRole('button', { name: 'Enviar resultado' }));
  expect(await screen.findByText(/Cuando Martina Gómez lo confirme/, {}, { timeout: 3000 })).toBeInTheDocument();
  expect(await screen.findByText('Esperando al rival', {}, { timeout: 3000 })).toBeInTheDocument();
});

test('el ranking del club muestra puesto, nombre y ELO, sin contactos', async () => {
  render(<RankingHub />);
  fireEvent.click(screen.getByRole('tab', { name: 'Ranking' }));
  const tabla = await screen.findByRole('list', { name: /Ranking de Club de Tenis Ejemplo/ }, { timeout: 3000 });
  const filas = within(tabla).getAllByRole('listitem');
  expect(filas[0]).toHaveTextContent('Lucía Ferreyra');
  expect(filas[0]).toHaveTextContent('1388');
  expect(tabla).not.toHaveTextContent('@');
});

test('si falla el ranking del club, Reintentar lo vuelve a pedir', async () => {
  const api = require('../api').apiRanking;
  const original = api.ranking;
  let veces = 0;
  api.ranking = (id) => {
    veces += 1;
    return veces === 1 ? Promise.reject(new Error('Se cortó la conexión.')) : original(id);
  };
  try {
    render(<RankingHub />);
    fireEvent.click(screen.getByRole('tab', { name: 'Ranking' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reintentar' }, { timeout: 3000 }));
    expect(await screen.findByRole('list', { name: /Ranking de Club de Tenis Ejemplo/ }, { timeout: 3000 })).toBeInTheDocument();
  } finally {
    api.ranking = original;
  }
});
