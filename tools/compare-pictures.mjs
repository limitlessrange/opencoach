#!/usr/bin/env node
// Which pictures changed, and where: two folders of PNGs (or two PNGs), compared by pixel. No dependencies, no build, no browser.
//
//   node tools/compare-pictures.mjs <before> <after> [--out <dir>] [--tolerance <0-255>]
//
// One line per picture that is not the same, folders below included:
//   CHANGED <name> <share of the pixels> <width>x<height> at <left>,<top>      the box that holds every changed pixel
//   SIZE    <name> <old size> -> <new size>, the first change at y=<n>         compared as far as both reach
//   NEW     <name>        GONE <name>        UNREADABLE <name> <why>
// and always, last: PICTURES <n> compared, same <n>, changed <n>, new <n>, gone <n>, unreadable <n>  (no such line = it did not run).
// --out: per changed picture <dir>/<name>, before on the left and after on the right, cut to the rows that changed (at most 1600 px high);
//   a new or an empty folder.
// --tolerance: a pixel counts as changed when one of its channels differs by more than this (default 0).
// Exit code as diff: 0 = all the same, 1 = something differs, 2 = it could not compare (wrong use, nothing to compare, an unreadable picture).
import { existsSync, lstatSync, mkdirSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { basename, dirname, join, relative, resolve, sep } from 'node:path';
import { crc32, deflateSync, inflateSync } from 'node:zlib';

const usage = (why) => {
  console.error(`compare-pictures: ${why}\nusage: node tools/compare-pictures.mjs <before> <after> [--out <dir>] [--tolerance <0-255>]`);
  process.exit(2);
};
const paths = [];
let out = null;
let tolerance = 0;
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a === '--out') out = process.argv[++i] ?? usage('--out needs a folder');
  else if (a === '--tolerance') {
    const v = process.argv[++i] ?? '';
    if (!/^\d+$/.test(v) || Number(v) > 255) usage('--tolerance needs a whole number from 0 to 255');
    tolerance = Number(v);
  } else if (a.startsWith('--')) usage(`unknown option ${a}`);
  else paths.push(a);
}
if (paths.length !== 2) usage('give a before and an after');

const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

/** A PNG as { width, height, data } with four bytes per pixel. Only what our own tools write: 8 bits per channel, not interlaced. */
function decode(file) {
  const buf = readFileSync(file);
  if (!buf.subarray(0, 8).equals(SIGNATURE)) throw new Error('not a PNG');
  let head = null;
  let palette = null;
  let alphas = null;
  const parts = [];
  let ended = false;
  for (let at = 8; at + 12 <= buf.length && !ended; ) {
    const length = buf.readUInt32BE(at);
    const type = buf.toString('latin1', at + 4, at + 8);
    if (at + 12 + length > buf.length) throw new Error('cut off');
    const body = buf.subarray(at + 8, at + 8 + length);
    if (type === 'IHDR') head = { width: body.readUInt32BE(0), height: body.readUInt32BE(4), depth: body[8], color: body[9], interlace: body[12] };
    else if (type === 'PLTE') palette = body;
    else if (type === 'tRNS') alphas = body;
    else if (type === 'IDAT') parts.push(body);
    else if (type === 'IEND') ended = true;
    at += 12 + length;
  }
  if (!head || !ended) throw new Error('cut off');
  const { width, height, depth, color, interlace } = head;
  const channels = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[color];
  if (depth !== 8 || !channels || interlace) throw new Error(`a kind of PNG this tool does not read (depth ${depth}, colour ${color}, interlace ${interlace})`);
  if (color === 3 && !palette) throw new Error('no palette');
  if (alphas && color !== 3) throw new Error('a kind of PNG this tool does not read (one see-through colour)');
  const raw = inflateSync(Buffer.concat(parts));
  const stride = width * channels;
  if (raw.length !== (stride + 1) * height) throw new Error('the pixels do not fit the size');
  const flat = Buffer.alloc(stride * height);
  for (let y = 0; y < height; y++) {
    const filter = raw[y * (stride + 1)];
    if (filter > 4) throw new Error('an unknown filter');
    const from = y * (stride + 1) + 1;
    const to = y * stride;
    for (let x = 0; x < stride; x++) {
      const left = x >= channels ? flat[to + x - channels] : 0;
      const up = y ? flat[to + x - stride] : 0;
      let guess = 0;
      if (filter === 1) guess = left;
      else if (filter === 2) guess = up;
      else if (filter === 3) guess = (left + up) >> 1;
      else if (filter === 4) {
        const corner = y && x >= channels ? flat[to + x - stride - channels] : 0;
        const p = left + up - corner;
        const pl = Math.abs(p - left);
        const pu = Math.abs(p - up);
        const pc = Math.abs(p - corner);
        guess = pl <= pu && pl <= pc ? left : pu <= pc ? up : corner;
      }
      flat[to + x] = (raw[from + x] + guess) & 255;
    }
  }
  if (color === 6) return { width, height, data: flat };
  const data = Buffer.alloc(width * height * 4, 255);
  for (let i = 0; i < width * height; i++) {
    const s = i * channels;
    const t = i * 4;
    if (color === 2) flat.copy(data, t, s, s + 3);
    else if (color === 3) {
      if (flat[s] * 3 + 2 >= palette.length) throw new Error('a colour outside the palette');
      palette.copy(data, t, flat[s] * 3, flat[s] * 3 + 3);
      data[t + 3] = alphas && flat[s] < alphas.length ? alphas[flat[s]] : 255;
    } else {
      data[t] = data[t + 1] = data[t + 2] = flat[s];
      if (color === 4) data[t + 3] = flat[s + 1];
    }
  }
  return { width, height, data };
}

function encode({ width, height, data }) {
  const chunk = (type, body) => {
    const b = Buffer.alloc(12 + body.length);
    b.writeUInt32BE(body.length, 0);
    b.write(type, 4, 'latin1');
    body.copy(b, 8);
    b.writeUInt32BE(crc32(b.subarray(4, 8 + body.length)), 8 + body.length);
    return b;
  };
  const head = Buffer.alloc(13);
  head.writeUInt32BE(width, 0);
  head.writeUInt32BE(height, 4);
  head[8] = 8;
  head[9] = 6;
  const raw = Buffer.alloc((width * 4 + 1) * height);
  for (let y = 0; y < height; y++) data.copy(raw, y * (width * 4 + 1) + 1, y * width * 4, (y + 1) * width * 4);
  return Buffer.concat([SIGNATURE, chunk('IHDR', head), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

/** The box around every changed pixel of the part both pictures have, and how many there are; null when that part is the same. */
function changes(a, b) {
  const width = Math.min(a.width, b.width);
  const height = Math.min(a.height, b.height);
  let count = 0;
  let [left, top, right, bottom] = [width, -1, -1, -1];
  for (let y = 0; y < height; y++) {
    const rowA = y * a.width * 4;
    const rowB = y * b.width * 4;
    if (a.data.compare(b.data, rowB, rowB + width * 4, rowA, rowA + width * 4) === 0) continue;
    for (let x = 0; x < width; x++) {
      const p = rowA + x * 4;
      const q = rowB + x * 4;
      let differs = false;
      for (let c = 0; c < 4; c++) if (Math.abs(a.data[p + c] - b.data[q + c]) > tolerance) differs = true;
      if (!differs) continue;
      count++;
      if (top < 0) top = y;
      bottom = y;
      if (x < left) left = x;
      if (x > right) right = x;
    }
  }
  return count ? { count, left, top, width: right - left + 1, height: bottom - top + 1 } : null;
}

/** Before on the left, after on the right, a magenta line between them. */
function sideBySide(a, b, top, height) {
  const gap = 8;
  const width = a.width + gap + b.width;
  const data = Buffer.alloc(width * height * 4, 255);
  for (let y = 0; y < height; y++) {
    if (top + y < a.height) a.data.copy(data, y * width * 4, (top + y) * a.width * 4, (top + y + 1) * a.width * 4);
    if (top + y < b.height) b.data.copy(data, (y * width + a.width + gap) * 4, (top + y) * b.width * 4, (top + y + 1) * b.width * 4);
    for (let x = 2; x < gap - 2; x++) data[(y * width + a.width + x) * 4 + 1] = 0;
  }
  return { width, height, data };
}

/** Links to a picture or a folder, in either side: not followed, and said so (a skipped one would pass for the same). */
const links = new Set();

function pictures(root) {
  let kind;
  try { kind = lstatSync(root); } catch { usage(`${root} is not there`); }
  if (kind.isFile()) return null;
  if (!kind.isDirectory()) usage(`${root} is not a folder or a file`);
  const found = [];
  const walk = (dir) => {
    for (const e of readdirSync(dir, { withFileTypes: true })) {
      const at = join(dir, e.name);
      const png = e.name.toLowerCase().endsWith('.png');
      if (e.isDirectory()) walk(at);
      else if (e.isSymbolicLink() && (png || statSync(at, { throwIfNoEntry: false })?.isDirectory())) links.add(relative(root, at));
      else if (e.isFile() && png) found.push(relative(root, at));
    }
  };
  walk(root);
  return found;
}

const [before, after] = paths;
const old = pictures(before);
const now = pictures(after);
if ((old === null) !== (now === null)) usage('give two folders or two files, not one of each');
const single = old === null;
if (out !== null) {
  for (const root of single ? [dirname(before), dirname(after)] : [before, after]) {
    if ((resolve(out) + sep).startsWith(resolve(root) + sep)) usage('--out may not lie in one of the compared folders');
  }
  // what an earlier run left there would pass for a change of this one
  if (existsSync(out) && (!statSync(out).isDirectory() || readdirSync(out).length)) usage('--out must be a new or an empty folder');
}

const names = single ? [basename(after)] : [...new Set([...old, ...now, ...links])].sort();
if (!names.length) usage('no PNG in either folder');
const inOld = new Set(single ? names : old);
const inNow = new Set(single ? names : now);
const count = { same: 0, changed: 0, new: 0, gone: 0, unreadable: 0 };
for (const name of names) {
  if (links.has(name)) { count.unreadable++; console.log(`UNREADABLE ${name} a link, not followed`); continue; }
  if (!inOld.has(name)) { count.new++; console.log(`NEW ${name}`); continue; }
  if (!inNow.has(name)) { count.gone++; console.log(`GONE ${name}`); continue; }
  const files = single ? [before, after] : [join(before, name), join(after, name)];
  let a;
  let b;
  try {
    if (readFileSync(files[0]).equals(readFileSync(files[1]))) { count.same++; continue; }
    [a, b] = files.map(decode);
  } catch (e) { count.unreadable++; console.log(`UNREADABLE ${name} ${e.message}`); continue; }
  const box = changes(a, b);
  const resized = a.width !== b.width || a.height !== b.height;
  if (!box && !resized) { count.same++; continue; }
  count.changed++;
  const top = box ? box.top : a.width !== b.width ? 0 : Math.min(a.height, b.height);
  if (resized) console.log(`SIZE ${name} ${a.width}x${a.height} -> ${b.width}x${b.height}, the first change at y=${top}`);
  else {
    const share = (box.count / (a.width * a.height)) * 100;
    console.log(`CHANGED ${name} ${share < 0.01 ? '<0.01' : share.toFixed(2)}% ${box.width}x${box.height} at ${box.left},${box.top}`);
  }
  if (out !== null) {
    const tallest = Math.max(a.height, b.height);
    const from = Math.max(0, top - 40);
    const until = resized ? tallest : Math.min(tallest, box.top + box.height + 40);
    const target = join(out, name);
    mkdirSync(dirname(target), { recursive: true });
    writeFileSync(target, encode(sideBySide(a, b, from, Math.max(1, Math.min(1600, until - from)))));
  }
}
console.log(`PICTURES ${names.length} compared, same ${count.same}, changed ${count.changed}, new ${count.new}, gone ${count.gone}, unreadable ${count.unreadable}`);
process.exit(count.unreadable ? 2 : count.changed + count.new + count.gone ? 1 : 0);
