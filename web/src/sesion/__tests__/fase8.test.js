// "Hecho cuando" de la Fase 8 en la web: términos y privacidad públicos, aceptar la versión vigente,
// borrar la cuenta (con el aviso de reservas por jugar) y las llamadas a /api/me.
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import App from '../../App';
import BorrarCuenta from '../BorrarCuenta';
import { AuthProvider, useAuth } from '../../context/AuthContext';

beforeEach(() => {
  localStorage.clear();
  window.history.pushState({}, '', '/');
});

test('/terminos y /privacidad se leen sin entrar', async () => {
  window.history.pushState({}, '', '/terminos');
  const { unmount } = render(<App />);
  expect(screen.getByRole('heading', { name: /términos y condiciones/i })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /seguir con google/i })).not.toBeInTheDocument();
  unmount();
  window.history.pushState({}, '', '/privacidad/');
  render(<App />);
  expect(screen.getByRole('heading', { name: /política de privacidad/i })).toBeInTheDocument();
  expect(screen.getAllByText(/25\.326/).length).toBeGreaterThan(0);
});

test('la aceptación queda guardada: al volver no se pide de nuevo', async () => {
  const { unmount } = render(<App />);
  fireEvent.click(await screen.findByRole('button', { name: /seguir con google/i }));
  fireEvent.click(await screen.findByRole('checkbox', { name: /leí y acepto/i }, { timeout: 3000 }));
  fireEvent.click(screen.getByRole('button', { name: /aceptar y seguir/i }));
  expect(await screen.findByRole('heading', { name: /armemos tu ficha/i }, { timeout: 3000 })).toBeInTheDocument();
  unmount();
  render(<App />);
  expect(await screen.findByRole('heading', { name: /armemos tu ficha/i }, { timeout: 3000 })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /aceptar y seguir/i })).not.toBeInTheDocument();
});

describe('contra el backend', () => {
  let axios;
  let adapter;
  beforeEach(() => {
    jest.resetModules();
    process.env.REACT_APP_API_URL = 'http://backend.invalid';
    axios = require('axios');
    adapter = jest.fn(async (config) => ({ data: {}, status: 200, statusText: 'OK', headers: {}, config }));
    axios.defaults.adapter = adapter;
  });
  afterEach(() => { delete process.env.REACT_APP_API_URL; delete axios.defaults.adapter; });

  test('acepta con PUT /me/terms y borra con DELETE /me', async () => {
    const { perfilReal, configurarSesion, VERSION_TERMINOS } = require('../apiPerfil');
    configurarSesion({ token: async () => 'id-token' });
    await perfilReal.aceptarTerminos(VERSION_TERMINOS);
    await perfilReal.borrarCuenta();
    const [aceptar, borrar] = adapter.mock.calls.map((c) => c[0]);
    expect(aceptar.method).toBe('put');
    expect(aceptar.url).toBe('/me/terms');
    expect(JSON.parse(aceptar.data)).toEqual({ version: VERSION_TERMINOS });
    expect(borrar.method).toBe('delete');
    expect(borrar.url).toBe('/me');
    expect(borrar.headers.Authorization).toBe('Bearer id-token');
  });

  test('con reservas por jugar muestra el mensaje del backend', async () => {
    adapter.mockImplementation(async (config) => {
      const e = new Error('409');
      e.response = { status: 409, data: { code: 'TIENE_RESERVAS_PROXIMAS', detail: 'Tenés reservas por jugar.' } };
      e.config = config;
      throw e;
    });
    const { perfilReal, configurarSesion } = require('../apiPerfil');
    configurarSesion({ token: async () => 'id-token' });
    await expect(perfilReal.borrarCuenta()).rejects.toMatchObject({
      codigo: 'TIENE_RESERVAS_PROXIMAS', message: 'Tenés reservas por jugar.', estado: 409,
    });
  });
});

test('borrar la cuenta pide confirmar y deja afuera; al volver a entrar arranca de cero', async () => {
  function Prueba() {
    const { user, loginWithGoogle, aceptarTerminos } = useAuth();
    if (!user) return <button type="button" onClick={() => loginWithGoogle()}>entrar</button>;
    return (
      <div>
        <p>{user.terminosAceptados ? 'aceptados' : 'sin aceptar'}</p>
        <button type="button" onClick={aceptarTerminos}>aceptar</button>
        <BorrarCuenta />
      </div>
    );
  }
  render(<AuthProvider><Prueba /></AuthProvider>);
  fireEvent.click(await screen.findByRole('button', { name: 'entrar' }));
  fireEvent.click(await screen.findByRole('button', { name: 'aceptar' }, { timeout: 3000 }));
  expect(await screen.findByText('aceptados')).toBeInTheDocument();

  fireEvent.click(screen.getByRole('button', { name: /borrar mi cuenta/i }));
  expect(screen.getByRole('alertdialog', { name: /borrar tu cuenta/i })).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: /sí, borrar mi cuenta/i }));
  fireEvent.click(await screen.findByRole('button', { name: 'entrar' }, { timeout: 3000 }));
  expect(await screen.findByText('sin aceptar', {}, { timeout: 3000 })).toBeInTheDocument();
  await waitFor(() => expect(localStorage.getItem('tenis_perfil_prueba-jugador')).toBeNull());
});
