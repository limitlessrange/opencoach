// tools/compare-pictures.mjs against pictures made here. A second, no browser: node --test tools/compare-pictures.test.mjs
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { after, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { crc32, deflateSync } from 'node:zlib';

const TOOL = join(dirname(fileURLToPath(import.meta.url)), 'compare-pictures.mjs');
const root = mkdtempSync(join(tmpdir(), 'compare-pictures-'));
after(() => rmSync(root, { recursive: true, force: true }));
let made = 0;

const chunk = (type, body) => {
  const inner = Buffer.concat([Buffer.from(type, 'latin1'), body]);
  const size = Buffer.alloc(4);
  size.writeUInt32BE(body.length);
  const sum = Buffer.alloc(4);
  sum.writeUInt32BE(crc32(inner));
  return Buffer.concat([size, inner, sum]);
};

/** A PNG whose row y is packed with filter `filters[y % filters.length]`; `at(x, y)` gives the bytes of a pixel. */
function png(width, height, at, { color = 6, depth = 8, interlace = 0, filters = [0], extra = [] } = {}) {
  const n = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[color];
  const rows = Array.from({ length: height }, (_, y) => Array.from({ length: width }, (_, x) => at(x, y)).flat());
  const raw = rows.flatMap((row, y) => {
    const f = filters[y % filters.length];
    return [f, ...row.map((v, i) => {
      const a = i >= n ? row[i - n] : 0;
      const b = y ? rows[y - 1][i] : 0;
      const c = y && i >= n ? rows[y - 1][i - n] : 0;
      const p = a + b - c;
      const paeth = [a, b, c].reduce((best, q) => (Math.abs(p - q) < Math.abs(p - best) ? q : best));
      return (v - [0, a, b, Math.floor((a + b) / 2), paeth][f] + 256) % 256;
    })];
  });
  const head = Buffer.alloc(13);
  head.writeUInt32BE(width, 0);
  head.writeUInt32BE(height, 4);
  head[8] = depth;
  head[9] = color;
  head[12] = interlace;
  return Buffer.concat([Buffer.from('89504e470d0a1a0a', 'hex'), chunk('IHDR', head), ...extra, chunk('IDAT', deflateSync(Buffer.from(raw))), chunk('IEND', Buffer.alloc(0))]);
}

const busy = (x, y) => [(x * 37 + y * 11) % 256, (x * y * 7) % 256, (200 - x * 3 + y * 5) % 256, 255];
const withSpot = (fn, spots) => (x, y) => (spots.some(([sx, sy]) => sx === x && sy === y) ? [1, 2, 3, 255] : fn(x, y));

function folders(before, now) {
  const base = join(root, String(++made));
  for (const [side, files] of [['a', before], ['b', now]]) {
    mkdirSync(join(base, side), { recursive: true });
    for (const [name, body] of Object.entries(files)) {
      mkdirSync(dirname(join(base, side, name)), { recursive: true });
      writeFileSync(join(base, side, name), body);
    }
  }
  return base;
}
const run = (...args) => {
  const r = spawnSync(process.execPath, [TOOL, ...args], { encoding: 'utf8' });
  return { code: r.status, lines: r.stdout.trim().split('\n').filter(Boolean), err: r.stderr };
};
const compare = (base, ...more) => run(join(base, 'a'), join(base, 'b'), ...more);

test('a picture packed another way is the same picture: every filter', () => {
  const plain = png(23, 17, busy);
  const packed = Object.fromEntries([1, 2, 3, 4].map((f) => [`f${f}.png`, png(23, 17, busy, { filters: [f] })]));
  packed['all.png'] = png(23, 17, busy, { filters: [4, 3, 2, 1, 0] });
  const r = compare(folders(Object.fromEntries(Object.keys(packed).map((n) => [n, plain])), packed));
  assert.deepEqual(r.lines, ['PICTURES 5 compared, same 5, changed 0, new 0, gone 0, unreadable 0']);
  assert.equal(r.code, 0);
});

test('every kind of colour is read as the same colours', () => {
  const grey = (x, y) => (x * 9 + y) % 256;
  const table = [[10, 20, 30, 255], [200, 100, 50, 128]];
  const extra = [chunk('PLTE', Buffer.from(table.flatMap((c) => c.slice(0, 3)))), chunk('tRNS', Buffer.from([255, 128]))];
  const r = compare(folders(
    { 'rgb.png': png(9, 9, busy), 'grey.png': png(9, 9, (x, y) => [grey(x, y), grey(x, y), grey(x, y), 255]), 'greyalpha.png': png(9, 9, (x, y) => [grey(x, y), grey(x, y), grey(x, y), x]), 'palette.png': png(9, 9, (x, y) => table[(x + y) % 2]) },
    { 'rgb.png': png(9, 9, (x, y) => busy(x, y).slice(0, 3), { color: 2 }), 'grey.png': png(9, 9, (x, y) => [grey(x, y)], { color: 0 }), 'greyalpha.png': png(9, 9, (x, y) => [grey(x, y), x], { color: 4 }), 'palette.png': png(9, 9, (x, y) => [(x + y) % 2], { color: 3, extra }) },
  ));
  assert.deepEqual(r.lines, ['PICTURES 4 compared, same 4, changed 0, new 0, gone 0, unreadable 0']);
});

test('a changed picture gives its share and the box of the change, also in a folder below', () => {
  const r = compare(folders({ 'eten/375-light.png': png(20, 10, busy) }, { 'eten/375-light.png': png(20, 10, withSpot(busy, [[3, 2], [12, 7]])) }));
  assert.deepEqual(r.lines, ['CHANGED eten/375-light.png 1.00% 10x6 at 3,2', 'PICTURES 1 compared, same 0, changed 1, new 0, gone 0, unreadable 0']);
  assert.equal(r.code, 1);
});

test('a picture that grew says from where it differs', () => {
  const r = compare(folders({ 'a.png': png(8, 10, busy), 'b.png': png(8, 10, busy) }, { 'a.png': png(8, 14, busy), 'b.png': png(8, 14, withSpot(busy, [[1, 6]])) }));
  assert.deepEqual(r.lines.slice(0, 2), ['SIZE a.png 8x10 -> 8x14, the first change at y=10', 'SIZE b.png 8x10 -> 8x14, the first change at y=6']);
  assert.equal(r.code, 1);
});

test('new and gone pictures are named and count as a difference', () => {
  const p = png(4, 4, busy);
  const r = compare(folders({ 'x.png': p, 'gone.png': p }, { 'x.png': p, 'new.png': p }));
  assert.deepEqual(r.lines, ['GONE gone.png', 'NEW new.png', 'PICTURES 3 compared, same 1, changed 0, new 1, gone 1, unreadable 0']);
  assert.equal(r.code, 1);
});

test('a small difference in colour passes only with --tolerance', () => {
  const base = folders({ 'x.png': png(5, 5, () => [100, 100, 100, 255]) }, { 'x.png': png(5, 5, () => [100, 103, 100, 255]) });
  assert.equal(compare(base).code, 1);
  assert.equal(compare(base, '--tolerance', '2').code, 1);
  assert.equal(compare(base, '--tolerance', '3').code, 0);
});

test('a picture it cannot read is never called the same, and the others are still compared', () => {
  const p = png(4, 4, busy);
  const r = compare(folders(
    { 'cut.png': p, 'deep.png': p, 'text.png': p, 'woven.png': p, 'z.png': p },
    { 'cut.png': p.subarray(0, p.length - 20), 'deep.png': png(4, 4, busy, { depth: 16 }), 'text.png': 'hello', 'woven.png': png(4, 4, busy, { interlace: 1 }), 'z.png': png(4, 4, withSpot(busy, [[0, 0]])) },
  ));
  assert.deepEqual(r.lines.map((l) => l.split(' ').slice(0, 2).join(' ')), ['UNREADABLE cut.png', 'UNREADABLE deep.png', 'UNREADABLE text.png', 'UNREADABLE woven.png', 'CHANGED z.png', 'PICTURES 5']);
  assert.equal(r.code, 2);
});

test('--out writes before and after beside each other, only for what changed, and that picture can be read', () => {
  const p = png(6, 200, busy);
  const base = folders({ 's/x.png': p, 'same.png': p }, { 's/x.png': png(6, 200, withSpot(busy, [[2, 100]])), 'same.png': p });
  const out = join(base, 'out');
  assert.equal(compare(base, '--out', out).code, 1);
  assert.equal(existsSync(join(out, 'same.png')), false);
  const beside = png(20, 81, (x, y) => (x < 6 ? busy(x, y + 60) : x >= 14 ? withSpot(busy, [[2, 100]])(x - 14, y + 60) : x >= 8 && x < 12 ? [255, 0, 255, 255] : [255, 255, 255, 255]));
  writeFileSync(join(base, 'expected.png'), beside);
  assert.deepEqual(run(join(out, 's/x.png'), join(base, 'expected.png')).lines, ['PICTURES 1 compared, same 1, changed 0, new 0, gone 0, unreadable 0']);
});

test('wrong use answers 2 with a reason and compares nothing', () => {
  const p = png(4, 4, busy);
  const base = folders({ 'x.png': p }, { 'x.png': p });
  const empty = folders({}, {});
  const a = join(base, 'a');
  const wrong = { 'not there': [a, join(base, 'c')], 'before and an after': [a], 'not one of each': [a, join(base, 'b/x.png')], 'unknown option': [a, a, '--fast'], 'whole number': [a, a, '--tolerance', '300'], 'may not lie': [a, join(base, 'b'), '--out', join(a, 'out')], 'no PNG': [join(empty, 'a'), join(empty, 'b')] };
  for (const [reason, args] of Object.entries(wrong)) {
    const r = run(...args);
    assert.equal(r.code, 2, reason);
    assert.match(r.err, new RegExp(reason));
    assert.deepEqual(r.lines, []);
  }
});

test('a link is not followed, and never passes in silence', () => {
  const p = png(4, 4, busy);
  const base = folders({ 'x.png': p }, { 'x.png': p });
  symlinkSync(root, join(base, 'b', 'loop'));
  for (const side of ['a', 'b']) symlinkSync(join(base, 'a', 'x.png'), join(base, side, 'link.png'));
  const r = compare(base);
  assert.deepEqual(r.lines, ['UNREADABLE link.png a link, not followed', 'UNREADABLE loop a link, not followed', 'PICTURES 3 compared, same 1, changed 0, new 0, gone 0, unreadable 2']);
  assert.equal(r.code, 2);
});

test('--out with pictures of an earlier run in it is refused, an empty one is not', () => {
  const p = png(4, 4, busy);
  const base = folders({ 'x.png': p }, { 'x.png': png(4, 4, withSpot(busy, [[0, 0]])) });
  const out = join(base, 'out');
  mkdirSync(out);
  assert.equal(compare(base, '--out', out).code, 1);
  const again = compare(base, '--out', out);
  assert.equal(again.code, 2);
  assert.match(again.err, /new or an empty folder/);
});
