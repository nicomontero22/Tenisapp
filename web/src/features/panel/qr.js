// Generador de códigos QR sin dependencias (modo byte, corrección de errores M, versiones 1 a 6).
// Alcanza para el pase de ingreso: el servidor manda un token de 47 caracteres y entra en la
// versión 4. Sigue la norma ISO/IEC 18004; los nombres de los pasos son los de la norma.

// Por versión: total de codewords, codewords de corrección por bloque y cantidad de bloques (nivel M).
const VERSIONES = [
  null,
  { total: 26, ec: 10, bloques: 1 },
  { total: 44, ec: 16, bloques: 1 },
  { total: 70, ec: 26, bloques: 1 },
  { total: 100, ec: 18, bloques: 2 },
  { total: 134, ec: 24, bloques: 2 },
  { total: 172, ec: 16, bloques: 4 },
];
const ALINEACION = [null, [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34]];

const datosDe = (v) => VERSIONES[v].total - VERSIONES[v].ec * VERSIONES[v].bloques;

function multiplicar(x, y) {
  let z = 0;
  for (let i = 7; i >= 0; i--) {
    z = (z << 1) ^ ((z >>> 7) * 0x11d);
    z ^= ((y >>> i) & 1) * x;
  }
  return z;
}

function divisor(grado) {
  const r = new Array(grado).fill(0);
  r[grado - 1] = 1;
  let raiz = 1;
  for (let i = 0; i < grado; i++) {
    for (let j = 0; j < r.length; j++) {
      r[j] = multiplicar(r[j], raiz);
      if (j + 1 < r.length) r[j] ^= r[j + 1];
    }
    raiz = multiplicar(raiz, 0x02);
  }
  return r;
}

function resto(datos, div) {
  const r = new Array(div.length).fill(0);
  for (const b of datos) {
    const factor = b ^ r.shift();
    r.push(0);
    for (let i = 0; i < r.length; i++) r[i] ^= multiplicar(div[i], factor);
  }
  return r;
}

/** Bytes UTF-8 del texto (sin TextEncoder, que no está en todos los entornos). */
function utf8(texto) {
  const e = encodeURIComponent(texto);
  const bytes = [];
  for (let i = 0; i < e.length; i++) {
    if (e[i] === '%') { bytes.push(parseInt(e.slice(i + 1, i + 3), 16)); i += 2; } else bytes.push(e.charCodeAt(i));
  }
  return bytes;
}

function codewords(texto) {
  const bytes = utf8(texto);
  const version = [1, 2, 3, 4, 5, 6].find((v) => 12 + bytes.length * 8 <= datosDe(v) * 8);
  if (!version) throw new Error('El texto es demasiado largo para el QR.');
  const capacidad = datosDe(version) * 8;
  const bits = [];
  const poner = (valor, largo) => { for (let i = largo - 1; i >= 0; i--) bits.push((valor >>> i) & 1); };
  poner(0b0100, 4);
  poner(bytes.length, 8);
  bytes.forEach((b) => poner(b, 8));
  poner(0, Math.min(4, capacidad - bits.length));
  poner(0, (8 - (bits.length % 8)) % 8);
  for (let relleno = 0xec; bits.length < capacidad; relleno ^= 0xec ^ 0x11) poner(relleno, 8);
  const datos = [];
  for (let i = 0; i < bits.length; i += 8) datos.push(bits.slice(i, i + 8).reduce((a, b) => (a << 1) | b, 0));

  // Bloques con su corrección y entrelazado.
  const { total, ec, bloques } = VERSIONES[version];
  const cortos = bloques - (total % bloques);
  const largoCorto = Math.floor(total / bloques);
  const div = divisor(ec);
  const partes = [];
  for (let i = 0, k = 0; i < bloques; i++) {
    const dat = datos.slice(k, k + largoCorto - ec + (i < cortos ? 0 : 1));
    k += dat.length;
    const bloque = dat.concat(resto(dat, div));
    if (i < cortos) bloque.splice(largoCorto - ec, 0, null);
    partes.push(bloque);
  }
  const salida = [];
  for (let i = 0; i < partes[0].length; i++) {
    partes.forEach((p) => { if (p[i] !== null) salida.push(p[i]); });
  }
  return { version, salida };
}

const MASCARAS = [
  (x, y) => (x + y) % 2 === 0,
  (x, y) => y % 2 === 0,
  (x) => x % 3 === 0,
  (x, y) => (x + y) % 3 === 0,
  (x, y) => (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0,
  (x, y) => ((x * y) % 2) + ((x * y) % 3) === 0,
  (x, y) => (((x * y) % 2) + ((x * y) % 3)) % 2 === 0,
  (x, y) => (((x + y) % 2) + ((x * y) % 3)) % 2 === 0,
];

function armar(version, salida, mascara) {
  const n = version * 4 + 17;
  const m = Array.from({ length: n }, () => new Array(n).fill(false));
  const fijo = Array.from({ length: n }, () => new Array(n).fill(false));
  const fijar = (x, y, oscuro) => { m[y][x] = oscuro; fijo[y][x] = true; };

  for (let i = 0; i < n; i++) { fijar(6, i, i % 2 === 0); fijar(i, 6, i % 2 === 0); }
  [[3, 3], [n - 4, 3], [3, n - 4]].forEach(([cx, cy]) => {
    for (let dy = -4; dy <= 4; dy++) {
      for (let dx = -4; dx <= 4; dx++) {
        const x = cx + dx; const y = cy + dy;
        const d = Math.max(Math.abs(dx), Math.abs(dy));
        if (x >= 0 && x < n && y >= 0 && y < n) fijar(x, y, d !== 2 && d !== 4);
      }
    }
  });
  const pos = ALINEACION[version];
  pos.forEach((ax, i) => pos.forEach((ay, j) => {
    const esquina = (i === 0 && j === 0) || (i === 0 && j === pos.length - 1) || (i === pos.length - 1 && j === 0);
    if (esquina) return;
    for (let dy = -2; dy <= 2; dy++) {
      for (let dx = -2; dx <= 2; dx++) fijar(ax + dx, ay + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
    }
  }));
  formato(m, fijar, n, 0); // reserva el lugar; se reescribe con la máscara real

  let i = 0;
  for (let derecha = n - 1; derecha >= 1; derecha -= 2) {
    if (derecha === 6) derecha = 5;
    for (let vert = 0; vert < n; vert++) {
      for (let j = 0; j < 2; j++) {
        const x = derecha - j;
        const subiendo = ((derecha + 1) & 2) === 0;
        const y = subiendo ? n - 1 - vert : vert;
        if (!fijo[y][x] && i < salida.length * 8) {
          m[y][x] = ((salida[i >>> 3] >>> (7 - (i & 7))) & 1) === 1;
          i++;
        }
      }
    }
  }
  const f = MASCARAS[mascara];
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (!fijo[y][x] && f(x, y)) m[y][x] = !m[y][x];
  formato(m, fijar, n, mascara);
  return m;
}

function formato(m, fijar, n, mascara) {
  const datos = (0 << 3) | mascara; // nivel M = 00
  let r = datos;
  for (let i = 0; i < 10; i++) r = (r << 1) ^ ((r >>> 9) * 0x537);
  const bits = ((datos << 10) | r) ^ 0x5412;
  const bit = (i) => ((bits >>> i) & 1) === 1;
  for (let i = 0; i <= 5; i++) fijar(8, i, bit(i));
  fijar(8, 7, bit(6));
  fijar(8, 8, bit(7));
  fijar(7, 8, bit(8));
  for (let i = 9; i < 15; i++) fijar(14 - i, 8, bit(i));
  for (let i = 0; i < 8; i++) fijar(n - 1 - i, 8, bit(i));
  for (let i = 8; i < 15; i++) fijar(8, n - 15 + i, bit(i));
  fijar(8, n - 8, true);
}

/** Penalidad de la norma: se elige la máscara que deja el código más fácil de leer. */
export function penalidad(m) {
  const n = m.length;
  let p = 0;
  const lineas = [];
  for (let i = 0; i < n; i++) {
    lineas.push(m[i]);
    lineas.push(m.map((fila) => fila[i]));
  }
  const patron = [true, false, true, true, true, false, true];
  lineas.forEach((l) => {
    let largo = 1;
    for (let i = 1; i <= n; i++) {
      if (i < n && l[i] === l[i - 1]) largo++;
      else { if (largo >= 5) p += 3 + largo - 5; largo = 1; }
    }
    for (let i = 0; i + 7 <= n; i++) {
      if (!patron.every((v, k) => l[i + k] === v)) continue;
      const claro = (a, b) => { for (let k = a; k < b; k++) if (k >= 0 && k < n && l[k]) return false; return true; };
      if (claro(i - 4, i) || claro(i + 7, i + 11)) p += 40;
    }
  });
  for (let y = 0; y + 1 < n; y++) {
    for (let x = 0; x + 1 < n; x++) {
      const c = m[y][x];
      if (c === m[y][x + 1] && c === m[y + 1][x] && c === m[y + 1][x + 1]) p += 3;
    }
  }
  const oscuros = m.reduce((a, fila) => a + fila.filter(Boolean).length, 0);
  p += Math.floor(Math.abs((oscuros * 100) / (n * n) - 50) / 5) * 10;
  return p;
}

/** Matriz de módulos (true = oscuro) para el texto dado. */
export function generarQR(texto) {
  const { version, salida } = codewords(texto);
  let mejor = null;
  let mejorP = Infinity;
  for (let k = 0; k < 8; k++) {
    const m = armar(version, salida, k);
    const p = penalidad(m);
    if (p < mejorP) { mejor = m; mejorP = p; }
  }
  return mejor;
}
