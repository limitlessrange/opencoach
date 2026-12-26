import { readFileSync } from "node:fs";
import { join } from "node:path";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { DomainView } from "@/components/status/DomainView";
import { TodayView } from "@/components/status/TodayView";
import { VerloopView } from "@/components/status/VerloopView";
import { WeekView } from "@/components/status/WeekView";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { StrengthView } from "@/components/strength/StrengthView";
import type { CallReason, PerformingWeek, Status, Strength, WeekEvidence } from "@/lib/api";
import { reasonText } from "@/lib/call";
import { dictionaries, setActiveLang, type Lang } from "@/lib/i18n";
import { becauseLine, plain } from "@/lib/status";
import { advicePreview } from "@/lib/strength";
import { v2Reason } from "@/lib/v2";
import { effectiveWeek, evidenceRows, signalPhrase, weekSentence, weekTail, weekWord } from "@/lib/week";
import earlyWatch from "../fixtures/adr0020/status-early-watch.json";
import fitter from "../fixtures/adr0020/status-fitter.json";
import fresh from "../fixtures/adr0020/status-new.json";
import stable from "../fixtures/adr0020/status-stable.json";
import weekHold from "../fixtures/adr0020/strength-week-hold.json";
import watch from "../fixtures/adr0020/status-watch.json";
import * as f from "../fixtures/status";
import { homeFor } from "../fixtures/status";
import { json, stubFetch, writes } from "../strength/helpers";
import { drawn } from "../drawnRange";
import { wholeRange } from "@/lib/rangeText";

// ADR 0020 "Fitter of voorzichtig" in the web app. The fixtures are the backend's own (docs/adr/0020-fixtures, copied
// verbatim in one batch): every state renders, in NL and EN, without a raw code.
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/presteren/week",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

const FIXTURES = {
  fitter: fitter as unknown as Status,
  stable: stable as unknown as Status,
  watch: watch as unknown as Status,
  "early-watch": earlyWatch as unknown as Status,
  new: fresh as unknown as Status,
};
const noData = (): Status => {
  const s = structuredClone(FIXTURES.stable);
  s.performing.week = { ...s.performing.week, verdict: null, signals: [], availability: { status: "NO_DATA", have: null, need: null, unit: null } };
  return s;
};
const jsonRes = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const RAW = /\b([A-Z]{2,}_[A-Z_]+|undefined|null|NaN)\b/;

function serve(s: Status) {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (path === "/api/status") return Promise.resolve(jsonRes(s));
      if (path === "/api/home") return Promise.resolve(jsonRes(homeFor(s)));
      if (path.startsWith("/api/history")) return Promise.resolve(jsonRes({ from: s.date, to: s.date, days: [], bands: {} }));
      return Promise.resolve(jsonRes({ code: "NOT_MOCKED" }, 404));
    }),
  );
}
const ready = () => waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
const weekLink = () => document.querySelector<HTMLAnchorElement>('a[href="/presteren/week"].v4-wk');

const SENTENCES: Record<Lang, Record<string, string>> = {
  nl: { fitter: "Je wordt fitter.", stable: "Je conditie blijft op peil.", watch: "Pas deze week op jezelf.", "early-watch": "Je laatste 7 dagen: pas op jezelf." },
  en: { fitter: "You're getting fitter.", stable: "Your fitness is holding steady.", watch: "Take it easier this week.", "early-watch": "Your last 7 days: take it easier." },
};

describe("backend fixtures (ADR 0020): shape", () => {
  it.each(Object.entries(FIXTURES))("%s: performing.week has 6 evidence rows in contract order and weeks[].fitness is a closed set", (_n, s) => {
    const order = ["VO2_MAX", "FITNESS_AGE", "RESTING_HR", "HRV", "LOAD", "RECOVERY"];
    const w = s.performing.week;
    expect(w.evidence.map((e) => e.signal)).toEqual(order);
    if (w.early) expect(w.early.evidence.map((e) => e.signal)).toEqual(order);
    expect([...w.signals, ...(w.early?.signals ?? [])].every((x) => order.includes(x))).toBe(true);
    expect([null, "FITTER", "STABLE", "WATCH"]).toContain(w.verdict);
    expect(w.signals.length).toBeLessThanOrEqual(2);
    expect(s.weeks).toHaveLength(8);
    for (const x of s.weeks) expect([null, "FITTER", "STABLE", "WATCH"]).toContain(x.fitness);
    for (const e of w.evidence) expect(["FITTER", "CAREFUL", "NONE"]).toContain(e.push);
  });

  it("the five states are the ADR 0020 §9 expectations", () => {
    expect(FIXTURES.fitter.performing.week.verdict).toBe("FITTER");
    expect(FIXTURES.stable.performing.week.verdict).toBe("STABLE");
    expect(FIXTURES.watch.performing.week.verdict).toBe("WATCH");
    expect(FIXTURES["early-watch"].performing.week.verdict).toBe("STABLE");
    expect(FIXTURES["early-watch"].performing.week.early?.verdict).toBe("WATCH");
    expect(FIXTURES["early-watch"].weeks[7].fitness).toBe("WATCH");
    expect(FIXTURES.new.performing.week.verdict).toBeNull();
    expect(FIXTURES.new.performing.week.availability).toMatchObject({ status: "LEARNING", need: 56, unit: "DAYS" });
  });
});

describe.each(["nl", "en"] as const)("Today: the week row under Presteren (D27), %s", (lang) => {
  it.each(["fitter", "stable", "watch", "early-watch"] as const)("%s: one line, the effective sentence, a link to the page", async (name) => {
    setActiveLang(lang);
    serve(FIXTURES[name]);
    const { container } = render(<TodayView />);
    await ready();
    const link = weekLink();
    expect(link).not.toBeNull();
    expect(link).toHaveTextContent(SENTENCES[lang][name]);
    expect(link?.textContent?.trim().length).toBeLessThanOrEqual(35);
    // Spoken: "Fitter of voorzichtig: {sentence}"; a SIBLING of the Presteren link, never nested.
    expect(link?.getAttribute("aria-label")).toBe(`${lang === "nl" ? "Fitter of voorzichtig" : "Fitter or careful"}: ${SENTENCES[lang][name]}`);
    expect(link?.closest("a.v4-ans")).toBeNull();
    // The row sits in the Presteren group.
    expect(container.querySelector('.v4-group[data-domain="PERFORMING"]')?.contains(link)).toBe(true);
    expect(container.textContent).not.toMatch(RAW);
  });

  it("D27: a morning with a VO2 direction: Today's Presteren line has no VO2 tail", async () => {
    setActiveLang(lang);
    expect(f.morning.phase).toBe("MORNING");
    expect(f.morning.performing.fitness.vo2max?.direction).toBeTruthy();
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelector('[data-domain="PERFORMING"] .v3-line')?.textContent).not.toMatch(/VO2|conditie blijft gelijk|fitness is steady/);
  });

  it("early WATCH shows the early sentence ONLY, never stacked with the settled one (W8)", async () => {
    setActiveLang(lang);
    serve(FIXTURES["early-watch"]);
    render(<TodayView />);
    await ready();
    expect(weekLink()).toHaveTextContent(SENTENCES[lang]["early-watch"]);
    expect(screen.queryByText(SENTENCES[lang].stable)).toBeNull();
    expect(document.querySelectorAll(".v4-wk")).toHaveLength(1);
  });

  it("is hidden while Today itself is learning (the new fixture); NO_DATA shows its own line", async () => {
    setActiveLang(lang);
    serve(FIXTURES.new);
    const first = render(<TodayView />);
    await ready();
    expect(weekLink()).toBeNull();
    first.unmount();
    serve(noData());
    render(<TodayView />);
    await ready();
    expect(weekLink()).toHaveTextContent(lang === "nl" ? "Weekoordeel: te weinig metingen." : "Weekly verdict: too few readings.");
  });

  it("every Today row string is at most 35 characters, so it stays on one line at the default size", () => {
    setActiveLang(lang);
    const t = dictionaries[lang].status.week;
    const all = [...Object.values(t.verdict), t.early, t.noData, t.learning("56", "56")];
    for (const sentence of all) expect(sentence.length, sentence).toBeLessThanOrEqual(35);
  });
});

describe("Today: LEARNING progress (W7)", () => {
  it("'{have} van {need} dagen' is progress, not a countdown (a LEARNING week on a non-learning Today)", () => {
    setActiveLang("nl");
    const w: PerformingWeek = { ...FIXTURES.stable.performing.week, verdict: null, availability: { status: "LEARNING", have: 41, need: 56, unit: "DAYS" } };
    expect(weekSentence(dictionaries.nl.status.week, w)).toBe("Weekoordeel: 41 van 56 dagen.");
    expect(weekTail(dictionaries.nl.status.week, w)).toBe("Het vergelijkt 4 weken met de 4 weken ervoor, dus het heeft 8 weken nodig.");
    setActiveLang("en");
    expect(weekSentence(dictionaries.en.status.week, w)).toBe("Weekly verdict: 41 of 56 days.");
  });
});

describe.each(["nl", "en"] as const)("the page /presteren/week (D28), %s", (lang) => {
  const T = () => dictionaries[lang].status;
  it.each(["fitter", "stable", "watch", "early-watch", "new"] as const)("%s renders the sentence, its tail, the range and 6 evidence rows", async (name) => {
    setActiveLang(lang);
    const s = FIXTURES[name];
    serve(s);
    const { container } = render(<WeekView />);
    await ready();
    const h1 = screen.getByRole("heading", { level: 1 });
    expect(h1).toHaveTextContent(weekSentence(T().week, s.performing.week));
    const tail = weekTail(T().week, s.performing.week);
    if (tail) expect(h1).toHaveTextContent(tail);
    expect(container.querySelectorAll(".v4-evr")).toHaveLength(6);
    expect(container.querySelectorAll(".v4-wlist > li")).toHaveLength(8);
    expect(container.textContent).not.toMatch(RAW);
    expect(screen.getByText(T().week.cadence)).toBeInTheDocument();
    expect(screen.getByText(T().week.lede)).toBeInTheDocument();
    const marked = evidenceRows(T().week, effectiveWeek(s.performing.week).evidence).some((r) => r.mark !== null);
    expect(!!container.querySelector(".v4-ev-key")).toBe(marked); // R23 (#55)
    expect(screen.getByRole("heading", { level: 2, name: T().week.weeks })).toBeInTheDocument();
  });

  it("R23 (#55): the key '+ in je voordeel' is drawn with a marked row and left out when no row has a mark", async () => {
    setActiveLang(lang);
    serve(FIXTURES.fitter);
    const first = render(<WeekView />);
    await ready();
    expect(first.container.querySelectorAll(".v4-evm")).not.toHaveLength(0);
    expect(screen.getByText(T().week.key)).toBeInTheDocument();
    first.unmount();
    const s = structuredClone(FIXTURES.fitter);
    for (const e of [...s.performing.week.evidence, ...(s.performing.week.early?.evidence ?? [])]) e.valence = null;
    serve(s);
    const second = render(<WeekView />);
    await ready();
    expect(second.container.querySelectorAll(".v4-evr")).toHaveLength(6);
    // #312: no mark in the list = no mark column (no empty cell, and the grid is told so)
    expect(second.container.querySelectorAll(".v4-evm")).toHaveLength(0);
    expect(second.container.querySelector(".v4-ev")).toHaveAttribute("data-unmarked");
    expect(screen.queryByText(T().week.key)).toBeNull();
  });

  it("#312: with at least one mark the column stays; the CSS drops it only for an unmarked list, narrow and wide", async () => {
    setActiveLang(lang);
    const s = structuredClone(FIXTURES.fitter);
    const all = [...s.performing.week.evidence, ...(s.performing.week.early?.evidence ?? [])];
    for (const e of all) e.valence = null;
    for (const list of [s.performing.week.evidence, s.performing.week.early?.evidence ?? []]) if (list[0]) list[0].valence = "BETTER";
    serve(s);
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelectorAll(".v4-evm")).toHaveLength(6);
    expect(container.querySelector(".v4-ev")).not.toHaveAttribute("data-unmarked");
    const css = readFileSync(join(__dirname, "../../components/status/status.css"), "utf8");
    expect(css).toMatch(/\.v4-ev\[data-unmarked\] \.v4-evr \{ grid-template-columns: minmax\(0, 1fr\) auto; grid-template-areas: "n p" "t t" "d d"; \}/);
    const wide = css.slice(css.indexOf("@container wkleft"));
    expect(wide).toMatch(/\.v4-ev\[data-unmarked\] \{ grid-template-columns: 10\.5rem minmax\(0, 1fr\) auto; \}/);
    expect(wide).toMatch(/\.v4-ev\[data-unmarked\] \.v4-evr \{ grid-template-columns: subgrid; grid-template-areas: "n t p" "\. d d"; \}/);
    expect(wide).toMatch(/\.v4-ev\[data-unmarked\] \.v4-evd \{ grid-column: 2 \/ 4; \}/);
  });

  it("FITTER: 'Vooral door …' names the signals as facts; the rows lean by + / − in ink", async () => {
    setActiveLang(lang);
    serve(FIXTURES.fitter);
    render(<WeekView />);
    await ready();
    const tail = lang === "nl" ? "Vooral door hogere VO2 max en lagere rusthartslag." : "Mostly because of higher VO2 max and lower resting heart rate.";
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(tail);
    expect(screen.getByText(drawn(lang === "nl" ? "Vorige week · 16 – 22 nov" : "Last week · 16 – 22 Nov"))).toBeInTheDocument();
    const vo2 = document.querySelector('[data-signal="VO2_MAX"]') as HTMLElement;
    expect(vo2.querySelector(".v4-evm")?.textContent).toBe("+");
    expect(vo2.querySelector(".v4-evp")).toHaveTextContent(lang === "nl" ? "richting fitter" : "toward fitter");
    expect(vo2.querySelector(".v4-evt")).toHaveTextContent(lang === "nl" ? "van 52 naar 53,5 in 12 weken" : "from 52 to 53.5 in 12 weeks");
    // Fitness age has no snapshot yet: muted, no mark, no push word, "not counted" for the ear.
    const age = document.querySelector('[data-signal="FITNESS_AGE"]') as HTMLElement;
    expect(age).toHaveAttribute("data-muted");
    expect(age.querySelector(".v4-evm")?.textContent).toBe("");
    expect(age.querySelector(".v4-evp")).toBeNull();
    expect(age.querySelector(".v4-evt")).toHaveTextContent(T().week.row.missing);
    expect(age.querySelector(".ui-sr")?.textContent).toMatch(lang === "nl" ? /Telt niet mee\.$/ : /Not counted\.$/);
  });

  it("WATCH: the CAREFUL rows read '−' with 'richting voorzichtig'; LOAD shows its two loads on a third line", async () => {
    setActiveLang(lang);
    serve(FIXTURES.watch);
    render(<WeekView />);
    await ready();
    const rhr = document.querySelector('[data-signal="RESTING_HR"]') as HTMLElement;
    expect(rhr.querySelector(".v4-evm")?.textContent).toBe("−");
    expect(rhr.querySelector(".v4-evp")).toHaveTextContent(lang === "nl" ? "richting voorzichtig" : "toward careful");
    expect(rhr.querySelector(".v4-evt")).toHaveTextContent(lang === "nl" ? "gemiddeld 59,3 bpm over 4 weken, de 4 weken ervoor 54,1" : "59.3 bpm on average over 4 weeks, 54.1 the 4 weeks before");
    const load = document.querySelector('[data-signal="LOAD"]') as HTMLElement;
    expect(load.querySelector(".v4-evt")).toHaveTextContent(lang === "nl" ? "1,41× je gemiddelde week, telt boven 1,3×" : "1.41× your average week, counts above 1.3×");
    expect(load.querySelector(".v4-evd")).toHaveTextContent(lang === "nl" ? "1.490 in 7 dagen, 1.057 in een gemiddelde week" : "1,490 in 7 days, 1,057 in an average week");
    // A neutral judged row: no mark, ink3 word "neutraal".
    const hrv = document.querySelector('[data-signal="HRV"]') as HTMLElement;
    expect(hrv.querySelector(".v4-evm")?.textContent).toBe("");
    expect(hrv.querySelector(".v4-evp")).toHaveTextContent(lang === "nl" ? "neutraal" : "neutral");
    expect(hrv.querySelector(".v4-evp")).not.toHaveAttribute("data-leaning");
  });

  it("early WATCH: the page shows the EARLY evaluation (its rows, 'Laatste 7 dagen' range); the settled week stays in the list", async () => {
    setActiveLang(lang);
    serve(FIXTURES["early-watch"]);
    render(<WeekView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(SENTENCES[lang]["early-watch"]);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(lang === "nl" ? "Vooral door veel belasting en weinig herstelde ochtenden." : "Mostly because of a lot of load and few recovered mornings.");
    expect(screen.getByText(drawn(lang === "nl" ? "Laatste 7 dagen · 23 – 29 nov" : "Last 7 days · 23 – 29 Nov"))).toBeInTheDocument();
    // early.evidence: LOAD 1.66 (W15: the same row text whether or not it is strong).
    const load = document.querySelector('[data-signal="LOAD"] .v4-evt') as HTMLElement;
    expect(load).toHaveTextContent(lang === "nl" ? "1,66× je gemiddelde week, telt boven 1,3×" : "1.66× your average week, counts above 1.3×");
    // Six rows, not twelve.
    expect(document.querySelectorAll(".v4-evr")).toHaveLength(6);
    const list = within(document.querySelector(".v4-wlist") as HTMLElement).getAllByRole("listitem");
    expect(list[0]).toHaveTextContent(lang === "nl" ? "Deze week" : "This week");
    expect(list[0]).toHaveTextContent(lang === "nl" ? "voorzichtig" : "careful");
    expect(list[1]).toHaveTextContent(lang === "nl" ? "Vorige week" : "Last week");
    expect(list[1]).toHaveTextContent(lang === "nl" ? "op peil" : "steady");
    // #319: the drawn range stays on one line, no-break spaces and a joiner behind its dash; the spoken one has neither
    expect(list[1].querySelector(".v3-wk > span")?.textContent).toContain(wholeRange(lang === "nl" ? "16 – 22 nov" : "16 – 22 Nov"));
    // Spoken: "{label}, {range}: {word}" with the bare word (D28), not "weekoordeel: …".
    expect(list[1].querySelector(".ui-sr")?.textContent).toBe(lang === "nl" ? "Vorige week, 16 – 22 nov: op peil" : "Last week, 16 – 22 Nov: steady");
  });

  it("LEARNING: the lede head is the null line itself, the table still shows its 6 rows, all muted", async () => {
    setActiveLang(lang);
    serve(FIXTURES.new);
    render(<WeekView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(lang === "nl" ? "Weekoordeel: 0 van 56 dagen." : "Weekly verdict: 0 of 56 days.");
    const rows = document.querySelectorAll(".v4-evr");
    expect(rows).toHaveLength(6);
    for (const r of Array.from(rows)) expect(r).toHaveAttribute("data-muted");
  });

  it("NO_DATA: its own line and its own tail", async () => {
    setActiveLang(lang);
    serve(noData());
    render(<WeekView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(T().week.noData);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(T().week.tail.NO_DATA);
  });

  it("the doors come last: the method and Verloop", async () => {
    setActiveLang(lang);
    serve(FIXTURES.fitter);
    render(<WeekView />);
    await ready();
    const doors = screen.getByRole("navigation", { name: T().detail.doors });
    expect(within(doors).getAllByRole("link").map((l) => l.getAttribute("href"))).toEqual(["/cijfers", "/verloop"]);
  });

  it("error: a polite line under the title, nothing invented; unreachable gets the shared state", async () => {
    setActiveLang(lang);
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(jsonRes({ code: "BOOM" }, 500))));
    const first = render(<WeekView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(T().week.error);
    expect(screen.getByRole("heading", { level: 1, name: T().week.title })).toBeInTheDocument();
    first.unmount();
    // Backend unreachable (network error) and the proxy's 502 both get the shared unreachable state.
    for (const fail of [() => Promise.reject(new TypeError("Failed to fetch")), () => Promise.resolve(jsonRes({ code: "BAD_GATEWAY" }, 502))]) {
      vi.stubGlobal("fetch", vi.fn(fail));
      const { unmount } = render(<WeekView />);
      const alert = await screen.findByRole("alert");
      expect(alert.textContent).toContain(dictionaries[lang].day.errors.unreachable);
      expect(alert.textContent).not.toContain(T().week.error);
      expect(screen.getByRole("heading", { level: 2, name: dictionaries[lang].v2.errorTitle })).toBeInTheDocument();
      expect(screen.getByRole("link", { name: dictionaries[lang].v2.changeServer })).toHaveAttribute("href", "/settings");
      unmount();
    }
  });

  it("the back link is a plain link to Vandaag (W16)", async () => {
    setActiveLang(lang);
    serve(FIXTURES.fitter);
    render(<WeekView />);
    await ready();
    expect(screen.getByRole("link", { name: T().domainPage.back })).toHaveAttribute("href", "/");
  });

  it("W16: an unknown verdict code shows no sentence or tail; the range, the evidence and the weeks stay; Today hides the row", async () => {
    setActiveLang(lang);
    const s = structuredClone(FIXTURES.fitter);
    (s.performing.week as { verdict: string }).verdict = "SOMETHING_NEW";
    serve(s);
    const first = render(<WeekView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(T().week.title);
    expect(document.querySelector(".v4-l1, .v4-l2")).toBeNull();
    expect(document.querySelector(".v4-wk-range")).not.toBeNull();
    expect(document.querySelectorAll(".v4-evr")).toHaveLength(6);
    expect(document.querySelectorAll(".v4-wlist > li")).toHaveLength(8);
    expect(document.body.textContent).not.toMatch(/SOMETHING_NEW/);
    first.unmount();
    render(<TodayView />);
    await ready();
    expect(weekLink()).toBeNull();
  });

  it("loading: a busy skeleton with the title", () => {
    setActiveLang(lang);
    vi.stubGlobal("fetch", vi.fn(() => new Promise(() => undefined)));
    const { container } = render(<WeekView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(screen.getByRole("heading", { level: 1, name: T().week.title })).toBeInTheDocument();
  });
});

describe("evidence rows (D28): marks, push words, muted rows", () => {
  const t = () => dictionaries.nl.status.week;
  const row = (over: Partial<WeekEvidence>): WeekEvidence => ({
    signal: "VO2_MAX",
    unit: "ml/kg/min",
    now: 47.2,
    then: 48.4,
    of: null,
    direction: "DOWN",
    valence: "WORSE",
    push: "NONE",
    judged: true,
    strong: false,
    acute7d: null,
    chronic28dWeekly: null,
    ...over,
  });

  it("push NONE with valence WORSE says 'houdt fitter tegen' (with its −); EN 'holds back fitter'", () => {
    setActiveLang("nl");
    const [r] = evidenceRows(t(), [row({})]);
    expect(r).toMatchObject({ mark: "−", push: "houdt fitter tegen", leaning: true, muted: false, text: "van 48,4 naar 47,2 in 12 weken" });
    expect(r.spoken).toBe("VO2 max: van 48,4 naar 47,2 in 12 weken. Houdt fitter tegen.");
    setActiveLang("en");
    expect(evidenceRows(dictionaries.en.status.week, [row({})])[0].push).toBe("holds back fitter");
  });

  it("muted rows: context, now-only, too few mornings, missing; never a mark or a push word", () => {
    setActiveLang("nl");
    const rows = evidenceRows(t(), [
      row({ signal: "FITNESS_AGE", now: 38.5, then: null, judged: false, direction: null, valence: null }),
      row({ signal: "RESTING_HR", now: 51.4, then: null, judged: false, direction: null, valence: null }),
      row({ signal: "HRV", now: 55, then: null, judged: false, direction: null, valence: null }),
      row({ signal: "VO2_MAX", now: 47.2, then: null, judged: false, direction: null, valence: null }),
      row({ signal: "RECOVERY", now: 2, of: 3, then: null, judged: false, direction: null, valence: "WORSE" }),
      row({ signal: "LOAD", now: null, then: null, judged: false, direction: null, valence: null }),
    ]);
    expect(rows.map((r) => r.text)).toEqual([
      "38,5 jaar · vergelijken kan na 12 weken meten",
      "51,4 bpm · nog te weinig om te vergelijken",
      "55 ms · nog te weinig om te vergelijken",
      "47,2 · nog te weinig om te vergelijken",
      "2 van 3 ochtenden hersteld · te weinig om te tellen",
      "nog niet genoeg metingen",
    ]);
    for (const r of rows) expect([r.mark, r.push, r.muted]).toEqual([null, null, true]);
  });

  it("W16: an unknown push renders as NONE (neutral, not emphasised), never a raw code", () => {
    setActiveLang("nl");
    const [r] = evidenceRows(t(), [row({ valence: null, direction: "STABLE", push: "SOMETHING_NEW" as WeekEvidence["push"] })]);
    expect(r).toMatchObject({ push: "neutraal", leaning: false, mark: null });
    const [b] = evidenceRows(t(), [row({ valence: null, direction: "STABLE", push: "BLOCKS" as WeekEvidence["push"] })]);
    expect(b).toMatchObject({ push: "neutraal", leaning: false });
  });

  it("the signal phrases join with the language's own 'and'", () => {
    setActiveLang("en");
    expect(signalPhrase(dictionaries.en.status.week, "fitter", ["VO2_MAX", "HRV"])).toBe("higher VO2 max and higher HRV");
    expect(signalPhrase(dictionaries.nl.status.week, "careful", ["LOAD", "RECOVERY"])).toBe("veel belasting en weinig herstelde ochtenden");
  });

  it("an unknown signal is skipped, never shown raw", () => {
    setActiveLang("nl");
    expect(evidenceRows(t(), [row({ signal: "SOMETHING_NEW" as WeekEvidence["signal"] })])).toEqual([]);
  });

  it("effectiveWeek: early wins; the range is the 7 days up to asOf", () => {
    const e = effectiveWeek(FIXTURES["early-watch"].performing.week);
    expect(e).toMatchObject({ verdict: "WATCH", early: true, from: "2026-11-23", to: "2026-11-29" });
    expect(effectiveWeek(FIXTURES.watch.performing.week)).toMatchObject({ verdict: "WATCH", early: false, from: "2026-11-16", to: "2026-11-22" });
  });
});

describe.each(["nl", "en"] as const)("Verloop: the week's word (D29), %s", (lang) => {
  it("each week row has its word at the right end; the current week with null says 'loopt nog', a past null '—'", async () => {
    setActiveLang(lang);
    const s = structuredClone(FIXTURES.fitter);
    s.weeks[5].fitness = null; // a past week without a word
    serve(s);
    render(<VerloopView />);
    await ready();
    const rows = Array.from(document.querySelectorAll(".v3-weeks > li"));
    expect(rows).toHaveLength(4);
    const word = (i: number) => rows[i].querySelector(".v4-wword") as HTMLElement;
    // newest first: [0] current (null), [1] last week FITTER, [2] week -2 (index 5: null), [3] index 4: STABLE
    expect(word(0).querySelector("[aria-hidden]")?.textContent).toBe(lang === "nl" ? "loopt nog" : "in progress");
    expect(word(0)).toHaveAttribute("data-tone", "muted");
    expect(word(1).querySelector("[aria-hidden]")?.textContent).toBe("fitter");
    expect(word(1)).toHaveAttribute("data-tone", "strong");
    expect(word(2).querySelector("[aria-hidden]")?.textContent).toBe("—");
    expect(word(2).querySelector(".ui-sr")?.textContent).toBe(lang === "nl" ? "geen weekoordeel" : "no weekly verdict");
    expect(word(3).querySelector("[aria-hidden]")?.textContent).toBe(lang === "nl" ? "op peil" : "steady");
    expect(word(3)).toHaveAttribute("data-tone", "plain");
    expect(word(1).querySelector(".ui-sr")?.textContent).toBe(lang === "nl" ? "weekoordeel: fitter" : "weekly verdict: fitter");
    expect(screen.getByText(dictionaries[lang].status.verloop.weeksSub, { exact: false })).toBeInTheDocument();
  });

  it("early WATCH: the current week reads 'voorzichtig'", async () => {
    setActiveLang(lang);
    serve(FIXTURES["early-watch"]);
    render(<VerloopView />);
    await ready();
    const first = document.querySelector(".v3-weeks > li .v4-wword [aria-hidden]") as HTMLElement;
    expect(first.textContent).toBe(lang === "nl" ? "voorzichtig" : "careful");
  });

  it("weekWord: unknown code behaves as null", () => {
    setActiveLang(lang);
    const t = dictionaries[lang].status.week;
    expect(weekWord(t, "SOMETHING" as never, false).word).toBe("—");
    expect(weekWord(t, null, true).tone).toBe("muted");
  });
});

describe.each(["nl", "en"] as const)("call reasons WEEK_CAREFUL / WEEK_FITTER and the because mover, %s", (lang) => {
  const ctx = { level: "NORMAL" as const, today: "2026-11-29" };
  const careful = (early: boolean): CallReason => ({ code: "WEEK_CAREFUL", effect: "LIMITS", cap: "NORMAL", early, signals: ["RESTING_HR", "LOAD"] });
  const fit: CallReason = { code: "WEEK_FITTER", effect: "SUPPORTS", cap: null, signals: ["VO2_MAX", "HRV"] };

  it("lead + (signals), no full stop; early names its own window", () => {
    setActiveLang(lang);
    expect(reasonText(careful(false), ctx)).toBe(lang === "nl" ? "Pas deze week op jezelf (hogere rusthartslag en veel belasting)" : "Take it easier this week (higher resting heart rate and a lot of load)");
    expect(reasonText(careful(true), ctx)).toBe(lang === "nl" ? "Je laatste 7 dagen: pas op jezelf (hogere rusthartslag en veel belasting)" : "Your last 7 days: take it easier (higher resting heart rate and a lot of load)");
    expect(reasonText(fit, ctx)).toBe(lang === "nl" ? "Je wordt fitter (hogere VO2 max en hogere HRV)" : "You're getting fitter (higher VO2 max and higher HRV)");
  });

  it("a reason without signals has no brackets; the v2 row has no metric mark", () => {
    setActiveLang(lang);
    const bare: CallReason = { code: "WEEK_CAREFUL", effect: "LIMITS", cap: "NORMAL", early: false, signals: [] };
    expect(reasonText(bare, ctx)).toBe(lang === "nl" ? "Pas deze week op jezelf" : "Take it easier this week");
    expect(v2Reason(careful(false), ctx, undefined)).toMatchObject({ metric: null, body: false });
  });

  it("the because line names the window, not the signals (settled: 'je laatste weken', early: 'je laatste dagen')", () => {
    setActiveLang(lang);
    const t = dictionaries[lang].status;
    // The fixtures are an after-session Sunday (that phase names the session instead): ask as a morning.
    const morning = (x: Status): Status => ({ ...structuredClone(x), phase: "MORNING", performing: { ...structuredClone(x.performing), todaySessions: [] } });
    const watchS = morning(FIXTURES.watch);
    expect(plain(becauseLine(t, watchS))).toContain(lang === "nl" ? "je laatste weken" : "your recent weeks");
    const early = morning(FIXTURES["early-watch"]);
    expect(plain(becauseLine(t, early))).toContain(lang === "nl" ? "je laatste dagen" : "your last few days");
    expect(plain(becauseLine(t, early))).not.toMatch(/WEEK_|undefined/);
  });

  it("R33 (#76): after a session the because line names the movers when WEEK_CAREFUL is one of them, else it keeps the session sentence", () => {
    setActiveLang(lang);
    const t = dictionaries[lang].status;
    const s = structuredClone(FIXTURES.watch);
    expect(s.phase).toBe("AFTER_SESSION");
    expect(s.performing.todaySessions.length).toBeGreaterThan(0);
    expect(plain(becauseLine(t, s))).toContain(lang === "nl" ? "je laatste weken" : "your recent weeks");
    expect(plain(becauseLine(t, s))).not.toContain(t.because.today.trim());
    const without = structuredClone(s);
    without.verdict.because = without.verdict.because.filter((r) => r.code !== "WEEK_CAREFUL");
    expect(plain(becauseLine(t, without))).toContain(t.because.today.trim());
    expect(plain(becauseLine(t, without))).not.toContain(lang === "nl" ? "je laatste weken" : "your recent weeks");
  });

  it("the Waarom list on a Today with the week reasons never shows a raw code", async () => {
    setActiveLang(lang);
    serve(FIXTURES.fitter);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.textContent).not.toMatch(RAW);
  });
});

describe("Presteren page: the lead door and the kept VO2 line", () => {
  it("the door goes first with the effective sentence as its small line; the page keeps the VO2 tail", async () => {
    setActiveLang("nl");
    serve(FIXTURES["early-watch"]);
    render(<DomainView domain="PERFORMING" />);
    await ready();
    const doors = screen.getByRole("navigation", { name: "Verder" });
    const links = within(doors).getAllByRole("link");
    expect(links[0]).toHaveAttribute("href", "/presteren/week");
    expect(links[0]).toHaveTextContent("Fitter of voorzichtig");
    expect(links[0]).toHaveTextContent("Je laatste 7 dagen: pas op jezelf.");
  });

  it("the Presteren page keeps the VO2 tail on its line (a morning with a VO2 direction)", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<DomainView domain="PERFORMING" />);
    await ready();
    expect(container.querySelector("h1")?.textContent).toMatch(/Je conditie blijft gelijk/);
  });

  it("Herstel has no week door", async () => {
    setActiveLang("nl");
    serve(FIXTURES.stable);
    render(<DomainView domain="RECOVERY" />);
    await ready();
    expect(document.querySelector('a[href="/presteren/week"]')).toBeNull();
  });
});

describe("Kracht: the HOLD for the week (strength-week-hold.json)", () => {
  const overview = weekHold as unknown as Strength;
  const ready2 = () => screen.findByRole("heading", { level: 2, name: /Oefeningen|Exercises/ });

  it("NL: 'Blijf op {kg} kg: pas deze week op jezelf' in the place of the PART line, with Gedaan / Negeren", async () => {
    setActiveLang("nl");
    stubFetch((_m, path) => (path === "/api/strength" ? json(overview) : undefined));
    const { container } = render(<StrengthView />);
    await ready2();
    const row = screen.getByText("Blijf op 30 kg: pas deze week op jezelf").closest("li") as HTMLElement;
    expect(row).toHaveTextContent("Romanian deadlift");
    expect(within(row).getByRole("button", { name: "Gedaan: romanian deadlift" })).toBeInTheDocument();
    expect(within(row).getByRole("button", { name: "Negeren: romanian deadlift" })).toBeInTheDocument();
    expect(screen.getByText("Blijf op 18 kg: pas deze week op jezelf")).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/gevoelig|geblesseerd|diagnose|WEEK_CAREFUL|HOLD_WEEK/);
  });

  it("EN: 'Stay at {kg} kg: take it easier this week';the Today preview says 'stay at'", async () => {
    setActiveLang("en");
    stubFetch((_m, path) => (path === "/api/strength" ? json(overview) : undefined));
    render(<StrengthView />);
    expect(await screen.findByText("Stay at 30 kg: take it easier this week")).toBeInTheDocument();
    expect(advicePreview(dictionaries.en.strength, overview.advice.find((a) => a.exerciseKey === "DEADLIFT.ROMANIAN_DEADLIFT") as Strength["advice"][number])).toBe("Romanian deadlift: stay at 30 kg");
  });

  it("advice ids are opaque: Gedaan on a week hold sends PUT .../done for the HOLD_WEEK id as it is", async () => {
    setActiveLang("nl");
    const id = overview.advice.find((a) => a.exerciseKey === "DEADLIFT.ROMANIAN_DEADLIFT")?.id as string;
    expect(id).toMatch(/^HOLD_WEEK:/);
    const fn = stubFetch((method, path) => {
      if (method === "PUT") return json({ ...overview, advice: overview.advice.filter((a) => a.id !== id) });
      return path === "/api/strength" ? json(overview) : undefined;
    });
    render(<StrengthView />);
    await ready2();
    fireEvent.click(screen.getByRole("button", { name: "Gedaan: romanian deadlift" }));
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", `/api/strength/advice/${encodeURIComponent(id)}/done`, undefined]]));
  });
});

describe("Alle cijfers receipt: only binding reasons count (W17)", () => {
  const receipt = async (s: Status) => {
    serve(s);
    render(<AllNumbersView />);
    await ready();
    return screen.getByText(/ geeft | gives /).closest("p") as HTMLElement;
  };
  const withReasons = (reasons: CallReason[], base: Status["verdict"]["baseLevel"], level: "GO" | "NORMAL" | "EASY" | "REST"): Status => {
    const x = structuredClone(FIXTURES["early-watch"]);
    x.verdict.call = { ...x.verdict.call, level, reasons };
    x.verdict.baseLevel = base;
    return x;
  };
  const limit = (code: CallReason["code"], cap: "NORMAL" | "EASY"): CallReason => ({ code, effect: "LIMITS", cap });

  it("early-watch fixture (base GO, LOAD_HIGH cap EASY, WEEK_CAREFUL cap NORMAL, final EASY): one signal, 'Rustige dag'", async () => {
    setActiveLang("nl");
    expect(FIXTURES["early-watch"].verdict.call.level).toBe("EASY");
    expect((await receipt(FIXTURES["early-watch"])).textContent).toMatch(/Eén signaal maakt het Rustige dag\.$/);
  });

  it("WEEK_CAREFUL alone binds: the weekly-verdict sentence, in NL and EN", async () => {
    setActiveLang("nl");
    const s = withReasons([limit("WEEK_CAREFUL", "NORMAL"), { code: "READINESS", effect: "SUPPORTS", cap: null }], "GO", "NORMAL");
    expect((await receipt(s)).textContent).toMatch(/geeft Goed om te gaan\. Je weekoordeel maakt het Gewone dag\.$/);
    document.body.innerHTML = "";
    setActiveLang("en");
    expect((await receipt(s)).textContent).toMatch(/gives Good to go\. Your weekly verdict makes it Normal day\.$/);
  });

  it("an older reason that does not bind (cap above the final level) is no longer counted", async () => {
    setActiveLang("nl");
    // Final NORMAL: LOAD_HIGH binds (cap NORMAL); SIGN_WORSE (cap EASY) and WEEK_CAREFUL do not count -> "Eén signaal", not two.
    const s = withReasons([limit("LOAD_HIGH", "NORMAL"), limit("SIGN_WORSE", "EASY"), limit("WEEK_CAREFUL", "NORMAL")], "GO", "NORMAL");
    const text = (await receipt(s)).textContent as string;
    expect(text).toMatch(/Eén signaal maakt het Gewone dag\.$/);
  });
});

describe("Kracht lede when every open advice is a HOLD (W18)", () => {
  it("'Voor nu geen zwaarder gewicht.' / 'No heavier weights for now.', never 'kloppen met je laatste trainingen'", async () => {
    for (const [lang, line] of [["nl", "Voor nu geen zwaarder gewicht."], ["en", "No heavier weights for now."]] as const) {
      setActiveLang(lang);
      stubFetch((_m, path) => (path === "/api/strength" ? json(weekHold) : undefined));
      const { container, unmount } = render(<StrengthView />);
      await screen.findByRole("heading", { level: 2, name: /Oefeningen|Exercises/ });
      expect(document.querySelector(".ui-head-deck")).toHaveTextContent(line);
      expect(container.querySelector(".ui-head-deck")?.textContent ?? document.querySelector(".ui-head-deck")?.textContent).not.toMatch(/kloppen met je laatste|match your latest/);
      unmount();
      vi.unstubAllGlobals();
    }
  });
});

describe("Alle cijfers: Fitnessleeftijd (rename)", () => {
  it("NL says Fitnessleeftijd, not Fitheidsleeftijd; EN Fitness age", () => {
    expect(dictionaries.nl.status.cijfers.fitnessAge).toBe("Fitnessleeftijd");
    expect(dictionaries.en.status.cijfers.fitnessAge).toBe("Fitness age");
  });
});

// ------------------------------------------------------------------ §7 character for character

const ADR = join(__dirname, "../../../docs/adr/0020-fitter-or-careful.md");

/** ADR §7 key -> the i18n value, placeholders left as "{name}" (every template takes strings). */
function words(lang: Lang): Record<string, string> {
  const t = dictionaries[lang].status;
  const w = t.week;
  const s = dictionaries[lang].strength;
  const w2 = t.cijfers;
  const sig = (m: Record<string, string>, k: string) => m[k];
  return {
    "verdict.FITTER": w.verdict.FITTER,
    "verdict.STABLE": w.verdict.STABLE,
    "verdict.WATCH": w.verdict.WATCH,
    early: w.early,
    "verdict.LEARNING": w.learning("{have}", "{need}"),
    "verdict.NO_DATA": w.noData,
    "tail.signals": w.tailSignals("{signals}"),
    "tail.STABLE": w.tail.STABLE,
    "tail.LEARNING": w.tail.LEARNING,
    "tail.NO_DATA": w.tail.NO_DATA,
    "week.range": w.range("{range}"),
    "week.early": w.earlyRange("{range}"),
    "page.title": w.title,
    "page.lede": w.lede,
    "page.cadence": w.cadence,
    "section.evidence": w.evidence,
    "section.evidenceSub": w.evidenceSub,
    "section.weeks": w.weeks,
    key: w.key,
    error: w.error,
    ...Object.fromEntries(Object.keys(w.signal).map((k) => [`signal.${k}`, sig(w.signal, k)])),
    ...Object.fromEntries(Object.keys(w.fitter).map((k) => [`signal.fitter.${k}`, sig(w.fitter, k)])),
    ...Object.fromEntries(Object.keys(w.careful).map((k) => [`signal.careful.${k}`, sig(w.careful, k)])),
    "row.VO2_MAX": w.row.VO2_MAX("{then}", "{now}"),
    "row.FITNESS_AGE": w.row.FITNESS_AGE("{then}", "{now}"),
    "row.FITNESS_AGE.context": w.row.fitnessAgeContext("{now}"),
    "row.RESTING_HR": w.row.RESTING_HR("{now}", "{then}"),
    "row.HRV": w.row.HRV("{now}", "{then}"),
    "row.LOAD": w.row.LOAD("{now}"),
    "row.LOAD.detail": w.row.loadDetail("{acute}", "{chronic}"),
    "row.RECOVERY": w.row.RECOVERY("{now}", "{of}"),
    "row.RECOVERY.few": w.row.RECOVERY_few("{now}", "{of}"),
    "row.nowOnly": w.row.nowOnly("{value}"),
    "cijfers.capWeek": w2.capWeek("{score}", "{base}", "{final}").join(""),
    "row.value.FITNESS_AGE": [w.row.value.FITNESS_AGE("{now}"), w.row.value.RESTING_HR("{now}"), w.row.value.HRV("{now}")].join(" / "),
    "row.missing": w.row.missing,
    "row.notCounted": w.row.notCounted,
    "push.FITTER": w.push.FITTER,
    "push.CAREFUL": w.push.CAREFUL,
    "push.NONE": w.push.NONE,
    "push.BLOCKS": w.push.BLOCKS,
    "verloop.FITTER": [w.verloop.FITTER, w.verloop.STABLE, w.verloop.WATCH].join(" / "),
    "verloop.current": w.verloop.current,
    "verloop.none": w.verloop.none,
    "verloop.wordA11y": w.verloop.wordA11y("{word}"),
    "verloop.weeksSub": t.verloop.weeksSub,
    "reason.WEEK_CAREFUL": w.reason.WEEK_CAREFUL + w.reason.signals("{signals}"),
    "reason.WEEK_CAREFUL.early": w.reason.WEEK_CAREFUL_early + w.reason.signals("{signals}"),
    "reason.WEEK_FITTER": w.reason.WEEK_FITTER + w.reason.signals("{signals}"),
    "because.WEEK_CAREFUL": w.because.WEEK_CAREFUL,
    "because.WEEK_CAREFUL.early": w.because.WEEK_CAREFUL_early,
    "hold.WEEK_CAREFUL": s.advice.holdWeek("{kg}"),
    "a11y.todayRow": w.a11yToday("{sentence}"),
    door: w.door,
    "cijfers.fitnessAge": t.cijfers.fitnessAge,
  };
}

describe("ADR 0020 §7 words, character for character", () => {
  const section = readFileSync(ADR, "utf8").split("## 7. Words")[1].split("## 8. Clients")[0];
  const table = section
    .split("\n")
    .filter((l) => l.startsWith("|") && !l.startsWith("|---") && l.replace(/\s+/g, "") !== "|key|NL|EN|")
    .map((l) => l.split("|").slice(1, -1).map((c) => c.trim()));

  it("the table has all 6 groups of rows (parsed from the ADR)", () => {
    expect(table.length).toBeGreaterThan(55);
    for (const row of table) expect(row).toHaveLength(3);
  });

  it.each(["nl", "en"] as const)("every ADR key is wired and equals the %s i18n value", (lang) => {
    const mine = words(lang);
    const missing: string[] = [];
    const wrong: string[] = [];
    for (const row of table) {
      const key = row[0].split(" ")[0];
      const cell = row[lang === "nl" ? 1 : 2];
      if (!(key in mine)) missing.push(key);
      else if (mine[key] !== cell) wrong.push(`${key}: ${JSON.stringify(mine[key])} != ${JSON.stringify(cell)}`);
    }
    expect(missing, "ADR keys without an i18n value").toEqual([]);
    expect(wrong).toEqual([]);
  });
});
