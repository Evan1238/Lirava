// Spec-compliant QR Code Byte-Mode (ECC-L, Versions 1..6) SVG generator for offline Lirava Link pairing.
const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);

(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) {
    GF_EXP[i] = GF_EXP[i - 255];
  }
})();

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(deg) {
  let poly = [1];
  for (let i = 0; i < deg; i++) {
    const next = new Array(poly.length + 1).fill(0);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

function rsRemainder(data, ecLen) {
  const gen = rsGeneratorPoly(ecLen);
  const res = new Array(ecLen).fill(0);
  for (const b of data) {
    const factor = b ^ res[0];
    res.shift();
    res.push(0);
    for (let j = 0; j < ecLen; j++) {
      res[j] ^= gfMul(gen[j + 1], factor);
    }
  }
  return res;
}

const QR_VER_L = [
  null,
  { size: 21, totalData: 19, ecPerBlock: 7, blocks: 1, align: [] },
  { size: 25, totalData: 34, ecPerBlock: 10, blocks: 1, align: [6, 18] },
  { size: 29, totalData: 55, ecPerBlock: 15, blocks: 1, align: [6, 22] },
  { size: 33, totalData: 80, ecPerBlock: 20, blocks: 1, align: [6, 26] },
  { size: 37, totalData: 108, ecPerBlock: 26, blocks: 1, align: [6, 30] },
  { size: 41, totalData: 136, ecPerBlock: 18, blocks: 2, align: [6, 34] },
];

function buildCodewords(bytes, spec) {
  const bits = [];
  const pushBits = (val, count) => {
    for (let i = count - 1; i >= 0; i--) bits.push((val >> i) & 1);
  };
  pushBits(0b0100, 4);
  pushBits(bytes.length, 8);
  for (const b of bytes) pushBits(b, 8);

  const capBits = spec.totalData * 8;
  pushBits(0, Math.min(4, capBits - bits.length));
  while (bits.length % 8 !== 0) bits.push(0);
  const padBytes = [0xec, 0x11];
  let pi = 0;
  while (bits.length < capBits) {
    pushBits(padBytes[pi % 2], 8);
    pi++;
  }

  const dataWords = [];
  for (let i = 0; i < bits.length; i += 8) {
    let v = 0;
    for (let k = 0; k < 8; k++) v = (v << 1) | bits[i + k];
    dataWords.push(v);
  }

  const blockLen = dataWords.length / spec.blocks;
  const dataBlocks = [];
  const ecBlocks = [];
  for (let b = 0; b < spec.blocks; b++) {
    const slice = dataWords.slice(b * blockLen, (b + 1) * blockLen);
    dataBlocks.push(slice);
    ecBlocks.push(rsRemainder(slice, spec.ecPerBlock));
  }

  const out = [];
  for (let i = 0; i < blockLen; i++) {
    for (let b = 0; b < spec.blocks; b++) out.push(dataBlocks[b][i]);
  }
  for (let i = 0; i < spec.ecPerBlock; i++) {
    for (let b = 0; b < spec.blocks; b++) out.push(ecBlocks[b][i]);
  }
  return out;
}

function drawFinder(grid, fixed, row, col) {
  for (let r = -1; r <= 7; r++) {
    for (let c = -1; c <= 7; c++) {
      const rr = row + r;
      const cc = col + c;
      if (rr < 0 || rr >= grid.length || cc < 0 || cc >= grid.length) continue;
      const on = r >= 0 && r <= 6 && c >= 0 && c <= 6 &&
        (r === 0 || r === 6 || c === 0 || c === 6 || (r >= 2 && r <= 4 && c >= 2 && c <= 4));
      grid[rr][cc] = on ? 1 : 0;
      fixed[rr][cc] = true;
    }
  }
}

function drawAlignment(grid, fixed, cr, cc) {
  for (let r = -2; r <= 2; r++) {
    for (let c = -2; c <= 2; c++) {
      const on = Math.abs(r) === 2 || Math.abs(c) === 2 || (r === 0 && c === 0);
      grid[cr + r][cc + c] = on ? 1 : 0;
      fixed[cr + r][cc + c] = true;
    }
  }
}

function drawFormatInfo(grid, maskId) {
  const data = (0b01 << 3) | maskId;
  let rem = data << 10;
  for (let i = 4; i >= 0; i--) {
    if ((rem >> (i + 10)) & 1) rem ^= 0x537 << i;
  }
  const bits = ((data << 10) | rem) ^ 0x5412;
  const n = grid.length;
  for (let i = 0; i <= 5; i++) grid[8][i] = (bits >> (14 - i)) & 1;
  grid[8][7] = (bits >> 8) & 1;
  grid[8][8] = (bits >> 7) & 1;
  grid[7][8] = (bits >> 6) & 1;
  for (let i = 9; i < 15; i++) grid[14 - i][8] = (bits >> (14 - i)) & 1;
  for (let i = 0; i < 8; i++) grid[8][n - 1 - i] = (bits >> i) & 1;
  for (let i = 8; i < 15; i++) grid[n - 15 + i][8] = (bits >> i) & 1;
}

/**
 * Generates an inline SVG QR code for the given pairing payload.
 */
export function renderQrSvg(text, sizePx = 180) {
  const bytes = Array.from(new TextEncoder().encode(String(text || '')));
  const verIdx = QR_VER_L.findIndex((s, i) => i > 0 && bytes.length + 2 <= s.totalData);
  const spec = QR_VER_L[verIdx > 0 ? verIdx : 6];
  const n = spec.size;
  const codewords = buildCodewords(bytes.slice(0, spec.totalData - 2), spec);

  const grid = Array.from({ length: n }, () => new Uint8Array(n));
  const fixed = Array.from({ length: n }, () => Array(n).fill(false));

  drawFinder(grid, fixed, 0, 0);
  drawFinder(grid, fixed, 0, n - 7);
  drawFinder(grid, fixed, n - 7, 0);

  for (let i = 8; i < n - 8; i++) {
    grid[6][i] = i % 2 === 0 ? 1 : 0;
    grid[i][6] = i % 2 === 0 ? 1 : 0;
    fixed[6][i] = true;
    fixed[i][6] = true;
  }

  for (const r of spec.align) {
    for (const c of spec.align) {
      if (!fixed[r][c]) drawAlignment(grid, fixed, r, c);
    }
  }

  for (let i = 0; i < 9; i++) {
    fixed[8][i] = true;
    fixed[i][8] = true;
  }
  for (let i = n - 8; i < n; i++) {
    fixed[8][i] = true;
    fixed[i][8] = true;
  }
  grid[n - 8][8] = 1;
  fixed[n - 8][8] = true;

  let bitIndex = 0;
  const totalBits = codewords.length * 8;
  for (let right = n - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let vert = 0; vert < n; vert++) {
      const up = ((right + 1) & 2) === 0;
      const r = up ? n - 1 - vert : vert;
      for (let lr = 0; lr < 2; lr++) {
        const c = right - lr;
        if (fixed[r][c]) continue;
        let bit = 0;
        if (bitIndex < totalBits) {
          bit = (codewords[bitIndex >> 3] >> (7 - (bitIndex & 7))) & 1;
          bitIndex++;
        }
        if (((r + c) & 1) === 0) bit ^= 1;
        grid[r][c] = bit;
      }
    }
  }

  drawFormatInfo(grid, 0);

  let rects = '';
  for (let r = 0; r < n; r++) {
    for (let c = 0; c < n; c++) {
      if (grid[r][c]) {
        rects += `<rect x="${c + 2}" y="${r + 2}" width="1" height="1" rx="0.14"/>`;
      }
    }
  }
  const viewBoxSize = n + 4;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${sizePx}" height="${sizePx}" viewBox="0 0 ${viewBoxSize} ${viewBoxSize}" shape-rendering="crispEdges" role="img" aria-label="Lirava Link Pairing QR Code"><rect width="${viewBoxSize}" height="${viewBoxSize}" rx="3" fill="#FFFFFF"/><g fill="#1D1D1F">${rects}</g></svg>`;
}
