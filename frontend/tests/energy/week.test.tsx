// "Terugkijken" at /energie/terugkijken (ADR 0034 section 23; design docs/design/ux/2026-12-28-energy-week.md): the states of its section 8 (what is drawn and what
// is not), the reads, focus and live region of its section 9, the chart, the paper. The bodies are the backend's contract fixtures
// (docs/adr/0034-fixtures/energy-week-*), read as they are; a case without a fixture takes the real file and changes one thing in the test.
process.env.TZ = "Europe/Amsterdam";

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyWeekView } from "@/components/energy/EnergyWeek";
import { hiddenRoute } from "@/components/ui/AppShell";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie/terugkijken", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;
const DIR = resolve(__dirname, "../../../docs/adr/0034-fixtures");
type Body = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const bodyOf = (name: string): Body => JSON.parse(readFileSync(resolve(DIR, `energy-week-${name}.json`), "utf8"));

type Answer = Body | Response | Error;
function gate() {
  let release: (a: Answer) => void = () => undefined;
  const promise = new Promise<Answer>((r) => (release = r));
  return { promise, release };
}

/** The server: `answer(end, n)` for the n-th read (`end` null = without `end`). Consent and the like are answered as the server does. */
function server(answer: (end: string | null, n: number) => Answer | Promise<Answer>) {
  const calls: (string | null)[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const url = new URL(path, "http://x");
      if (url.pathname === "/api/energy/consent") {
        return json(init?.method === "POST" ? { version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T13:55:00Z" } : { version: "energie-2", acceptedVersion: "energie-2" });
      }
      if (url.pathname !== "/api/energy/week") return json({ code: "NOT_MOCKED" }, 404);
      const end = url.searchParams.get("end");
      calls.push(end);
      const a = await answer(end, calls.length - 1);
      if (a instanceof Error) throw a;
      return (a instanceof Response ? a : json(a)).clone();
    }),
  );
  return { calls };
}

/** A page of the fixture with its own dates and steps (the values of a page are the test's, the shape is the server's). */
function page(over: Partial<Body> = {}, base = "ok"): Body {
  return { ...bodyOf(base), ...over };
}
const FIRST = () => page({ from: "2026-12-09", to: "2026-12-15", earlier: "2026-12-08", later: null });
const OLDER = () => page({ from: "2026-12-02", to: "2026-12-08", earlier: "2026-12-01", later: "2026-12-15" });
const OLDEST = () => page({ from: "2026-11-25", to: "2026-12-01", earlier: null, later: "2026-12-08" });

async function mount() {
  const view = render(<EnergyWeekView />);
  await waitFor(() => expect(view.container.ownerDocument.querySelector("[aria-busy]")).toBeNull());
  return view;
}
const doc = () => document;
const q = (sel: string) => doc().querySelector<HTMLElement>(sel);
const qa = (sel: string) => [...doc().querySelectorAll<HTMLElement>(sel)];
const button = (kind: "earlier" | "later" | "retry") => q(`[data-step="${kind}"]`) as HTMLElement;
const period = () => q("#ew-period")?.textContent;
const live = () => q('[role="status"]')?.textContent ?? "";
const h3 = (text: string, within_: ParentNode = document) => [...within_.querySelectorAll("h3")].filter((h) => h.textContent === text);
const days = () => q(".ew-days") as HTMLElement;
/** The page glues words with a no-break space; the tests read them as plain spaces. */
const plain = (s: string | null | undefined) => (s ?? "").replaceAll(String.fromCharCode(0xa0), " ");
const clock = (iso: string) => new Date(iso).toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit", timeZone: "Europe/Amsterdam" });

beforeEach(() => {
  vi.spyOn(window, "print").mockImplementation(() => undefined);
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("the page by its state (design 8)", () => {
  it("first read, nothing shown yet: three grey blocks of 88, 560 and 520, aria-busy, no words but the title", async () => {
    const g = gate();
    server(() => g.promise);
    const { container } = render(<EnergyWeekView />);
    const main = container.querySelector("main") as HTMLElement;
    expect(main).toHaveAttribute("aria-busy", "true");
    expect([...main.querySelectorAll<HTMLElement>(".ed-skel")].map((s) => s.style.height)).toEqual(["88px", "560px", "520px"]);
    expect(main.textContent).toBe("");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(e["energy.week.title"]);
    expect(screen.getByRole("link", { name: /Energy/ })).toHaveAttribute("href", "/energie");
    await act(async () => g.release(FIRST()));
  });

  it("first read fails: the error box with its retry; the same when the server cannot be reached", async () => {
    server(() => json({ code: "X" }, 500));
    const first = await mount();
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]);
    expect(screen.getByRole("button", { name: e["energy.retry"] })).toBeInTheDocument();
    expect(q(".ew-days")).toBeNull();
    first.unmount();
    server(() => new TypeError("network"));
    await mount();
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]);
    expect(screen.getByRole("button", { name: e["energy.retry"] })).toBeInTheDocument();
  });

  it("an old server (404): the error box says it works after an update, without a button", async () => {
    server(() => json({ code: "NOT_FOUND" }, 404));
    await mount();
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.week.old"]);
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("consent missing: the agreements door and no data; giving it reads without `end` and the title takes the focus", async () => {
    let agreed = false;
    const api = server(() => (agreed ? FIRST() : bodyOf("consent-missing")));
    await mount();
    expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument();
    expect(screen.getByText(e["energy.consentMissing.kept"])).toBeInTheDocument();
    expect(q(".ew-days")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    const dialog = within(await screen.findByRole("dialog"));
    agreed = true;
    fireEvent.click(dialog.getByRole("button", { name: e["energy.consent.agree"] }));
    await waitFor(() => expect(q(".ew-days")).not.toBeNull());
    expect(api.calls).toEqual([null, null]);
    await waitFor(() => expect(screen.getByRole("heading", { level: 1 })).toHaveFocus());
  });

  it("Energie off: the page hides with Energie, as the patterns page does (a route under /energie)", () => {
    const flags = { week: true, food: true, weight: true, energy: false };
    expect(hiddenRoute("/energie/terugkijken", flags)).toBe("energy");
    expect(hiddenRoute("/energie/terugkijken", { ...flags, energy: true })).toBeNull();
  });

  it("an ordinary week: period and steps, the chart, filled in, 'Wat is dit?', the twelve weeks, the button; the headings are in the order of the design", async () => {
    server(() => FIRST());
    await mount();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Looking back");
    const heads = qa("h2, h3, h4").map((h) => `${h.tagName}:${h.textContent}`);
    expect(heads.slice(0, 5)).toEqual(["H2:9 to 15 December", "H2:7 days", `H3:${e["energy.week.measured"]}`, `H3:${e["energy.week.own"]}`, expect.stringMatching(/^H4:/)]);
    expect(heads.some((h) => h.startsWith(`H2:${e["energy.week.weeks"]}`))).toBe(true);
    expect(q(".ew-chart")).toHaveAttribute("aria-hidden", "true");
    const full = FIRST().days.filter((d: Body) => d.lowest);
    expect(qa(".ew-dot")).toHaveLength(full.length);
    expect(qa(".ew-num").map((n) => n.textContent)).toEqual(full.map((d: Body) => String(d.lowest.level)));
    expect(qa(".ew-names small").map((s) => s.textContent)).toEqual(FIRST().days.map((d: Body) => (d.lowest ? clock(d.lowest.at) : "not measured")));
    expect(screen.getByText(e["energy.explain"])).toBeInTheDocument();
    expect(screen.getByRole("button", { name: e["energy.week.print"] })).toBeInTheDocument();
    expect(screen.getByText(e["energy.week.print.note"])).toBeInTheDocument();
  });

  it("1 to 3 days NONE: empty columns, the list says which, and the wide column says 'not measured'", async () => {
    const body = FIRST();
    const none = body.days.filter((d: Body) => d.measured === "NONE");
    expect(none.length).toBeGreaterThanOrEqual(1);
    expect(none.length).toBeLessThanOrEqual(3);
    server(() => body);
    await mount();
    expect(qa(".ew-gap").map((g) => g.textContent)).toContain("Not measured: Friday.");
    expect(qa(".ew-word").some((w) => w.textContent === e["energy.week.none"])).toBe(true);
    expect(qa(".ew-said li").map((l) => l.textContent)).toContain("Friday: not measured.");
  });

  /** The ok week with the first `n` days gone from the watch. */
  const withNone = (n: number): Body => {
    const body = FIRST();
    body.days = body.days.map((d: Body, k: number) => (k < n ? { ...d, measured: "NONE", lowest: null, curve: { source: null, firstOwnAt: null, points: [] } } : { ...d, measured: "FULL", lowest: d.lowest ?? { level: 30, at: `${d.date}T12:00:00Z` } }));
    return body;
  };

  it("4 to 6 days NONE: the empty columns say it, no list and no word; the list for the screen reader has all seven", async () => {
    server(() => withNone(4));
    await mount();
    expect(qa(".ew-gap")).toHaveLength(0);
    expect(qa(".ew-word")).toHaveLength(0);
    const said = qa(".ew-said li").map((l) => l.textContent);
    expect(said).toHaveLength(7);
    expect(said.filter((s) => s?.endsWith("not measured."))).toHaveLength(4);
    expect(qa(".ew-dot")).toHaveLength(3);
  });

  it("one day measured: one piece of line, as 4 to 6", async () => {
    server(() => withNone(6));
    await mount();
    expect(qa(".ew-dot")).toHaveLength(1);
    expect(qa(".ew-line")).toHaveLength(1);
    expect(qa(".ew-gap")).toHaveLength(0);
  });

  it("only PART days: the line without a dot, no key about the lowest point, no sentence about it, the list says 'partly'", async () => {
    const body = FIRST();
    body.days = body.days.map((d: Body) => ({ ...d, measured: "PART", lowest: null }));
    server(() => body);
    await mount();
    expect(qa(".ew-dot")).toHaveLength(0);
    expect(qa(".ew-num")).toHaveLength(0);
    expect(plain(q(".ew-key")?.textContent)).not.toContain(e["energy.week.key"]);
    expect(plain(q(".ew-key")?.textContent)).toContain("Your limit for energy: 25");
    expect(qa(".ew-gap").map((g) => g.textContent)).toEqual(["Partly measured: Wednesday, Thursday, Friday, Saturday, Sunday, Monday and Tuesday."]);
    fireEvent.click(screen.getByText(e["energy.explain"]));
    const explain = q(".ed-explain")!.textContent!;
    expect(explain).toContain(e["energy.week.explain.part"]);
    expect(explain).not.toContain(e["energy.week.explain.lowest"]);
  });

  it("a day with a lowest and a day without: the key and the sentence about the lowest hang on the first, 'partly' on the second", async () => {
    const body = FIRST();
    body.days[1] = { ...body.days[1], measured: "PART", lowest: null };
    server(() => body);
    await mount();
    expect(plain(q(".ew-key")?.textContent)).toContain(e["energy.week.key"]);
    expect(qa(".ew-gap").map((g) => g.textContent)).toContain("Partly measured: Thursday.");
    expect(qa(".ew-names small")[1].textContent).toBe(e["energy.week.part"]);
    expect(qa(".ew-dot")).toHaveLength(FIRST().days.filter((d: Body) => d.lowest).length - 1);
  });

  it("no watch: no chart, no heading 'From your watch', no key, nothing says 'not measured'; the weekdays stand above the table", async () => {
    server(() => bodyOf("no-garmin"));
    await mount();
    expect(q(".ew-chart")).toBeNull();
    expect(q(".ew-key")).toBeNull();
    expect(h3(e["energy.week.measured"])).toHaveLength(0);
    expect(document.body.textContent).not.toContain(e["energy.week.none"]);
    expect(q(".ew-filled")).toHaveAttribute("data-alone");
    expect(qa(".ew-heads b")).toHaveLength(7);
    expect(screen.getByText(e["energy.explain"])).toBeInTheDocument();
    expect(screen.getByRole("button", { name: e["energy.week.print"] })).toBeInTheDocument();
  });

  it("a watch but nothing measured in the seven days: as no watch, with the twelve weeks still there", async () => {
    server(() => withNone(7));
    await mount();
    expect(q(".ew-chart")).toBeNull();
    expect(q(".ew-filled")).not.toBeNull();
    expect(q(".ew-weeks")).not.toBeNull();
    expect(document.body.textContent).not.toContain(e["energy.week.none"]);
  });

  it("measured, nothing filled in: no 'Filled in yourself' among the seven days", async () => {
    const body = FIRST();
    body.days = body.days.map((d: Body) => ({ ...d, moments: [], scores: null, overLimit: null }));
    server(() => body);
    await mount();
    expect(q(".ew-chart")).not.toBeNull();
    expect(h3(e["energy.week.own"], days())).toHaveLength(0);
    expect(q(".ew-filled")).toBeNull();
    expect(q(".ew-weeks")).not.toBeNull();
    expect(screen.getByRole("button", { name: e["energy.week.print"] })).toBeInTheDocument();
  });

  it("filled in on one day: that one day, and the five rows of the table are all there", async () => {
    const body = FIRST();
    body.days = body.days.map((d: Body, k: number) => (k === 3 ? { ...d, overLimit: true } : { ...d, moments: [], scores: null, overLimit: null }));
    server(() => body);
    await mount();
    expect(qa(".ew-day")).toHaveLength(1);
    expect(qa(".ew-labs span").map((s) => s.textContent)).toEqual([e["energy.week.did"], b["battery.name.BODY"], b["battery.name.FEELING"], b["battery.name.MIND"], e["energy.week.over"]]);
    expect(qa(".ew-day")[0].textContent).toContain("Saturday 12 December");
    expect(qa(".ew-day")[0].querySelector(".ew-over")?.textContent).toBe(`${e["energy.week.over"]}: yes`);
  });

  it("nothing in the seven days, something in the twelve weeks: one sentence, the twelve weeks and the button; no 'Wat is dit?'", async () => {
    server(() => bodyOf("quiet"));
    await mount();
    expect(screen.getByText(e["energy.week.nothing"])).toBeInTheDocument();
    expect(q(".ew-chart")).toBeNull();
    expect(q(".ew-filled")).toBeNull();
    expect(q(".ed-explain")).toBeNull();
    expect(q(".ew-weeks")).not.toBeNull();
    expect(screen.getByRole("button", { name: e["energy.week.print"] })).toBeInTheDocument();
  });

  it("nothing at all: one sentence; no twelve weeks, no button; no row of steps when both are null", async () => {
    server(() => bodyOf("empty"));
    await mount();
    expect(screen.getByText(e["energy.week.nothing"])).toBeInTheDocument();
    expect(q(".ew-weeks")).toBeNull();
    expect(screen.queryByText("12 weeks")).toBeNull();
    expect(screen.queryByRole("button", { name: e["energy.week.print"] })).toBeNull();
    expect(q(".ew-steps")).toBeNull();
    expect(q(".ed-explain")).toBeNull();
  });

  it("three days in all: the twelve weeks are one sentence that names the parts, no picture, no 'each dot', no headings of halves", async () => {
    server(() => bodyOf("little"));
    await mount();
    const weeks = q(".ew-weeks")!;
    expect(within(weeks).getByText("Too few days to show: Body, Feeling, Mind and lowest energy.")).toBeInTheDocument();
    expect(weeks.querySelectorAll(".ew-pic")).toHaveLength(0);
    expect(within(weeks).queryByText(e["energy.week.how"])).toBeNull();
    expect(weeks.querySelectorAll("h3")).toHaveLength(0);
    expect(q(".ew-chart")).not.toBeNull();
  });

  const series = (key: string, n: number, averages: (number | null)[] = [null, null, null]) => ({
    key,
    days: Array.from({ length: n }, (_, i) => ({ date: `2026-10-${String(i + 1).padStart(2, "0")}`, value: 40 + i })),
    averages,
  });
  const withSeries = (s: Body[]): Body => {
    const body = FIRST();
    body.weeks = { ...body.weeks, series: s };
    return body;
  };

  it("a part of the twelve weeks with 0 days: no picture and not named; 1 to 4 days: named; 5 or more: a picture", async () => {
    server(() => withSeries([series("BODY", 0), series("FEELING", 3), series("MIND", 5), series("LOWEST", 0)]));
    await mount();
    const names = qa(".ew-pic h4").map((h) => h.textContent);
    expect(names).toEqual([b["battery.name.MIND"]]);
    expect(screen.getByText("Too few days to show: Feeling.")).toBeInTheDocument();
    expect(document.body.textContent).not.toContain("Body.");
  });

  it("all four series empty: the part '12 weeks' is not there", async () => {
    server(() => withSeries([series("BODY", 0), series("FEELING", 0), series("MIND", 0), series("LOWEST", 0)]));
    await mount();
    expect(q(".ew-weeks")).toBeNull();
  });

  it("5 days or more but no block with 5: the dots, no line, no number, the dates; 'each dot' without 'the line is the average'", async () => {
    server(() => withSeries([series("BODY", 6), series("FEELING", 0), series("MIND", 0), series("LOWEST", 0)]));
    await mount();
    expect(qa(".ew-pic circle")).toHaveLength(6);
    expect(qa(".ew-mean")).toHaveLength(0);
    expect(qa(".ew-avg b").map((x) => x.textContent)).toEqual(["", "", ""]);
    expect(qa(".ew-avg small")).toHaveLength(3);
    expect(screen.getByText(e["energy.week.how"])).toBeInTheDocument();
    expect(document.body.textContent).not.toContain(e["energy.week.how.mean"]);
  });

  it("a block under 5 days between two full ones: its dots, no line and no number there; the screen reader hears 'too few days' for it", async () => {
    server(() => withSeries([series("BODY", 30, [66, null, 43]), series("FEELING", 0), series("MIND", 0), series("LOWEST", 0)]));
    await mount();
    expect(qa(".ew-mean")).toHaveLength(2);
    expect(qa(".ew-avg b").map((x) => x.textContent)).toEqual(["66", "", "43"]);
    expect(qa(".ew-pic circle")).toHaveLength(30);
    const alt = q(".ew-pic .ew-sr")!.textContent!;
    expect(alt).toContain("Average of 4 weeks.");
    expect(alt).toMatch(/From \d+ \w+: 66\. From \d+ \w+: too few days\. From \d+ \w+: 43\./);
    expect(screen.getByText(`${e["energy.week.how"]} ${e["energy.week.how.mean"]}`)).toBeInTheDocument();
  });

  it("'a difference of 10 or 15 says little' stands only when an answer has two or three averages", async () => {
    server(() => withSeries([series("BODY", 30, [66, null, null]), series("FEELING", 30, [null, 50, null]), series("MIND", 0), series("LOWEST", 30, [30, 31, 32])]));
    await mount();
    expect(document.body.textContent).not.toContain(e["energy.week.small"]);
    cleanup();
    server(() => withSeries([series("BODY", 30, [66, 55, null]), series("FEELING", 0), series("MIND", 0), series("LOWEST", 0)]));
    await mount();
    expect(screen.getByText(e["energy.week.small"])).toBeInTheDocument();
  });

  it("one half of the twelve weeks missing: the other half with its heading", async () => {
    server(() => bodyOf("no-garmin"));
    await mount();
    const weeks = q(".ew-weeks")!;
    expect(h3(e["energy.week.own"], weeks)).toHaveLength(1);
    expect(h3(e["energy.week.measured"], weeks)).toHaveLength(0);
    cleanup();
    server(() => withSeries([series("BODY", 0), series("FEELING", 0), series("MIND", 0), series("LOWEST", 20, [30, 30, 30])]));
    await mount();
    expect(h3(e["energy.week.measured"], q(".ew-weeks")!)).toHaveLength(1);
    expect(h3(e["energy.week.own"], q(".ew-weeks")!)).toHaveLength(0);
    expect(q(".ew-pic")).toHaveAttribute("data-measured");
  });

  it("the measured picture has the name of the lowest energy, and no limit in it", async () => {
    server(() => withSeries([series("BODY", 0), series("FEELING", 0), series("MIND", 0), series("LOWEST", 20, [30, 30, 30])]));
    await mount();
    expect(q(".ew-pic h4")?.textContent).toBe(e["energy.measured.label.LOWEST"]);
    expect(q(".ew-pic .ew-plot")!.querySelectorAll("line:not(.ew-mean)")).toHaveLength(4); // top, base and the two dividers of the blocks
  });

  it("seven full days with eight activities: the list grows, nothing is left out or folded away", async () => {
    const body = FIRST();
    const many = Array.from({ length: 8 }, (_, i) => ({ category: "VISIT", ownCategory: null, at: `2026-12-12T${String(8 + i).padStart(2, "0")}:00:00Z`, minutes: 30 }));
    body.days = body.days.map((d: Body) => ({ ...d, moments: many }));
    server(() => body);
    await mount();
    expect(qa(".ew-did")).toHaveLength(7);
    expect(qa(".ew-did li")).toHaveLength(56);
    expect(qa("details[open]")).toHaveLength(0);
  });

  it("the steps row is not there when `earlier` and `later` are both null", async () => {
    const body = FIRST();
    body.earlier = null;
    server(() => body);
    await mount();
    expect(q(".ew-steps")).toBeNull();
  });

  it("a day of 25 hours places its dot and its line inside its own column, and every column has the same width (seven names, seven dots at 360)", async () => {
    const w = bodyOf("clock");
    server(() => w);
    await mount();
    expect(qa(".ew-names > span")).toHaveLength(7);
    const k = w.days.findIndex((d: Body) => Date.parse(d.end) - Date.parse(d.start) === 25 * 3_600_000);
    // the exact place of a point: its minutes since the day's own midnight over the day's own length (25 hours here)
    const exact = (d: Body, at: string) => (Date.parse(at) - Date.parse(d.start)) / (Date.parse(d.end) - Date.parse(d.start));
    const dots = qa(".ew-dot");
    const dotDays = w.days.map((d: Body, i: number) => (d.lowest ? i : -1)).filter((i: number) => i >= 0);
    dots.forEach((dot, i) => {
      const d = w.days[dotDays[i]];
      expect(parseFloat(dot.style.left)).toBeCloseTo(((dotDays[i] + exact(d, d.lowest.at)) / 7) * 100, 2);
    });
    // the dot of the 25-hour day (its lowest is at 24.5 of 25 hours) stands at 0.98 of its column, not on the edge
    expect(exact(w.days[k], w.days[k].lowest.at)).toBeCloseTo(0.98, 5);
    expect(parseFloat(dots[0].style.left)).toBeCloseTo((0.98 / 7) * 100, 2);
    // the line has a point where that day's last point is (at 24.5 of 25 hours), and none beyond the column
    const xs = qa(".ew-line").flatMap((p) => [...p.getAttribute("d")!.matchAll(/[ML]([\d.]+),/g)].map((m) => parseFloat(m[1]) / 100));
    const last = w.days[k].curve.points[w.days[k].curve.points.length - 1];
    expect(xs.some((v) => Math.abs(v - (k + exact(w.days[k], last.at))) < 0.0005)).toBe(true);
    expect(xs.filter((v) => v > k + 0.98 - 0.0005 && v < k + 1).every((v) => Math.abs(v - (k + 0.98)) < 0.0005)).toBe(true);
  });
});

describe("the chart", () => {
  /** jsdom has no layout: the offsets of the numbers are worked out from their style, in a chart 700 px wide and numbers 40 px wide. */
  function layout() {
    const num = (el: HTMLElement) => el.classList.contains("ew-num") || el.classList.contains("ew-plate");
    Object.defineProperty(HTMLElement.prototype, "offsetWidth", { configurable: true, get() { return num(this) ? 40 : this.dataset.foot !== undefined ? 10 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "offsetHeight", { configurable: true, get() { return num(this) ? 20 : this.dataset.foot !== undefined ? 12 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "offsetLeft", { configurable: true, get() { return this.style.left ? (parseFloat(this.style.left) / 100) * 700 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "offsetTop", { configurable: true, get() { return this.style.top ? (parseFloat(this.style.top) / 100) * 240 + 8 : this.dataset.foot !== undefined ? 245 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get() { return 700; } });
  }
  afterEach(() => {
    for (const p of ["offsetWidth", "offsetHeight", "offsetLeft", "offsetTop", "clientWidth"]) delete (HTMLElement.prototype as unknown as Record<string, unknown>)[p];
  });
  const hour = (date: string, h: number, m = 0) => `${date}T${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:00Z`;
  /** A week of days at 24 hours from 00:00Z whose lowest sit where the test says: [hour, minute, level] per day. */
  const lows = (spots: [number, number, number][]): Body => {
    const body = FIRST();
    body.days = body.days.map((d: Body, k: number) => {
      const [h, m, level] = spots[k];
      const at = hour(d.date, h, m);
      return { ...d, start: hour(d.date, 0), end: hour(`2026-12-${String(10 + k).padStart(2, "0")}`, 0), measured: "FULL", lowest: { level, at }, curve: { source: "GARMIN", firstOwnAt: null, points: [{ at, level }] } };
    });
    return body;
  };
  const shiftOf = (el: HTMLElement) => {
    const m = /calc\(-50% ([+-]) ([\d.]+)px\)/.exec(el.style.transform);
    return m ? (m[1] === "-" ? -1 : 1) * parseFloat(m[2]) : 0;
  };

  it("two numbers that would touch move apart sideways until 4 px are between them; the dots stay where they are", async () => {
    layout();
    // day 1 at 23:45 (x = 100 + 99) and day 2 at 08:00 (x = 200 + 33): 34 px apart, numbers 40 px wide
    const spots: [number, number, number][] = [[12, 0, 50], [23, 45, 22], [8, 0, 24], [12, 0, 60], [12, 0, 60], [12, 0, 60], [12, 0, 60]];
    server(() => lows(spots));
    await mount();
    const nums = qa(".ew-num");
    const left = (el: HTMLElement) => parseFloat(el.style.left) * 7 - shiftOf(el) * 0; // % of 700 px = px
    const a = left(nums[1]) - 20 + shiftOf(nums[1]);
    const c = left(nums[2]) - 20 + shiftOf(nums[2]);
    expect(c - (a + 40)).toBeGreaterThanOrEqual(4 - 0.01);
    expect(shiftOf(nums[1])).toBeLessThan(0);
    expect(shiftOf(nums[2])).toBeGreaterThan(0);
    // the plate under a number moves with it, the dot does not
    expect(shiftOf(qa(".ew-plate")[1])).toBe(shiftOf(nums[1]));
    qa(".ew-dot").forEach((d) => expect(d.style.transform).toBe(""));
  });

  it("a number at the edge stays inside the chart: it moves inward", async () => {
    layout();
    const spots: [number, number, number][] = [[0, 10, 40], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50], [23, 50, 40]];
    server(() => lows(spots));
    await mount();
    const nums = qa(".ew-num");
    expect(shiftOf(nums[0])).toBeGreaterThan(0);
    expect(parseFloat(nums[0].style.left) * 7 - 20 + shiftOf(nums[0])).toBeGreaterThanOrEqual(-0.01);
    expect(shiftOf(nums[6])).toBeLessThan(0);
    expect(parseFloat(nums[6].style.left) * 7 + 20 + shiftOf(nums[6])).toBeLessThanOrEqual(700 + 0.01);
  });

  it("a lowest of 0 and of 100 stand on the base line and on the top line; the 0 of the scale gives way to a number that stands on it", async () => {
    layout();
    const spots: [number, number, number][] = [[0, 20, 0], [12, 0, 100], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50]];
    server(() => lows(spots));
    await mount();
    const nums = qa(".ew-num");
    expect(nums[0].style.top).toBe("100%");
    expect(nums[1].style.top).toBe("0%");
    expect(nums.map((n) => n.textContent).slice(0, 2)).toEqual(["0", "100"]);
    expect(q("[data-foot]")).toHaveStyle({ visibility: "hidden" });
    expect(q("[data-top]")).not.toHaveStyle({ visibility: "hidden" });
  });

  it("a 0 that no number touches stays", async () => {
    layout();
    const spots: [number, number, number][] = [[12, 0, 50], [12, 0, 60], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50], [12, 0, 50]];
    server(() => lows(spots));
    await mount();
    expect(q("[data-foot]")).not.toHaveStyle({ visibility: "hidden" });
  });

  it("two numbers at different heights are not pushed apart, whatever their places", async () => {
    layout();
    const spots: [number, number, number][] = [[12, 0, 80], [12, 0, 20], [12, 0, 80], [12, 0, 20], [12, 0, 80], [12, 0, 20], [12, 0, 80]];
    server(() => lows(spots));
    await mount();
    qa(".ew-num").forEach((n) => expect(shiftOf(n)).toBe(0));
  });

  it("the limit is the dashed line at the limit's level through all seven days, and the key names it with its number", async () => {
    server(() => FIRST());
    await mount();
    expect(q(".ew-lim")?.getAttribute("d")).toBe("M0,75H700");
    expect(plain(q(".ew-key")?.textContent)).toContain("Your limit for energy: 25");
  });

  it("the scale is always 0 to 100: a week that stays low is drawn low, not stretched", async () => {
    const body = lowsFlat();
    server(() => body);
    await mount();
    expect(qa(".ew-scale").map((s) => s.textContent)).toEqual(["100", "0"]);
    expect(q(".ew-line")!.getAttribute("d")).toContain(",80.00"); // level 20 sits at y = 80 of 100
    function lowsFlat(): Body {
      return lows([[12, 0, 20], [12, 0, 20], [12, 0, 20], [12, 0, 20], [12, 0, 20], [12, 0, 20], [12, 0, 20]]);
    }
  });

  it("a limit other than 25 moves the dashed line and the words", async () => {
    server(() => page({ threshold: 40 }));
    await mount();
    expect(q(".ew-lim")?.getAttribute("d")).toBe("M0,60H700");
    expect(plain(q(".ew-key")?.textContent)).toContain("Your limit for energy: 40");
  });

  it("what the screen reader hears is one sentence per day, and the drawing is hidden from it; the key and the limit are read as text", async () => {
    const w = FIRST();
    server(() => w);
    await mount();
    const said = qa(".ew-said li").map((l) => l.textContent!.replace(/\s/g, " "));
    expect(said).toHaveLength(7);
    const d0 = w.days[0];
    expect(said[0]).toBe(`Wednesday: lowest point ${d0.lowest.level}, around ${clock(d0.lowest.at)}.`);
    expect(said[2]).toBe("Friday: not measured.");
    expect(q(".ew-chart")!.closest("[aria-hidden]")).toBe(q(".ew-chart"));
    expect(q(".ew-key")!.closest("[aria-hidden]")).toBeNull();
    // no stop on the web: nothing in the drawing can take the focus
    expect(q(".ew-chart")!.querySelectorAll("a, button, [tabindex], input")).toHaveLength(0);
  });

  it("what was filled in is heard per day: the time, the name and how long; each score with its name; the answer with its name", async () => {
    const body = FIRST();
    body.days[0] = { ...body.days[0], moments: [{ category: "GROCERIES", ownCategory: null, at: "2026-12-09T09:30:00Z", minutes: 45 }, { category: null, ownCategory: 3, at: "2026-12-09T13:00:00Z", minutes: null }], scores: { BODY: 42, FEELING: null, MIND: 50 }, overLimit: false };
    body.ownCategories = [{ id: 3, name: "Wandelen", icon: "WALK", archived: true }];
    server(() => body);
    await mount();
    const day = qa(".ew-day")[0];
    expect(day.querySelector("h4")?.textContent).toBe("Wednesday 9 December");
    expect([...day.querySelectorAll(".ew-did li")].map((l) => l.textContent)).toEqual(["10:30Groceries45 min", "14:00Wandelen"]);
    expect([...day.querySelectorAll(".ew-scores > span")].map((s) => s.textContent)).toEqual(["Body 42", "", "Mind 50"]);
    expect(day.querySelector(".ew-over")?.textContent).toBe("Over your limit: no");
    // each cell carries its own name, so the row names on the left are hidden
    expect(q(".ew-labs")).toHaveAttribute("aria-hidden", "true");
    expect(day.querySelectorAll(".ew-lb").length).toBe(3);
  });

  it("a small picture is heard as its name and its sentence; the drawing, the numbers and the dates are hidden", async () => {
    server(() => FIRST());
    await mount();
    const pic = q(".ew-pic")!;
    expect(pic.querySelector("h4")?.textContent).toBe(b["battery.name.BODY"]);
    expect(pic.querySelector(".ew-sr")?.textContent).toMatch(/^Average of 4 weeks\. From \d+ \w+: /);
    expect(pic.querySelector(".ew-frame")).toHaveAttribute("aria-hidden", "true");
  });
});

describe("the steps and the reads (design 9)", () => {
  it("opening the page reads without `end`: always the newest seven days, nothing in the address", async () => {
    const push = vi.spyOn(history, "pushState");
    const api = server(() => FIRST());
    await mount();
    expect(api.calls).toEqual([null]);
    expect(push).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(document.body); // the page opens with no move of the focus
    expect(screen.getByRole("link", { name: /Energy/ })).toHaveAttribute("href", "/energie"); // back is Energie, never the step before
  });

  it("the buttons are in the order period, Eerder, Later, buttons that do not disable themselves", async () => {
    server(() => OLDER());
    await mount();
    const order = qa("#ew-period, [data-step='earlier'], [data-step='later']");
    expect(order.map((n) => n.id || n.dataset.step)).toEqual(["ew-period", "earlier", "later"]);
    expect(button("earlier")).toHaveAttribute("type", "button");
    expect(button("earlier").textContent).toBe(e["energy.week.earlier"]);
    expect(button("later").textContent).toBe(e["energy.week.later"]);
    expect(q("#ew-period")).toHaveAttribute("tabindex", "-1");
  });

  it("a step asks with the date that was offered; the old page stays whole until it lands, the tapped button is aria-disabled and not disabled; then period, both parts and the buttons change together", async () => {
    const g = gate();
    const api = server((end) => (end === null ? FIRST() : g.promise));
    await mount();
    const before = q(".ew-days")!.innerHTML;
    button("earlier").focus();
    fireEvent.click(button("earlier"));
    expect(api.calls).toEqual([null, "2026-12-08"]);
    expect(period()).toBe("9 to 15 December");
    expect(q(".ew-days")!.innerHTML).toBe(before);
    expect(button("earlier")).toHaveAttribute("aria-disabled", "true");
    expect(button("earlier")).not.toBeDisabled();
    await act(async () => g.release(OLDER()));
    expect(period()).toBe("2 to 8 December");
    expect(button("later")).toBeInTheDocument();
    expect(button("earlier")).not.toHaveAttribute("aria-disabled");
  });

  it("a second tap while it is under way sends nothing, on the same button and on the other", async () => {
    const g = gate();
    const api = server((end) => (end === null ? OLDER() : g.promise));
    await mount();
    fireEvent.click(button("earlier"));
    fireEvent.click(button("earlier"));
    fireEvent.click(button("later"));
    expect(api.calls).toEqual([null, "2026-12-01"]);
    await act(async () => g.release(OLDEST()));
    expect(api.calls).toHaveLength(2);
  });

  it("focus stays on the button that was tapped, and the new period is said once, politely", async () => {
    server((end) => (end === null ? OLDER() : page({ from: "2026-11-25", to: "2026-12-01", earlier: "2026-11-24", later: "2026-12-08" })));
    await mount();
    expect(q('[role="status"]')).toHaveAttribute("aria-live", "polite");
    button("earlier").focus();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("25 November to 1 December"));
    await waitFor(() => expect(live()).toBe("25 November to 1 December"));
    expect(button("earlier")).toHaveFocus();
  });

  it("when the tapped button is gone after the step, the period takes the focus and says itself, not also as a message", async () => {
    server((end) => (end === null ? OLDER() : FIRST()));
    await mount();
    button("later").focus();
    fireEvent.click(button("later"));
    await waitFor(() => expect(period()).toBe("9 to 15 December"));
    expect(button("later")).toBeNull();
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    expect(live()).toBe("");
  });

  it("'Eerder' at the end of the twelve steps goes the same way: the period takes the focus and says itself, not also as a message", async () => {
    server((end) => (end === null ? OLDER() : OLDEST()));
    await mount();
    button("earlier").focus();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("25 November to 1 December"));
    // OLDEST has no `earlier`: one more step is not offered
    expect(button("earlier")).toBeNull();
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    expect(live()).toBe("");
  });

  it("'Later' appears after a step back: the focus does not move", async () => {
    server((end) => (end === null ? FIRST() : OLDER()));
    await mount();
    expect(button("later")).toBeNull();
    button("earlier").focus();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(button("later")).not.toBeNull());
    await act(async () => undefined);
    expect(button("earlier")).toHaveFocus();
  });

  it("a 400 whose first-page read then fails: 'Opnieuw' asks for the first page again, without `end`, and the period takes the focus when it lands", async () => {
    let n = 0;
    const api = server((end) => {
      n++;
      if (n === 1) return OLDER();
      if (end === "2026-12-01") return json({ code: "INVALID_PARAMETER" }, 400);
      return n === 3 ? new TypeError("network") : FIRST();
    });
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(button("retry")).not.toBeNull());
    expect(api.calls).toEqual([null, "2026-12-01", null]);
    expect(period()).toBe("2 to 8 December");
    button("retry").focus();
    fireEvent.click(button("retry"));
    await waitFor(() => expect(period()).toBe("9 to 15 December"));
    expect(api.calls).toEqual([null, "2026-12-01", null, null]);
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    expect(button("retry")).toBeNull();
  });

  it("a second failure is a new alert, so it is heard again, with the focus still on the button: under the steps and on the error page", async () => {
    server((end) => (end === null ? OLDER() : new TypeError("network")));
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(screen.getByRole("alert")).toBeInTheDocument());
    const first = screen.getByRole("alert");
    button("retry").focus();
    fireEvent.click(button("retry"));
    await waitFor(() => expect(screen.getByRole("alert")).not.toBe(first));
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]);
    expect(button("retry")).toHaveFocus();
    cleanup();
    server(() => json({ code: "X" }, 500));
    await mount();
    const one = screen.getByRole("alert");
    button("retry").focus();
    fireEvent.click(button("retry"));
    await waitFor(() => expect(screen.getByRole("alert")).not.toBe(one));
    expect(button("retry")).toHaveFocus();
  });

  it("a step that fails: the old page stays, one line (an alert) and 'Opnieuw' under the steps; the focus stays on the button", async () => {
    let fail = true;
    const api = server((end) => (end === null ? OLDER() : fail ? json({ code: "X" }, 500) : OLDEST()));
    await mount();
    button("earlier").focus();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]));
    expect(period()).toBe("2 to 8 December");
    expect(button("earlier")).toHaveFocus();
    expect(button("retry")).toBeInTheDocument();
    // the same button again asks once more, with the same date
    fail = false;
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("25 November to 1 December"));
    expect(api.calls).toEqual([null, "2026-12-01", "2026-12-01"]);
    expect(screen.queryByRole("alert")).toBeNull(); // the line goes when a read lands
  });

  it("'Opnieuw' after a step asks once more; when it lands the period takes the focus and the line is gone", async () => {
    let fail = true;
    const api = server((end) => (end === null ? OLDER() : fail ? new TypeError("network") : OLDEST()));
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(button("retry")).not.toBeNull());
    fail = false;
    button("retry").focus();
    fireEvent.click(button("retry"));
    await waitFor(() => expect(period()).toBe("25 November to 1 December"));
    expect(api.calls).toEqual([null, "2026-12-01", "2026-12-01"]);
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    expect(button("retry")).toBeNull();
    expect(live()).toBe("");
  });

  it("a step that answers 400 reads the first page, without `end`", async () => {
    const api = server((end, n) => (n === 0 ? OLDER() : end === "2026-12-01" ? json({ code: "INVALID_PARAMETER" }, 400) : FIRST()));
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("9 to 15 December"));
    expect(api.calls).toEqual([null, "2026-12-01", null]);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("'Wat is dit?' stays open over a step, and stays closed over one", async () => {
    server((end) => (end === null ? FIRST() : end === "2026-12-08" ? OLDER() : OLDEST()));
    await mount();
    const details = () => q(".ed-explain") as HTMLDetailsElement;
    expect(details().open).toBe(false);
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("2 to 8 December"));
    expect(details().open).toBe(false);
    details().open = true;
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(period()).toBe("25 November to 1 December"));
    expect(details().open).toBe(true);
  });

  /** The tab goes away and comes back. */
  const comeBack = () => {
    Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });
    document.dispatchEvent(new Event("visibilitychange"));
  };
  afterEach(() => {
    delete (document as unknown as Record<string, unknown>).visibilityState;
  });

  it("back on the first page: the same read without `end`, quiet; it can so move to a new yesterday", async () => {
    const moved = page({ from: "2026-12-10", to: "2026-12-16", earlier: "2026-12-09", later: null });
    const api = server((_, n) => (n === 0 ? FIRST() : moved));
    await mount();
    comeBack();
    await waitFor(() => expect(period()).toBe("10 to 16 December"));
    expect(api.calls).toEqual([null, null]);
    expect(live()).toBe("");
    expect(document.activeElement).toBe(document.body);
  });

  it("back on an older page: the same page again with `end` of its last day; it stays where it is", async () => {
    const api = server((_, n) => (n === 0 ? OLDER() : OLDER()));
    await mount();
    comeBack();
    await waitFor(() => expect(api.calls).toHaveLength(2));
    expect(api.calls[1]).toBe("2026-12-08");
    expect(period()).toBe("2 to 8 December");
  });

  it("a read on return that fails changes nothing; no second read while one is open", async () => {
    const g = gate();
    const api = server((_, n) => (n === 0 ? FIRST() : g.promise));
    await mount();
    comeBack();
    comeBack();
    expect(api.calls).toHaveLength(2);
    await act(async () => g.release(new TypeError("network")));
    expect(period()).toBe("9 to 15 December");
    expect(screen.queryByRole("alert")).toBeNull();
    expect(q(".ew-days")).not.toBeNull();
  });

  it("a read on return does not move the focus; when the button that has it is gone the period takes it", async () => {
    const api = server((_, n) => (n === 0 ? OLDER() : page({ from: "2026-12-02", to: "2026-12-08", earlier: "2026-12-01", later: null })));
    await mount();
    button("earlier").focus();
    comeBack();
    await waitFor(() => expect(api.calls).toHaveLength(2));
    await act(async () => undefined);
    expect(button("earlier")).toHaveFocus();
    expect(live()).toBe("");
    cleanup();
    server((_, n) => (n === 0 ? OLDER() : page({ from: "2026-12-02", to: "2026-12-08", earlier: "2026-12-01", later: null })));
    await mount();
    button("later").focus();
    comeBack();
    // the focus call of a read on return never scrolls the page; the one after a tap may
    const focus = vi.spyOn(HTMLElement.prototype, "focus");
    await waitFor(() => expect(button("later")).toBeNull());
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    const onPeriod = focus.mock.contexts.findIndex((i) => (i as HTMLElement).id === "ew-period");
    expect(onPeriod).toBeGreaterThanOrEqual(0);
    expect(focus.mock.calls[onPeriod][0]).toEqual({ preventScroll: true });
  });

  it("after a tap the period is focused without `preventScroll` (a person's own tap may scroll)", async () => {
    server((end) => (end === null ? OLDER() : FIRST()));
    await mount();
    const focus = vi.spyOn(HTMLElement.prototype, "focus");
    button("later").focus();
    fireEvent.click(button("later"));
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    const at = focus.mock.contexts.findIndex((i) => (i as HTMLElement).id === "ew-period");
    expect(focus.mock.calls[at][0]).toEqual({ preventScroll: false });
  });

  it("the focus is on 'Wat is dit?' and the answer has nothing in the seven days: that element goes, so the period takes the focus", async () => {
    server((end) => (end === null ? FIRST() : bodyOf("quiet")));
    await mount();
    const summary = q(".ed-explain summary") as HTMLElement;
    fireEvent.click(button("earlier"));
    summary.focus();
    await waitFor(() => expect(q(".ed-explain")).toBeNull());
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
  });

  it("a browser that does not focus a button on a tap (Safari): the tapped button is gone, so the period takes the focus; another element that is still there keeps it", async () => {
    server((end) => (end === null ? OLDER() : FIRST()));
    await mount();
    expect(document.activeElement).toBe(document.body);
    fireEvent.click(button("later"));
    await waitFor(() => expect(q("#ew-period")).toHaveFocus());
    expect(live()).toBe("");
    cleanup();
    server((end) => (end === null ? OLDER() : FIRST()));
    await mount();
    const print = screen.getByRole("button", { name: e["energy.week.print"] });
    fireEvent.click(button("later"));
    print.focus();
    await waitFor(() => expect(period()).toBe("9 to 15 December"));
    expect(print).toHaveFocus();
    await waitFor(() => expect(live()).toBe("9 to 15 December"));
  });

  it("a read on return while a step is under way is not sent", async () => {
    const g = gate();
    const api = server((end) => (end === null ? OLDER() : g.promise));
    await mount();
    fireEvent.click(button("earlier"));
    comeBack();
    expect(api.calls).toEqual([null, "2026-12-01"]);
    await act(async () => g.release(OLDEST()));
  });

  it("a read on return that is open when a step is tapped never replaces the step: an older answer that lands late is dropped", async () => {
    const back = gate();
    const step = gate();
    const api = server((end, n) => (n === 0 ? OLDER() : end === "2026-12-01" ? step.promise : back.promise));
    await mount();
    comeBack(); // read 1: the page that stands there, with end = 2026-12-08, still open
    fireEvent.click(button("earlier")); // read 2: the step, newer
    expect(api.calls).toEqual([null, "2026-12-08", "2026-12-01"]);
    await act(async () => step.release(OLDEST()));
    expect(period()).toBe("25 November to 1 December");
    await act(async () => back.release(page({ from: "2026-12-02", to: "2026-12-08", earlier: "2026-12-01", later: "2026-12-15" })));
    expect(period()).toBe("25 November to 1 December");
    // and when the older one lands before the step does, it does not take the place of the page either
  });

  it("an older read on return that lands before a newer step does not change the page under the step", async () => {
    const back = gate();
    const step = gate();
    server((end, n) => (n === 0 ? OLDER() : end === "2026-12-01" ? step.promise : back.promise));
    await mount();
    comeBack();
    fireEvent.click(button("earlier"));
    await act(async () => back.release(FIRST()));
    expect(period()).toBe("2 to 8 December"); // not the first page: the step is the newer one
    await act(async () => step.release(OLDEST()));
    expect(period()).toBe("25 November to 1 December");
  });

  it("midnight passes: the page sets no timer of its own on open (no poll, no clock), so nothing is read and nothing moves under the reader", async () => {
    // (the test library's own waits are 50 ms to 1 s; a page timer that could cross midnight is minutes long)
    const every = vi.spyOn(window, "setInterval");
    const once = vi.spyOn(window, "setTimeout");
    const api = server(() => FIRST());
    await mount();
    expect([...every.mock.calls, ...once.mock.calls].filter((c) => Number(c[1]) >= 30_000)).toEqual([]);
    expect(api.calls).toEqual([null]);
    expect(period()).toBe("9 to 15 December");
  });

  /** The tab is hidden while an answer lands: the page is not on show, so nothing moves; and nothing is kept for when it is on show again. */
  const hide = () => Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "hidden" });

  it("the answer of a tap lands while the tab is hidden: no focus then, and none kept for when it is back", async () => {
    const g = gate();
    server((end) => (end === null ? OLDER() : g.promise));
    await mount();
    button("later").focus();
    fireEvent.click(button("later"));
    hide();
    await act(async () => g.release(FIRST()));
    expect(period()).toBe("9 to 15 December");
    expect(button("later")).toBeNull();
    expect(document.activeElement).toBe(document.body);
    comeBack(); // the read on return (the first page again) is quiet: the focus stays where it is
    await act(async () => undefined);
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(3));
    expect(document.activeElement).toBe(document.body);
  });

  it("'Opnieuw' of the error page answers while the tab is hidden: the title does not take the focus", async () => {
    let phase = 0;
    const g = gate();
    server(() => (phase === 0 ? json({ code: "X" }, 500) : g.promise));
    await mount();
    phase = 1;
    button("retry").focus();
    fireEvent.click(button("retry"));
    hide();
    await act(async () => g.release(FIRST()));
    expect(q(".ew-days")).not.toBeNull();
    expect(screen.getByRole("heading", { level: 1 })).not.toHaveFocus();
    expect(document.activeElement).toBe(document.body);
  });

  it("the agreements are gone when a step answers: the page that asks for them takes the place; the same on return", async () => {
    server((end) => (end === null ? OLDER() : bodyOf("consent-missing")));
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument());
    expect(q(".ew-days")).toBeNull();
    cleanup();
    server((_, n) => (n === 0 ? OLDER() : bodyOf("consent-missing")));
    await mount();
    comeBack();
    await waitFor(() => expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument());
  });

  it("a step answers 404 (the server was swapped for an older one): the old page stays, with the error line and 'Opnieuw'", async () => {
    server((end) => (end === null ? OLDER() : json({ code: "NOT_FOUND" }, 404)));
    await mount();
    fireEvent.click(button("earlier"));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]));
    expect(period()).toBe("2 to 8 December");
    expect(button("retry")).toBeInTheDocument();
  });

  it("'Opnieuw' on the error page: when it lands the title takes the focus; failing again it stays on the button and the error is there again; a second tap while it is under way sends nothing", async () => {
    const g = gate();
    let phase = 0;
    const api = server(() => (phase === 0 ? json({ code: "X" }, 500) : phase === 1 ? g.promise : FIRST()));
    await mount();
    phase = 1;
    button("retry").focus();
    fireEvent.click(button("retry"));
    fireEvent.click(button("retry"));
    expect(api.calls).toHaveLength(2);
    expect(button("retry")).toHaveAttribute("aria-disabled", "true");
    await act(async () => g.release(json({ code: "X" }, 500)));
    expect(button("retry")).toHaveFocus();
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.error"]);
    phase = 2;
    fireEvent.click(button("retry"));
    await waitFor(() => expect(q(".ew-days")).not.toBeNull());
    await waitFor(() => expect(screen.getByRole("heading", { level: 1 })).toHaveFocus());
    expect(api.calls).toHaveLength(3);
  });

  it("nothing on the page can be changed or tapped open but 'Wat is dit?': no write is sent", async () => {
    const api = server(() => FIRST());
    await mount();
    const fetchMock = fetch as unknown as ReturnType<typeof vi.fn>;
    expect(fetchMock.mock.calls.every((c) => (c[1]?.method ?? "GET") === "GET")).toBe(true);
    const inside = qa(".ew-days button, .ew-days a, .ew-weeks button, .ew-weeks a");
    expect(inside).toHaveLength(0);
    expect(api.calls).toHaveLength(1);
  });
});

describe("the paper (design 4)", () => {
  it("'Afdrukken' prints, keeps the focus, and is the last thing on the page with its note under it", async () => {
    server(() => FIRST());
    await mount();
    const print = screen.getByRole("button", { name: e["energy.week.print"] });
    print.focus();
    fireEvent.click(print);
    expect(window.print).toHaveBeenCalledTimes(1);
    expect(print).toHaveFocus();
    const main = q("main")!;
    expect(main.lastElementChild).toBe(print.closest(".ew-print"));
    expect(print.nextElementSibling?.textContent).toBe(e["energy.week.print.note"]);
  });

  it("the button is not there in the web app opened from the home screen", async () => {
    vi.stubGlobal("matchMedia", (query: string) => ({ matches: query.includes("standalone"), media: query, addEventListener: () => undefined, removeEventListener: () => undefined }));
    server(() => FIRST());
    await mount();
    expect(screen.queryByRole("button", { name: e["energy.week.print"] })).toBeNull();
    expect(screen.queryByText(e["energy.week.print.note"])).toBeNull();
  });

  it("the sheet says what it shows, without a name: the title, the period with its year and the lines for somebody who does not know the app", async () => {
    server(() => FIRST());
    await mount();
    const paper = q(".ew-paper")!;
    expect(paper.querySelector(".ew-paper-title")?.textContent).toBe("Energy 9 to 15 December 2026");
    const lines = [...paper.querySelectorAll("p")].map((p) => p.textContent);
    expect(lines).toEqual([`${e["energy.week.paper.energy"]} ${e["energy.week.paper.scores"]} ${e["energy.week.paper.scale"]}`, `${e["energy.week.paper.over"]} ${e["energy.week.paper.apart"]}`]);
    // the sheet's text is made of exactly these words and values: no name, nothing else
    expect(paper.textContent).toBe(`${e["energy.title"]} 9 to 15 December 2026${lines[0]}${lines[1]}`);
  });

  it("a paper that is a larger browser font: the sheet has its own root size, so its rem (and the wide form from 40rem) are the paper's", async () => {
    server(() => FIRST());
    await mount();
    const css = [...document.querySelectorAll('style[media="print"]')].map((s) => s.textContent).join("");
    expect(css).toMatch(/html\s*\{\s*font-size:\s*16px\s*!important/);
  });

  it("two 'beforeprint' with no 'afterprint' between them still bring 'Grote letters' back", async () => {
    document.documentElement.setAttribute("data-display", "large");
    server(() => FIRST());
    await mount();
    window.dispatchEvent(new Event("beforeprint"));
    window.dispatchEvent(new Event("beforeprint"));
    window.dispatchEvent(new Event("afterprint"));
    expect(document.documentElement).toHaveAttribute("data-display", "large");
    document.documentElement.removeAttribute("data-display");
  });

  it("a day of a kind this client does not know: its line and its lowest are drawn, nothing is said of the day (no 'not measured', no 'partly')", async () => {
    const body = FIRST();
    body.days[2] = { ...body.days[2], measured: "SOMETHING_NEW" };
    server(() => body);
    await mount();
    const names = qa(".ew-names small");
    expect(names[2].textContent).toBe("");
    expect(qa(".ew-gap").map((g) => g.textContent).join("")).not.toContain("Friday");
    // the other days still say what they say; the sentence for this day is its name only, or its lowest when it has one
    expect(qa(".ew-said li")[2].textContent).toBe("Friday");
    expect(qa(".ew-dot")).toHaveLength(FIRST().days.filter((d: Body) => d.lowest).length);
  });

  it("the page's own print rules exist only while it is on show: @page margin 0 (so the browser prints no address), black on white, the menu gone", async () => {
    server(() => FIRST());
    const view = await mount();
    const css = [...document.querySelectorAll('style[media="print"]')].map((s) => s.textContent).join("");
    expect(css).toMatch(/@page\s*\{[^}]*size:\s*A4 portrait;[^}]*margin:\s*0;/);
    expect(css).toMatch(/--bg:\s*rgb\(255 255 255\)/);
    expect(css).toMatch(/--ink:\s*rgb\(0 0 0\)/);
    expect(css).toMatch(/\.ui-nav[^{]*\{[^}]*display:\s*none/);
    expect(css).toMatch(/padding:\s*11mm 14mm 10mm/);
    view.unmount();
    expect(document.querySelectorAll('style[media="print"]')).toHaveLength(0);
  });

  it("'Grote letters' steps aside while the browser makes the sheet, and comes back after it", async () => {
    document.documentElement.setAttribute("data-display", "large");
    server(() => FIRST());
    await mount();
    window.dispatchEvent(new Event("beforeprint"));
    expect(document.documentElement).not.toHaveAttribute("data-display");
    window.dispatchEvent(new Event("afterprint"));
    expect(document.documentElement).toHaveAttribute("data-display", "large");
    document.documentElement.removeAttribute("data-display");
    // and a screen that never had it gets none
    window.dispatchEvent(new Event("beforeprint"));
    window.dispatchEvent(new Event("afterprint"));
    expect(document.documentElement).not.toHaveAttribute("data-display");
  });
});

describe("the style sheet (design 6)", () => {
  const css = readFileSync(resolve(__dirname, "../../components/energy/week.css"), "utf8");

  it("wide against phone hangs on the inner width of the panel, not on the window: the panel is a container and the table is a container rule", () => {
    expect(css).toMatch(/\.ew-part\s*\{[^}]*container-type:\s*inline-size/);
    expect(css).toMatch(/@container \(min-width: 40rem\)[^{]*\{[^]*?\.ew-list\s*\{[^}]*display:\s*grid/);
    expect(css).not.toMatch(/@media[^{]*min-width:\s*40rem/);
    expect(css).not.toMatch(/@media[^{]*max-width:\s*39\.99rem/);
    // 17.5 rem: a time no longer fits its column, so the sentences take over (a phone of 320, or 200 % text)
    expect(css).toMatch(/@container \(max-width: 17\.5rem\)/);
    // four pictures beside each other from 60rem, two by two from 40rem
    expect(css).toMatch(/@container \(min-width: 60rem\)[^{]*\{[^]*?repeat\(4, minmax\(0, 1fr\)\)/);
  });

  it("'Grote letters' on a wide page keeps the list of the phone for what was filled in: the table rules are all `:not(large)`", () => {
    const block = css.slice(css.indexOf("@container (min-width: 40rem) {\n  :root:not"));
    const rules = block.slice(0, block.indexOf("/* ---- the twelve weeks")).split("\n").filter((l) => l.includes("{") && !l.startsWith("@container"));
    expect(rules.length).toBeGreaterThan(10);
    for (const r of rules) expect(r.trimStart().startsWith(':root:not([data-display="large"])')).toBe(true);
  });

  it("the plate behind a number is wider than its digits and as tall as they are plus 5 px, never down to the base line; the drop is 8 px (5 on paper)", () => {
    expect(css).toMatch(/\.ew-chart\s*\{\s*--ew-drop:\s*8px;\s*\}/);
    expect(css).toMatch(/\.ew-plate, \.ew-num\s*\{[^}]*margin-top:\s*var\(--ew-drop\)/);
    expect(css).toMatch(/\.ew-plate\s*\{[^}]*padding-inline:\s*6px;[^}]*height:\s*max\(1em, min\(1em \+ 5px, var\(--lv\) \* var\(--ew-h\) \/ 100 - var\(--ew-drop\) - 1px\)\);[^}]*overflow:\s*hidden/);
    expect(css.indexOf(".ew-plate {")).toBeGreaterThan(css.indexOf(".ew-plate, .ew-num {"));
    expect(css.slice(css.indexOf("@media print {"))).toMatch(/\.ew-chart\s*\{\s*--ew-drop:\s*5px;\s*\}/);
  });

  it("the plate knows its level, for the height rule above", async () => {
    server(() => FIRST());
    await mount();
    const levels = FIRST().days.filter((d: Body) => d.lowest).map((d: Body) => d.lowest.level);
    expect(qa(".ew-plate").map((p) => p.style.getPropertyValue("--lv"))).toEqual(levels.map(String));
  });

  it("the sign in the key and its column grow together with the text; on paper the dot stands in the middle of its 12 px column", () => {
    expect(css).toMatch(/\.ew-key > span\s*\{[^}]*grid-template-columns:\s*calc\(34 \* var\(--gl\)\) minmax\(0, 1fr\)/);
    expect(css).toMatch(/\[data-k="dot"\] svg\s*\{\s*margin-left:\s*calc\(6px - 17 \* var\(--gl\)\)/);
  });

  it("on a wide page 'Later' stays clear of the place 'Eerder' had: two equal columns, 'Later' at the start of its own", () => {
    const wide = css.slice(css.indexOf("@media (min-width: 43.75rem) {"), css.indexOf(".ew-part {"));
    expect(wide).toMatch(/\.ew-steps\s*\{\s*grid-template-columns:\s*1fr 1fr;\s*gap:\s*var\(--sp-6\)/);
    expect(wide).toMatch(/\.ew-steps \.ew-later\s*\{\s*justify-self:\s*start/);
  });

  it("on paper a long own name breaks inside its column; the 0 of the scale always stands", () => {
    const print = css.slice(css.indexOf("@media print {"));
    expect(print).not.toMatch(/hyphens:\s*manual/);
    expect(print).not.toMatch(/overflow-wrap:\s*normal/);
    expect(print).toMatch(/\.ew-scale\[data-foot\]\s*\{\s*visibility:\s*visible\s*!important/);
  });

  it("in a part under 17.5rem the time of an activity takes its own line, so the name keeps the width", () => {
    const at = css.indexOf("@container (max-width: 17.5rem) {\n  /* the time takes its own line");
    expect(at).toBeGreaterThan(-1);
    const block = css.slice(at, css.indexOf("\n}\n", at));
    expect(block).toMatch(/\.ew-did li\s*\{\s*grid-template-columns:\s*calc\(20 \* var\(--gl\)\) minmax\(0, 1fr\)/);
    expect(block).toMatch(/\.ew-did \.ew-t\s*\{\s*grid-column:\s*1 \/ -1/);
  });

  it("a long own name breaks at a hyphen first, anywhere only as the last resort", () => {
    expect(css).toMatch(/\.ew-did \.ew-nm\s*\{[^}]*overflow-wrap:\s*anywhere;\s*hyphens:\s*auto/);
  });

  it("a score that was not given leaves no hole on the phone either", () => {
    expect(css).toMatch(/\n\.ew-scores > span:empty\s*\{\s*display:\s*none/);
  });

  it("in the table a score that was not given takes no row of its own, or 'Over je grens' lands in a narrow column beside the day", () => {
    expect(css).toMatch(/\.ew-day \.ew-scores > span:empty\s*\{\s*display:\s*none/);
  });

  it("the dot has no ring (a ring cuts the line), the line is 2 px, the limit is dashed 6 on and 5 off", () => {
    expect(css).toMatch(/\.ew-dot\s*\{[^}]*width:\s*11px;[^}]*height:\s*11px;[^}]*background:\s*var\(--bb\)/);
    expect(css).not.toMatch(/\.ew-dot\s*\{[^}]*(border:|box-shadow|outline)/);
    expect(css).toMatch(/\.ew-line\s*\{[^}]*stroke-width:\s*2/);
    expect(css).toMatch(/\.ew-lim\s*\{[^}]*stroke-dasharray:\s*6 5/);
  });

  it("the rest of the site prints as it did: this sheet's own print block touches only `ew-` classes and has no @page", () => {
    expect(css).not.toContain("@page");
    const print = css.slice(css.indexOf("@media print {"));
    const selectors = [...print.matchAll(/^\s*([^{}\n]+)\{/gm)].map((m) => m[1].trim()).filter((s) => !s.startsWith("@"));
    expect(selectors.length).toBeGreaterThan(20);
    for (const s of selectors) for (const part of s.split(",")) expect(part.trim(), s).toMatch(/^\.ew-/);
  });

  it("the paper has its own sizes: chart 168, small pictures 58, text 10 and 9 pt; the paper's hidden parts are the steps, 'Wat is dit?' and the button", () => {
    const print = css.slice(css.indexOf("@media print {"));
    expect(print).toContain("--ew-h: 168px");
    expect(print).toContain("--ew-ph: 58px");
    expect(print).toMatch(/\.ew-period[^{]*\.ew-print[^{]*\.ed-explain[^{]*\{\s*display:\s*none/);
    expect(print).toContain("break-inside: avoid");
  });
});

describe("the words", () => {
  it("every word of the page is in both dictionaries", () => {
    const keys = Object.keys(e).filter((k) => k.startsWith("energy.week."));
    expect(keys.length).toBeGreaterThan(40);
    const nl = dictionaries.nl.energy.words as Record<string, string>;
    for (const k of keys) expect(nl[k], k).toBeTruthy();
  });
});
