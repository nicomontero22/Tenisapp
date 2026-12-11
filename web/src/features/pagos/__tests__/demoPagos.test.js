import { crearDemo } from '../../reservas/demo';
import { fechaLocal } from '../../reservas/formato';

const MIN = 60000;

function armar(opciones = {}) {
  let ahora = Date.parse('2026-12-15T12:00:00Z');
  const demo = crearDemo({ latencia: 0, reloj: () => ahora, origen: () => 'http://localhost', ...opciones });
  return { demo, avanzar: (ms) => { ahora += ms; } };
}

async function reservar(demo) {
  const fecha = fechaLocal(1, 'America/Argentina/Buenos_Aires', Date.parse('2026-12-15T12:00:00Z'));
  const { slots } = await demo.get(`/courts/demo-c1/availability?date=${fecha}`);
  const t = slots.find((s) => s.status === 'FREE');
  return demo.post('/bookings', { courtId: 'demo-c1', startAt: t.startAt, durationMinutes: 60 });
}

describe('pagos en la demo (mismas reglas que PagosService)', () => {
  test('pagar todo: el checkout de prueba aprueba y la reserva se confirma', async () => {
    const { demo } = armar();
    const r = await reservar(demo);
    const link = await demo.post(`/bookings/${r.id}/checkout`);
    expect(link.checkoutUrl).toBe(`http://localhost/pagos/prueba/${link.intentId}?reserva=${r.id}`);
    expect(link.amount).toBe(r.price);
    await demo.post(`/test-payments/${link.intentId}`, { result: 'approved' });
    expect((await demo.get(`/bookings/${r.id}/payment`)).bookingStatus).toBe('CONFIRMED');
  });

  test('sin seña por buen puntaje: confirma sin pagar online y todo queda para el club', async () => {
    const { demo } = armar();
    const r = await reservar(demo);
    expect((await demo.get(`/bookings/${r.id}/payment`)).canWaiveDeposit).toBe(true);
    const e = await demo.post(`/bookings/${r.id}/waive-deposit`);
    expect(e).toMatchObject({ bookingStatus: 'CONFIRMED', depositWaived: true, onlineAmount: 0, balanceAtClub: r.price, canWaiveDeposit: false });
    await expect(demo.post(`/bookings/${r.id}/checkout`)).rejects.toMatchObject({ codigo: 'YA_CONFIRMADA' });
  });

  test('dividir: dos mitades que suman el precio, HOLD de 30 minutos y confirma con los dos pagos', async () => {
    const { demo, avanzar } = armar({ rivalSeSumaEn: 1000, rivalPagaEn: 2000 });
    const r = await reservar(demo);
    const e = await demo.post(`/bookings/${r.id}/split`);
    expect(e.shares.map((p) => p.amount).reduce((a, b) => a + b, 0)).toBe(r.price);
    expect(Date.parse(e.holdExpiresAt) - Date.parse(r.createdAt)).toBe(30 * MIN);
    expect(e.inviteCode).toBeTruthy();
    await expect(demo.post(`/bookings/${r.id}/checkout`)).rejects.toMatchObject({ codigo: 'RESERVA_DIVIDIDA' });

    const mio = await demo.post(`/bookings/${r.id}/players/demo-yo/checkout`);
    await demo.post(`/test-payments/${mio.intentId}`, { result: 'approved' });
    expect((await demo.get(`/bookings/${r.id}/payment`)).bookingStatus).toBe('HOLD');

    avanzar(2500); // el rival de la demo se suma y paga
    const final = await demo.get(`/bookings/${r.id}/payment`);
    expect(final.shares[1].holderName).toBe('Martina');
    expect(final.bookingStatus).toBe('CONFIRMED');
  });

  test('si el rival no paga a tiempo, se devuelve lo pagado', async () => {
    const { demo, avanzar } = armar({ rivalSeSumaEn: 10 * 60 * MIN, rivalPagaEn: 10 * 60 * MIN });
    const r = await reservar(demo);
    await demo.post(`/bookings/${r.id}/split`);
    const mio = await demo.post(`/bookings/${r.id}/players/demo-yo/checkout`);
    await demo.post(`/test-payments/${mio.intentId}`, { result: 'approved' });
    avanzar(31 * MIN);
    const e = await demo.get(`/bookings/${r.id}/payment`);
    expect(e.bookingStatus).toBe('EXPIRED');
    expect(e.refunds).toHaveLength(1);
    expect(e.refunds[0].reason).toBe('FALTO_EL_OTRO_PAGO');
  });

  test('quien reservó puede pagar la mitad que falta', async () => {
    const { demo } = armar({ rivalSeSumaEn: 10 * 60 * MIN, rivalPagaEn: 10 * 60 * MIN });
    const r = await reservar(demo);
    await demo.post(`/bookings/${r.id}/split`);
    for (const ruta of ['players/demo-yo/checkout', 'cover']) {
      const l = await demo.post(`/bookings/${r.id}/${ruta}`);
      await demo.post(`/test-payments/${l.intentId}`, { result: 'approved' });
    }
    const e = await demo.get(`/bookings/${r.id}/payment`);
    expect(e.bookingStatus).toBe('CONFIRMED');
    expect(e.shares[1].paidByMe).toBe(true);
  });
});
