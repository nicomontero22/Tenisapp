// "Hecho cuando" de la Fase 1, en modo prueba: un usuario nuevo entra con Google, completa su
// ficha y llega a la app. (Con Firebase real el flujo es el mismo; cambia de dónde sale la cuenta.)
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import App from '../../App';

beforeEach(() => localStorage.clear());

test('entra, completa la ficha y no se la vuelve a pedir', async () => {
  const { unmount } = render(<App />);
  fireEvent.click(await screen.findByRole('button', { name: /seguir con google/i }));

  // Fase 8: primero los términos; sin marcar la casilla no deja seguir.
  const aceptar = await screen.findByRole('button', { name: /aceptar y seguir/i }, { timeout: 3000 });
  fireEvent.click(aceptar);
  expect(await screen.findByText(/marcá la casilla/i)).toBeInTheDocument();
  fireEvent.click(screen.getByRole('checkbox', { name: /leí y acepto/i }));
  fireEvent.click(aceptar);

  expect(await screen.findByRole('heading', { name: /armemos tu ficha/i }, { timeout: 3000 })).toBeInTheDocument();

  const guardar = screen.getByRole('button', { name: /saltar a la cancha/i });
  fireEvent.click(guardar); // sin nivel ni teléfono no guarda
  expect(await screen.findByText(/entre 8 y 20 números/i)).toBeInTheDocument();

  fireEvent.change(screen.getByLabelText(/tu celular/i), { target: { value: '+54 9 11 5555 5555' } });
  fireEvent.click(screen.getByRole('radio', { name: /avanzado/i }));
  expect(screen.getByRole('radio', { name: /avanzado/i })).toHaveAttribute('aria-checked', 'true');
  fireEvent.click(guardar);

  await waitFor(() => expect(screen.queryByRole('heading', { name: /armemos tu ficha/i })).not.toBeInTheDocument(), { timeout: 3000 });

  // Al volver, la sesión y la ficha siguen: entra directo.
  unmount();
  render(<App />);
  await waitFor(() => expect(screen.queryByRole('heading', { name: /prendé la luz/i })).not.toBeInTheDocument());
  expect(screen.queryByRole('heading', { name: /armemos tu ficha/i })).not.toBeInTheDocument();
});

test('el nivel se mueve con las flechas del teclado', async () => {
  render(<App />);
  fireEvent.click(await screen.findByRole('button', { name: /seguir con google/i }));
  fireEvent.click(await screen.findByRole('checkbox', { name: /leí y acepto/i }, { timeout: 3000 }));
  fireEvent.click(screen.getByRole('button', { name: /aceptar y seguir/i }));
  const principiante = await screen.findByRole('radio', { name: /principiante/i }, { timeout: 3000 });
  fireEvent.click(principiante);
  fireEvent.keyDown(principiante, { key: 'ArrowRight' });
  expect(screen.getByRole('radio', { name: /intermedio/i })).toHaveAttribute('aria-checked', 'true');
});
