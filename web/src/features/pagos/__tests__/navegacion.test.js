import { irA } from '../navegacion';

describe('irA', () => {
  test('no sale de la app hacia un host que no es de Mercado Pago', () => {
    expect(() => irA('https://evil.example/pago')).toThrow('Mercado Pago');
    // eslint-disable-next-line no-script-url
    expect(() => irA('javascript:alert(1)')).toThrow();
    expect(() => irA('http://www.mercadopago.com.ar/checkout')).toThrow();
  });

  test('las rutas propias se navegan sin recargar', () => {
    irA('/pagos/resultado?reserva=1');
    expect(window.location.pathname).toBe('/pagos/resultado');
  });
});
