import { crearDemoPanel, CODIGO_DEMO } from '../demo';

const base = '/club-admin/clubs/demo-club';
const manana = () => {
  const d = new Date(Date.now() + 2 * 86400000 - 3 * 3600000);
  return d.toISOString().slice(0, 10);
};

describe('panel de demostración', () => {
  let p;
  beforeEach(() => { p = crearDemoPanel({ latencia: 0 }); });

  test('la reserva manual toma un turno libre y ese turno ya no se puede ni reservar ni bloquear', async () => {
    const fecha = manana();
    const { slots } = await p.get(`/courts/demo-c1/availability?date=${fecha}`);
    const libre = slots.find((s) => s.status === 'FREE');
    const r = await p.post(`${base}/bookings`, { courtId: 'demo-c1', startAt: libre.startAt, durationMinutes: libre.durationMinutes, customerName: 'Ana Ruiz', customerPhone: '+54 351 555 1234' });
    expect(r).toMatchObject({ source: 'MANUAL', holderName: 'Ana Ruiz', paid: 0 });

    await expect(p.post(`${base}/bookings`, { courtId: 'demo-c1', startAt: libre.startAt, durationMinutes: libre.durationMinutes, customerName: 'Otro' }))
      .rejects.toMatchObject({ codigo: 'TURNO_TOMADO' });
    await expect(p.post(`${base}/blocks`, { courtId: 'demo-c1', startsAt: libre.startAt, endsAt: libre.endAt, reason: 'MAINTENANCE' }))
      .rejects.toMatchObject({ codigo: 'HAY_RESERVAS' });
    await expect(p.post(`${base}/bookings`, { courtId: 'demo-c1', startAt: libre.startAt, durationMinutes: 60, customerName: '  ' }))
      .rejects.toMatchObject({ codigo: 'FALTA_EL_NOMBRE' });

    const agenda = await p.get(`${base}/agenda?date=${fecha}`);
    expect(agenda.courts[0].bookings.some((b) => b.id === r.id)).toBe(true);
    const historial = await p.get(`${base}/audit?limit=10`);
    expect(historial[0]).toMatchObject({ action: 'MANUAL_BOOKING_CREATED', entityId: r.id });
  });

  test('los precios no aceptan franjas que se pisan', async () => {
    const franja = { dayOfWeek: 1, startTime: '08:00', endTime: '12:00', durationMinutes: 60, price: 1000 };
    await expect(p.put(`${base}/courts/demo-c1/prices`, { rules: [franja, { ...franja, startTime: '10:00', endTime: '14:00' }] }))
      .rejects.toMatchObject({ codigo: 'PRECIOS_SUPERPUESTOS' });
    const guardadas = await p.put(`${base}/courts/demo-c1/prices`, { rules: [franja] });
    expect(guardadas).toEqual([franja]);
    expect(await p.get(`${base}/courts/demo-c1/prices`)).toEqual([franja]);
  });

  test('el código de ingreso sirve una sola vez y uno inventado no sirve', async () => {
    const hoy = new Date(Date.now() - 3 * 3600000).toISOString().slice(0, 10);
    await p.get(`${base}/agenda?date=${hoy}`);
    const ingreso = await p.post(`${base}/checkins`, { code: CODIGO_DEMO.toLowerCase() });
    expect(ingreso).toMatchObject({ playerName: 'Lucía Paz', method: 'CODE' });
    await expect(p.post(`${base}/checkins`, { code: CODIGO_DEMO })).rejects.toMatchObject({ codigo: 'CODIGO_USADO' });
    await expect(p.post(`${base}/checkins`, { code: 'ZZZZZZ' })).rejects.toMatchObject({ codigo: 'CODIGO_INVALIDO' });
  });
});
