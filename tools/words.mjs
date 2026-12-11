#!/usr/bin/env node
// Regenerates the ADR words table into both client dictionaries (no dependencies).
//
//   node tools/words.mjs <adr.md> --section 10 --web frontend/lib/i18n --app mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n/PlanDict.kt [--web-file week] [--check]
//
// Reads the `| key | NL | EN |` table of "## <section>." in the ADR and rewrites ONLY the lines between
//   // BEGIN GENERATED words ...   and   // END GENERATED words
// in <web>/nl/<web-file>.ts, <web>/en/<web-file>.ts (one block each, `    "key": "value",`) and in the Kotlin file
// (first block = NL, second block = EN, `        "key" to "value",`). Everything else is preserved. A missing marker is an
// error (add the two comment lines by hand once). --check writes nothing and exits 1 when a file would change.
// Row parsing is the one of PlanWordsParityTest: cells split on " | ", exactly three cells per row.
import { readFileSync, writeFileSync } from 'node:fs';

const args = process.argv.slice(2);
const opt = (name, def) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : def; };
const adrPath = args.find((a, i) => !a.startsWith('--') && !args[i - 1]?.startsWith('--'));
const section = opt('section', null), webDir = opt('web', null), appFile = opt('app', null), webFile = opt('web-file', 'week');
const check = args.includes('--check');
if (!adrPath || !section || (!webDir && !appFile)) {
  console.error('usage: node tools/words.mjs <adr.md> --section <n> [--web <i18n dir>] [--app <Kotlin dict file>] [--web-file week] [--check]');
  process.exit(2);
}

function fail(msg) { console.error(`words: ${msg}`); process.exit(1); }

const lines = readFileSync(adrPath, 'utf8').split('\n');
// "## <n>." or "### <n>." (ADR 0023 puts its words under "### 8. Words"); the section ends at the next heading of the
// same or a higher level.
const heading = new RegExp(`^(#{2,3}) ${section.replace(/\./g, '\\.')}\\.`);
const from = lines.findIndex((l) => heading.test(l));
if (from < 0) fail(`section "## ${section}." or "### ${section}." not found in ${adrPath}`);
const level = lines[from].match(heading)[1].length;
const ends = new RegExp(`^#{1,${level}} `);
let to = lines.findIndex((l, i) => i > from && ends.test(l));
if (to < 0) to = lines.length;
const rows = [];
const seen = new Set();
for (const line of lines.slice(from, to).filter((l) => l.startsWith('|') && !l.startsWith('|---'))) {
  const cells = line.replace(/^\| /, '').replace(/ \|$/, '').split(' | ');
  if (cells.length !== 3) fail(`table row with ${cells.length} cells: ${line}`);
  if (cells[0].toLowerCase() === 'key' && cells[1] === 'NL' && cells[2] === 'EN') continue;
  if (seen.has(cells[0])) fail(`duplicate key ${cells[0]}`);
  seen.add(cells[0]);
  if (/[\xA0\xAD]/.test(cells[1] + cells[2])) fail(`raw U+00A0/U+00AD in ${cells[0]}: rephrase the cell (ADR 0034 D17)`);
  rows.push({ key: cells[0], nl: cells[1], en: cells[2] });
}
if (rows.length === 0) fail('no rows found');

// A `\uXXXX` in an ADR cell is an escape (ADR 0033 E46: no-break spaces are written as escapes, never typed); it is
// passed through so the TS and Kotlin literals decode it. Any other backslash is doubled. Parity tests decode `\uXXXX`
// in the ADR cell before comparing.
const esc = (s, kt) => { const t = s.replace(/\\(?!u[0-9A-Fa-f]{4})/g, '\\\\').replace(/"/g, '\\"'); return kt ? t.replace(/\$/g, '\\$') : t; };
const ts = (lang) => rows.map((r) => `    "${esc(r.key)}": "${esc(r[lang])}",`);
const kt = (lang) => rows.map((r) => `        "${esc(r.key, true)}" to "${esc(r[lang], true)}",`);

/** Replaces the n-th (0-based) BEGIN..END block of `text`. */
function replaceBlock(text, n, generated, file) {
  const out = text.split('\n');
  let found = -1;
  for (let i = 0; i < out.length; i++) {
    if (!/^\s*\/\/ BEGIN GENERATED words/.test(out[i])) continue;
    if (++found !== n) continue;
    const end = out.findIndex((l, j) => j > i && /^\s*\/\/ END GENERATED words/.test(l));
    if (end < 0) fail(`${file}: BEGIN GENERATED without END GENERATED`);
    out.splice(i + 1, end - i - 1, ...generated);
    return out.join('\n');
  }
  return fail(`${file}: marker block #${n + 1} ("// BEGIN GENERATED words" ... "// END GENERATED words") not found`);
}

let changed = false;
function write(file, next) {
  const prev = readFileSync(file, 'utf8');
  if (prev === next) { console.log(`unchanged ${file}`); return; }
  changed = true;
  if (check) { console.log(`would change ${file}`); return; }
  writeFileSync(file, next);
  console.log(`wrote ${file}`);
}

if (webDir) for (const lang of ['nl', 'en']) {
  const file = `${webDir.replace(/\/$/, '')}/${lang}/${webFile}.ts`;
  write(file, replaceBlock(readFileSync(file, 'utf8'), 0, ts(lang), file));
}
if (appFile) {
  let text = readFileSync(appFile, 'utf8');
  text = replaceBlock(text, 0, kt('nl'), appFile);
  text = replaceBlock(text, 1, kt('en'), appFile);
  write(appFile, text);
}
console.log(`${rows.length} rows`);
process.exit(check && changed ? 1 : 0);
