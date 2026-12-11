import { cuandoRelativo, fechaLocal, hora, mmss, precio } from '../formato';

describe('formato de reservas', () => {
  test('muestra la hora en la zona del club aunque el dato venga en UTC', () => {
    expect(hora('2026-12-15T21:00:00Z', 'America/Argentina/Buenos_Aires')).toBe('18:00');
  });

  test('el reloj del HOLD nunca es negativo y redondea hacia arriba', () => {
    expect(mmss(600000)).toBe('10:00');
    expect(mmss(59001)).toBe('01:00');
    expect(mmss(-5000)).toBe('00:00');
  });

  test('fecha local del club: a las 23:30 de Argentina ya es otro día en UTC', () => {
    const ahora = Date.parse('2026-12-16T02:30:00Z'); // 15/12 23:30 en Argentina
    expect(fechaLocal(0, 'America/Argentina/Buenos_Aires', ahora)).toBe('2026-12-15');
    expect(fechaLocal(1, 'America/Argentina/Buenos_Aires', ahora)).toBe('2026-12-16');
  });

  test('cuándo, en palabras', () => {
    const ahora = Date.parse('2026-12-15T15:00:00Z');
    expect(cuandoRelativo('2026-12-15T22:00:00Z', ahora)).toBe('hoy');
    expect(cuandoRelativo('2026-12-16T15:00:00Z', ahora)).toBe('mañana');
    expect(cuandoRelativo('2026-12-18T15:00:00Z', ahora)).toBe('en 3 días');
  });

  test('precio en pesos sin decimales', () => {
    expect(precio(15000).replace(/\s/g, ' ')).toMatch(/15\.000/);
  });
});
