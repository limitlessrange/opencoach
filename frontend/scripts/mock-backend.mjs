#!/usr/bin/env node
// Dev-only mock of the ADR 0014 endpoints for UI work and screenshots while the backend is not merged. SYNTHETIC
// payloads only: the contract fixtures in tests/fixtures/status.ts (Node 24 strips the types). Never a real Garmin call.
//
//   node scripts/mock-backend.mjs [port=18099] [scenario=morning]
//   BACKEND_URL=http://localhost:18099 npm run dev -- -p 13111
//   curl -s localhost:18099/__scenario/nightPending      # switch scenario (names: SCENARIOS in the fixtures)
import { readdirSync, readFileSync } from "node:fs";
import { createServer } from "node:http";
import { SCENARIOS, homeFor, healingCalf, healingClosed } from "../tests/fixtures/status.ts";

const FIXTURES = new URL("../tests/fixtures/adr0014/", import.meta.url);
const FIXTURES17 = new URL("../tests/fixtures/adr0020/", import.meta.url);
const load = (dir, keep) => readdirSync(dir).filter(keep).map((f) => [f.slice(0, -5), JSON.parse(readFileSync(new URL(f, dir), "utf8"))]);
// ADR 0014 t*.json by file name, plus the ADR 0020 states (status-fitter, status-watch, status-early-watch, ...).
const BACKEND = Object.fromEntries([...load(FIXTURES, (f) => f.startsWith("t") && f.endsWith(".json")), ...load(FIXTURES17, (f) => f.startsWith("status-") && f.endsWith(".json"))]);
const port = Number(process.argv[2] ?? 18099);
let scenario = process.argv[3] ?? "morning";

function history(status, days) {
  const out = [];
  const end = new Date(`${status.date}T00:00:00Z`);
  for (let i = days - 1; i >= 0; i--) {
    const d = new Date(end);
    d.setUTCDate(d.getUTCDate() - i);
    const score = i === 0 ? status.verdict.readiness.score : 64 + ((i * 7) % 18);
    // Synthetic but not flat: a slow wave plus a small zig-zag, ending on today's served values.
    const wave = (base, amp) => Math.round(base + amp * Math.sin(i / 4.3) + ((i * 37) % 7) - 3);
    const metric = (m) => status.recovery?.metrics?.find((x) => x.metric === m)?.value ?? null;
    const at = (m, base, amp) => (i === 0 && metric(m) != null ? metric(m) : wave(base, amp));
    out.push({
      date: d.toISOString().slice(0, 10),
      readinessScore: score,
      readinessBand: score == null ? null : score >= 75 ? "READY" : score >= 50 ? "MODERATE" : "TAKE_IT_EASY",
      readinessStatus: score == null ? "INSUFFICIENT_DATA" : "OK",
      sleepScore: 70, sleepSeconds: (i === 0 && status.sleepStress?.night?.sleepMinutes != null ? status.sleepStress.night.sleepMinutes : wave(440, 25)) * 60,
      hrv: at("HRV", 58, 6), restingHr: at("RESTING_HR", 52, 2), bodyBatteryAtWake: at("BODY_BATTERY_AT_WAKE", 62, 12), loadRatio: 1.1,
    });
  }
  return { from: out[0].date, to: status.date, days: out, bands: {} };
}

const json = (res, code, body) => {
  res.writeHead(code, { "content-type": "application/json" });
  res.end(JSON.stringify(body));
};

createServer((req, res) => {
  const url = new URL(req.url ?? "/", "http://x");
  const status = SCENARIOS[scenario] ?? SCENARIOS.morning;
  const p = url.pathname;
  if (p.startsWith("/__scenario/")) {
    scenario = decodeURIComponent(p.slice(12));
    return json(res, SCENARIOS[scenario] || BACKEND[scenario] ? 200 : 404, { scenario, known: [...Object.keys(SCENARIOS), ...Object.keys(BACKEND)] });
  }
  // Backend fixtures (be-l11 stub output, tests/fixtures/adr0014/*.json) by file name: /__scenario/t4-morning-healing
  const real = BACKEND[scenario];
  if (p === "/api/status" && real) return json(res, 200, real);
  if (p === "/api/home" && real) return json(res, 200, homeFor(real));
  if (p === "/api/status") return json(res, 200, status);
  if (p === "/api/home") return json(res, 200, homeFor(status));
  if (p.startsWith("/api/healing/")) {
    const part = decodeURIComponent(p.slice(13));
    if (part === healingCalf.part) return json(res, 200, healingCalf);
    if (/^[a-z-]+$/.test(part)) return json(res, 200, { ...healingClosed, part });
    return json(res, 400, { code: "INVALID_PART" });
  }
  if (p === "/api/history") return json(res, 200, history(status, Number(url.searchParams.get("days") ?? 28)));
  if (p === "/api/sync" && req.method === "POST") return json(res, 202, {});
  if (p === "/api/sync/status")
    return json(res, 200, {
      enabled: true, disabledReason: null, running: false, streams: [],
      lastRun: { id: 1, trigger: "SCHEDULED", status: "SUCCEEDED", startedAt: status.lastSyncedAt ?? status.now, finishedAt: status.lastSyncedAt ?? status.now, error: null },
    });
  // Synthetic key state only (never a key): "set from the key file".
  if (p === "/api/garmin/connection")
    return json(res, 200, { state: "CONNECTED", source: "KEY_FILE", managedByEnvironment: false, keySetAt: "2026-11-01T08:00:00Z", expiresOn: null, daysUntilExpiry: null, rejectedAt: null, rejectedReason: null });
  if (p === "/api/days" || p === "/api/activities") return json(res, 200, []);
  if (req.method !== "GET") return json(res, 200, {});
  return json(res, 404, { code: "NOT_MOCKED" });
}).listen(port, () => console.log(`mock backend on :${port}, scenario ${scenario}`));
