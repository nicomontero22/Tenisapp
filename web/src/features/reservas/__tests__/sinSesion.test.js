// Con backend real y sin login conectado, las llamadas cortan con SIN_SESION en vez de 401 mudos.
describe('api con backend real y sin token', () => {
  beforeEach(() => {
    jest.resetModules();
    process.env.REACT_APP_API_URL = 'http://backend.invalid';
  });
  afterEach(() => { delete process.env.REACT_APP_API_URL; });

  test('sin configurarToken no sale ninguna llamada y el error es SIN_SESION', async () => {
    const { api } = require('../api');
    await expect(api.misEsperas()).rejects.toMatchObject({ codigo: 'SIN_SESION' });
  });
});
