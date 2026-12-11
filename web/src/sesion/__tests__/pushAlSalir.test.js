// Al cerrar sesión el dispositivo deja de recibir los avisos de esa cuenta (antes de soltar el token).
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { AuthProvider, useAuth } from '../../context/AuthContext';
import { desactivarPush } from '../../features/avisos/push';

jest.mock('../../features/avisos/push', () => ({
  configurarPush: jest.fn(),
  desactivarPush: jest.fn(async () => {}),
}));

beforeEach(() => localStorage.clear());

function Prueba() {
  const { user, loginWithGoogle, logout } = useAuth();
  return user
    ? <button type="button" onClick={logout}>salir</button>
    : <button type="button" onClick={() => loginWithGoogle()}>entrar</button>;
}

test('cerrar sesión da de baja el push del dispositivo', async () => {
  render(<AuthProvider><Prueba /></AuthProvider>);
  fireEvent.click(await screen.findByRole('button', { name: 'entrar' }));
  fireEvent.click(await screen.findByRole('button', { name: 'salir' }, { timeout: 3000 }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'entrar' })).toBeInTheDocument());
  expect(desactivarPush).toHaveBeenCalledTimes(1);
});
