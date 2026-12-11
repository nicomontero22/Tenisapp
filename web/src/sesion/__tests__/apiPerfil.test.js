// Con backend real: /api/me lleva el ID token y el de App Check; sin token no sale ningún pedido.
let axios;

describe('perfil contra el backend', () => {
  let adapter;
  beforeEach(() => {
    jest.resetModules();
    process.env.REACT_APP_API_URL = 'http://backend.invalid';
    axios = require('axios');
    adapter = jest.fn(async (config) => ({ data: { id: 'u1', profileComplete: false }, status: 200, statusText: 'OK', headers: {}, config }));
    axios.defaults.adapter = adapter;
  });
  afterEach(() => { delete process.env.REACT_APP_API_URL; delete axios.defaults.adapter; });

  test('sin sesión no llama y el error es SIN_SESION', async () => {
    const { perfilReal } = require('../apiPerfil');
    await expect(perfilReal.obtener()).rejects.toMatchObject({ codigo: 'SIN_SESION' });
    expect(adapter).not.toHaveBeenCalled();
  });

  test('manda Bearer y X-Firebase-AppCheck, y el PUT no incluye el rol', async () => {
    const { perfilReal, configurarSesion } = require('../apiPerfil');
    configurarSesion({ token: async () => 'id-token', appCheck: async () => 'ac-token' });
    await perfilReal.guardar({ name: 'Ana', phone: '+5491155555555', skillLevel: 'ADVANCED' });
    const config = adapter.mock.calls[0][0];
    expect(config.method).toBe('put');
    expect(config.url).toBe('/me');
    expect(config.headers.Authorization).toBe('Bearer id-token');
    expect(config.headers['X-Firebase-AppCheck']).toBe('ac-token');
    expect(JSON.parse(config.data)).toEqual({ name: 'Ana', phone: '+5491155555555', skillLevel: 'ADVANCED' });
  });

  test('un 401 del backend se traduce en SIN_SESION', async () => {
    adapter.mockImplementation(async (config) => {
      const e = new Error('401'); e.response = { status: 401, data: {} }; e.config = config; throw e;
    });
    const { perfilReal, configurarSesion } = require('../apiPerfil');
    configurarSesion({ token: async () => 'vencido' });
    await expect(perfilReal.obtener()).rejects.toMatchObject({ codigo: 'SIN_SESION', estado: 401 });
  });
});

describe('reservas usa el token del login', () => {
  beforeEach(() => {
    jest.resetModules();
    process.env.REACT_APP_API_URL = 'http://backend.invalid';
    axios = require('axios');
  });
  afterEach(() => { delete process.env.REACT_APP_API_URL; delete axios.defaults.adapter; });

  test('configurarToken y configurarAppCheck llegan a los headers', async () => {
    const adapter = jest.fn(async (config) => ({ data: [], status: 200, statusText: 'OK', headers: {}, config }));
    axios.defaults.adapter = adapter;
    const { api, configurarToken, configurarAppCheck } = require('../../features/reservas/api');
    configurarToken(async () => 'id-token');
    configurarAppCheck(async () => 'ac-token');
    await api.misReservas();
    const { headers } = adapter.mock.calls[0][0];
    expect(headers.Authorization).toBe('Bearer id-token');
    expect(headers['X-Firebase-AppCheck']).toBe('ac-token');
  });
});
