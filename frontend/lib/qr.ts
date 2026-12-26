// ADR 0049 section 3.5: a QR code for the otpauth link, without a dependency. One shape only: version 6 (41 x 41), error level L, byte mode,
// mask 0, which holds at most 134 bytes (a longer text throws). Two blocks of 68 data and 18 error-correction bytes, the alignment pattern at (34, 34).
// The matrix is checked against docs/adr/0049-fixtures/qr.json; nothing here is ever sent or kept.
const SIZE = 41;
const DATA_WORDS = 136; // 2 blocks of 68
const BLOCKS = 2;
const EC_WORDS = 18;
export const QR_MAX_BYTES = 134;
const FORMAT_BITS = 0b111011111000100; // level L, mask 0, with the BCH code and the fixed mask

/** x * y in GF(256) with the QR polynomial 0x11D. */
function mul(x: number, y: number): number {
  let z = 0;
  for (let i = 7; i >= 0; i--) {
    z = (z << 1) ^ ((z >>> 7) * 0x11d);
    z ^= ((y >>> i) & 1) * x;
  }
  return z;
}

/** The remainder of `data` divided by the generator of degree EC_WORDS: the error-correction bytes of one block. */
function reedSolomon(data: number[]): number[] {
  const divisor: number[] = Array<number>(EC_WORDS).fill(0);
  divisor[EC_WORDS - 1] = 1;
  let root = 1;
  for (let i = 0; i < EC_WORDS; i++) {
    for (let j = 0; j < EC_WORDS; j++) {
      divisor[j] = mul(divisor[j], root);
      if (j + 1 < EC_WORDS) divisor[j] ^= divisor[j + 1];
    }
    root = mul(root, 2);
  }
  const rest: number[] = Array<number>(EC_WORDS).fill(0);
  for (const b of data) {
    const factor = b ^ (rest.shift() as number);
    rest.push(0);
    divisor.forEach((c, i) => (rest[i] ^= mul(c, factor)));
  }
  return rest;
}

/** Mode, length, bytes, terminator, padding: the 136 data bytes. */
function dataWords(bytes: Uint8Array): number[] {
  const bits: number[] = [];
  const put = (value: number, count: number) => {
    for (let i = count - 1; i >= 0; i--) bits.push((value >>> i) & 1);
  };
  put(0b0100, 4);
  put(bytes.length, 8);
  bytes.forEach((b) => put(b, 8));
  put(0, Math.min(4, DATA_WORDS * 8 - bits.length));
  while (bits.length % 8 !== 0) bits.push(0);
  const words: number[] = [];
  for (let i = 0; i < bits.length; i += 8) words.push(parseInt(bits.slice(i, i + 8).join(""), 2));
  for (let pad = 0xec; words.length < DATA_WORDS; pad ^= 0xec ^ 0x11) words.push(pad);
  return words;
}

/** The data bytes of both blocks interleaved, then the error-correction bytes of both. */
function codewords(bytes: Uint8Array): number[] {
  const words = dataWords(bytes);
  const per = DATA_WORDS / BLOCKS;
  const blocks = Array.from({ length: BLOCKS }, (_, b) => words.slice(b * per, (b + 1) * per));
  const ec = blocks.map(reedSolomon);
  const out: number[] = [];
  for (let i = 0; i < per; i++) blocks.forEach((b) => out.push(b[i]));
  for (let i = 0; i < EC_WORDS; i++) ec.forEach((e) => out.push(e[i]));
  return out;
}

/** The matrix of `text` (true = dark), 41 rows of 41, without the white border. Throws when `text` is longer than 134 bytes. */
export function qrMatrix(text: string): boolean[][] {
  const bytes = new TextEncoder().encode(text);
  if (bytes.length > QR_MAX_BYTES) throw new RangeError(`QR text of ${bytes.length} bytes is longer than ${QR_MAX_BYTES}`);
  const dark = Array.from({ length: SIZE }, () => Array<boolean>(SIZE).fill(false));
  const fixed = Array.from({ length: SIZE }, () => Array<boolean>(SIZE).fill(false));
  const set = (x: number, y: number, v: boolean) => {
    if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return;
    dark[y][x] = v;
    fixed[y][x] = true;
  };
  for (let i = 0; i < SIZE; i++) {
    set(6, i, i % 2 === 0); // timing patterns
    set(i, 6, i % 2 === 0);
  }
  for (const [cx, cy] of [[3, 3], [SIZE - 4, 3], [3, SIZE - 4]]) {
    for (let dy = -4; dy <= 4; dy++) {
      for (let dx = -4; dx <= 4; dx++) {
        const ring = Math.max(Math.abs(dx), Math.abs(dy)); // ring 4 is the white separator, ring 2 the white ring inside the finder
        set(cx + dx, cy + dy, ring !== 2 && ring !== 4);
      }
    }
  }
  for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) set(34 + dx, 34 + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1); // the one alignment pattern
  const bit = (i: number) => ((FORMAT_BITS >>> i) & 1) === 1;
  for (let i = 0; i <= 5; i++) set(8, i, bit(i));
  set(8, 7, bit(6));
  set(8, 8, bit(7));
  set(7, 8, bit(8));
  for (let i = 9; i < 15; i++) set(14 - i, 8, bit(i));
  for (let i = 0; i < 8; i++) set(SIZE - 1 - i, 8, bit(i));
  for (let i = 8; i < 15; i++) set(8, SIZE - 15 + i, bit(i));
  set(8, SIZE - 8, true); // the dark module
  const data = codewords(bytes);
  let n = 0;
  for (let right = SIZE - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let vert = 0; vert < SIZE; vert++) {
      for (let j = 0; j < 2; j++) {
        const x = right - j;
        const y = ((right + 1) & 2) === 0 ? SIZE - 1 - vert : vert;
        if (fixed[y][x]) continue;
        // the 7 bits after the last byte are 0; mask 0 flips every module where x + y is even
        const raw = n < data.length * 8 && ((data[n >>> 3] >>> (7 - (n & 7))) & 1) === 1;
        dark[y][x] = raw !== ((x + y) % 2 === 0);
        n++;
      }
    }
  }
  return dark;
}

/** One SVG path of the dark modules, with `border` white modules around (4 by the standard); the caller draws the white square under it. */
export function qrPath(matrix: boolean[][], border = 4): string {
  const parts: string[] = [];
  matrix.forEach((row, y) => row.forEach((on, x) => on && parts.push(`M${x + border} ${y + border}h1v1h-1z`)));
  return parts.join("");
}
