import { rutaDePago } from '../navegacion';

const loc = (url) => { const u = new URL(url, 'http://localhost'); return { pathname: u.pathname, search: u.search }; };

test('reconoce las rutas de pago', () => {
  expect(rutaDePago(loc('/pagos/resultado?reserva=abc&status=approved'))).toEqual({ tipo: 'resultado', reservaId: 'abc', pista: 'approved' });
  expect(rutaDePago(loc('/pagos/resultado?reserva=abc&collection_status=rejected')).pista).toBe('rejected');
  expect(rutaDePago(loc('/pagos/prueba/link-1?reserva=abc'))).toEqual({ tipo: 'checkout-prueba', intentId: 'link-1', reservaId: 'abc' });
  expect(rutaDePago(loc('/invitacion/AbCdEfGhIjKlMnOpQrStUvWx'))).toEqual({ tipo: 'invitacion', codigo: 'AbCdEfGhIjKlMnOpQrStUvWx' });
});

test('ignora todo lo demás', () => {
  expect(rutaDePago(loc('/'))).toBeNull();
  expect(rutaDePago(loc('/pagos/resultado'))).toBeNull();
  expect(rutaDePago(loc('/invitacion/corto'))).toBeNull();
  expect(rutaDePago(loc('/invitacion/<script>alert(1)</script>xxxxxxxxxxxx'))).toBeNull();
});
