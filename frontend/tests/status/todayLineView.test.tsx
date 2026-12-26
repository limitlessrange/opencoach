// ADR 0014 S29-S32 on the screens: the plan row sign (U1), the headline beside a heavier session (U2), the reason line in the
// hero (U3) and the one meaning of "normaal" (U4). The rules themselves run against the case file in todayLine.test.ts.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { DomainView } from "@/components/status/DomainView";
import { TodayView } from "@/components/status/TodayView";
import type { Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { checkinStatus } from "../nogarmin/fixtures";
import { json, nextWeek, plain, proposal, serve, weekResponse, workout, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => {
  setActiveLang("nl");
  openToday();
});
afterEach(() => vi.unstubAllGlobals());

const day = (s: Status, over: Routes = {}): Routes => ({
  "GET /api/status": json(s),
  "GET /api/home": json(f.homeFor(s)),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  ...over,
});
const week = (items: ReturnType<typeof workout>[], extra: Partial<Parameters<typeof weekResponse>[0]> = {}) => json(weekResponse({ acceptedToday: items, ...extra }));
const ready = () => screen.findByRole("heading", { level: 1 });
const rows = async (c: HTMLElement) => {
  await waitFor(() => expect(c.querySelector(".v5-plan-sec")).not.toBeNull());
  return Array.from(c.querySelectorAll<HTMLElement>(".v5-plan .v5-plan-one"));
};
const hard = (over = {}) => workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90, ...over });
const light = (over = {}) => workout({ id: 83, kind: "YOGA", title: "Yoga", intensity: "EASY", start: "08:00", minutes: 30, ...over });
const withLevel = (s: Status, level: "REST" | "EASY" | "NORMAL" | "GO"): Status => ({ ...s, verdict: { ...s.verdict, call: { ...s.verdict.call, level } } });
const near = () => proposal({ id: 7, workout: { date: f.DATE, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } });
const R_RHR = { code: "SIGN_WORSE", effect: "LIMITS", cap: "EASY", metric: "RESTING_HR", value: 55, usual: 51, delta: 4 } as const;
const hrv = f.morning.verdict.because[0];
// EASY, because lower HRV and higher resting heart rate; the lead names no session, so the hero line shows both
const careful: Status = {
  ...f.morning,
  verdict: { ...f.morning.verdict, call: { ...f.morning.verdict.call, reasons: [hrv, R_RHR] }, because: [hrv, R_RHR], lead: { domain: "RECOVERY", state: "IN_PROGRESS", part: null, session: null } },
};

describe("U1: a planned session says when it clashes with the advice (S29)", () => {
  it("an EASY day with a hard session: the row ends with 'Zwaarder dan je advies' and the stair is filled to today's step", async () => {
    serve(day(careful, { "GET /api/week": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    const [row] = await rows(container);
    expect(plain(row.textContent)).toBe("19:30 Basketbal Zwaar · 90 min Zwaarder dan je advies");
    const sign = row.querySelector<HTMLElement>(".v5-plan-sign");
    expect(sign?.dataset.sign).toBe("harder");
    expect(sign?.querySelector("[data-step]")?.getAttribute("data-step")).toBe("2");
    expect(row.getAttribute("aria-label") ?? plain(row.textContent)).toMatch(/Zwaarder dan je advies$/);
  });

  it("the sign stays after the proposal is dismissed (it is read from the served plan and call, not from the card)", async () => {
    serve(day(careful, { "GET /api/week": week([hard()], { proposals: [near()] }), "POST /api/coach/proposals/7/dismiss": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    const open = await screen.findByRole("button", { name: /^Hou het plan/ });
    expect(plain((await rows(container))[0].textContent)).toMatch(/Zwaarder dan je advies$/); // the card is open and the sign is already there
    await userEvent.click(open);
    await waitFor(() => expect(container.querySelector(".wk-prop")).toBeNull());
    const [row] = await rows(container);
    expect(plain(row.textContent)).toMatch(/Zwaarder dan je advies$/);
  });

  it("a session that fits the advice, a done one and a skipped one carry no sign", async () => {
    serve(day(careful, { "GET /api/week": week([light(), hard({ id: 84, status: "DONE" }), hard({ id: 85, status: "SKIPPED", start: "21:00" })]) }));
    const { container } = render(<TodayView />);
    await ready();
    const r = await rows(container);
    expect(r).toHaveLength(3);
    expect(container.querySelector(".v5-plan-sign")).toBeNull();
  });

  it("two sessions are two links; only the heavier one carries the sign", async () => {
    serve(day(careful, { "GET /api/week": week([light(), hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    const r = await rows(container);
    expect(r.map((x) => x.tagName)).toEqual(["A", "A"]);
    expect(r[0].querySelector(".v5-plan-sign")).toBeNull();
    expect(r[1].querySelector(".v5-plan-sign")).not.toBeNull();
  });

  it("a GO day with a session of a sport the body pattern avoids: 'Liever niet: je ...' with that spot's severity mark", async () => {
    const s: Status = {
      ...f.goodDay,
      verdict: { ...f.goodDay.verdict, fits: { ok: [], avoid: [{ typeKey: "basketball", intensity: "HARD", because: "PATTERN", part: "gastrocnemius-right", kind: "STIFF" }] } },
      recovery: { ...f.goodDay.recovery, spots: [f.calf] },
    };
    serve(day(s, { "GET /api/week": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    const [row] = await rows(container);
    expect(plain(row.textContent)).toMatch(/^19:30 Basketbal Zwaar · 90 min Liever niet: je .*kuit/);
    const sign = row.querySelector<HTMLElement>(".v5-plan-sign");
    expect(sign?.dataset.sign).toBe("better-not");
    expect(sign?.querySelector("i.sev")?.getAttribute("data-severity")).toBe("MODERATE");
  });

  it("a GO day without that avoid row has no sign", async () => {
    serve(day(f.goodDay, { "GET /api/week": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    await rows(container);
    expect(container.querySelector(".v5-plan-sign")).toBeNull();
  });
});

describe("U2: the headline beside a heavier session (S30)", () => {
  const act = (c: HTMLElement) => c.querySelector(".v3-act")?.textContent;
  it("NORMAL day, a heavier session: 'Je kunt gewoon trainen.'", async () => {
    serve(day(withLevel(careful, "NORMAL"), { "GET /api/week": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    await rows(container);
    expect(act(container)).toBe("Je kunt gewoon trainen.");
  });
  it("NORMAL day, a session that is not heavier: 'Train zoals gepland.'", async () => {
    serve(day(withLevel(careful, "NORMAL"), { "GET /api/week": week([workout({ id: 82 })]) }));
    const { container } = render(<TodayView />);
    await ready();
    await rows(container);
    expect(act(container)).toBe("Train zoals gepland.");
  });
});

describe("U2: a call from the check-in alone (S30, CHECKIN plain day)", () => {
  const h1 = (c: HTMLElement) => c.querySelector("h1")?.textContent;
  it("energy 3, nothing capping, a session that fits: 'Doe wat je van plan was.'", async () => {
    serve(day(checkinStatus("energy3"), { "GET /api/week": week([workout({ id: 82 })]) }));
    const { container } = render(<TodayView />);
    await ready();
    await rows(container);
    expect(h1(container)).toBe("Je voelt je oké. Doe wat je van plan was.");
  });
  it("energy 3, nothing capping, a heavier session: 'Je kunt gewoon trainen.'", async () => {
    serve(day(checkinStatus("energy3"), { "GET /api/week": week([hard()]) }));
    const { container } = render(<TodayView />);
    await ready();
    await rows(container);
    expect(h1(container)).toBe("Je voelt je oké. Je kunt gewoon trainen.");
  });
});

describe("U3: the reason stands in the hero as one link (S31)", () => {
  it("careful day: 'Door lagere HRV en hogere rusthartslag ›' links to the Herstel page, the why card has no 'Vooral door'", async () => {
    serve(day(careful, { "GET /api/week": week([]) }));
    const { container } = render(<TodayView />);
    await ready();
    const link = await waitFor(() => {
      const a = container.querySelector<HTMLAnchorElement>("a.v5-reason");
      expect(a).not.toBeNull();
      return a as HTMLAnchorElement;
    });
    expect(plain(link.textContent)).toBe("Door lagere HRV en hogere rusthartslag ›");
    expect(link.getAttribute("href")).toMatch(/^\/herstel(#|$)/);
    expect(plain(link.getAttribute("aria-label"))).toBe("Door lagere HRV en hogere rusthartslag. Opent Herstel.");
    expect(container.querySelectorAll(".v5-reason")).toHaveLength(1);
    expect(container.querySelector(".v3-because")).toBeNull();
    expect(Array.from(container.querySelectorAll("dt")).map((d) => d.textContent)).toContain("Past");
    expect(link.querySelector("i.sev, svg")).toBeNull(); // no mark in the hero line
  });

  it("the hero line is a 44 px target, wraps and never truncates", () => {
    const css = readFileSync(resolve(__dirname, "../../components/status/status.css"), "utf8");
    const rule = /\.v3-verdict \.v5-reason\s*\{[^}]*\}/.exec(css)?.[0] ?? "";
    expect(rule).toMatch(/min-height:\s*var\(--tap-min\)/);
    expect(rule).not.toMatch(/text-overflow|white-space:\s*nowrap|overflow:\s*hidden/);
    // v5 §4: the extra height comes from the space around a ONE-line text only: padding (it grows with the lines) is given back by
    // the margin, so two lines keep the panel's normal bottom padding; the named facts are weight 600 of the type scale
    expect(rule).toMatch(/padding-block:\s*11px/);
    expect(rule).toMatch(/margin:\s*0 0 -14px/);
    expect(/\.v3-verdict \.v5-reason b\s*\{[^}]*\}/.exec(css)?.[0]).toMatch(/font-weight:\s*600;/);
  });

  it.each([
    ["the night is pending although the call is OK and has movers", { ...careful, night: { ...careful.night, status: "PENDING" as const } }],
    ["the night is missing although the call is OK and has movers", { ...careful, night: { ...careful.night, status: "MISSING" as const } }],
    ["the night is not in yet", f.nightPending],
    ["the check-in feel lowered the call", f.feelLower],
    ["it is evening", f.evening],
    ["a session was done today", f.afterSession],
    ["the baseline is still learning", f.learning],
  ])("no line when %s: the why card renders as before", async (_n, s) => {
    serve(day(s, { "GET /api/week": week([]) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(container.querySelector(".v3-answer")).not.toBeNull());
    expect(container.querySelector("a.v5-reason, p.v5-reason")).toBeNull();
  });
});

describe("U4: 'normaal' only means the 28-day range (S32)", () => {
  const BANNED = /(onder|boven) (je )?normaal\b|anders dan je normaal|je lage energie/;
  // HRV: inside the 28-day range and so "binnen je normaal", but worse than the last 7 days (sign WORSE) and the reason of the call
  const inRange: Status = {
    ...careful,
    verdict: { ...careful.verdict, call: { ...careful.verdict.call, reasons: [hrv] }, because: [hrv] },
    recovery: {
      ...careful.recovery,
      state: "IN_PROGRESS",
      metrics: careful.recovery.metrics.map((m) => ({
        ...m,
        value: m.metric === "HRV" ? 60 : m.metric === "RESTING_HR" ? 52 : 61, // inside the served bands (52-71, 49-54, 58-84)
        range: { ...m.range, status: "IN_RANGE" as const },
        sign: m.metric === "HRV" ? ("WORSE" as const) : ("IN_LINE" as const),
        off: false,
        farOff: false,
      })),
    },
  };

  it.each([
    ["Vandaag", () => <TodayView />],
    ["Herstel", () => <DomainView domain="RECOVERY" />],
    ["Alle cijfers", () => <AllNumbersView />],
  ])("%s never calls a value Herstel puts 'binnen je normaal' 'boven/onder je normaal'", async (_n, view) => {
    serve(day(inRange, { "GET /api/week": week([]), "GET /api/history?days=28": json({ from: f.DATE, to: f.DATE, days: [], bands: {} }) }));
    const { container } = render(view());
    await ready();
    await waitFor(() => expect(container.querySelector("[data-state=ready]")).not.toBeNull());
    // Alle cijfers also holds the sleep score (64, under its band, honestly "onder normaal"): only its Herstel block counts here
    const herstel = Array.from(container.querySelectorAll("h2")).find((h) => /^Herstel\s·/.test(h.textContent ?? ""))?.parentElement;
    const text = (_n === "Alle cijfers" ? herstel : container)?.textContent ?? "";
    expect(text.length).toBeGreaterThan(0);
    expect(text).not.toMatch(BANNED);
  });

  it("Herstel: that value says 'binnen je normaal, maar lager dan de laatste 7 dagen'", async () => {
    serve(day(inRange, { "GET /api/history?days=28": json({ from: f.DATE, to: f.DATE, days: [], bands: {} }) }));
    const { container } = render(<DomainView domain="RECOVERY" />);
    await ready();
    await waitFor(() => expect(plain(container.textContent)).toMatch(/binnen normaal \(52–71\), maar lager dan de laatste 7 dagen\./));
  });
});
