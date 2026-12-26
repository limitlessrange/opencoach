// ADR 0048 R27: Eten left open over midnight. Today's page reads the new day quietly (no loading state); a chosen date keeps its date.
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearDraft, clearInput, updateDraft } from "@/components/food/addDraft";
import { FoodAddView } from "@/components/food/FoodAddView";
import { FoodView } from "@/components/food/FoodView";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { day, empty, entry, json, pageWidth, planned, problem, savedMeal, serve, TODAY } from "./fixtures";

const nav = vi.hoisted(() => ({ params: new URLSearchParams(), replace: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: nav.replace }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  nav.replace.mockClear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });
  vi.useFakeTimers({ now: new Date(2026, 11, 1, 23, 59, 50) }); // local 1 December 2026; fixtures' TODAY
});
afterEach(() => {
  clearDraft();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

/** The reads of the day page itself; the "yesterday" read for the copy row (a dated /api/food) is not the page's. */
const foodReads = (fetch: ReturnType<typeof serve>, dated = false) => fetch.mock.calls.map((c) => String(c[0])).filter((p) => (dated ? p.startsWith("/api/food?date=2026-11-30") : p === "/api/food"));
const open = async () => {
  render(<FoodView />);
  await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
};
const newDay = () => {
  vi.setSystemTime(new Date(2026, 11, 2, 0, 5, 0));
  return act(async () => void document.dispatchEvent(new Event("visibilitychange")));
};

describe("Eten over midnight (R27)", () => {
  it("today's page reads the new day when the tab becomes visible, quietly, once (the focus that follows reads nothing more)", async () => {
    const fetch = serve({ "GET /api/food": json(day()) });
    await open();
    expect(foodReads(fetch)).toEqual(["/api/food"]);
    await newDay();
    expect(document.querySelector("[data-state=loading]")).toBeNull(); // quiet
    await act(async () => void window.dispatchEvent(new Event("focus")));
    expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
  });

  it("at local midnight while it stays visible it reads once", async () => {
    const fetch = serve({ "GET /api/food": json(day()) });
    await open();
    await act(async () => void (await vi.advanceTimersByTimeAsync(11_000)));
    expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
  });

  it("a date that becomes today at midnight turns into today's page: one read of the new day", async () => {
    nav.params = new URLSearchParams("date=2026-12-02");
    const fetch = serve({ "GET /api/food?date=2026-12-02": json(day({ date: "2026-12-02" })), "GET /api/food": json(day({ date: "2026-12-02" })) });
    await open();
    expect(foodReads(fetch)).toEqual([]);
    await newDay();
    expect(foodReads(fetch)).toEqual(["/api/food"]);
  });

  it("?date=<today> was today when it was opened: over midnight it keeps its page (same elements, no loading, no dated read), and reads the new day", async () => {
    nav.params = new URLSearchParams("date=2026-12-01");
    const fetch = serve({ "GET /api/food": json(day()) });
    await open();
    const main = document.querySelector("main");
    expect(main).not.toBeNull();
    expect(foodReads(fetch)).toEqual(["/api/food"]);
    await newDay();
    expect(document.querySelector("[data-state=loading]")).toBeNull();
    expect(document.querySelector("main")).toBe(main); // not remounted: an open form or editor stays
    expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
    expect(fetch.mock.calls.map((c) => String(c[0])).filter((p) => p.includes("date=2026-12-01"))).toEqual([]);
  });

  describe("a form that is open keeps the day it was opened for (the new day waits, then is read)", () => {
    const cancel = () => fireEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    const openEditor = () => fireEvent.click(screen.getByRole("button", { name: /^Havermout/ }));

    it("an open entry editor: its typed amount stays over midnight, nothing is read; when it is closed the new day is read once", async () => {
      const fetch = serve({ "GET /api/food": json(day()) });
      await open();
      openEditor();
      fireEvent.change(screen.getByLabelText("Hoeveelheid"), { target: { value: "100" } });
      await newDay();
      await act(async () => void window.dispatchEvent(new Event("focus")));
      expect(foodReads(fetch)).toEqual(["/api/food"]); // waits
      expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("100"); // the typed value is still there
      await act(async () => void cancel());
      expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
      expect(screen.queryByRole("form")).toBeNull();
    });

    const old = () => json(day({ entries: [entry({ amount: 100, kcal: 375 })] }));

    it("#280 - an entry saved after midnight stays in view: the page goes on as the page of that day without a loading state", async () => {
      const next = json(day({ date: "2026-12-02", entries: [] }));
      let reads = 0;
      const fetch = serve({
        "GET /api/food": () => (++reads === 1 ? json(day()) : next),
        "GET /api/food?date=2026-12-01": old(),
        "PATCH /api/food/entries/31": json(entry({ amount: 100 })),
      });
      const page = render(<FoodView />);
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      openEditor();
      fireEvent.change(screen.getByLabelText("Hoeveelheid"), { target: { value: "100" } });
      await newDay();
      const main = document.querySelector("main");
      await act(async () => void fireEvent.click(screen.getByRole("button", { name: "Opslaan" })));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", { scroll: false }); // not to the top, away from the saved row
      expect(document.querySelector("main")).toBe(main); // no loading page in between
      expect(foodReads(fetch)).toEqual(["/api/food"]); // the new day is not read
      expect(screen.getByRole("button", { name: /^Havermout/ })).toHaveFocus();
      expect(screen.getByRole("link", { name: "Volgende dag" })).toHaveAttribute("href", "/food");
      // the address follows: still the same page; the way on leads to the new day, as a fresh page
      nav.params = new URLSearchParams("date=2026-12-01");
      page.rerender(<FoodView />);
      expect(document.querySelector("main")).toBe(main);
      nav.params = new URLSearchParams();
      page.rerender(<FoodView />);
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
      expect(screen.queryByRole("button", { name: /^Havermout/ })).toBeNull();
    });

    it("#280 - the read of that day fails: what is on screen stays and the page says so", async () => {
      serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": problem(500, "BOOM"), "PATCH /api/food/entries/31": json(entry({ amount: 100 })) });
      await open();
      openEditor();
      fireEvent.change(screen.getByLabelText("Hoeveelheid"), { target: { value: "100" } });
      await newDay();
      await act(async () => void fireEvent.click(screen.getByRole("button", { name: "Opslaan" })));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(screen.getByRole("button", { name: /^Havermout/ })).toBeInTheDocument();
      expect(screen.getByText(dictionaries.nl.status.refreshFailed)).toBeInTheDocument();
    });

    const click = async (name: string | RegExp) => {
      await act(async () => void fireEvent.click(screen.getByRole("button", { name })));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    };
    const stays = { scroll: false };

    it("#280 - the read of the new day failed at midnight: an entry that is opened and saved after that stays in view too", async () => {
      let reads = 0;
      const fetch = serve({
        "GET /api/food": () => (++reads === 1 ? json(day()) : problem(500, "BOOM")),
        "GET /api/food?date=2026-12-01": old(),
        "PATCH /api/food/entries/31": json(entry({ amount: 100 })),
      });
      await open();
      await newDay(); // the computer woke before its connection: the old day is still here, with no form open
      expect(screen.getByText(dictionaries.nl.status.refreshFailed)).toBeInTheDocument();
      openEditor();
      fireEvent.change(screen.getByLabelText("Hoeveelheid"), { target: { value: "100" } });
      await click("Opslaan");
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(foodReads(fetch)).toHaveLength(2);
      expect(screen.getByRole("button", { name: /^Havermout/ })).toHaveFocus();
    });

    it("#280 - an entry deleted after midnight: its line stays on the day it was deleted from", async () => {
      serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": json(day()), "DELETE /api/food/entries/31": empty(204) });
      await open();
      openEditor();
      await newDay();
      await click("Verwijderen");
      await act(async () => void fireEvent.click(within(screen.getByRole("group", { name: "Havermout verwijderen?" })).getByRole("button", { name: "Verwijderen" })));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(screen.getByText("Havermout verwijderd.")).toHaveFocus();
    });

    it("#280 - a meal saved after midnight: its line stays with the day it was made from", async () => {
      const fetch = serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": json(day()), "GET /api/food/meals": json({ meals: [] }), "POST /api/food/meals": json(savedMeal({ name: "Mijn ontbijt" }), 201) });
      await open();
      await click("Bewaar maaltijd: ontbijt");
      fireEvent.change(screen.getByLabelText("Naam"), { target: { value: "Mijn ontbijt" } });
      await newDay();
      await click("Opslaan");
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(screen.getByText("Mijn ontbijt staat nu in Mijn maaltijden, bij Toevoegen.")).toHaveFocus();
      expect(foodReads(fetch)).toEqual(["/api/food"]);
    });

    it("#280 - a planned meal skipped after midnight: the page stays on its day, and an editor that is open keeps its typed amount", async () => {
      const at = (skipped: boolean) => json(day({ plannedMeals: [planned({ skipped })] }));
      const fetch = serve({ "GET /api/food": at(false), "GET /api/food?date=2026-12-01": at(true), "PUT /api/food/days/2026-12-01/skips": empty(204) });
      await open();
      openEditor();
      fireEvent.change(screen.getByLabelText("Hoeveelheid"), { target: { value: "100" } });
      await newDay();
      await click("Niet gegeten: Linzensoep");
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(foodReads(fetch)).toEqual(["/api/food"]);
      expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("100");
      expect(screen.getByRole("button", { name: "Terugzetten: Linzensoep" })).toHaveFocus();
    });

    it("#280 - a planned meal that is gone when it is skipped after midnight: the page stays on its day", async () => {
      serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), "GET /api/food?date=2026-12-01": json(day()), "PUT /api/food/days/2026-12-01/skips": problem(404, "MEAL_NOT_FOUND") });
      await open();
      openEditor();
      await newDay();
      await click("Niet gegeten: Linzensoep");
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(screen.getByLabelText("Hoeveelheid")).toBeInTheDocument();
    });

    it("#280 - a Garmin item hidden after midnight stays in view", async () => {
      const garmin = (hidden: boolean) => json(day({ intakeSource: "GARMIN", entries: [entry({ id: 40, source: "GARMIN", name: "Banaan", editable: false, hidden })] }));
      let reads = 0;
      const fetch = serve({
        "GET /api/food": () => (++reads === 1 ? garmin(false) : problem(500, "BOOM")), // the old day is still here: the read of the new one failed
        "GET /api/food?date=2026-12-01": garmin(true),
        "PATCH /api/food/entries/40": json(entry({ id: 40, source: "GARMIN", name: "Banaan", hidden: true })),
      });
      await open();
      await newDay();
      await click(/^Banaan, /);
      await click("Verbergen");
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(foodReads(fetch)).toHaveLength(2);
    });

    describe("Ook vandaag", () => {
      const before = () => json(day({ entries: [entry({ slot: "LUNCH" })] }));
      const yesterday = () => json(day({ date: "2026-11-30", entries: [entry({ id: 90, name: "Granola", date: "2026-11-30" })] }));
      const copied = entry({ id: 91, name: "Granola" });

      it.each([
        ["copied", json({ entries: [copied] }, 201), /Granola toegevoegd/],
        ["changed meanwhile", problem(409, "COPY_STALE"), dictionaries.nl.food.words["error.COPY_STALE"]],
      ] as const)("#280 - tapped after midnight (%s): the page and its line stay on the day of the row", async (_, answer, line) => {
        const fetch = serve({
          "GET /api/food": before(),
          "GET /api/food?date=2026-12-01": before(),
          "GET /api/food?date=2026-11-30": yesterday(),
          "POST /api/food/days/2026-12-01/copy": answer,
        });
        await open();
        openEditor();
        await newDay();
        await click(/^Ook vandaag: ontbijt/);
        expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
        expect(foodReads(fetch)).toEqual(["/api/food"]);
        expect(screen.getByText(line)).toHaveFocus();
      });

      it("#280 - a copy undone after midnight: its line has the focus, for the day that stays has no such row to go back to", async () => {
        let reads = 0;
        serve({
          "GET /api/food": () => (++reads <= 2 ? before() : problem(500, "BOOM")), // the old day is still here: the read of the new one failed
          "GET /api/food?date=2026-12-01": before(),
          "GET /api/food?date=2026-11-30": yesterday(),
          "POST /api/food/days/2026-12-01/copy": json({ entries: [copied] }, 201),
          "DELETE /api/food/entries/91": empty(204),
        });
        await open();
        await click(/^Ook vandaag: ontbijt/);
        await newDay();
        await click(/^Ongedaan maken/);
        expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
        expect(screen.getByText("Granola verwijderd.")).toHaveFocus();
      });
    });

    it("#280 - a day marked as not complete after midnight stays in view; before midnight the mark reads nothing again", async () => {
      const fetch = serve({
        "GET /api/food": json(day()),
        "GET /api/food?date=2026-12-01": json(day({ incomplete: true })),
        "PUT /api/food/days/2026-12-01": json(day({ incomplete: true })),
      });
      await open();
      const box = () => screen.getByRole("checkbox", { name: dictionaries.nl.food.words["food.incomplete"] });
      const tick = () => act(async () => void fireEvent.click(box()));
      await tick();
      await tick();
      expect(foodReads(fetch)).toEqual(["/api/food"]);
      expect(nav.replace).not.toHaveBeenCalled();
      openEditor();
      await newDay();
      await tick();
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(box()).toBeChecked();
    });

    it("#280 - the box that marks a day as not complete keeps the focus when the read of its day comes in", async () => {
      serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": json(day({ incomplete: true })), "PUT /api/food/days/2026-12-01": json(day({ incomplete: true })) });
      await open();
      openEditor();
      await newDay();
      const box = screen.getByRole("checkbox", { name: dictionaries.nl.food.words["food.incomplete"] });
      box.focus();
      await act(async () => void fireEvent.click(box));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
      expect(box).toHaveFocus();
      expect(box).toBeChecked();
    });

    describe("an answer that comes late", () => {
      /** A write that waits until `answer` is called. */
      const held = (response: Response) => {
        let answer = () => {};
        const done = new Promise<Response>((resolve) => {
          answer = () => resolve(response);
        });
        return { route: () => done, answer: () => act(async () => void (answer(), await vi.advanceTimersByTimeAsync(0))) };
      };

      it("#280 - the person left Eten meanwhile: the answer does not bring them back", async () => {
        const skip = held(empty(204));
        serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), "PUT /api/food/days/2026-12-01/skips": skip.route });
        const page = render(<FoodView />);
        await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
        openEditor();
        await newDay();
        await click("Niet gegeten: Linzensoep");
        page.unmount();
        await skip.answer();
        expect(nav.replace).not.toHaveBeenCalled();
      });

      it("#280 - the person went to another day meanwhile: that day stays", async () => {
        const skip = held(empty(204));
        serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), "GET /api/food?date=2026-11-30": json(day({ date: "2026-11-30" })), "PUT /api/food/days/2026-12-01/skips": skip.route });
        const page = render(<FoodView />);
        await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
        openEditor();
        await newDay();
        await click("Niet gegeten: Linzensoep");
        nav.params = new URLSearchParams("date=2026-11-30");
        page.rerender(<FoodView />);
        await skip.answer();
        expect(nav.replace).not.toHaveBeenCalled();
      });

      it("#280 - the add page left meanwhile: the answer does not bring the person back", async () => {
        const add = held(json(entry({ slot: "LUNCH", name: "Koek" }), 201));
        serve({ "GET /api/food": json(day()), "POST /api/food/entries": add.route });
        const page = render(<FoodAddView />);
        await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
        fireEvent.click(screen.getByRole("radio", { name: "Snel" }));
        fireEvent.change(screen.getByLabelText("Calorieën (kcal)"), { target: { value: "100" } });
        await newDay();
        await click("Toevoegen");
        page.unmount();
        await add.answer();
        expect(nav.replace).not.toHaveBeenCalled();
      });

      it("#280 - a second write that is answered after the day was kept: that day is read again", async () => {
        const skip = held(empty(204));
        let skipped = false;
        const fetch = serve({
          "GET /api/food": json(day({ plannedMeals: [planned()] })),
          "GET /api/food?date=2026-12-01": () => json(day({ incomplete: true, plannedMeals: [planned({ skipped })] })),
          "PUT /api/food/days/2026-12-01/skips": skip.route,
          "PUT /api/food/days/2026-12-01": json(day({ incomplete: true })),
        });
        await open();
        openEditor();
        await newDay();
        await click("Niet gegeten: Linzensoep");
        await act(async () => void fireEvent.click(screen.getByRole("checkbox", { name: dictionaries.nl.food.words["food.incomplete"] })));
        await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
        expect(nav.replace).toHaveBeenCalledTimes(1);
        skipped = true;
        await skip.answer();
        expect(screen.getByRole("button", { name: "Terugzetten: Linzensoep" })).toBeInTheDocument();
        expect(nav.replace).toHaveBeenCalledTimes(1);
        expect(foodReads(fetch)).toEqual(["/api/food"]);
      });
    });

    describe("a meal being saved whose items changed meanwhile", () => {
      const start = async (after: Response) => {
        const fetch = serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": after, "GET /api/food/meals": json({ meals: [] }), "POST /api/food/meals": problem(409, "MEAL_STALE") });
        await open();
        await click("Bewaar maaltijd: ontbijt");
        fireEvent.change(screen.getByLabelText("Naam"), { target: { value: "Mijn ontbijt" } });
        await newDay();
        await click("Opslaan");
        expect(nav.replace).toHaveBeenCalledWith("/food?date=2026-12-01", stays);
        expect(foodReads(fetch)).toEqual(["/api/food"]);
      };

      it("#280 - after midnight the form keeps its name and shows what its own day holds now", async () => {
        await start(json(day({ entries: [entry({ name: "Granola" })] })));
        expect(screen.getByLabelText("Naam")).toHaveValue("Mijn ontbijt");
        expect(screen.getByText(dictionaries.nl.food.words["error.MEAL_STALE"])).toBeInTheDocument();
        expect(screen.getByRole("checkbox", { name: /Granola/ })).toBeInTheDocument();
      });

      it("#280 - nothing left to save on that day: the form closes and its line says why", async () => {
        await start(json(day({ entries: [entry({ id: 33, slot: "LUNCH" })] })));
        expect(screen.queryByLabelText("Naam")).toBeNull();
        expect(screen.getByText(dictionaries.nl.food.words["error.MEAL_STALE"])).toHaveFocus();
      });
    });

    it("a meal without calories, and then another way to add is picked: Snel is gone, so the new day is read", async () => {
      pageWidth(1200);
      const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [planned({ kcalPerServing: null, proteinPerServingG: null })] })) });
      await open();
      await act(async () => void fireEvent.click(screen.getAllByRole("button", { name: "Gegeten: Linzensoep" })[0]));
      expect(screen.getByLabelText("Calorieën (kcal)")).toBeInTheDocument();
      await newDay();
      expect(foodReads(fetch)).toEqual(["/api/food"]); // Snel is open: it holds the day
      await act(async () => void fireEvent.click(screen.getByRole("radio", { name: "Zoeken" })));
      expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
    });

    it("a meal without calories added in the docked panel: that request is over, so at midnight the new day is read", async () => {
      pageWidth(1200);
      const one = day({ plannedMeals: [planned({ kcalPerServing: null, proteinPerServingG: null })] });
      const fetch = serve({ "GET /api/food": json(one), "POST /api/food/entries": json(entry({ slot: "DINNER", name: "Linzensoep" }), 201) });
      await open();
      await act(async () => void fireEvent.click(screen.getAllByRole("button", { name: "Gegeten: Linzensoep" })[0]));
      fireEvent.change(screen.getByLabelText("Calorieën (kcal)"), { target: { value: "300" } });
      await click("Toevoegen");
      expect(nav.replace).not.toHaveBeenCalled(); // before midnight: the same page
      const before = foodReads(fetch).length;
      await newDay();
      expect(foodReads(fetch)).toHaveLength(before + 1);
    });

    it("#280 - the add page: after an add past midnight its title names the day and the way back leads there", async () => {
      serve({ "GET /api/food": json(day()), "GET /api/food?date=2026-12-01": json(day()), "POST /api/food/entries": json(entry({ slot: "LUNCH", name: "Koek" }), 201) });
      render(<FoodAddView />);
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      fireEvent.click(screen.getByRole("radio", { name: "Snel" }));
      fireEvent.change(screen.getByLabelText("Calorieën (kcal)"), { target: { value: "100" } });
      await newDay();
      await act(async () => void fireEvent.click(screen.getByRole("button", { name: "Toevoegen" })));
      await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
      expect(nav.replace).toHaveBeenCalledWith("/food/add?date=2026-12-01", { scroll: false });
      expect(screen.getByRole("heading", { level: 1, name: /^Toevoegen aan .*1 dec/ })).toBeInTheDocument();
      expect(screen.getByRole("link", { name: /Eten$/ })).toHaveAttribute("href", "/food?date=2026-12-01");
      expect(screen.getByText(/toegevoegd bij tussendoor\./)).toBeInTheDocument(); // the result line is still there
    });

    it("a typed draft in the docked panel waits too; once it is gone and the page renders again the new day is read", async () => {
      pageWidth(1200);
      const fetch = serve({ "GET /api/food": json(day()) });
      updateDraft(TODAY, { text: "twee boterhammen met kaas", method: "DESCRIBE" });
      await open();
      await newDay();
      expect(foodReads(fetch)).toEqual(["/api/food"]); // waits with the draft
      expect(screen.getByDisplayValue("twee boterhammen met kaas")).toBeInTheDocument();
      clearInput(TODAY); // the person sent it (the add) or emptied it
      openEditor(); // the page renders again
      await act(async () => void cancel());
      expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
    });

    it("a draft in a narrow layout (no docked panel on this page) does not hold the new day back", async () => {
      pageWidth(700);
      const fetch = serve({ "GET /api/food": json(day()) });
      updateDraft(TODAY, { text: "twee boterhammen met kaas", method: "DESCRIBE" });
      await open();
      await newDay();
      expect(foodReads(fetch)).toEqual(["/api/food", "/api/food"]);
    });
  });

  it("a chosen date keeps its date and reads nothing again; its next-day link now leads on", async () => {
    nav.params = new URLSearchParams("date=2026-11-30");
    const fetch = serve({ "GET /api/food?date=2026-11-30": json(day({ date: "2026-11-30" })) });
    await open();
    expect(screen.getByRole("link", { name: "Volgende dag" })).toHaveAttribute("href", "/food"); // the next day is today
    await newDay();
    expect(foodReads(fetch)).toEqual([]); // no read of "today" for a chosen date
    expect(foodReads(fetch, true)).toEqual(["/api/food?date=2026-11-30"]);
    expect(screen.getByRole("link", { name: "Volgende dag" })).toHaveAttribute("href", "/food?date=2026-12-01"); // no longer today
  });
});
