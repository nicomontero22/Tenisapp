import { crearDemo } from '../demo';
import { fechaLocal } from '../formato';

const MIN = 60000;

function armar() {
  let ahora = Date.parse('2026-12-15T12:00:00Z'); // 9:00 en Argentina
  const demo = crearDemo({ latencia: 0, reloj: () => ahora, liberarEsperaEn: 10000 });
  return { demo, avanzar: (ms) => { ahora += ms; } };
}

async function turnoCon(demo, estado) {
  const fecha = fechaLocal(1, 'America/Argentina/Buenos_Aires', Date.parse('2026-12-15T12:00:00Z'));
  const { slots } = await demo.get(`/courts/demo-c1/availability?date=${fecha}`);
  return slots.find((s) => s.status === estado);
}

describe('backend de demostración (mismas reglas que Spring Boot)', () => {
  test('reservar deja un HOLD de 10 minutos que vence solo y libera el turno', async () => {
    const { demo, avanzar } = armar();
    const t = await turnoCon(demo, 'FREE');
    const r = await demo.post('/bookings', { courtId: 'demo-c1', startAt: t.startAt, durationMinutes: 60 });
    expect(r.status).toBe('HOLD');
    expect(Date.parse(r.holdExpiresAt) - Date.parse('2026-12-15T12:00:00Z')).toBe(10 * MIN);

    await expect(demo.post('/bookings', { courtId: 'demo-c1', startAt: t.startAt, durationMinutes: 60 }))
      .rejects.toMatchObject({ codigo: 'TURNO_TOMADO' });

    avanzar(10 * MIN + 1);
    expect((await demo.get(`/bookings/${r.id}`)).status).toBe('EXPIRED');
  });

  test('máximo 2 HOLD a la vez', async () => {
    const { demo } = armar();
    const fecha = fechaLocal(2, 'America/Argentina/Buenos_Aires', Date.parse('2026-12-15T12:00:00Z'));
    const libres = (await demo.get(`/courts/demo-c1/availability?date=${fecha}`)).slots.filter((s) => s.status === 'FREE');
    await demo.post('/bookings', { courtId: 'demo-c1', startAt: libres[0].startAt, durationMinutes: 60 });
    await demo.post('/bookings', { courtId: 'demo-c1', startAt: libres[1].startAt, durationMinutes: 60 });
    await expect(demo.post('/bookings', { courtId: 'demo-c1', startAt: libres[2].startAt, durationMinutes: 60 }))
      .rejects.toMatchObject({ codigo: 'MAXIMO_DE_HOLDS' });
  });

  test('anotarse en un turno ocupado y recibir la oferta cuando se libera', async () => {
    const { demo, avanzar } = armar();
    const t = await turnoCon(demo, 'BOOKED');
    const e = await demo.post('/courts/demo-c1/waitlist', { startAt: t.startAt, durationMinutes: 60 });
    expect(e.position).toBe(1);
    expect(e.status).toBe('WAITING');

    avanzar(11000);
    const [oferta] = await demo.get('/waitlist/mine');
    expect(oferta.status).toBe('OFFERED');
    expect(Date.parse(oferta.offeredUntil) - (Date.parse('2026-12-15T12:00:00Z') + 11000)).toBe(5 * MIN);

    const r = await demo.post(`/waitlist/${e.id}/accept`);
    expect(r.status).toBe('HOLD');
    expect(r.fromWaitlist).toBe(true);
  });

  test('un turno libre no admite lista de espera', async () => {
    const { demo } = armar();
    const t = await turnoCon(demo, 'FREE');
    await expect(demo.post('/courts/demo-c1/waitlist', { startAt: t.startAt, durationMinutes: 60 }))
      .rejects.toMatchObject({ codigo: 'TURNO_LIBRE' });
  });
});
