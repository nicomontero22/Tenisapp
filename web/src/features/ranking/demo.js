// Backend de demostración en memoria para la Fase 7, solo sin REACT_APP_API_URL. Imita las
// respuestas de Spring Boot para ver las pantallas sin servidor. Nada de esto es fuente de verdad:
// el ELO real lo calcula el servidor al confirmar el rival.
import { ErrorDeReserva } from '../reservas/errores';

const MIN = 60 * 1000;
const DIA = 24 * 60 * MIN;
const ZONA = 'America/Argentina/Buenos_Aires';
const CLUB = { id: 'demo-club', name: 'Club de Tenis Ejemplo', timezone: ZONA };

const esperado = (propio, rival) => 1 / (1 + 10 ** ((rival - propio) / 400));
const deltaElo = (ganador, perdedor) => Math.round(32 * (1 - esperado(ganador, perdedor)));
/** Como el servidor: el marcador se guarda desde el lado de quien lo cargó. */
const darVuelta = (marcador) => marcador.split(' ').map((set) => set.replace(/^(\d{1,2})-(\d{1,2})/, '$2-$1')).join(' ');

/** Hora exacta (redondeada a la hora) de hace n días, para que las reservas se vean reales. */
const haceDias = (ahora, dias, horas = 0) => {
  const t = new Date(ahora - dias * DIA - horas * 60 * MIN);
  t.setUTCMinutes(0, 0, 0);
  return t.getTime();
};

export function crearDemoRanking({ reloj = () => Date.now(), demora = 250 } = {}) {
  const ahora0 = reloj();
  let n = 0;
  const nuevoId = (p) => `${p}-${(n += 1)}`;

  const yo = { nombre: 'Vos', elo: 1248 };
  const rivales = {
    'martina@example.com': { nombre: 'Martina Gómez', elo: 1302 },
    'joaco@example.com': { nombre: 'Joaquín Paz', elo: 1215 },
  };

  const reserva = (id, dias, cancha) => {
    const inicio = haceDias(ahora0, dias, 2);
    return {
      id, status: 'CONFIRMED', clubId: CLUB.id, clubName: CLUB.name, clubTimezone: ZONA, courtName: cancha,
      startAt: new Date(inicio).toISOString(), endAt: new Date(inicio + 60 * MIN).toISOString(), durationMinutes: 60,
    };
  };
  const reservas = [
    reserva('demo-res-ayer', 1, 'Cancha 2'),
    reserva('demo-res-martes', 3, 'Cancha 1'),
    reserva('demo-res-semana', 6, 'Cancha 3 (techada)'),
  ];

  const partidos = new Map();
  const historial = [];
  const agregar = (p) => partidos.set(p.id, p);

  // Un partido que cargó el rival y espera tu confirmación.
  agregar({
    id: 'demo-par-1', bookingId: 'demo-res-semana', playedAt: reservas[2].startAt, clubName: CLUB.name,
    rivalName: 'Joaquín Paz', rivalEmail: 'joaco@example.com', won: true, score: '3-6 6-7(4)',
    status: 'PENDING', ranked: false, reportedByMe: false, waitingForMe: true, eloChange: null,
  });
  // Historia ya confirmada, para el gráfico.
  [[24, 1200, 1216], [19, 1216, 1201], [14, 1201, 1219], [9, 1219, 1234], [5, 1234, 1248]].forEach(([dias, antes, despues], i) => {
    const id = `demo-par-viejo-${i}`;
    const at = new Date(haceDias(ahora0, dias)).toISOString();
    agregar({
      id, bookingId: `demo-res-vieja-${i}`, playedAt: at, clubName: CLUB.name,
      rivalName: i % 2 ? 'Martina Gómez' : 'Joaquín Paz', won: despues > antes, score: ((m) => (i % 2 === 0 ? m : darVuelta(m)))(despues > antes ? '6-4 6-2' : '4-6 6-7(3)'),
      status: 'CONFIRMED', ranked: true, reportedByMe: i % 2 === 0, waitingForMe: false, eloChange: despues - antes,
    });
    historial.push({ matchId: id, at, eloBefore: antes, eloAfter: despues });
  });

  const otros = [
    ['Lucía Ferreyra', 1388, 14], ['Martina Gómez', 1302, 11], ['Tomás Ríos', 1287, 9],
    ['Joaquín Paz', 1215, 8], ['Sofía Medina', 1196, 6], ['Bruno Castro', 1171, 7], ['Valentina Sosa', 1150, 4],
  ];
  const ranking = () => [...otros.map(([name, elo, matches]) => ({ name, elo, matches })),
    { name: yo.nombre, elo: yo.elo, matches: historial.length }]
    .sort((a, b) => b.elo - a.elo)
    .map((p, i) => ({ position: i + 1, ...p }));

  const esperar = (valor) => new Promise((resolver, rechazar) => {
    setTimeout(() => (valor instanceof ErrorDeReserva ? rechazar(valor) : resolver(valor)), demora);
  });
  const error = (codigo, mensaje, estado = 409) => new ErrorDeReserva(codigo, mensaje, estado);
  const vista = ({ rivalEmail, ...p }) => p;
  const lista = () => [...partidos.values()].sort((a, b) => b.playedAt.localeCompare(a.playedAt)).map(vista);

  function get(url) {
    let m;
    if (url === '/clubs') return esperar([CLUB]);
    if (url === '/bookings/mine') return esperar({ upcoming: [], past: reservas });
    if (url === '/matches/mine') return esperar(lista());
    if (url === '/me/elo') return esperar({ elo: yo.elo, history: [...historial].reverse() });
    if ((m = url.match(/^\/clubs\/([^/]+)\/ranking$/))) {
      return esperar(m[1] === CLUB.id ? ranking() : error('CLUB_NO_ENCONTRADO', 'No encontramos ese club.', 404));
    }
    return esperar(error('ERROR', 'Ruta desconocida', 404));
  }

  function post(url, body) {
    let m;
    if ((m = url.match(/^\/bookings\/([^/]+)\/result$/))) {
      const r = reservas.find((x) => x.id === m[1]);
      if (!r) return esperar(error('NO_ENCONTRADA', 'No encontramos esa reserva.', 404));
      if ([...partidos.values()].some((p) => p.bookingId === r.id && p.status !== 'REJECTED')) {
        return esperar(error('RESULTADO_YA_CARGADO', 'Ese partido ya tiene un resultado cargado.'));
      }
      if (!body.rivalEmail) return esperar(error('FALTA_RIVAL', 'Falta el email del rival.', 400));
      const rival = rivales[body.rivalEmail.toLowerCase()];
      if (!rival) return esperar(error('RIVAL_NO_ENCONTRADO', 'No hay nadie con ese email.', 422));
      const p = {
        id: nuevoId('demo-par'), bookingId: r.id, playedAt: r.startAt, clubName: r.clubName, rivalName: rival.nombre,
        rivalEmail: body.rivalEmail, won: body.won, score: body.score, status: 'PENDING', ranked: false,
        reportedByMe: true, waitingForMe: false, eloChange: null,
      };
      agregar(p);
      // En la demo el rival confirma solo, a los pocos segundos, para ver el ELO moverse.
      setTimeout(() => confirmarComoRival(p.id), 4000);
      return esperar(vista(p));
    }
    if ((m = url.match(/^\/matches\/([^/]+)\/(confirm|reject)$/))) {
      const p = partidos.get(m[1]);
      if (!p) return esperar(error('NO_ENCONTRADO', 'No encontramos ese partido.', 404));
      if (p.reportedByMe) return esperar(error('LO_CONFIRMA_EL_RIVAL', 'Lo tiene que confirmar tu rival.', 403));
      if (p.status !== 'PENDING') return esperar(error('PARTIDO_YA_RESUELTO', 'Ese partido ya se resolvió.'));
      if (m[2] === 'reject') {
        Object.assign(p, { status: 'REJECTED', waitingForMe: false });
        return esperar(vista(p));
      }
      return esperar(vista(resolver(p)));
    }
    return esperar(error('ERROR', 'Ruta desconocida', 404));
  }

  function resolver(p) {
    const rival = Object.values(rivales).find((x) => x.nombre === p.rivalName) || { elo: 1200 };
    const d = p.won ? deltaElo(yo.elo, rival.elo) : -deltaElo(rival.elo, yo.elo);
    historial.push({ matchId: p.id, at: new Date(reloj()).toISOString(), eloBefore: yo.elo, eloAfter: yo.elo + d });
    yo.elo += d;
    rival.elo -= d;
    return Object.assign(p, { status: 'CONFIRMED', ranked: true, waitingForMe: false, eloChange: d });
  }

  function confirmarComoRival(id) {
    const p = partidos.get(id);
    if (p && p.status === 'PENDING') resolver(p);
  }

  return { get, post };
}
