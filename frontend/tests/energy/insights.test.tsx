// ADR 0034 section 10 and design section 9 (E10): the outlook line and its detail, the moment effect in a marker's sheet, and the door to
// "Wat je ziet in je gegevens". The days are the backend's contract fixtures (docs/adr/0034-fixtures); a test that needs another shape
// takes the real file and changes one value in the test, it never types a body from nothing.
process.env.TZ = "Europe/Amsterdam";

import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { OutlookSheet } from "@/components/energy/Insights";
import type { EnergyOutlook } from "@/lib/api";
import { effectLines } from "@/lib/energy";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture, type Fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const FX = { before: 44, after: 26, delta: -18, usualDelta: -8, extra: -10 };

function backend(day: Fixture) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      if (method === "GET" && path.startsWith("/api/energy/day")) return json(day);
      if (method === "GET" && path === "/api/energy/categories") return json(fixture("energy-categories"));
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
}
const mount = async (date?: string) => {
  const view = render(<EnergyDayView date={date} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
/** The real day with its outlook or its moments changed in the test. */
const withOutlook = (name: string, patch: Record<string, unknown>): Fixture => {
  const day = fixture(name);
  return { ...day, outlook: { ...(day.outlook as Record<string, unknown>), ...patch } };
};
const outlookButton = () => screen.queryByRole("button", { name: /^This morning:/ });

beforeEach(() => clock());
afterEach(() => vi.useRealTimers());

describe("the outlook detail of a learning outlook", () => {
  it("a LEARNING outlook that carries a level shows no level line", () => {
    const base = fixture("energy-day-ok-mixed").outlook as unknown as EnergyOutlook;
    // the lead word is its own <b>, so the sentence is read from the dialog's text, not matched as one node
    const ready = render(<OutlookSheet outlook={{ ...base, state: "READY", level: "HIGHER" }} onClose={() => undefined} />);
    expect(screen.getByRole("dialog")).toHaveTextContent(e["energy.outlook.HIGHER"]);
    ready.unmount();
    render(<OutlookSheet outlook={{ ...base, state: "LEARNING", level: "HIGHER" }} onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog");
    expect(dialog).toHaveTextContent(e["energy.outlook.title"]);
    expect(dialog).not.toHaveTextContent(e["energy.outlook.HIGHER"]);
  });
});

describe("the outlook line", () => {
  it("the outlook line shows only when ready", async () => {
    backend(fixture("energy-day-ok-mixed")); // READY, LOWER
    const ready = await mount();
    const line = outlookButton() as HTMLElement;
    expect(line).toHaveTextContent("This morning: less than you usually have.");
    expect(line.querySelector("b")).toHaveTextContent("This morning:"); // the lead word in 640
    expect(line).toHaveAttribute("aria-haspopup", "dialog");
    expect(line.querySelector("svg.ui-chev")).not.toBeNull(); // the chevron says it opens something
    ready.unmount();

    // LEARNING: the sentence with the count, in the same row, but not a button and no chevron
    const validUsual = { low: 31, high: 45, days: 8, valid: true, comparison: "BELOW" };
    backend({ ...fixture("energy-day-learning"), usual: validUsual });
    const learning = await mount();
    expect(screen.getByText("After 14 nights you'll see your morning here. Now: 10 of 14.")).toBeInTheDocument();
    expect(outlookButton()).toBeNull();
    expect(learning.container.querySelector(".ed-outlook.ed-quiet svg")).toBeNull();
    expect(learning.container.querySelector("button.ed-outlook")).toBeNull();
    learning.unmount();

    // WAITING (before the first data of the day)
    backend({ ...fixture("energy-day-no-data-yet"), usual: validUsual });
    const waiting = await mount();
    expect(screen.getByText(e["energy.outlook.waiting"])).toBeInTheDocument();
    expect(waiting.container.querySelector("button.ed-outlook")).toBeNull();
    waiting.unmount();

    // no Garmin: no outlook at all
    backend(fixture("energy-day-no-garmin"));
    const none = await mount();
    expect(none.container.querySelector(".ed-outlook")).toBeNull();
    none.unmount();

    // Gisteren has no block 1
    backend(fixture("energy-day-yesterday"));
    const yesterday = await mount("2026-12-06");
    expect(yesterday.container.querySelector(".ed-outlook")).toBeNull();
  });

  it("while the usual band is still learning only one learning counter shows: the outlook's own line waits", async () => {
    backend(fixture("energy-day-learning")); // usual.valid is false and the outlook is LEARNING
    const view = await mount();
    expect(screen.getByText(/After 7 days you'll see here what's usual for you/)).toBeInTheDocument();
    expect(screen.queryByText(/After 14 nights/)).not.toBeInTheDocument();
    expect(view.container.querySelector(".ed-outlook")).toBeNull();
    view.unmount();

    backend(fixture("energy-day-no-data-yet")); // WAITING while the band learns: no outlook line either
    const waiting = await mount();
    expect(screen.queryByText(e["energy.outlook.waiting"])).not.toBeInTheDocument();
    expect(waiting.container.querySelector(".ed-outlook")).toBeNull();
  });

  it("the outlook line is not shown for an outlook state this client does not know", async () => {
    backend({ ...fixture("energy-day-ok-fine"), outlook: { state: "SOMETHING_NEW", level: null, signals: [], likeToday: null, learningDays: null } });
    const { container } = await mount();
    expect(container.querySelector(".ed-outlook")).toBeNull();
  });

  it("the outlook detail lists the excluded signals with the medication note", async () => {
    backend(fixture("energy-day-ok-mixed")); // medication yes: HRV and resting HR excluded
    await mount();
    const line = outlookButton() as HTMLElement;
    line.focus();
    fireEvent.click(line);
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByRole("heading", { name: e["energy.outlook.title"] })).toHaveFocus();
    const sig = (key: string) => document.querySelector(`[data-signal=${key}]`) as HTMLElement;
    expect(sig("SLEEP")).toHaveTextContent("Sleeplower");
    expect(sig("BODY_BATTERY_AT_WAKE")).toHaveTextContent("Energy at wakinglower");
    expect(sig("HRV")).toHaveTextContent("HRVdoesn't count");
    expect(sig("RESTING_HR")).toHaveTextContent("Resting heart ratedoesn't count");
    expect(sig("HRV")).toHaveClass("ed-ex"); // greyed by the ink2 weight 400, and it says the words: colour is not the signal
    expect(dialog.getByText(e["energy.outlook.excluded"])).toBeInTheDocument();
    // six mornings like this one: the day's usual low and when (real fixture: 29 around 15:00)
    expect(dialog.getByText("On mornings like this your energy usually dropped to about 29, around 15:00.")).toBeInTheDocument();
    expect(dialog.queryByText(e["energy.outlook.likeToday.none"])).not.toBeInTheDocument();
    expect(dialog.getByText(e["energy.outlook.basis"])).toBeInTheDocument();
    // Close gives the focus back to the line that opened it
    fireEvent.click(dialog.getByRole("button", { name: e["energy.close"] }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(outlookButton()).toHaveFocus();
  });

  it("without medication all four signals count and there is no medication note", async () => {
    backend(fixture("energy-day-ok-fine"));
    await mount();
    fireEvent.click(outlookButton() as HTMLElement);
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.queryByText(e["energy.outlook.excluded"])).not.toBeInTheDocument();
    expect(dialog.getByText(e["energy.outlook.likeToday.none"])).toBeInTheDocument(); // fewer than five such mornings: no sentence about the day
    expect(document.querySelectorAll(".ed-sig.ed-ex")).toHaveLength(0);
    expect(document.querySelector("[data-signal=HRV]")).toHaveTextContent("HRVlower");
    expect(document.querySelector("[data-signal=RESTING_HR]")).toHaveTextContent("Resting heart ratehigher"); // #370: raised is higher, as on the page
  });

  it("a signal without a reading says so in words, and the days like today say what they were", async () => {
    backend(
      withOutlook("energy-day-ok-fine", {
        signals: [
          { key: "SLEEP", cmp: "WITHIN" },
          { key: "HRV", cmp: null },
          { key: "RESTING_HR", cmp: "ABOVE" },
          { key: "BODY_BATTERY_AT_WAKE", cmp: "BELOW" },
        ],
        likeToday: { days: 9, lowestMedian: 20, lowestAtMedian: "16:00" },
      }),
    );
    await mount();
    fireEvent.click(outlookButton() as HTMLElement);
    const dialog = within(await screen.findByRole("dialog"));
    expect(document.querySelector("[data-signal=SLEEP]")).toHaveTextContent("Sleepas usual");
    expect(document.querySelector("[data-signal=HRV]")).toHaveTextContent("HRVno reading yet");
    expect(document.querySelector("[data-signal=RESTING_HR]")).toHaveTextContent("Resting heart ratehigher");
    expect(dialog.getByText("On mornings like this your energy usually dropped to about 20, around 16:00.")).toBeInTheDocument();
    expect(dialog.queryByText(e["energy.outlook.likeToday.none"])).not.toBeInTheDocument();
  });

  it("the level words follow the level: usual and higher", async () => {
    backend(withOutlook("energy-day-ok-fine", { level: "HIGHER" }));
    await mount();
    expect(outlookButton()).toHaveTextContent("This morning: more than you usually have.");
  });
});

describe("a moment's effect on the curve", () => {
  const only = (day: Fixture, index: number): Fixture => ({ ...day, moments: [day.moments[index]] });
  const marker = () => document.querySelector("button.ed-marker") as HTMLElement;

  it("a marker opens its effect or the too-few-readings line", async () => {
    // the VISIT has an effect: two numbers in a sentence, then the part that is more than usual
    const mixed = fixture("energy-day-ok-mixed");
    backend(only(mixed, 0));
    const nap = await mount();
    expect(marker()).toHaveAccessibleName(/^Visit at 11:00/);
    marker().focus();
    fireEvent.click(marker());
    let dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByRole("heading", { level: 1 })).toHaveFocus();
    expect(dialog.getByRole("heading", { name: e["energy.effect.title"] })).toBeInTheDocument();
    expect(dialog.getByText("From 58 to 44. Usually around that time: 6 down.")).toBeInTheDocument();
    expect(dialog.getByText("Afterwards your energy was 8 lower than usual.")).toHaveClass("ed-strong");
    fireEvent.click(dialog.getByRole("button", { name: e["energy.cancel"] }));
    expect(marker()).toHaveFocus(); // closing returns to the marker
    nap.unmount();

    // the walk has none: the line says there are too few readings, not a number
    backend(only(mixed, 2));
    await mount();
    fireEvent.click(marker());
    dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByRole("heading", { name: e["energy.effect.title"] })).toBeInTheDocument();
    expect(dialog.getByText(e["energy.effect.none"])).toBeInTheDocument();
    expect(dialog.queryByText(/^From \d+ to/)).not.toBeInTheDocument();
  });

  it("a row of the day's list opens the same effect", async () => {
    backend(fixture("energy-day-ok-mixed"));
    const { container } = await mount();
    const rows = Array.from(container.querySelectorAll<HTMLElement>(".ed-mrow"));
    fireEvent.click(rows[1]); // the nap recharges: 44 to 52, and the drop was 16 less than usual
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByText("From 44 to 52. Usually around that time: 8 down.")).toBeInTheDocument();
    expect(dialog.getByText("Afterwards your energy was 16 higher than usual.")).toBeInTheDocument();
  });

  it("without seven usual days only the two levels are said", async () => {
    const day = fixture("energy-day-ok-mixed");
    backend({ ...day, moments: [{ ...day.moments[1], effect: { ...FX, usualDelta: null, extra: null } }] }); // FX is 44 to 26
    await mount();
    fireEvent.click(marker());
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByText("From 44 to 26.")).toBeInTheDocument();
    expect(dialog.queryByText(/Usually around that time/)).not.toBeInTheDocument();
    expect(dialog.queryByText(/than usual/)).not.toBeInTheDocument();
  });

  it("a moment whose effect is not known says nothing about it", async () => {
    const day = fixture("energy-day-ok-mixed");
    const { effect: _unused, ...bare } = day.moments[1] as Record<string, unknown>;
    void _unused;
    backend({ ...day, moments: [bare] });
    await mount();
    fireEvent.click(marker());
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.queryByRole("heading", { name: e["energy.effect.title"] })).not.toBeInTheDocument();
    expect(dialog.queryByText(e["energy.effect.none"])).not.toBeInTheDocument();
  });

  it("the effect sentences: more, less, as usual, and a usual that is the same or higher", () => {
    const line = (usualDelta: number | null, extra: number | null) => effectLines(e, { before: 50, after: 40, delta: -10, usualDelta, extra });
    expect(line(-8, -9)).toEqual({ moment: "From 50 to 40. Usually around that time: 8 down.", extra: "Afterwards your energy was 9 lower than usual." });
    expect(line(-8, 3)).toEqual({ moment: "From 50 to 40. Usually around that time: 8 down.", extra: "Afterwards your energy was 3 higher than usual." });
    expect(line(-8, 0).extra).toBe("Your energy went as usual.");
    expect(line(0, 0).moment).toBe("From 50 to 40. Usually around that time: unchanged.");
    expect(line(4, -2).moment).toBe("From 50 to 40. Usually around that time: 4 up.");
    expect(line(null, null)).toEqual({ moment: "From 50 to 40.", extra: null });
  });
});

describe("the door to the patterns", () => {
  it("the door 'Terugkijken' comes first, then 'Wat je ziet in je gegevens', above the settings door, each naming its own page", async () => {
    backend(fixture("energy-day-ok-fine"));
    const { container } = await mount();
    const links = within(container.querySelector("nav.ed-doors") as HTMLElement).getAllByRole("link");
    expect(links.map((l) => [l.textContent, l.getAttribute("href")])).toEqual([
      [e["energy.week.door"], "/energie/terugkijken"],
      [e["energy.patterns.title"], "/energie/gegevens"],
      [e["energy.settingsDoor"], "/settings/energie"],
    ]);
  });

  it("a read that failed shows only the settings door", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => json({ code: "X" }, 500)));
    const { container } = render(<EnergyDayView />);
    await waitFor(() => expect(container.ownerDocument.querySelector("[data-state=error]")).not.toBeNull());
    const links = within(container.ownerDocument.querySelector("nav.ed-doors") as HTMLElement).getAllByRole("link");
    expect(links).toHaveLength(1);
    await act(async () => undefined);
  });
});

describe("words of the insights (ADR 0034 EB7)", () => {
  const CAUSE = /\b(omdat|doordat|door|zorgt|veroorzaakt|because|due to|causes)\b/i;
  for (const lang of ["nl", "en"] as const) {
    it(`${lang}: no row of energy.patterns.*, energy.effect.* or energy.outlook.likeToday names a cause, except the note that denies it`, () => {
      const words = dictionaries[lang].energy.words as Record<string, string>;
      const keys = Object.keys(words).filter((k) => /^energy\.(patterns|effect)\./.test(k) || k.startsWith("energy.outlook.likeToday"));
      expect(keys.length).toBeGreaterThan(20);
      for (const k of keys) if (k !== "energy.patterns.note") expect(words[k], `${lang} ${k}`).not.toMatch(CAUSE);
      expect(words["energy.patterns.note"]).toMatch(lang === "nl" ? /geen oorzaken/ : /not causes/);
    });

    it(`${lang}: no word of the watch part (#353, energy.measured.*) names a cause`, () => {
      const words = dictionaries[lang].energy.words as Record<string, string>;
      const keys = Object.keys(words).filter((k) => k.startsWith("energy.measured."));
      expect(keys).toHaveLength(32);
      for (const k of keys) expect(words[k], `${lang} ${k}`).not.toMatch(CAUSE);
    });

    it(`${lang}: no word of a question (#339) names a cause`, () => {
      const words = dictionaries[lang].energy.words as Record<string, string>;
      const keys = Object.keys(words).filter((k) => /^energy\.(question|questions)\./.test(k) || k === "energy.chart.alt.questions" || k === "energy.explain.4");
      expect(keys.length).toBeGreaterThan(14);
      for (const k of keys) expect(words[k], `${lang} ${k}`).not.toMatch(CAUSE);
    });
  }
});
