#!/usr/bin/env node
// Scenario fixture server for UI work (no dependencies, Node >= 22). Synthetic data only.
//
//   node tools/fixture-server.mjs [--port 18399] [--scenario accepted] [--write-delay 1500] [--now 2026-12-01T12:00:00]
//
// Serves /api/* for the web (`BACKEND_URL=http://127.0.0.1:<port> npx next start`) and the app (`-serverUrl http://127.0.0.1:<port>`).
// Scenarios are folders under tools/fixtures/<scenario>/; tools/fixtures/_base/ holds what every scenario shares and a scenario
// file with the same name replaces the base file. See tools/fixtures/README.md for the file naming and the envelope.
//
// Control endpoints (GET). NOTE: /__set changes state on a GET; acceptable only because the server binds loopback (127.0.0.1)
// and serves synthetic data. Do not expose it elsewhere.
//   /__set?scenario=<name>&now=<ISO>[&write-delay=<ms>]   switch scenario and/or pin "now"; answers the new state
//   /__state                                              current scenario, pinned now, shift in days, scenario list
//
// "Today": the fixtures are written for Tuesday 2026-12-01 (FIXTURE_TODAY). With "now" pinned to another date the server shifts
// EVERY date in a response by (now date - FIXTURE_TODAY) days: strings "YYYY-MM-DD", the date part of "YYYY-MM-DDTHH:mm..." instants
// and ISO weeks "YYYY-Www" (recomputed from the shifted Monday); the ?week= query is shifted back before the lookup. The time of day
// of "now" is not used. Pin a Tuesday to keep Monday-aligned weeks consistent with the fixtures (they hold a Tuesday "today").
//
// Fixture names: a numeric path segment matches `N`, a YYYY-MM-DD segment matches `D` (the literal file wins). `?date=YYYY-MM-DD`
// selects `<name>.date=<offset>.json` when present, the offset in days from the server's pinned "today" (`GET_food.date=-1.json`
// = yesterday, `.date=0` = today); the response is still shifted like every other one (variants are authored for 2026-12-01).
//
// Writes (POST/PUT/PATCH/DELETE) answer after --write-delay ms: a fixture file for the route if there is one, otherwise the JSON
// body echoed with 200 (204 for DELETE and for .../discard and .../dismiss). Every request is logged: `METHOD path status`.
import { createServer } from 'node:http';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const FIXTURE_TODAY = '2026-12-01';
const root = join(dirname(fileURLToPath(import.meta.url)), 'fixtures');
const args = process.argv.slice(2);
const opt = (name, def) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : def; };

const state = {
  scenario: opt('scenario', 'accepted'),
  now: opt('now', `${FIXTURE_TODAY}T12:00:00`),
  writeDelay: Number(opt('write-delay', 1500)),
};
const port = Number(opt('port', 18399));

const scenarios = () => readdirSync(root).filter((d) => !d.startsWith('_') && statSync(join(root, d)).isDirectory()).sort();
if (!scenarios().includes(state.scenario)) { console.error(`unknown scenario "${state.scenario}"; known: ${scenarios().join(', ')}`); process.exit(2); }

// ---- dates -------------------------------------------------------------------------------------------------------------
const DAY = 86_400_000;
const utc = (iso) => Date.UTC(+iso.slice(0, 4), +iso.slice(5, 7) - 1, +iso.slice(8, 10));
const fmt = (ms) => new Date(ms).toISOString().slice(0, 10);
const shiftDays = () => Math.round((utc(state.now.slice(0, 10)) - utc(FIXTURE_TODAY)) / DAY);

/** ISO week of a UTC-midnight timestamp -> [isoYear, week]. */
function isoWeek(ms) {
  const d = new Date(ms);
  const thursday = ms + (3 - ((d.getUTCDay() + 6) % 7)) * DAY;
  const year = new Date(thursday).getUTCFullYear();
  return [year, Math.floor((thursday - Date.UTC(year, 0, 1)) / DAY / 7) + 1];
}
const mondayOfIsoWeek = (year, week) => {
  const jan4 = Date.UTC(year, 0, 4);
  return jan4 - ((new Date(jan4).getUTCDay() + 6) % 7) * DAY + (week - 1) * 7 * DAY;
};
const pad = (n) => String(n).padStart(2, '0');

function shiftString(s, days) {
  if (days === 0) return s;
  if (/^\d{4}-\d{2}-\d{2}(T|$)/.test(s)) return fmt(utc(s) + days * DAY) + s.slice(10);
  const w = /^(\d{4})-W(\d{2})$/.exec(s);
  if (w) { const [y, n] = isoWeek(mondayOfIsoWeek(+w[1], +w[2]) + days * DAY); return `${y}-W${pad(n)}`; }
  return s;
}
const shiftTree = (v, days) =>
  typeof v === 'string' ? shiftString(v, days)
    : Array.isArray(v) ? v.map((x) => shiftTree(x, days))
      : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, shiftTree(x, days)]))
        : v;

// ---- fixtures ----------------------------------------------------------------------------------------------------------
/** `{"$extends": "<scenario>/<file>.json", "$merge": {...}}`: that fixture with the top-level keys of $merge replaced. */
function readJson(file, chain = []) {
  if (chain.includes(file)) throw new Error(`$extends cycle: ${[...chain, file].join(' -> ')}`);
  const v = JSON.parse(readFileSync(file, 'utf8'));
  if (v && typeof v === 'object' && '$extends' in v) {
    const target = resolve(root, String(v.$extends));
    if (!target.startsWith(root + sep)) throw new Error(`$extends outside the fixtures folder: ${v.$extends}`);
    return { ...readJson(target, [...chain, file]), ...v.$merge };
  }
  return v;
}
const stem = (method, path) => `${method}${path.replace(/^\/api/, '').replace(/\//g, '_')}`;

/**
 * Candidates, most specific first: the literal path, then N for numeric and D for YYYY-MM-DD segments; for each path the
 * `.date=<offset>` variant (?date= relative to the server's "today"), the `.week=` variant and the plain file.
 */
function candidates(method, pathname, query) {
  const segs = pathname.split('/');
  const withN = segs.map((s) => (/^\d+$/.test(s) ? 'N' : /^\d{4}-\d{2}-\d{2}$/.test(s) ? 'D' : s)).join('/');
  const paths = pathname === withN ? [pathname] : [pathname, withN];
  const out = [];
  const asked = query.get('date');
  const offset = asked && /^\d{4}-\d{2}-\d{2}$/.test(asked) ? Math.round((utc(asked) - utc(state.now.slice(0, 10))) / DAY) : null;
  for (const p of paths) {
    if (offset !== null) out.push(`${stem(method, p)}.date=${offset}`);
    if (query.get('week')) out.push(`${stem(method, p)}.week=${query.get('week')}`);
    out.push(stem(method, p));
  }
  return out;
}

function findFixture(method, pathname, query) {
  for (const c of candidates(method, pathname, query))
    for (const dir of [join(root, state.scenario), join(root, '_base')]) {
      const file = join(dir, `${c}.json`);
      if (existsSync(file)) return readJson(file);
    }
  return undefined;
}

// ---- server ------------------------------------------------------------------------------------------------------------
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const send = (res, status, body, headers = {}) => {
  const text = body === undefined || status === 204 ? '' : JSON.stringify(body);
  res.writeHead(status, text ? { 'content-type': 'application/json', ...headers } : headers);
  res.end(text);
};

createServer(async (req, res) => {
  const url = new URL(req.url ?? '/', `http://127.0.0.1:${port}`);
  const method = req.method ?? 'GET';
  let status = 500;
  try {
    if (url.pathname === '/__set' || url.pathname === '/__state') {
      if (url.pathname === '/__set') {
        const s = url.searchParams.get('scenario'), n = url.searchParams.get('now'), d = url.searchParams.get('write-delay');
        if (s && !scenarios().includes(s)) { status = 400; return send(res, 400, { error: `unknown scenario ${s}`, scenarios: scenarios() }); }
        if (n && !/^\d{4}-\d{2}-\d{2}/.test(n)) { status = 400; return send(res, 400, { error: 'now must be an ISO date or instant' }); }
        if (s) state.scenario = s;
        if (n) state.now = n;
        if (d !== null && Number.isFinite(Number(d))) state.writeDelay = Number(d);
      }
      status = 200;
      return send(res, 200, { ...state, shiftDays: shiftDays(), fixtureToday: FIXTURE_TODAY, scenarios: scenarios() });
    }
    if (!url.pathname.startsWith('/api/')) { status = 404; return send(res, 404, { code: 'NOT_FOUND' }); }

    const chunks = [];
    for await (const c of req) chunks.push(c);
    const raw = Buffer.concat(chunks).toString('utf8');
    const days = shiftDays();
    const query = new URLSearchParams(url.searchParams);
    if (query.get('week')) query.set('week', shiftString(query.get('week'), -days));

    const isWrite = method !== 'GET' && method !== 'HEAD';
    if (isWrite) await sleep(state.writeDelay);

    const hit = findFixture(method, url.pathname, query);
    if (hit !== undefined) {
      const envelope = hit && typeof hit === 'object' && !Array.isArray(hit) && '$status' in hit;
      status = envelope ? hit.$status : 200;
      return send(res, status, shiftTree(envelope ? hit.$body : hit, days), envelope ? hit.$headers : {});
    }
    if (isWrite) {
      let body;
      try { body = raw ? JSON.parse(raw) : undefined; } catch { status = 400; return send(res, 400, { code: 'INVALID_JSON' }); }
      const noContent = method === 'DELETE' || /\/(discard|dismiss)$/.test(url.pathname);
      status = noContent ? 204 : 200;
      return send(res, status, noContent ? undefined : (body ?? {}));
    }
    status = 404;
    return send(res, 404, { code: 'NOT_MOCKED', route: stem(method, url.pathname), scenario: state.scenario });
  } catch (e) {
    status = 500;
    return send(res, 500, { code: 'FIXTURE_SERVER_ERROR', detail: String(e) });
  } finally {
    console.log(`${method} ${url.pathname}${url.search} ${status}${status === 404 ? ' NOT_MOCKED' : ''}`);
  }
}).listen(port, '127.0.0.1', () => console.log(`fixture server on http://127.0.0.1:${port} scenario=${state.scenario} now=${state.now} (shift ${shiftDays()} d)`));
