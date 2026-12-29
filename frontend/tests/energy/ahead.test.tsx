// ADR 0034 section 22 (#340): the sentence that looks ahead. The days are the server's fixtures energy-day-ahead, -soon and -waiting (docs/adr/0034-fixtures),
// the clock is theirs (2026-12-07 13:55Z); a test that needs another shape changes one field of one of them.
process.env.TZ = "Europe/Amsterdam";

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { LangProvider } from "@/components/i18n/LangProvider";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture, type Fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;

/** The answer of GET /api/energy/day is read from `current` at the time of the call, so a test can change what the next read brings. */
let current: Fixture;
function backend(day: Fixture) {
  current = day;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      if ((init?.method ?? "GET") === "GET" && path.startsWith("/api/energy/day")) return json(current);
      if (path === "/api/energy/categories") return json(fixture("energy-categories"));
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
}
const without = (day: Fixture, key: string): Fixture => {
  const copy = { ...day };
  delete copy[key];
  return copy;
};
const mount = async (date?: string) => {
  const view = render(<EnergyDayView date={date} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const advance = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
const sentence = () => document.querySelector(".la-ahead");
const AT = "If your day goes as usual, you'll drop below your limit around 17:00.";
const outlookButton = () => screen.queryByRole("button", { name: /^This morning:/ });
const outlookRow = () => document.querySelector(".ed-outlook");
const LIKE = /On mornings like this/;

beforeEach(() => clock());
afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("the look-ahead sentence", () => {
  it("says the time, once, under the number, in plain body text", async () => {
    backend(fixture("energy-day-ahead"));
    await mount();
    expect(sentence()).toHaveTextContent(AT);
    expect(sentence()?.querySelector(".la-time")).toHaveTextContent("around 17:00");
    expect(sentence()?.closest(".ed-sentences")?.lastElementChild).toBe(sentence()); // the last one, after the usual line
    expect(sentence()?.hasAttribute("aria-label")).toBe(false);
    expect(sentence()?.closest("[aria-live],[role=status],[role=alert]")).toBeNull();
    expect(document.querySelectorAll(".la-ahead")).toHaveLength(1);
  });

  it("says 'within an hour' without a time", async () => {
    backend(fixture("energy-day-ahead-soon"));
    await mount();
    expect(sentence()).toHaveTextContent("If your day goes as usual, you'll drop below your limit within an hour.");
    expect(sentence()?.querySelector(".la-time")).toHaveTextContent("within an hour");
  });

  it.each([
    ["energy-day-ahead", "Als je dag gaat zoals gewoonlijk, kom je rond 17:00 onder jouw grens.", "rond 17:00"],
    ["energy-day-ahead-soon", "Als je dag gaat zoals gewoonlijk, kom je binnen een uur onder jouw grens.", "binnen een uur"],
  ])("keeps the time phrase of the Dutch sentence together (%s)", async (day, whole, phrase) => {
    backend(fixture(day));
    render(
      <LangProvider initial="nl">
        <EnergyDayView />
      </LangProvider>,
    );
    await waitFor(() => expect(sentence()).toHaveTextContent(whole));
    expect(sentence()?.querySelector(".la-time")?.textContent).toBe(phrase);
  });

  it("keeps the row 'This morning' when READY and drops it when WAITING", async () => {
    backend(fixture("energy-day-ahead"));
    const ready = await mount();
    expect(outlookButton()).not.toBeNull();
    ready.unmount();
    backend(fixture("energy-day-ahead-waiting"));
    await mount();
    expect(sentence()).toHaveTextContent(AT);
    expect(outlookRow()).toBeNull();
  });

  it("draws nothing for a day without one, and the like-today line stays where it was", async () => {
    backend(fixture("energy-day-ok-mixed"));
    await mount();
    expect(sentence()).toBeNull();
    fireEvent.click(outlookButton() as HTMLElement);
    expect(within(await screen.findByRole("dialog")).getByText(LIKE)).toBeInTheDocument();
  });

  it.each([
    ["null", { lookAhead: null }],
    ["absent (an older server)", undefined],
    ["a time that is not one", { lookAhead: { at: "tomorrow" } }],
    ["no field at", { lookAhead: {} }],
    ["a string", { lookAhead: "17:00" }],
  ])("draws nothing and still shows the day for %s", async (_n, patch) => {
    const day = fixture("energy-day-ahead");
    backend(patch ? { ...day, ...patch } : without(day, "lookAhead"));
    await mount();
    expect(sentence()).toBeNull();
    expect(document.querySelector(".ed-num b")?.textContent).toBe("41");
  });

  it("is never on Gisteren, with a stale reading, or under the limit, also when a server sends it", async () => {
    const day = fixture("energy-day-ahead");
    backend({ ...fixture("energy-day-yesterday"), lookAhead: day.lookAhead });
    const yesterday = await mount("2026-12-06");
    expect(sentence()).toBeNull();
    yesterday.unmount();
    backend({ ...day, now: { ...(day.now as object), stale: true } });
    const stale = await mount();
    expect(sentence()).toBeNull();
    stale.unmount();
    backend({ ...day, now: { ...(day.now as object), level: 20 } });
    await mount();
    expect(screen.getByText(/Below your limit of 25/)).toBeInTheDocument();
    expect(sentence()).toBeNull();
  });
});

describe("Wat is dit?", () => {
  const explain = () => Array.from(document.querySelectorAll(".ed-explain .ui-explain-body p")).map((p) => p.textContent);

  it("has the extra paragraph between 3 and 4 only while the sentence is there", async () => {
    backend(fixture("energy-day-ahead"));
    const view = await mount();
    expect(explain().slice(0, 4)).toEqual([e["energy.explain.1"], e["energy.explain.2"], e["energy.explain.3"], e["energy.explain.ahead"]]);
    view.unmount();
    backend(fixture("energy-day-ok-mixed"));
    await mount();
    expect(explain()).not.toContain(e["energy.explain.ahead"]);
  });
});

describe("the sheet behind 'This morning'", () => {
  it("opened with the sentence there: no like-today line, but the basis", async () => {
    backend(fixture("energy-day-ahead"));
    await mount();
    fireEvent.click(outlookButton() as HTMLElement);
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.queryByText(LIKE)).toBeNull();
    expect(dialog.queryByText(e["energy.outlook.likeToday.none"])).toBeNull();
    expect(dialog.getByText(e["energy.outlook.basis"])).toBeInTheDocument();
  });

  it("keeps showing no like-today line when a later read takes the sentence, and follows the page once closed and opened again", async () => {
    const ahead = fixture("energy-day-ahead");
    backend(ahead);
    await mount();
    fireEvent.click(outlookButton() as HTMLElement);
    await screen.findByRole("dialog");
    current = { ...ahead, lookAhead: null }; // the next read: no sentence
    await advance(300_000);
    expect(sentence()).toBeNull(); // the page followed...
    expect(within(screen.getByRole("dialog")).queryByText(LIKE)).toBeNull(); // ...the open sheet did not
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: e["energy.close"] }));
    fireEvent.click(outlookButton() as HTMLElement);
    expect(within(await screen.findByRole("dialog")).getByText(LIKE)).toBeInTheDocument();
  });

  it("keeps its like-today line when a later read brings the sentence", async () => {
    const ahead = fixture("energy-day-ahead");
    backend({ ...ahead, lookAhead: null });
    await mount();
    fireEvent.click(outlookButton() as HTMLElement);
    await screen.findByRole("dialog");
    current = ahead;
    await advance(300_000);
    expect(sentence()).toHaveTextContent(AT);
    expect(within(screen.getByRole("dialog")).getByText(LIKE)).toBeInTheDocument();
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: e["energy.close"] }));
    fireEvent.click(outlookButton() as HTMLElement);
    expect(within(await screen.findByRole("dialog")).queryByText(LIKE)).toBeNull();
  });
});

describe("focus", () => {
  it("the READY row keeps its focus when the sentence appears", async () => {
    const ahead = fixture("energy-day-ahead");
    backend({ ...ahead, lookAhead: null });
    await mount();
    const row = outlookButton() as HTMLElement;
    row.focus();
    expect(document.activeElement).toBe(row);
    current = ahead;
    await advance(300_000);
    expect(sentence()).not.toBeNull();
    expect(document.activeElement).toBe(outlookButton());
  });
});
