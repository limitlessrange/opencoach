import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { DomainView } from "@/components/status/DomainView";
import { SpotView } from "@/components/status/SpotView";
import { TodayView } from "@/components/status/TodayView";
import { VerloopView } from "@/components/status/VerloopView";
import type { Healing, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { homeFor } from "../fixtures/status";

// The backend's own ADR 0014 contract fixtures (be-l11 stub output, synthetic, copied verbatim from
// docs/adr/0014-fixtures/ on the backend branch): every file must parse into lib/api.ts types and render every page
// that reads it without a raw code, "undefined", "null" or "NaN".
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const DIR = join(__dirname, "../fixtures/adr0014");
const files = readdirSync(DIR).filter((f) => f.endsWith(".json")).sort();
const load = <T,>(f: string) => JSON.parse(readFileSync(join(DIR, f), "utf8")) as T;
const statuses = files.filter((f) => f.startsWith("t")).map((f) => [f, load<Status>(f)] as const);
const healings = files.filter((f) => f.startsWith("healing")).map((f) => [f, load<Healing>(f)] as const);

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

function serve(s: Status, healing?: Healing) {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (path === "/api/status") return Promise.resolve(json(s));
      if (path === "/api/home") return Promise.resolve(json(homeFor(s)));
      if (path.startsWith("/api/history")) return Promise.resolve(json({ from: s.date, to: s.date, days: [], bands: {} }));
      if (path.startsWith("/api/healing/") && healing) return Promise.resolve(json(healing));
      return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
    }),
  );
}

const RAW = /\b([A-Z]{2,}_[A-Z_]+|undefined|null|NaN)\b/;
const ready = () => waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());

// ---------------------------------------------------------------- shape check against the ADR 0014 enums

const ENUMS: [string, (s: Status) => unknown[], readonly (string | null)[]][] = [
  ["phase", (s) => [s.phase], ["MORNING", "AFTER_SESSION", "EVENING"]],
  ["night.status", (s) => [s.night.status], ["IN", "PENDING", "MISSING"]],
  ["lead.domain", (s) => [s.verdict.lead.domain], ["RECOVERY", "SLEEP_STRESS", "PERFORMING", "BODY", "FEEL", "NIGHT_PENDING", "LEARNING", "NONE"]],
  ["disagreement", (s) => [s.verdict.disagreement], ["NONE", "FEEL_HIGHER", "FEEL_LOWER", null]],
  ["baseLevel", (s) => [s.verdict.baseLevel], ["GO", "NORMAL", "EASY", null]],
  ["performing.state", (s) => [s.performing.state], ["BUILDING", "HOLDING", "LOWER", "MUCH_MORE", "NO_TRAINING", null]],
  ["recovery.state", (s) => [s.recovery.state], ["RECOVERED", "IN_PROGRESS", "BEHIND", null]],
  ["sleepStress.state", (s) => [s.sleepStress.state], ["GOOD", "NEARLY_ENOUGH", "SHORT", "RESTLESS", "BUSY", null]],
  ["availability", (s) => [s.performing.availability.status, s.recovery.availability.status, s.sleepStress.availability.status], ["OK", "NOT_IN_YET", "LEARNING", "NO_DATA"]],
  ["keyMetric", (s) => [s.recovery.keyMetric], ["HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE", null]],
  ["healingState", (s) => s.recovery.spots.map((x) => x.healingState), ["NEW", "IMPROVING", "ON_TRACK", "UNCHANGED", "WORSE", "SLOWER_THAN_USUAL", "NEARLY_GONE"]],
  ["intensity", (s) => [...s.verdict.fits.ok, ...s.verdict.fits.avoid, ...s.performing.todaySessions].map((x) => x.intensity), ["LIGHT", "MODERATE", "HARD", "UNKNOWN"]],
  ["avoid.because", (s) => s.verdict.fits.avoid.map((x) => x.because), ["LEVEL", "PATTERN"]],
  ["thenVsNow.metric", (s) => s.thenVsNow.map((x) => x.metric), ["RESTING_HR", "HRV", "VO2_MAX", "SLEEP_DURATION", "PAIN_DAYS"]],
  ["direction", (s) => s.thenVsNow.map((x) => x.direction), ["UP", "DOWN", "STABLE", null]],
  ["stress.usual", (s) => (s.sleepStress.stress ? [s.sleepStress.stress.usual] : []), ["ABOVE", "IN_LINE", "BELOW", "NOT_ENOUGH_DATA"]],
  ["weeks.performingState", (s) => s.weeks.map((w) => w.performingState), ["BUILDING", "HOLDING", "LOWER", "MUCH_MORE", "NO_TRAINING", null]],
];

describe("backend fixtures (ADR 0014): shape", () => {
  it("has every T1–T8 scenario and both healing payloads", () => {
    expect(statuses.length).toBeGreaterThanOrEqual(8);
    expect(healings.map(([f]) => f)).toEqual(["healing-gastrocnemius-right.json", "healing-no-episode.json"]);
  });

  it.each(statuses)("%s: closed enums, fixed lengths, the fields the client reads", (_f, s) => {
    for (const [name, pick, allowed] of ENUMS) for (const v of pick(s)) expect(allowed, `${name}=${String(v)}`).toContain(v);
    expect(s.recovery.metrics.map((m) => m.metric)).toEqual(["HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE"]);
    expect(s.thenVsNow).toHaveLength(5);
    expect(s.weeks).toHaveLength(8);
    expect(s.performing.weeks).toHaveLength(9);
    expect(s.performing.days).toHaveLength(56);
    expect(s.verdict.because.length).toBeLessThanOrEqual(2);
    expect(s.verdict.because.some((r) => r.code === "READINESS")).toBe(false);
    expect(typeof s.performing.load7d).toBe("number");
    for (const w of s.performing.weeks) expect(typeof w.load).toBe("number");
    if (s.performing.fitness.vo2max) expect(typeof s.performing.fitness.vo2max.value).toBe("number");
    // S8 invariant: the lead's state is the named domain's own state.
    const lead = s.verdict.lead;
    if (lead.domain === "RECOVERY") expect(lead.state).toBe(s.recovery.state);
    if (lead.domain === "SLEEP_STRESS") expect(lead.state).toBe(s.sleepStress.state);
    if (lead.domain === "BODY") expect(s.recovery.spots.find((x) => x.part === lead.part)?.healingState).toBe(lead.state);
    if (lead.domain === "FEEL") expect(lead.state).toBe("LOW");
    expect(s.verdict.provisional).toBe(s.night.status !== "IN");
  });
});

describe("backend fixtures (ADR 0014): every page renders in words", () => {
  it.each(statuses)("%s: Today", async (_f, s) => {
    setActiveLang("nl");
    serve(s);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelectorAll(".v3-answer")).toHaveLength(3);
    expect(screen.getByRole("heading", { level: 1 }).textContent?.trim()).not.toBe("");
    expect(container.textContent).not.toMatch(RAW);
  });

  it.each(statuses)("%s: Verloop, Alle cijfers and the three domain pages", async (_f, s) => {
    setActiveLang("nl");
    serve(s);
    for (const page of [<VerloopView key="v" />, <AllNumbersView key="c" />, <DomainView key="p" domain="PERFORMING" />, <DomainView key="r" domain="RECOVERY" />, <DomainView key="s" domain="SLEEP_STRESS" />]) {
      const { container, unmount } = render(page);
      await ready();
      expect(container.textContent).not.toMatch(RAW);
      unmount();
    }
  });

  it("t3-new (S8a widened: recovery is learning, so the short night leads): the learning rows, never 'binnen je normaal'", async () => {
    setActiveLang("nl");
    serve(load<Status>("t3-new.json"));
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(/^Je sliep kort\./);
    expect(container.textContent).toMatch(/4 van 14 dagen/);
    expect(screen.getByRole("list", { name: "Wat we al kennen" })).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/binnen je normaal\./);
  });

  it.each(healings)("%s: the spot page", async (_f, h) => {
    setActiveLang("nl");
    serve(statuses[0][1], h);
    const { container } = render(<SpotView part={h.part} />);
    await ready();
    // the advice to see a physiotherapist belongs to an open spot; a closed spot's page has none (v5 §13.5, lead 2026-12-18)
    if (h.open) expect(screen.getByText(/fysiotherapeut/)).toBeInTheDocument();
    else expect(screen.queryByText(/fysiotherapeut/)).toBeNull();
    expect(container.textContent).not.toMatch(RAW);
  });
});
