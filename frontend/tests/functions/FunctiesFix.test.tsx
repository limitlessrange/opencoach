// O4 fix round on Instellingen > Functies (B1-B5, B9, B12-B15, W2, W3, W5 skeleton): races between saves, a failed background
// read, focus after a retry, the reason line during a save, the hairline, the skeleton, and the web's door to the key card.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { GarminConnectionCard } from "@/components/GarminConnectionCard";
import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import { refreshFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { json, problem, serve } from "../week/fixtures";
import { functionsAllOn, functionsFound, withOff } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const O = () => dictionaries.en.onboarding.words;
const word = (key: keyof ReturnType<typeof O>): string => O()[key];
const row = (name: string) => screen.getByRole("switch", { name });
const defer = () => {
  let resolve: (r: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => (resolve = r));
  return { promise: promise as unknown as Response, resolve };
};
const css = (path: string) => readFileSync(resolve(__dirname, "../..", path), "utf8");

describe("saves that overlap (B1)", () => {
  it("tap Eten, tap Gewicht, an older read answers in between: both switches stay off, nothing flips back", async () => {
    const staleRead = defer();
    const food = defer();
    const weight = defer();
    let gets = 0;
    serve({
      "GET /api/functions": () => (gets++ === 0 ? json(functionsAllOn()) : staleRead.promise),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/food": () => food.promise,
      "PUT /api/functions/weight": () => weight.promise,
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    let read: Promise<void> = Promise.resolve();
    act(() => void (read = refreshFunctions())); // a focus read, open while the saves run
    await userEvent.click(row(word("fn.food")));
    await userEvent.click(row(word("fn.weight")));
    await act(async () => weight.resolve(json(withOff("food", "weight")))); // the later save answers first
    await act(async () => {
      staleRead.resolve(json(functionsAllOn())); // the read from before both writes
      await read;
    });
    await act(async () => food.resolve(json(withOff("food")))); // the older save answers last
    expect(row(word("fn.food"))).not.toBeChecked();
    expect(row(word("fn.weight"))).not.toBeChecked();
  });

  it("R26: an older save of ANOTHER switch that answers last still ends its row, but the done line stays the newest tap's", async () => {
    const food = defer();
    const weight = defer();
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/food": () => food.promise,
      "PUT /api/functions/weight": () => weight.promise,
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.food")));
    await userEvent.click(row(word("fn.weight"))); // the newest tap
    await act(async () => weight.resolve(json(withOff("food", "weight"))));
    expect(await screen.findByText(word("fn.done.weight.off"))).toBeInTheDocument();
    await act(async () => food.resolve(json(withOff("food")))); // the older save answers last
    expect(screen.getByText(word("fn.done.weight.off"))).toBeInTheDocument();
    expect(screen.queryByText(word("fn.done.food.off"))).toBeNull();
    expect(row(word("fn.food"))).not.toBeChecked(); // its own row ended all the same
  });

  it("R26: an older save of another switch that FAILS last does not write its failure line over the newest tap's done line", async () => {
    const weight = defer();
    let rejectFood: (e: Error) => void = () => undefined;
    const food = new Promise<Response>((_, rej) => (rejectFood = rej)) as unknown as Response;
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/food": () => food,
      "PUT /api/functions/weight": () => weight.promise,
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.food")));
    await userEvent.click(row(word("fn.weight")));
    await act(async () => weight.resolve(json(withOff("weight"))));
    expect(await screen.findByText(word("fn.done.weight.off"))).toBeInTheDocument();
    await act(async () => rejectFood(new TypeError("Failed to fetch")));
    expect(screen.getByText(word("fn.done.weight.off"))).toBeInTheDocument();
    expect(screen.queryByText(word("fn.saveFailed"))).toBeNull();
  });

  it("only the newest save of a switch clears its optimistic value: no flicker while a newer tap is open", async () => {
    const first = defer();
    const second = defer();
    let n = 0;
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/weight": () => (n++ === 0 ? first.promise : second.promise),
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.weight"))); // off
    await userEvent.click(row(word("fn.weight"))); // and on again
    expect(row(word("fn.weight"))).toBeChecked();
    await act(async () => first.resolve(json(withOff("weight")))); // the first answers: server says off
    expect(row(word("fn.weight"))).toBeChecked(); // the newer tap still holds the switch
    await act(async () => second.resolve(json(functionsAllOn())));
    expect(row(word("fn.weight"))).toBeChecked();
    expect(await screen.findByText(word("fn.done.weight.on"))).toBeInTheDocument();
  });

  it("a failed save sends exactly one read afterwards", async () => {
    const fetch = serve({ "GET /api/functions": json(functionsAllOn()), "GET /api/food/body": json({ body: null }), "PUT /api/functions/week": problem(500, "X") });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.week")));
    await screen.findByText(word("fn.saveFailed"), { exact: false });
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(2));
  });
});

describe("a failed background read keeps the page (B3)", () => {
  it("the switches, the done line and the focus survive; the load error is for a page that never had a view", async () => {
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/weight": () => json(withOff("weight")),
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.weight")));
    expect(await screen.findByText(word("fn.done.weight.off"))).toBeInTheDocument();
    row(word("fn.weight")).focus();
    serve({ "GET /api/functions": problem(500, "X"), "GET /api/food/body": json({ body: null }) });
    await act(async () => void (await refreshFunctions())); // a window-focus read on a network blip
    expect(screen.queryByText(dictionaries.en.week.words["settings.loadError"])).not.toBeInTheDocument();
    expect(screen.getByText(word("fn.done.weight.off"))).toBeInTheDocument();
    expect(document.activeElement).toBe(row(word("fn.weight")));
    expect(row(word("fn.weight"))).not.toBeChecked();
  });
});

describe("focus after a retry (B5)", () => {
  it("returns to the row's switch when the retry button goes away", async () => {
    let fail = true;
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/week": () => (fail ? problem(500, "X") : json(withOff("week"))),
    });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    await userEvent.click(row(word("fn.week")));
    const retry = await screen.findByRole("button", { name: word("fn.retry") });
    retry.focus();
    fail = false;
    await userEvent.click(retry);
    expect(await screen.findByText(word("fn.done.week.off"))).toBeInTheDocument();
    expect(document.activeElement).toBe(row(word("fn.week")));
  });
});

describe("the reason line during a save (B15)", () => {
  it("the old reason is hidden while the save of a different value runs, and the new view decides afterwards", async () => {
    const put = defer();
    serve({ "GET /api/functions": json(functionsFound()), "GET /api/food/body": json({ body: null }), "PUT /api/functions/food": () => put.promise });
    render(<FunctionsSettings />);
    const found = O()["fn.why.FOUND.food"].replace("{n}", "12");
    expect(await screen.findByText(found)).toBeInTheDocument();
    await userEvent.click(row(word("fn.food")));
    expect(screen.queryByText(found)).not.toBeInTheDocument();
    await act(async () => put.resolve(json({ ...functionsFound(), food: { on: true, why: null } })));
    expect(await screen.findByText(word("fn.done.food.on"))).toBeInTheDocument();
    expect(screen.queryByText(found)).not.toBeInTheDocument();
  });
});

describe("the layout of the page", () => {
  it("B13: the coach row is not 'first': its own hairline above stays", async () => {
    serve({ "GET /api/functions": json(functionsAllOn()), "GET /api/food/body": json({ body: null }) });
    render(<FunctionsSettings />);
    await screen.findByText(word("fn.settings.lede"));
    const coach = screen.getByRole("link", { name: new RegExp(word("coach.name")) });
    expect(coach.className).not.toContain("st-first");
  });

  it("W5/N1: while it loads the skeleton is a lede band, three 76 px rows and the coach row", async () => {
    serve({ "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response });
    render(<FunctionsSettings />);
    expect(document.querySelector('.fn-page[data-state="loading"]')).not.toBeNull();
    expect(document.querySelectorAll(".fn-skel-lede")).toHaveLength(1);
    expect(document.querySelectorAll(".fn-skel-row")).toHaveLength(3);
    expect(document.querySelectorAll(".fn-skel-coach")).toHaveLength(1);
    expect(css("components/settings/functions.css")).toMatch(/\.fn-skel-row \{ height: 76px;/);
    expect(css("components/settings/functions.css")).toMatch(/\.fn-skel-coach \{ height: 48px;/);
  });

  it("B12: the name is weight 600 on Functies only (jsdom has no layout: the rules are asserted in the stylesheets)", () => {
    expect(css("components/settings/functions.css")).toMatch(/\.fn-panel \.nf-toggle-h \{ font-weight: 600; \}/);
    expect(css("components/notify/notify.css")).not.toMatch(/\.nf-toggle-h \{[^}]*font-weight/);
  });

  it("B14: the consent card's value drops under its label when it cannot get its width (stylesheet rule)", () => {
    const chat = css("components/chat/chat.css");
    expect(chat).toMatch(/\.ch-optin-dl > div \{ display: flex; flex-wrap: wrap;/);
    expect(chat).toMatch(/\.ch-optin-dl dd \{ flex: 1 1 9rem; min-width: 0;/); // side by side at 100 % from 320 px, stacked from 150 %
    expect(chat).toMatch(/\.ch-optin-row \{[^}]*flex-wrap: wrap;[^}]*row-gap: var\(--sp-2\);/); // the action row wraps at 200 % text
  });

  it("the line above De coach runs the panel's full width; the Garmin block's margin sits on its lead; the phone skeleton lede is 3lh (stylesheet rules)", () => {
    const fn = css("components/settings/functions.css");
    expect(fn).toMatch(/\.fn-panel > \.st-row\.st-link::before \{ left: 0; right: 0; \}/);
    expect(fn).toMatch(/\.fn-garmin > \.fn-lede \{ margin-top: var\(--sp-2\); \}/);
    expect(fn).not.toMatch(/\.fn-garmin \{[^}]*margin-top/);
    expect(fn).toMatch(/@media \(max-width: 599px\) \{ \.fn-skel-lede \{ height: 3lh; \} \}/);
  });

  it("W2: the hidden-route page takes the left column of the page it replaces, header and body alike (stylesheet rule)", () => {
    const ui = css("app/ui.css");
    expect(ui).toMatch(/\.ui-main\.fn-hidden \{ margin: 0; max-width: 38rem; \}/);
    expect(ui).toMatch(/\.ui-head:has\(\+ \.ui-main\.fn-hidden\) \{ margin-left: 0; \}/);
  });
});

describe("Vandaag answers the mode from the shell's last view (W5)", () => {
  it("a check-in call does not send a second GET /api/functions when the store already has a view", async () => {
    const { TodayView } = await import("@/components/status/TodayView");
    const s = await import("../fixtures/status");
    const { day } = await import("../food/fixtures");
    const { nextWeek, weekResponse } = await import("../week/fixtures");
    const { checkinStatus, functionsNone } = await import("../nogarmin/fixtures");
    const fetch = serve({
      "GET /api/status": json(checkinStatus("energy4")),
      "GET /api/home": json(s.homeFor(s.morning)),
      "GET /api/week": json(weekResponse()),
      "GET /api/week?week=2026-W50": json(nextWeek()),
      "GET /api/food": json(day()),
      "GET /api/functions": json(functionsNone()),
    });
    await act(async () => void (await refreshFunctions())); // what the shell did on mount
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/home"));
    await act(async () => undefined);
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });
});

describe("the key card is the door (E55)", () => {
  const key = {
    state: "NOT_CONNECTED",
    source: null,
    managedByEnvironment: false,
    keySetAt: null,
    expiresOn: null,
    daysUntilExpiry: null,
    rejectedAt: null,
    rejectedReason: null,
  };

  it("has id=garmin; arriving with #garmin scrolls it into view and focuses its heading once it has loaded", async () => {
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    window.history.replaceState(null, "", "/settings#garmin");
    serve({ "GET /api/garmin/connection": json(key) });
    const { container } = render(<GarminConnectionCard onChanged={() => undefined} />);
    expect(container.querySelector("#garmin")).not.toBeNull();
    await waitFor(() => expect(scroll).toHaveBeenCalledTimes(1));
    const heading = container.querySelector("#garmin h2");
    expect(heading).toHaveAttribute("tabindex", "-1");
    expect(document.activeElement).toBe(heading);
    window.history.replaceState(null, "", "/");
  });

  describe("the landing holds when content above still grows (design nit 3)", () => {
    const arriveWith = async (moves: boolean) => {
      const scroll = vi.fn();
      Element.prototype.scrollIntoView = scroll;
      let reads = 0;
      const rect = vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(() => ({ top: moves && reads++ > 0 ? 300 : 0 }) as DOMRect);
      window.history.replaceState(null, "", "/settings#garmin");
      serve({ "GET /api/garmin/connection": json(key) });
      render(<GarminConnectionCard onChanged={() => undefined} />);
      await waitFor(() => expect(scroll).toHaveBeenCalledTimes(1));
      return { scroll, rect };
    };
    afterEach(() => window.history.replaceState(null, "", "/"));

    it("the first jump is instant and runs once more when the card's top moved before any user scroll", async () => {
      const { scroll, rect } = await arriveWith(true);
      expect(scroll.mock.calls[0][0]).toMatchObject({ behavior: "auto" });
      await waitFor(() => expect(scroll).toHaveBeenCalledTimes(2), { timeout: 2000 });
      rect.mockRestore();
    });

    it("a person who scrolled first is never taken back", async () => {
      const { scroll, rect } = await arriveWith(true);
      window.dispatchEvent(new Event("wheel"));
      await new Promise((r) => setTimeout(r, 900));
      expect(scroll).toHaveBeenCalledTimes(1);
      rect.mockRestore();
    });

    it("a card that did not move is not scrolled again", async () => {
      const { scroll, rect } = await arriveWith(false);
      await new Promise((r) => setTimeout(r, 900));
      expect(scroll).toHaveBeenCalledTimes(1);
      rect.mockRestore();
    });
  });

  it("without the hash nothing scrolls and nothing takes focus", async () => {
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    window.history.replaceState(null, "", "/settings");
    serve({ "GET /api/garmin/connection": json(key) });
    const { container } = render(<GarminConnectionCard onChanged={() => undefined} />);
    await waitFor(() => expect(container.querySelector("#garmin h2")).not.toBeNull());
    expect(scroll).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(document.body);
  });
});
