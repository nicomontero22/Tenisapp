// Con backend real, el panel usa el mismo cliente con token que el resto de la app.
describe('panel con backend real y sin token', () => {
  beforeEach(() => {
    jest.resetModules();
    process.env.REACT_APP_API_URL = 'http://backend.invalid';
  });
  afterEach(() => { delete process.env.REACT_APP_API_URL; });

  test('sin sesión no sale ninguna llamada y el error es SIN_SESION', async () => {
    const { panelApi, modoDemo } = require('../api');
    expect(modoDemo).toBe(false);
    await expect(panelApi.agenda('c1', '2026-12-11')).rejects.toMatchObject({ codigo: 'SIN_SESION' });
  });
});
