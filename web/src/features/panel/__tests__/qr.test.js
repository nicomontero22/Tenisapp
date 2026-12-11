import { generarQR } from '../qr';

const buscador = (m, x, y) => [0, 1, 2, 3, 4, 5, 6].every((d) => m[y][x + d] && m[y + 6][x + d] && m[y + d][x] && m[y + d][x + 6])
  && m[y + 3][x + 3];

describe('generador de QR', () => {
  test('el pase del servidor (47 caracteres) entra en la versión 4: 33 módulos de lado', () => {
    const m = generarQR(`TR1.${'a'.repeat(43)}`);
    expect(m).toHaveLength(33);
    m.forEach((fila) => expect(fila).toHaveLength(33));
  });

  test('tiene los tres cuadrados de las esquinas que buscan los lectores', () => {
    const m = generarQR('K7PM2Q');
    const n = m.length;
    expect(buscador(m, 0, 0)).toBe(true);
    expect(buscador(m, n - 7, 0)).toBe(true);
    expect(buscador(m, 0, n - 7)).toBe(true);
    expect(m[n - 8][8]).toBe(true); // módulo oscuro fijo de la norma
  });

  test('el mismo texto da siempre el mismo código, y uno distinto da otro', () => {
    expect(generarQR('TR1.abc')).toEqual(generarQR('TR1.abc'));
    expect(generarQR('TR1.abc')).not.toEqual(generarQR('TR1.abd'));
  });

  test('un texto que no entra avisa en vez de dibujar algo ilegible', () => {
    expect(() => generarQR('x'.repeat(200))).toThrow('demasiado largo');
  });
});
