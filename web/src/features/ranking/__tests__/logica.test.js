import {
  cuerpoDeCarga, diasParaCargar, estadoDePartido, marcadorDesdeMi, normalizarMarcador, porCargar, serieElo, textoCambio, validarCarga,
} from '../logica';

const HORA = 60 * 60 * 1000;
const DIA = 24 * HORA;
const ahora = Date.parse('2026-12-11T15:00:00Z');
const reserva = (id, finHaceMs, status = 'CONFIRMED') => ({
  id, status, startAt: new Date(ahora - finHaceMs - HORA).toISOString(), endAt: new Date(ahora - finHaceMs).toISOString(),
});

test('solo quedan por cargar las confirmadas, terminadas, dentro de los 7 días y sin resultado activo', () => {
  const pasadas = [
    reserva('ok', 2 * HORA),
    reserva('cancelada', 2 * HORA, 'CANCELLED'),
    reserva('todavia-no', -HORA),
    reserva('vencida', 8 * DIA),
    reserva('con-resultado', DIA),
    reserva('rechazada', DIA),
  ];
  const partidos = [
    { bookingId: 'con-resultado', status: 'PENDING' },
    { bookingId: 'rechazada', status: 'REJECTED' },
  ];
  expect(porCargar(pasadas, partidos, ahora).map((r) => r.id)).toEqual(['ok', 'rechazada']);
});

test('cuenta los días que quedan para cargar', () => {
  expect(diasParaCargar(reserva('a', HORA), ahora)).toBe(6);
  expect(diasParaCargar(reserva('b', 6 * DIA + HORA), ahora)).toBe(0);
});

test('valida el formulario como el servidor', () => {
  expect(validarCarga({ won: null })).toMatch(/ganaste o perdiste/);
  expect(validarCarga({ won: true, rivalEmail: 'no-es-email' })).toMatch(/email/);
  expect(validarCarga({ won: false, score: '6-4 tres' })).toMatch(/por sets/);
  expect(validarCarga({ won: true, rivalEmail: ' rival@example.com ', score: '6-4, 7-6(5)' })).toBeNull();
  expect(validarCarga({ won: false })).toBeNull();
});

test('el cuerpo no manda campos vacíos y normaliza el marcador', () => {
  expect(normalizarMarcador(' 6-4 ,  3-6 / 10-8 ')).toBe('6-4 3-6 10-8');
  expect(cuerpoDeCarga({ won: true, rivalEmail: '  ', score: '' })).toEqual({ won: true, rivalEmail: null, score: null });
  expect(cuerpoDeCarga({ won: false, rivalEmail: ' a@b.co ', score: '6-4,6-4' })).toEqual({ won: false, rivalEmail: 'a@b.co', score: '6-4 6-4' });
});

test('la serie del ELO va del arranque al último partido', () => {
  const historial = [
    { at: '2026-12-10T00:00:00Z', eloBefore: 1216, eloAfter: 1200 },
    { at: '2026-12-01T00:00:00Z', eloBefore: 1200, eloAfter: 1216 },
  ];
  expect(serieElo(historial, 1200).map((p) => p.elo)).toEqual([1200, 1216, 1200]);
  expect(serieElo([], 1200)).toEqual([{ at: null, elo: 1200 }]);
});

test('textos de cambio y de estado', () => {
  expect([textoCambio(16), textoCambio(-8), textoCambio(0)]).toEqual(['+16', '−8', '±0']);
  expect(estadoDePartido({ status: 'PENDING', waitingForMe: true }).texto).toBe('Te toca confirmar');
  expect(estadoDePartido({ status: 'PENDING', waitingForMe: false }).texto).toBe('Esperando al rival');
  expect(estadoDePartido({ status: 'CONFIRMED', ranked: false }).texto).toBe('No suma al ranking');
  expect(estadoDePartido({ status: 'REJECTED' }).texto).toBe('Rechazado');
});

test('el marcador que cargó el rival se lee desde mi lado', () => {
  expect(marcadorDesdeMi({ reportedByMe: false, score: '4-6 6-7(5) 10-8' })).toBe('6-4 7-6(5) 8-10');
  expect(marcadorDesdeMi({ reportedByMe: true, score: '4-6 6-3' })).toBe('4-6 6-3');
  expect(marcadorDesdeMi({ reportedByMe: false, score: null })).toBeNull();
});
