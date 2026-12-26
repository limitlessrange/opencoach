// "Gegeten en verbrand" on Gewicht (design D98 docs/design/v4/burned-eaten.md; ADR 0022 F37): the acceptance lines of section 7
// and the state table of section 4, against the backend's fixture (today Wednesday 2026-12-09, 8 weeks, every case).
import { readFileSync } from "node:fs";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import type { TargetHistory } from "@/lib/api";
import { localToday } from "@/lib/dates";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, plain as plainOf, serve, type Routes } from "../food/fixtures";
import { weightManual } from "../nogarmin/fixtures";
import { profile, weight } from "../week/fixtures";
import { ADR_BURNED, TOOLS_BURNED, aDay, burnedAnswer, endingOn, patchDay, waitingAnswer } from "./burnedFixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

const HISTORY = "GET /api/food/target/history?weeks=8";
const NBSP = String.fromCharCode(0xa0);
const plain = (s: string | null | undefined) => plainOf(s).replaceAll(String.fromCharCode(0x2060), "");

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  delete document.documentElement.dataset.display;
});

/** The clock as the viewer's page sees it (Date only: waits and user events keep running). */
const clock = (isoDay: string) => {
  if (!vi.isFakeTimers()) vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(`${isoDay}T12:00:00`));
};
/** An answer, an error or a function of the call number. */
type Reply = TargetHistory | Response | Error;
const reply = (r: Reply) => (r instanceof Response || r instanceof Error ? r : json(r));
const sequence = (...replies: Reply[]) => {
  let i = 0;
  return () => reply(replies[Math.min(i++, replies.length - 1)]);
};
const routes = (answers: Routes[string], extra: Routes = {}): Routes => ({
  "GET /api/weight": json(weight()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/food": json(day()),
  [HISTORY]: answers,
  ...extra,
});
const historyCalls = (fetch: { calls: () => string[] }) => fetch.calls().filter((c) => c === HISTORY).length;

async function show(answers: Reply | Routes[string] = burnedAnswer(), extra: Routes = {}) {
  const handler = typeof answers === "function" ? answers : sequence(answers);
  const fetch = serve(routes(handler, extra));
  const view = render(<WeightView />);
  await screen.findByRole("heading", { level: 1 });
  await screen.findByRole("heading", { level: 2, name: /^(Gegeten en verbrand|De laatste 8 weken)$/ }).catch(() => undefined);
  await settle();
  return { ...view, fetch, user: userEvent.setup() };
}
const settle = () =>
  act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
const comeBack = () =>
  act(async () => {
    document.dispatchEvent(new Event("visibilitychange"));
    await new Promise((r) => setTimeout(r, 30));
  });

const burnedHeading = () => screen.queryByRole("heading", { level: 2, name: "Gegeten en verbrand" });
const rows = (c: HTMLElement) => Array.from(c.querySelectorAll<HTMLElement>("li.be-day"));
const wordOf = (li: HTMLElement) => plain(li.querySelector(".be-word")?.textContent);
const rowButton = (date: string, c: HTMLElement) => c.querySelector<HTMLButtonElement>(`button[data-date="${date}"]`);
const label = (c: HTMLElement) => plain(c.querySelector(".be-label")?.textContent);
const mean = (c: HTMLElement) => plain(c.querySelector(".be-mean")?.textContent);
const back = () => screen.queryByRole("button", { name: /^(Een week terug|One week back)$/ });
const forward = () => screen.queryByRole("button", { name: /^(Een week verder|One week forward)$/ });

describe("fixtures", () => {
  it("the copy under tools/fixtures/burned-eaten is the ADR fixture, byte for byte", () => {
    expect(readFileSync(TOOLS_BURNED).equals(readFileSync(ADR_BURNED))).toBe(true);
  });
});

describe("Gewicht: Gegeten en verbrand, acceptance (design section 7)", () => {
  it("7.1 shows one of the two sections, never both; the Dagdoel row is the same", async () => {
    const withBurned = await show();
    expect(burnedHeading()).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeNull();
    expect(withBurned.container.querySelector(".ft-chart")).toBeNull();
    expect(screen.getByRole("link", { name: /^Je dagdoel/ })).toHaveAttribute("href", "/food/target");
    withBurned.unmount();

    const chart = await show(history());
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
    expect(burnedHeading()).toBeNull();
    expect(chart.container.querySelector(".be")).toBeNull();
    expect(chart.container.querySelector(".ft-chart")).not.toBeNull();
    expect(screen.getByRole("link", { name: /^Je dagdoel/ })).toHaveAttribute("href", "/food/target");
  });

  it("7.1 no burnedKcal in any day, no intakeKcal in any day, weeks empty or absent: today's chart, unchanged", async () => {
    const h = burnedAnswer();
    const cases: [string, TargetHistory][] = [
      ["no burned", { ...h, days: h.days.map((d) => ({ ...d, burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null })) }],
      ["no eaten", { ...h, days: h.days.map((d) => ({ ...d, intakeKcal: null })) }],
      ["weeks empty", { ...h, weeks: [] }],
      ["weeks absent", { days: h.days }],
    ];
    for (const [name, answer] of cases) {
      const view = await show(answer);
      expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" }), name).toBeInTheDocument();
      expect(burnedHeading(), name).toBeNull();
      view.unmount();
    }
  });

  it("7.1 an older server (the answer of before F37, no new fields at all) reads as the chart", async () => {
    const view = await show(history());
    expect(view.container.querySelector(".be")).toBeNull();
    expect(view.container.querySelector(".ft-chart")).not.toBeNull();
  });

  it("7.2 every difference on screen is a field of the answer: -99, 0 and 99 say 'ongeveer gelijk', -100 says '100 minder'; opened, -99 reads '99 kcal minder' and 0 'Evenveel'", async () => {
    let h = patchDay(burnedAnswer(), "2026-11-30", { balanceKcal: -99 });
    h = patchDay(h, "2026-12-01", { balanceKcal: 0 });
    h = patchDay(h, "2026-12-02", { balanceKcal: 99 });
    h = patchDay(h, "2026-12-03", { balanceKcal: -100, complete: true });
    const { container, user } = await show(h);
    await user.click(back()!);
    const words = rows(container).map(wordOf);
    expect(words.slice(0, 4)).toEqual(["ongeveer gelijk", "ongeveer gelijk", "ongeveer gelijk", "100 minder"]);
    await user.click(rowButton("2026-11-30", container)!);
    await user.click(rowButton("2026-12-01", container)!);
    const opened = Array.from(container.querySelectorAll(".be-first")).map((p) => plain(p.textContent));
    expect(opened).toEqual(["99 kcal minder gegeten dan verbrand.", "Evenveel gegeten als verbrand."]);
  });

  it("7.2 the difference is the server's number even when it is not eaten minus burned", async () => {
    const { container } = await show(patchDay(burnedAnswer(), "2026-12-07", { intakeKcal: 2000, burnedKcal: 2600, balanceKcal: -111 }));
    expect(wordOf(rows(container)[0])).toBe("111 minder");
  });

  it("7.3 an answer that ends on a Monday opens on last week; on every other day on the running week", async () => {
    const monday = await show(endingOn(burnedAnswer(), "2026-12-07"));
    expect(label(monday.container)).toBe("Vorige week · 30 nov – 6 dec");
    expect(rows(monday.container)).toHaveLength(7);
    monday.unmount();
    const wednesday = await show();
    expect(label(wednesday.container)).toBe("Deze week · 7 – 13 dec");
    expect(rows(wednesday.container)).toHaveLength(3);
    wednesday.unmount();
    const sunday = await show(endingOn(burnedAnswer(), "2026-12-06"));
    expect(label(sunday.container)).toBe("Deze week · 30 nov – 6 dec"); // the last day is a Sunday: the running week holds it, yesterday is in it too
  });

  it("7.4 today, incomplete, no Garmin, no food and neither: the words of section 2, no difference, no bar for a null", async () => {
    const { container, user } = await show();
    // the running week: Monday and Tuesday with a difference, today still running with both bars open
    expect(rows(container).map(wordOf)).toEqual(["330 minder", "230 meer", "vandaag loopt nog"]);
    const today = rows(container)[2];
    expect(today.querySelectorAll(".be-open-bar")).toHaveLength(2);
    await user.click(back()!);
    const last = rows(container);
    expect(last.map(wordOf)).toEqual(["690 minder", "640 meer", "ongeveer gelijk", "niet volledig", "niets van Garmin", "niets opgeschreven", "1.020 minder"]);
    expect(last.map((li) => li.dataset.kind)).toEqual(["under", "over", "even", "incomplete", "noGarmin", "noFood", "under"]);
    // incomplete: the eaten bar is open; no Garmin: no burned bar, a dash, and the row is no button
    expect(last[3].querySelector(".be-bar-eaten")?.classList.contains("be-open-bar")).toBe(true);
    expect(last[4].querySelector(".be-bar-burned")).toBeNull();
    expect(plain(last[4].querySelectorAll(".be-num")[1]?.textContent)).toBe("—");
    expect(last[4].querySelector("button")).toBeNull();
    // no food: no eaten bar, a dash
    expect(last[5].querySelector(".be-bar-eaten")).toBeNull();
    expect(plain(last[5].querySelectorAll(".be-num")[0]?.textContent)).toBe("—");
  });

  it("7.4 row 8: both numbers, complete, no difference (yesterday before the watch uploaded) says 'wacht op Garmin' with the burned bar open", async () => {
    const { container } = await show(waitingAnswer());
    expect(rows(container).map(wordOf)).toEqual(["330 minder", "wacht op Garmin", "vandaag loopt nog"]);
    const waiting = rows(container)[1];
    expect(waiting.querySelector(".be-bar-burned")?.classList.contains("be-open-bar")).toBe(true);
    expect(waiting.querySelector(".be-bar-eaten")?.classList.contains("be-open-bar")).toBe(false);
  });

  it("7.4 the mean: 3 counted days give no lead, 4 give the lead", async () => {
    const h = burnedAnswer();
    const four = await show(h);
    await four.user.click(back()!);
    expect(mean(four.container)).toBe("280 kcal minder gegeten dan verbrand, gemiddeld per dag over de 4 dagen die meetellen");
    four.unmount();
    const three = await show({ ...h, weeks: h.weeks!.map((w) => (w.from === "2026-11-30" ? { ...w, countedDays: 3, meanBalanceKcal: null } : w)) });
    await three.user.click(back()!);
    expect(mean(three.container)).toBe("Nog geen gemiddelde. Dagen die meetellen: 3 van de 4 die nodig zijn.");
    expect(three.container.querySelector(".be-lead")).toBeNull();
  });

  it("7.4 a mean under 100 either way is 'Ongeveer evenveel'", async () => {
    const h = burnedAnswer();
    const { container, user } = await show({ ...h, weeks: h.weeks!.map((w) => (w.from === "2026-11-30" ? { ...w, meanBalanceKcal: 99 } : w)) });
    await user.click(back()!);
    expect(mean(container)).toBe("Ongeveer evenveel gegeten als verbrand, gemiddeld per dag over de 4 dagen die meetellen");
  });

  it("7.5 two days can be open together; the arrows close all; at the end focus is on the other button, never on the page top", async () => {
    const { container, user } = await show();
    const monday = rowButton("2026-12-07", container)!;
    const tuesday = rowButton("2026-12-08", container)!;
    await user.click(monday);
    expect(monday).toHaveAttribute("aria-expanded", "true");
    expect(monday).toHaveFocus(); // opening keeps focus on the row
    await user.click(tuesday);
    expect(monday).toHaveAttribute("aria-expanded", "true"); // one never closes another
    expect(tuesday).toHaveAttribute("aria-expanded", "true");
    expect(container.querySelectorAll(".be-open")).toHaveLength(2);
    await user.click(monday);
    expect(monday).toHaveAttribute("aria-expanded", "false");
    expect(tuesday).toHaveAttribute("aria-expanded", "true");

    await user.click(back()!);
    expect(container.querySelectorAll(".be-open")).toHaveLength(0);
    expect(back()).toHaveFocus();
    // to the oldest week: that button gives way and focus goes to the other one
    while (back() !== null) await user.click(back()!);
    expect(label(container)).toBe("19 – 25 okt");
    expect(forward()).toHaveFocus();
    expect(document.body).not.toHaveFocus();
    // and to the newest: the later button gives way, focus goes to the earlier one
    while (forward() !== null) await user.click(forward()!);
    expect(label(container)).toBe("Deze week · 7 – 13 dec");
    expect(back()).toHaveFocus();
  });
});

describe("Gewicht: Gegeten en verbrand, a day and its parts", () => {
  it("a tap opens the day under its row with the first line, resting and active; a second tap closes it", async () => {
    const { container, user } = await show();
    const monday = rowButton("2026-12-07", container)!;
    await user.click(monday);
    const block = container.querySelector(".be-open") as HTMLElement;
    expect(monday.parentElement?.contains(block)).toBe(true);
    expect(plain(block.textContent)).toBe("330 kcal minder gegeten dan verbrand.Verbrand in rust1.741 kcalVerbrand door bewegen1.049 kcal");
    await user.click(monday);
    expect(container.querySelector(".be-open")).toBeNull();
  });

  it("a day without a resting value gives the two lines way to the 'not known' line", async () => {
    const { container, user } = await show(patchDay(burnedAnswer(), "2026-12-07", { burnedRestingKcal: null, burnedActiveKcal: null }));
    await user.click(rowButton("2026-12-07", container)!);
    expect(plain(container.querySelector(".be-open")?.textContent)).toBe("330 kcal minder gegeten dan verbrand.Hoeveel daarvan in rust was, is voor deze dag niet bekend.");
  });

  it("today has burned but no difference: it opens with the parts only; a day with nothing burned cannot open (plain text, no button)", async () => {
    const { container, user } = await show();
    await user.click(rowButton("2026-12-09", container)!);
    expect(container.querySelector(".be-first")).toBeNull();
    expect(container.querySelectorAll(".be-part")).toHaveLength(2);
    await user.click(back()!);
    expect(rowButton("2026-12-04", container)).toBeNull();
    expect(rows(container)[4].querySelector("button")).toBeNull();
  });

  it("a row is one stop, spoken as date, eaten, burned and the first line of the open day; the bars are hidden from speech", async () => {
    const { container } = await show();
    const row = rowButton("2026-12-07", container)!;
    expect(screen.getByRole("button", { name: /^Maandag 7 december\.\s+Gegeten 2\.460\s+kcal, verbrand 2\.790\s+kcal\.\s+330\s+kcal minder gegeten dan verbrand\.$/ })).toBe(row);
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(row.querySelector(".be-bars")).toHaveAttribute("aria-hidden", "true");
    expect(container.querySelector(".be-key")).toHaveAttribute("aria-hidden", "true");
  });

  it("the order is heading, earlier week, week label, later week, mean, days, foot; the label is the one polite live region", async () => {
    const { container, user } = await show();
    await user.click(back()!);
    const order = [
      burnedHeading()!,
      back()!,
      container.querySelector(".be-label")!,
      forward()!,
      container.querySelector(".be-mean")!,
      container.querySelector(".be-days")!,
      container.querySelector(".be-foot")!,
    ];
    for (let i = 1; i < order.length; i++) expect(order[i - 1].compareDocumentPosition(order[i]) & Node.DOCUMENT_POSITION_FOLLOWING, `step ${i}`).toBeTruthy();
    expect(container.querySelectorAll("[aria-live]")).toHaveLength(1);
    expect(container.querySelector(".be-label")).toHaveAttribute("aria-live", "polite");
  });

  it("the foot says it is Garmin's estimate and when a day counts, the key names both bars in order", async () => {
    const { container } = await show();
    expect(plain(container.querySelector(".be-foot")?.textContent)).toBe("Wat je verbrandt is een schatting van Garmin. Een dag telt mee als hij voorbij is, je eten volledig is en Garmin een waarde heeft.");
    expect(Array.from(container.querySelectorAll(".be-key span"), (s) => plain(s.textContent).trim())).toEqual(["gegeten", "verbrand", "kcal"]);
  });

  it("the same bar length means the same in every week: one scale for the whole answer", async () => {
    const { container, user } = await show();
    const width = (li: HTMLElement, kind: "eaten" | "burned") => li.querySelector<HTMLElement>(`.be-bar-${kind}`)?.style.getPropertyValue("--len") ?? "";
    const thisWeek = width(rows(container)[0], "burned"); // 2026-12-07: 2.790
    expect(Number(thisWeek)).toBeCloseTo(2790 / 3547, 3);
    await user.click(back()!);
    const lastWeek = rows(container)[0]; // 2026-11-30: 2.840
    expect(Number(width(lastWeek, "burned"))).toBeCloseTo(2840 / 3547, 3);
  });

  it("eaten with decimals is rounded for show", async () => {
    const { container } = await show(patchDay(burnedAnswer(), "2026-12-07", { intakeKcal: 2459.6 }));
    expect(plain(rows(container)[0].querySelectorAll(".be-num")[0].textContent)).toBe("2.460");
  });
});

describe("Gewicht: Gegeten en verbrand, state table (design section 4)", () => {
  it("LOADING, nothing known: no heading yet, a lead block and a week block", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    const inner = serve(routes(() => json(burnedAnswer())));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") ? gate.then(() => inner(path, init)) : inner(path, init)));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    await settle();
    expect(burnedHeading()).toBeNull();
    expect(screen.queryByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeNull();
    expect(container.querySelector(".be-skel-lead")).not.toBeNull();
    expect(container.querySelector(".be-skel-week")).not.toBeNull();
    await act(async () => release());
    expect(await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" })).toBeInTheDocument();
    expect(container.querySelector(".be-skel")).toBeNull();
  });

  it("LOADING with the mode known to be without a Garmin: as today (heading and one block)", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    const inner = serve(routes(() => json(burnedAnswer()), { "GET /api/weight": json({ ...weight(), canEnter: true }) }));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") ? gate.then(() => inner(path, init)) : inner(path, init)));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "De laatste 8 weken" });
    expect(container.querySelector(".be-skel")).toBeNull();
    await act(async () => release());
    await settle();
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument(); // without a Garmin the answer's burned values are not shown
    expect(burnedHeading()).toBeNull();
  });

  it("FAILED, nothing known: the old heading, the line and the quiet verb; the verb is busy and keeps focus, a second tap does nothing, the answer moves focus to the heading", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    let call = 0;
    const inner = serve(routes(() => (call++ === 0 ? json({ code: "X" }, 500) : json(burnedAnswer()))));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") && call > 0 ? gate.then(() => inner(path, init)) : inner(path, init)));
    const user = userEvent.setup();
    render(<WeightView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("De laatste 8 weken konden niet geladen worden.");
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
    const verb = screen.getByRole("button", { name: "Probeer opnieuw" });
    await user.click(verb);
    expect(verb).toHaveFocus();
    expect(verb).toHaveAttribute("aria-disabled", "true");
    await user.click(verb);
    await act(async () => release());
    const heading = await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    expect(call).toBe(2); // the failed read and ONE retry
    expect(heading).toHaveFocus();
  });

  it("FAILED stays when the retry fails too, and the verb is free again", async () => {
    serve(routes(() => json({ code: "X" }, 500)));
    const user = userEvent.setup();
    render(<WeightView />);
    const verb = await screen.findByRole("button", { name: "Probeer opnieuw" });
    await user.click(verb);
    await settle();
    expect(screen.getByRole("alert")).toHaveTextContent("De laatste 8 weken konden niet geladen worden.");
    expect(screen.getByRole("button", { name: "Probeer opnieuw" })).not.toHaveAttribute("aria-disabled");
  });

  it("CHART: a re-read that lands with burned values turns it into the week; one that fails stays the chart", async () => {
    clock("2026-12-10");
    const first = await show(sequence(history(), burnedAnswer()));
    expect(first.container.querySelector(".ft-chart")).not.toBeNull();
    await comeBack();
    expect(burnedHeading()).toBeInTheDocument();
    expect(first.container.querySelector(".ft-chart")).toBeNull();
    first.unmount();

    const failing = await show(sequence(history(), new TypeError("down")));
    await comeBack();
    expect(failing.container.querySelector(".ft-chart")).not.toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("WEEK: tapping a day keeps focus on it; the arrows show another week", async () => {
    const { container, user } = await show();
    await user.click(back()!);
    expect(label(container)).toBe("Vorige week · 30 nov – 6 dec");
    const row = rowButton("2026-12-01", container)!;
    await user.click(row);
    expect(row).toHaveFocus();
    await user.click(forward()!);
    expect(label(container)).toBe("Deze week · 7 – 13 dec");
    expect(container.querySelectorAll(".be-open")).toHaveLength(0);
  });

  it("WEEK: a re-read that lands keeps the week and the focus and changes the numbers in place; it opens no loop when the server still answers yesterday", async () => {
    clock("2026-12-10");
    const changed = patchDay(burnedAnswer(), "2026-12-01", { balanceKcal: 777, intakeKcal: 3257, burnedKcal: 2480 });
    const { container, user, fetch } = await show(sequence(burnedAnswer(), changed));
    await user.click(back()!);
    const row = rowButton("2026-12-01", container)!;
    expect(wordOf(row.closest("li")!)).toBe("640 meer");
    await user.click(row);
    expect(historyCalls(fetch)).toBe(1);
    await comeBack();
    expect(historyCalls(fetch)).toBe(2);
    expect(label(container)).toBe("Vorige week · 30 nov – 6 dec"); // the week stays
    expect(wordOf(rowButton("2026-12-01", container)!.closest("li")!)).toBe("777 meer"); // in place
    expect(rowButton("2026-12-01", container)).toBe(row); // the same element
    expect(row).toHaveFocus();
    expect(row).toHaveAttribute("aria-expanded", "true"); // open days stay open
    await settle();
    expect(historyCalls(fetch)).toBe(2); // the answer still ends yesterday: no loop, the next return decides
  });

  it("WEEK: the picked week gone from the answer falls back to the default week", async () => {
    clock("2026-12-10");
    const h = burnedAnswer();
    const without = { ...h, weeks: h.weeks!.filter((w) => w.from !== "2026-11-23") };
    const { container, user } = await show(sequence(h, without));
    await user.click(back()!);
    await user.click(back()!);
    expect(label(container)).toBe("23 – 29 nov");
    await comeBack();
    expect(label(container)).toBe("Deze week · 7 – 13 dec");
  });

  it("WEEK: a re-read that fails changes nothing and says nothing", async () => {
    clock("2026-12-10");
    const { container, user } = await show(sequence(burnedAnswer(), new TypeError("down")));
    await user.click(rowButton("2026-12-07", container)!);
    const before = container.innerHTML;
    await comeBack();
    expect(container.innerHTML).toBe(before);
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByRole("button", { name: "Probeer opnieuw" })).toBeNull();
  });

  it("OPEN: a day that lost its burned value closes, and focus on it goes to the heading", async () => {
    clock("2026-12-10");
    const lost = patchDay(burnedAnswer(), "2026-12-07", { burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null });
    const { container, user } = await show(sequence(burnedAnswer(), lost));
    const monday = rowButton("2026-12-07", container)!;
    const tuesday = rowButton("2026-12-08", container)!;
    await user.click(tuesday);
    await user.click(monday);
    expect(monday).toHaveFocus();
    await comeBack();
    expect(rowButton("2026-12-07", container)).toBeNull(); // no button any more
    expect(wordOf(rows(container)[0])).toBe("niets van Garmin");
    expect(burnedHeading()).toHaveFocus();
    expect(tuesday).toHaveAttribute("aria-expanded", "true"); // the other open day stays
    expect(container.querySelectorAll(".be-open")).toHaveLength(1);
  });

  it("a day gone from burned and back does not reopen by itself", async () => {
    clock("2026-12-10");
    const lost = patchDay(burnedAnswer(), "2026-12-07", { burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null });
    const { container, user } = await show(sequence(burnedAnswer(), lost, burnedAnswer()));
    await user.click(rowButton("2026-12-07", container)!);
    await comeBack();
    await comeBack();
    expect(rowButton("2026-12-07", container)).toHaveAttribute("aria-expanded", "false");
  });

  it("day passes midnight: nothing changes until the re-read lands ('today' is the last day of the answer, not the clock); then yesterday gets its word and the week stays", async () => {
    clock("2026-12-09");
    const h = burnedAnswer();
    const next: TargetHistory = {
      days: [...patchDay(h, "2026-12-09", { balanceKcal: -1110 }).days, aDay("2026-12-10", { intakeKcal: 300, balanceKcal: null, complete: false })],
      weeks: [...h.weeks!],
    };
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    let call = 0;
    const inner = serve(routes(() => json(call++ === 0 ? h : next)));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") && call > 0 ? gate.then(() => inner(path, init)) : inner(path, init)));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    await settle();
    expect(rows(container).map(wordOf)).toEqual(["330 minder", "230 meer", "vandaag loopt nog"]);
    clock("2026-12-10");
    await comeBack(); // the re-read is in flight
    expect(rows(container).map(wordOf)).toEqual(["330 minder", "230 meer", "vandaag loopt nog"]);
    await act(async () => release());
    await settle();
    expect(label(container)).toBe("Deze week · 7 – 13 dec");
    expect(rows(container).map(wordOf)).toEqual(["330 minder", "230 meer", "1.110 minder", "vandaag loopt nog"]);
  });

  it("the page shown on the same day as the answer's last day, or hidden: no re-read; once per return, also when two events arrive together", async () => {
    clock("2026-12-09");
    const { fetch } = await show();
    await comeBack();
    expect(historyCalls(fetch)).toBe(1);
    clock("2026-12-10");
    Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "hidden" });
    await comeBack();
    expect(historyCalls(fetch)).toBe(1);
    delete (document as unknown as Record<string, unknown>).visibilityState;
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      window.dispatchEvent(new Event("pageshow"));
      window.dispatchEvent(new Event("focus"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(historyCalls(fetch)).toBe(2);
    await comeBack(); // the server still answers yesterday: the next return reads once more, never a loop
    expect(historyCalls(fetch)).toBe(3);
  });

  it("the mode becoming 'no Garmin' shows the chart at once, with its week and open days gone", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    const inner = serve(routes(() => json(burnedAnswer()), { "GET /api/weight": json({ ...weight(), canEnter: true }) }));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path === "/api/weight" ? gate.then(() => inner(path, init)) : inner(path, init)));
    const user = userEvent.setup();
    const { container } = render(<WeightView />);
    // the mode is not known yet: the answer decides, the server knew it
    expect(await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" })).toBeInTheDocument();
    await user.click(rowButton("2026-12-07", container)!);
    expect(container.querySelectorAll(".be-open")).toHaveLength(1);
    await act(async () => release());
    const heading = await screen.findByRole("heading", { level: 2, name: "De laatste 8 weken" });
    expect(burnedHeading()).toBeNull();
    expect(container.querySelector(".be")).toBeNull();
    expect(heading).toHaveFocus(); // the row that had focus is gone: focus goes to the heading, never to the page top
  });

  it("the mode becoming 'no Garmin' shows the chart also when the re-read fails", async () => {
    clock("2026-12-10");
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    let call = 0;
    const inner = serve(routes(() => (call++ === 0 ? json(burnedAnswer()) : new TypeError("down")), { "GET /api/weight": json({ ...weight(), canEnter: true }) }));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path === "/api/weight" ? gate.then(() => inner(path, init)) : inner(path, init)));
    render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    await comeBack();
    await act(async () => release());
    expect(await screen.findByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
  });

  it("the words follow the language", async () => {
    setActiveLang("en");
    const { container, user } = await show();
    expect(screen.getByRole("heading", { level: 2, name: "Eaten and burned" })).toBeInTheDocument();
    expect(label(container)).toBe("This week · 7 – 13 Dec");
    expect(rows(container).map(wordOf)).toEqual(["330 less", "230 more", "today isn't over yet"]);
    await user.click(back()!);
    expect(label(container)).toBe("Last week · 30 Nov – 6 Dec");
    expect(mean(container)).toBe("280 kcal less than you burned, on average per day over the 4 days that count");
    expect(back()).toHaveAccessibleName("One week back");
  });
});

describe("Gewicht: Gegeten en verbrand, narrow and large text (design section 5)", () => {
  it("below 18rem of the section's own width the rows stack: no bars and no key, eaten and burned in words, nothing cut", async () => {
    pageWidth(280);
    const { container, user } = await show();
    await user.click(back()!);
    expect(container.querySelector(".be")).toHaveClass("be-stacked");
    expect(container.querySelector(".be-bars")).toBeNull();
    expect(container.querySelector(".be-key")).toBeNull();
    const first = rows(container)[0];
    expect(plain(first.querySelector(".be-parts")?.textContent)).toBe("gegeten 2.150 kcalverbrand 2.840 kcal");
    expect(wordOf(first)).toBe("690 minder");
    // a day with nothing burned: only the eaten part, the row is plain text
    expect(plain(rows(container)[4].querySelector(".be-parts")?.textContent)).toBe("gegeten 2.290 kcal");
    // an open day keeps its labels (their numbers sit under them in CSS)
    await user.click(rowButton("2026-11-30", container)!);
    expect(container.querySelectorAll(".be-part")).toHaveLength(2);
  });

  it("at 360 and wider the rows are not stacked; with 'Grote letters' the threshold is 26rem", async () => {
    pageWidth(360);
    const normal = await show();
    expect(normal.container.querySelector(".be")).not.toHaveClass("be-stacked");
    expect(normal.container.querySelector(".be-bars")).not.toBeNull();
    normal.unmount();
    document.documentElement.dataset.display = "large";
    pageWidth(400);
    const large = await show();
    expect(large.container.querySelector(".be")).toHaveClass("be-stacked");
    large.unmount();
    pageWidth(440);
    const wide = await show();
    expect(wide.container.querySelector(".be")).not.toHaveClass("be-stacked");
  });

  it("the CSS: targets of 44 or more (56 with Grote letters), a column that can shrink (no horizontal scroll), the cap at 40rem, and no hue but `food`", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-nav \{[^}]*width: var\(--tap-min\); height: var\(--tap-min\)/);
    expect(css).toMatch(/\.be-row \{[^}]*min-height: max\(48px, var\(--tap-min\)\)/);
    expect(css).toMatch(/\.be \{ max-width: 40rem; \}/);
    expect(css).toMatch(/grid-template-columns: var\(--be-date\) minmax\(0, 1fr\) var\(--be-word\) calc\(18 \* var\(--gl\)\)/);
    expect(css).not.toMatch(/#[0-9a-fA-F]{3,8}\b|rgb|hsl/);
    const tokens = new Set(Array.from(css.matchAll(/var\(--([a-z0-9-]+)\)/g), (m) => m[1]));
    for (const t of tokens) {
      expect(["ink", "ink2", "ink3", "hair", "surface", "food", "accent-text", "tap-min", "motion", "ease", "sp-1", "sp-2", "sp-3", "sp-4", "fs-sub", "fs-foot", "fs-cap", "fs-title3", "be-date", "be-word", "gl"], t).toContain(t);
    }
    // burned is ink3, never `load` (the same value as food) and never an accent or a day colour
    expect(css).not.toMatch(/var\(--(load|day-|weight|sleep|bb|hrv|rhr)/);
    expect(css).not.toMatch(/var\(--accent\)/);
  });

  it("R1: the date and word columns have one width in every week (never auto or fit-content); 9.6 from 30rem; English date wider", async () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-days \{ --be-date: calc\(var\(--fs-sub\) \* 3\); --be-word: calc\(var\(--fs-sub\) \* 6\.4\);/);
    expect(css).toMatch(/:lang\(en\) \.be-days \{ --be-date: calc\(var\(--fs-sub\) \* 3\.6\); \}/);
    expect(css).toMatch(/\.be-wide \.be-days \{ --be-word: calc\(var\(--fs-sub\) \* 9\.6\); \}/);
    expect(css).not.toMatch(/fit-content\(6rem\)/);
    pageWidth(480);
    const wide = await show();
    expect(wide.container.querySelector(".be")).toHaveClass("be-wide");
    wide.unmount();
    pageWidth(390);
    const phone = await show();
    expect(phone.container.querySelector(".be")).not.toHaveClass("be-wide");
  });

  it("the key's order and the open bar: eaten first then burned; an open bar has no fill", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-bar-eaten\.be-open-bar \{ background: none; border: 1\.5px solid var\(--food\); \}/);
    expect(css).toMatch(/\.be-bar-burned\.be-open-bar \{ background: none; border: 1\.5px solid var\(--ink3\); \}/);
    expect(NBSP).toHaveLength(1);
  });
});

describe("Gewicht: Gegeten en verbrand, review round 2", () => {
  it("the week is set once: with no arrow tapped, an answer ending Monday then one ending Tuesday keeps week, open day and focus", async () => {
    clock("2026-12-10");
    const h = burnedAnswer();
    const { container, user } = await show(sequence(endingOn(h, "2026-12-07"), endingOn(h, "2026-12-08")));
    expect(label(container)).toBe("Vorige week · 30 nov – 6 dec"); // an answer ending on a Monday opens on last week
    const row = rowButton("2026-12-01", container)!;
    await user.click(row);
    await comeBack();
    expect(label(container)).toBe("Vorige week · 30 nov – 6 dec"); // not the running week of the Tuesday answer
    expect(rows(container)).toHaveLength(7);
    expect(rowButton("2026-12-01", container)).toBe(row);
    expect(row).toHaveAttribute("aria-expanded", "true");
    expect(row).toHaveFocus();
  });

  it("a section that mounts again later (the page left) opens on the default week of its answer", async () => {
    clock("2026-12-10");
    const h = burnedAnswer();
    const first = await show(endingOn(h, "2026-12-07"));
    expect(label(first.container)).toBe("Vorige week · 30 nov – 6 dec");
    first.unmount();
    const second = await show(endingOn(h, "2026-12-08"));
    expect(label(second.container)).toBe("Deze week · 7 – 13 dec");
  });

  it("stacked: the week's name and range are two parts, the separator is for speech only and the label text is unchanged; older weeks stay one line", async () => {
    pageWidth(280);
    const { container, user } = await show();
    await user.click(back()!);
    const el = container.querySelector(".be-label")!;
    expect(plain(el.textContent)).toBe("Vorige week · 30 nov – 6 dec");
    expect(plain(el.querySelector(".be-label-name")?.textContent)).toBe("Vorige week");
    expect(plain(el.querySelector(".be-label-range")?.textContent)).toBe("30 nov – 6 dec");
    expect(el.querySelector(".ui-sr")?.textContent).toBe(NBSP + "· ");
    await user.click(back()!);
    expect(plain(el.textContent)).toBe("23 – 29 nov");
    expect(el.querySelector(".be-label-name")).toBeNull();
    expect(el.children).toHaveLength(0);
  });

  it("not stacked: the label shows the separator and nothing is hidden", async () => {
    const { container } = await show();
    const el = container.querySelector(".be-label")!;
    expect(plain(el.textContent)).toBe("Deze week · 7 – 13 dec");
    expect(el.querySelector(".ui-sr")).toBeNull();
  });

  it("the CSS puts the two parts of a stacked label on two lines", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-stacked \.be-label-name, \.be-stacked \.be-label-range \{ display: block; \}/);
  });

  it("the CSS: a bar line grows with its number (200 % text), it has no fixed height", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-line \{[^}]*min-height: 1rem/);
    expect(css).not.toMatch(/\.be-line \{[^}]*[^-]height: 16px/);
  });

  const lostMonday = () => patchDay(burnedAnswer(), "2026-12-07", { burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null });

  it("a day row: a tap on plain text (blur with no relatedTarget) is leaving; when its burned value goes, focus is not taken to the heading", async () => {
    clock("2026-12-10");
    const { container, user } = await show(sequence(burnedAnswer(), lostMonday()));
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(container.querySelector(".be-foot")!);
    expect(document.activeElement).toBe(document.body);
    await comeBack();
    expect(rowButton("2026-12-07", container)).toBeNull();
    expect(burnedHeading()).not.toHaveFocus();
  });

  it("a day row: a window blur (the row stays the active element) is not leaving; focus goes to the heading when the row goes", async () => {
    clock("2026-12-10");
    const { container, user } = await show(sequence(burnedAnswer(), lostMonday()));
    const row = rowButton("2026-12-07", container)!;
    await user.click(row);
    fireEvent.blur(row); // the window lost focus: document.activeElement is still the row
    expect(row).toHaveFocus();
    await settle();
    await comeBack();
    expect(rowButton("2026-12-07", container)).toBeNull();
    expect(burnedHeading()).toHaveFocus();
  });

  it("FAILED: a tap on plain text while a retry runs is leaving; the answer does not take focus to the heading", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    let call = 0;
    const inner = serve(routes(() => (call++ === 0 ? json({ code: "X" }, 500) : json(burnedAnswer()))));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") && call > 0 ? gate.then(() => inner(path, init)) : inner(path, init)));
    const user = userEvent.setup();
    render(<WeightView />);
    const alert = await screen.findByRole("alert");
    await user.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await user.click(alert);
    expect(document.activeElement).toBe(document.body);
    await act(async () => release());
    const heading = await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    expect(heading).not.toHaveFocus();
  });

  it("FAILED: a window blur on the verb is not leaving; the answer still moves focus to the heading", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    let call = 0;
    const inner = serve(routes(() => (call++ === 0 ? json({ code: "X" }, 500) : json(burnedAnswer()))));
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.startsWith("/api/food/target/history") && call > 0 ? gate.then(() => inner(path, init)) : inner(path, init)));
    const user = userEvent.setup();
    render(<WeightView />);
    const verb = await screen.findByRole("button", { name: "Probeer opnieuw" });
    await user.click(verb);
    fireEvent.blur(verb);
    await settle();
    await act(async () => release());
    expect(await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" })).toHaveFocus();
  });

  it("WEEK to CHART by an answer without burned values: focus on an arrow goes to the heading", async () => {
    clock("2026-12-10");
    const { container, user } = await show(sequence(burnedAnswer(), history()));
    await user.click(back()!);
    expect(back()).toHaveFocus();
    await comeBack();
    expect(container.querySelector(".be")).toBeNull();
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toHaveFocus();
  });

  it("WEEK to CHART while nothing in the section has focus: focus is not moved", async () => {
    clock("2026-12-10");
    const { container } = await show(sequence(burnedAnswer(), history()));
    await comeBack();
    expect(container.querySelector(".be")).toBeNull();
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).not.toHaveFocus();
  });

  it("the window's focus event is a return too: one read, also with the other events together, and none the same day", async () => {
    clock("2026-12-09");
    const { fetch } = await show();
    await act(async () => {
      window.dispatchEvent(new Event("focus"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(historyCalls(fetch)).toBe(1); // the answer's last day is today
    clock("2026-12-10");
    await act(async () => {
      window.dispatchEvent(new Event("focus"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(historyCalls(fetch)).toBe(2);
    await settle();
    expect(historyCalls(fetch)).toBe(2); // the server still answers yesterday: no loop
  });

  it("a manual weight saved without a Garmin keeps the chart (one section, never both)", async () => {
    const put = vi.fn(() => json({ ...weightManual(), latestKg: 80.4 }));
    const today = localToday();
    const { container, user } = await show(burnedAnswer(), { "GET /api/weight": json(weightManual()), [`PUT /api/weight/manual/${today}`]: put });
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
    await user.type(screen.getByLabelText("Gewicht in kg"), "80,4");
    await user.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Opgeslagen.")).toBeInTheDocument();
    expect(put).toHaveBeenCalled();
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
    expect(burnedHeading()).toBeNull();
    expect(container.querySelector(".be")).toBeNull();
    expect(container.querySelector(".ft-chart")).not.toBeNull();
  });

  it("a weight deleted by a connected person keeps 'Gegeten en verbrand' (one section, never both)", async () => {
    const connected = { ...weightManual(), canEnter: false };
    let reads = 0;
    const get = () => json(++reads === 1 ? connected : { ...connected, points: connected.points.filter((p) => p.date !== "2026-12-05") });
    const del = vi.fn(() => new Response(null, { status: 204 }));
    const { container, user } = await show(burnedAnswer(), { "GET /api/weight": get, "DELETE /api/weight/manual/2026-12-05": del });
    expect(burnedHeading()).toBeInTheDocument();
    await user.click(screen.getAllByRole("button", { name: /^Verwijderen: / })[0]);
    await user.click(screen.getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByText("Verwijderd.")).toBeInTheDocument();
    expect(del).toHaveBeenCalled();
    expect(burnedHeading()).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeNull();
    expect(container.querySelector(".ft-chart")).toBeNull();
    expect(container.querySelector(".be")).not.toBeNull();
  });
});
