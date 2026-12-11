// ADR 0033 section 5.5 (design D92): the group "Zelf ingevoerd" in Verloop > Trainingen and the entry/edit/delete sheet.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import { setActiveLang } from "@/lib/i18n";
import { workoutListEmpty, workoutListPage1 } from "../fixtures/workouts";
import { json, problem, serve, type Routes } from "../week/fixtures";
import { ADR_DAY, functionsNone, manualWorkouts } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/workouts", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${ADR_DAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const base = (more: Routes = {}): Routes => ({
  "GET /api/strength": json({ advice: [], exercises: [] }),
  "GET /api/workouts": json(workoutListEmpty),
  "GET /api/functions": json(functionsNone()),
  "GET /api/workouts/manual": json(manualWorkouts()),
  ...more,
});
const open = async (r: Routes = base()) => {
  const fetch = serve(r);
  const view = render(<WorkoutList />);
  await screen.findByRole("region", { name: "Zelf ingevoerd" }).catch(() => undefined);
  await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));
  return { ...view, fetch, group: () => screen.getByRole("region", { name: "Zelf ingevoerd" }) };
};
const sheetOf = async (name = "Training invoeren") => within(await screen.findByRole("dialog", { name }));
/** B9: the kind is a D72 answer track of the nine kinds (a radio group), not a select. */
const KIND_WORD: Record<string, string> = { STRENGTH: "Kracht", RUN: "Hardlopen", WALK: "Wandelen", YOGA: "Yoga" };
const kinds = (sheet: ReturnType<typeof within>) => within(sheet.getByRole("radiogroup", { name: "Soort" }));
const pick = (sheet: ReturnType<typeof within>, _field: "Soort", value: string) => userEvent.click(kinds(sheet).getByRole("radio", { name: KIND_WORD[value] }));

describe("Trainingen: the group Zelf ingevoerd", () => {
  it("without a Garmin it stands ABOVE the Garmin list, newest first, with 'Training invoeren'", async () => {
    const { group, container } = await open(base({ "GET /api/workouts": json(workoutListPage1) }));
    await screen.findByRole("link", { name: /Basketball/ });
    const own = group();
    const garmin = container.querySelector(".ui-wlist") as HTMLElement;
    expect(own.compareDocumentPosition(garmin) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(own).getByRole("button", { name: "Training invoeren" })).toBeInTheDocument();
    const rows = within(own).getAllByRole("listitem").map((li) => li.textContent?.replace(/[\xA0⁠]/g, " "));
    expect(rows).toHaveLength(3);
    expect(rows[0]).toContain("Hardlopen");
    expect(rows[0]).toContain("5,2 km");
    expect(rows[2]).toContain("Beenendag"); // a title wins over the kind word
  });

  it("W5 (fix 2): the rows share one table under a 'Training · Afstand' head row; the distance is its own cell, an em dash without one", async () => {
    const { group } = await open();
    const own = group();
    const head = own.querySelector(".ng-wtable > .ng-whead") as HTMLElement;
    expect([...head.children].map((c) => c.textContent)).toEqual(["Training", "Afstand", ""]);
    expect(head).toHaveAttribute("aria-hidden", "true");
    const rows = within(own).getAllByRole("listitem");
    const dist = rows.map((li) => li.querySelector(".ng-dist")?.textContent?.replace(/\xA0/g, " "));
    expect(dist[0]).toBe("5,2 km");
    expect(rows[0].querySelector(".ng-rowtxt")?.textContent).not.toContain("km"); // not in the sub line any more
    // ruling 3 (D92): no distance = an EMPTY cell (never a dash), still spoken as "geen afstand"
    const without = dist.findIndex((d) => d?.trim() === "geen afstand");
    expect(without).toBeGreaterThanOrEqual(0);
    const cell = rows[without].querySelector(".ng-dist") as HTMLElement;
    expect(cell.textContent).not.toContain("—");
    expect(cell.querySelector(".ui-sr")).not.toBeNull();
    expect(cell.firstChild).toBe(cell.querySelector(".ui-sr")); // nothing visible before the spoken part
  });

  it("with a Garmin it stands BELOW the Garmin list and offers no entry", async () => {
    const { group, container } = await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }) }));
    await screen.findByRole("link", { name: /Basketball/ });
    const own = group();
    expect(container.querySelector(".ui-wlist")!.compareDocumentPosition(own) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(own).queryByRole("button", { name: "Training invoeren" })).not.toBeInTheDocument();
    expect(within(own).getAllByRole("listitem")).toHaveLength(3); // the data stays, deletable
  });

  it("with a Garmin and nothing entered there is no group at all", async () => {
    serve(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }), "GET /api/workouts/manual": json({ workouts: [] }) }));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.queryByRole("region", { name: "Zelf ingevoerd" })).not.toBeInTheDocument();
  });

  it("without a Garmin and nothing entered: the empty line asks for a first one, and the Garmin empty line is not drawn", async () => {
    const { group, container } = await open(base({ "GET /api/workouts/manual": json({ workouts: [] }) }));
    expect(within(group()).getByText("Nog geen trainingen. Voer je eerste in.")).toBeInTheDocument();
    expect(container.querySelector('[data-state="empty"]')).toBeNull();
  });

  it("without a Garmin the lede 'Alles wat je horloge opnam' is not drawn; with a Garmin it is", async () => {
    await open(base({ "GET /api/workouts": json(workoutListPage1) }));
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.queryByText(/horloge/i)).not.toBeInTheDocument();
    cleanup();
    serve(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }) }));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.getByText(/horloge/i)).toBeInTheDocument();
  });

  it("a failed manual read draws no group and leaves the page (the Garmin list is the page)", async () => {
    serve(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/workouts/manual": problem(500, "X") }));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.queryByRole("region", { name: "Zelf ingevoerd" })).not.toBeInTheDocument();
  });
});

describe("Trainingen: the entry sheet", () => {
  it("opens empty, Afstand only for a run, ride, walk or swim", async () => {
    await open();
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    expect((sheet.getByLabelText("Datum") as HTMLInputElement).value).toBe(ADR_DAY);
    expect((sheet.getByLabelText("Minuten") as HTMLInputElement).value).toBe("");
    expect(sheet.queryByLabelText(/^Afstand/)).not.toBeInTheDocument();
    await pick(sheet, "Soort", "STRENGTH");
    expect(sheet.queryByLabelText(/^Afstand/)).not.toBeInTheDocument();
    await pick(sheet, "Soort", "RUN");
    expect(sheet.getByLabelText(/^Afstand/)).toBeInTheDocument();
  });

  it("B9: the kind is ONE answer track of all nine kinds with nothing chosen, and no select in the sheet", async () => {
    await open();
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    const radios = kinds(sheet).getAllByRole("radio");
    expect(radios.map((r) => r.textContent)).toEqual(["Kracht", "Hardlopen", "Basketbal", "Yoga", "Fietsen", "Wandelen", "Rekken en losmaken", "Zwemmen", "Anders"]);
    expect(radios.every((r) => r.getAttribute("aria-checked") === "false")).toBe(true);
    expect(sheet.queryByRole("combobox")).not.toBeInTheDocument();
  });

  it("W8: a kind without distance hides AND clears the distance, so it is never saved", async () => {
    const post = vi.fn(() => json({ id: 4, date: ADR_DAY, kind: "STRENGTH", title: null, minutes: 40, intensity: "EASY", distanceKm: null, planItem: null, createdAt: "x" }, 201));
    await open(base({ "POST /api/workouts/manual": post }));
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await pick(sheet, "Soort", "RUN");
    await userEvent.type(sheet.getByLabelText(/^Afstand/), "6,5");
    await pick(sheet, "Soort", "STRENGTH");
    await pick(sheet, "Soort", "WALK");
    expect((sheet.getByLabelText(/^Afstand/) as HTMLInputElement).value).toBe(""); // cleared, not just hidden
    await pick(sheet, "Soort", "STRENGTH");
    await userEvent.type(sheet.getByLabelText("Minuten"), "40");
    await userEvent.click(sheet.getByRole("radio", { name: "Rustig" }));
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(post).toHaveBeenCalled());
    expect((post.mock.calls[0] as unknown[])[0]).toMatchObject({ kind: "STRENGTH", distanceKm: null });
  });

  it("W8: the name counter shows from 50 characters as 'n / 60', not before", async () => {
    await open();
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    const title = sheet.getByLabelText("Naam (optioneel)");
    await userEvent.type(title, "x".repeat(49));
    expect(sheet.queryByText("49 / 60")).not.toBeInTheDocument();
    await userEvent.type(title, "x");
    expect(sheet.getByText("50 / 60")).toBeInTheDocument();
  });

  it("W9: the commit row is Annuleren (Plain) first, then Opslaan (Primary)", async () => {
    await open();
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    const row = sheet.getByRole("button", { name: "Opslaan" }).closest(".ng-commit") as HTMLElement;
    const buttons = within(row).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual(["Annuleren", "Opslaan"]);
    expect(buttons[0]).toHaveClass("wk-textbtn");
    expect(buttons[1]).toHaveClass("wk-primary");
  });

  it("saves with POST /api/workouts/manual and the group shows the new row without another read", async () => {
    const post = vi.fn(() => json({ id: 4, date: ADR_DAY, kind: "RUN", title: null, minutes: 40, intensity: "EASY", distanceKm: 6.5, planItem: null, createdAt: "x" }, 201));
    const { fetch } = await open(base({ "POST /api/workouts/manual": post }));
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await pick(sheet, "Soort", "RUN");
    await userEvent.type(sheet.getByLabelText("Minuten"), "40");
    await userEvent.click(sheet.getByRole("radio", { name: "Rustig" }));
    await userEvent.type(sheet.getByLabelText(/^Afstand/), "6,5");
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0]).toEqual([{ date: ADR_DAY, kind: "RUN", title: null, minutes: 40, intensity: "EASY", distanceKm: 6.5 }, expect.any(String)]);
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(within(screen.getByRole("region", { name: "Zelf ingevoerd" })).getAllByRole("listitem")).toHaveLength(4);
    expect(fetch.calls().filter((c) => c === "GET /api/workouts/manual")).toHaveLength(1);
  });

  it("an empty form is refused with a word under each field (E10) and nothing is sent", async () => {
    const { fetch } = await open();
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    expect(await sheet.findByText("Kies een soort.")).toBeInTheDocument();
    expect(sheet.getByText("Vul 1 tot 600 minuten in.")).toBeInTheDocument();
    expect(sheet.getByText("Kies hoe zwaar het was.")).toBeInTheDocument();
    expect(fetch.calls().some((c) => c.startsWith("POST"))).toBe(false);
  });

  it.each([
    ["kind", "Kies een soort."],
    ["date", "Kies vandaag of een dag in de laatste 31 dagen."],
    ["minutes", "Vul 1 tot 600 minuten in."],
    ["intensity", "Kies hoe zwaar het was."],
    ["distanceKm", "Vul een afstand in tussen 0,1 en 300 km, of laat hem leeg."],
    ["title", "Een naam van hoogstens 60 tekens."],
    ["planItem", "Dit staat niet meer zo in je week. Probeer het opnieuw vanuit Week."],
  ])("400 field %s reads as its own word under the sheet (E10)", async (field, word) => {
    await open(base({ "POST /api/workouts/manual": json({ code: "WORKOUT_INVALID", message: "x", field }, 400) }));
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await pick(sheet, "Soort", "RUN");
    await userEvent.type(sheet.getByLabelText("Minuten"), "40");
    await userEvent.click(sheet.getByRole("radio", { name: "Gewoon" }));
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    expect(await sheet.findByText(word)).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("W10: a 400 planItem is the sheet's general line, never the word under Naam", async () => {
    await open(base({ "POST /api/workouts/manual": json({ code: "WORKOUT_INVALID", message: "x", field: "planItem" }, 400) }));
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await pick(sheet, "Soort", "RUN");
    await userEvent.type(sheet.getByLabelText("Minuten"), "40");
    await userEvent.click(sheet.getByRole("radio", { name: "Gewoon" }));
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    const line = await sheet.findByRole("alert");
    expect(line).toHaveTextContent("Dit staat niet meer zo in je week. Probeer het opnieuw vanuit Week.");
    const name = sheet.getByLabelText("Naam (optioneel)");
    expect(name).not.toHaveAttribute("aria-invalid");
    expect(name.closest(".fa-field")?.querySelector(".fa-err")).toBeNull();
  });

  it("409 GARMIN_CONNECTED closes the sheet and reads the mode again: the entry gives way", async () => {
    let modes = 0;
    const functions = () => json(++modes === 1 ? functionsNone() : { ...functionsNone(), garmin: "CONNECTED" });
    await open(base({ "GET /api/functions": functions, "POST /api/workouts/manual": problem(409, "GARMIN_CONNECTED") }));
    await userEvent.click(screen.getByRole("button", { name: "Training invoeren" }));
    const sheet = await sheetOf();
    await pick(sheet, "Soort", "RUN");
    await userEvent.type(sheet.getByLabelText("Minuten"), "40");
    await userEvent.click(sheet.getByRole("radio", { name: "Gewoon" }));
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await waitFor(() => expect(screen.queryByRole("button", { name: "Training invoeren" })).not.toBeInTheDocument());
    // E30 (B2): the person is told why their input went, and the line stays after the mode re-read
    expect(screen.getByRole("alert")).toHaveTextContent("Er is al een Garmin gekoppeld.");
  });

  it("Escape closes the sheet; the focus goes back to the button that opened it", async () => {
    await open();
    const opener = screen.getByRole("button", { name: "Training invoeren" });
    await userEvent.click(opener);
    await sheetOf();
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(opener).toHaveFocus();
  });
});

describe("Trainingen: editing and deleting", () => {
  it("a row opens 'Training aanpassen' prefilled; Opslaan is PUT /api/workouts/manual/{id}", async () => {
    const put = vi.fn(() => json({ ...manualWorkouts().workouts[0], minutes: 50 }));
    await open(base({ "PUT /api/workouts/manual/3": put }));
    await userEvent.click(within(screen.getByRole("region", { name: "Zelf ingevoerd" })).getAllByRole("button", { name: /Hardlopen/ })[0]);
    const sheet = await sheetOf("Training aanpassen");
    expect(kinds(sheet).getByRole("radio", { name: "Hardlopen" })).toHaveAttribute("aria-checked", "true");
    expect((sheet.getByLabelText("Minuten") as HTMLInputElement).value).toBe("35");
    expect((sheet.getByLabelText(/^Afstand/) as HTMLInputElement).value).toBe("5,2");
    const minutes = sheet.getByLabelText("Minuten");
    await userEvent.clear(minutes);
    await userEvent.type(minutes, "50");
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(put).toHaveBeenCalled());
    expect(put.mock.calls[0]).toEqual([{ date: ADR_DAY, kind: "RUN", title: null, minutes: 50, intensity: "NORMAL", distanceKm: 5.2 }, expect.any(String)]);
  });

  it("Verwijderen confirms inline ('Deze training verwijderen?'), then DELETEs and drops the row", async () => {
    const del = vi.fn(() => new Response(null, { status: 204 }));
    const { fetch } = await open(base({ "DELETE /api/workouts/manual/1": del }));
    await userEvent.click(within(screen.getByRole("region", { name: "Zelf ingevoerd" })).getByRole("button", { name: /Beenendag/ }));
    const sheet = await sheetOf("Training aanpassen");
    await userEvent.click(sheet.getByRole("button", { name: "Verwijderen" }));
    const confirm = sheet.getByRole("group", { name: "Deze training verwijderen?" });
    expect(fetch.calls().some((c) => c.startsWith("DELETE"))).toBe(false); // nothing yet
    await userEvent.click(within(confirm).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(del).toHaveBeenCalled());
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(within(screen.getByRole("region", { name: "Zelf ingevoerd" })).queryByText(/Beenendag/)).not.toBeInTheDocument();
  });

  it("B11: 404 MANUAL_WORKOUT_NOT_FOUND on a save closes the sheet, says 'Deze training is er niet meer.' over the list and reloads it", async () => {
    let reads = 0;
    const list = () => json(++reads === 1 ? manualWorkouts() : { workouts: manualWorkouts().workouts.filter((m) => m.id !== 3) });
    const { fetch } = await open(base({ "GET /api/workouts/manual": list, "PUT /api/workouts/manual/3": problem(404, "MANUAL_WORKOUT_NOT_FOUND") }));
    await userEvent.click(within(screen.getByRole("region", { name: "Zelf ingevoerd" })).getAllByRole("button", { name: /Hardlopen/ })[0]);
    const sheet = await sheetOf("Training aanpassen");
    await userEvent.click(sheet.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const group = screen.getByRole("region", { name: "Zelf ingevoerd" });
    expect(within(group).getByRole("status")).toHaveTextContent("Deze training is er niet meer.");
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/workouts/manual")).toHaveLength(2));
    await waitFor(() => expect(within(group).getAllByRole("listitem")).toHaveLength(2));
  });

  it("W3: with a Garmin a manual row has no chevron and no sheet; a Plain Verwijderen asks inline, then DELETEs", async () => {
    const del = vi.fn(() => new Response(null, { status: 204 }));
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }), "DELETE /api/workouts/manual/1": del }));
    await screen.findByRole("link", { name: /Basketball/ });
    const group = screen.getByRole("region", { name: "Zelf ingevoerd" });
    expect(group.querySelector(".ui-chev")).toBeNull();
    expect(within(group).queryByRole("button", { name: /^Beenendag/ })).not.toBeInTheDocument(); // a row is no button
    await userEvent.click(within(group).getByRole("button", { name: /Verwijderen: Beenendag/ }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    const confirm = within(group).getByRole("group", { name: "Deze training verwijderen?" });
    expect(within(confirm).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Verwijderen"]);
    await userEvent.click(within(confirm).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(del).toHaveBeenCalled());
    await waitFor(() => expect(within(group).queryByText(/Beenendag/)).not.toBeInTheDocument());
  });

  it("ruling 2: the open delete confirm is one row-spanning block: a direct child of the table's list, and its CSS outranks the subgrid row rule", async () => {
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }) }));
    await screen.findByRole("link", { name: /Basketball/ });
    const group = screen.getByRole("region", { name: "Zelf ingevoerd" });
    await userEvent.click(within(group).getByRole("button", { name: /Verwijderen: Beenendag/ }));
    const li = within(group).getByRole("group", { name: "Deze training verwijderen?" }).closest("li") as HTMLElement;
    expect(li).toHaveClass("ng-item-confirm");
    expect(li.parentElement).toHaveClass("ng-list");
    expect(li.parentElement?.parentElement).toHaveClass("ng-wtable");
    // jsdom has no cascade: the stylesheet itself must carry a confirm rule at least as specific as `.ng-wtable > .ng-list > li`
    const css = readFileSync(resolve(__dirname, "../../components/nogarmin/nogarmin.css"), "utf8");
    expect(css).toMatch(/\.ng-wtable > \.ng-list > li\.ng-item-confirm\s*\{[^}]*display:\s*block/);
  });

  it("E41: the newest 20 manual workouts, then 'Toon alle {n}' shows the rest without another read", async () => {
    const many = Array.from({ length: 23 }, (_, i) => ({ ...manualWorkouts().workouts[0], id: 100 + i, title: `Sessie ${i + 1}` }));
    const { fetch } = await open(base({ "GET /api/workouts/manual": json({ workouts: many }) }));
    const group = screen.getByRole("region", { name: "Zelf ingevoerd" });
    expect(within(group).getAllByRole("listitem")).toHaveLength(20);
    await userEvent.click(within(group).getByRole("button", { name: "Toon alle 23" }));
    expect(within(group).getAllByRole("listitem")).toHaveLength(23);
    expect(fetch.calls().filter((c) => c === "GET /api/workouts/manual")).toHaveLength(1);
  });
});

describe("Trainingen: the page without a Garmin (O3 fixes)", () => {
  it("E31: NONE and PENDING read 'Trainingen die je zelf invoert.' as the lede; CONNECTED keeps its own", async () => {
    await open(base({ "GET /api/workouts": json(workoutListPage1) }));
    expect(screen.getByText("Trainingen die je zelf invoert.")).toBeInTheDocument();
    cleanup();
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "PENDING" }) }));
    expect(screen.getByText("Trainingen die je zelf invoert.")).toBeInTheDocument();
    cleanup();
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }) }));
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.queryByText("Trainingen die je zelf invoert.")).not.toBeInTheDocument();
  });

  it("B13: PENDING draws no Garmin empty line either", async () => {
    const { container } = await open(base({ "GET /api/functions": json({ ...functionsNone(), garmin: "PENDING" }) }));
    await waitFor(() => expect(container.querySelector(".wl-status[role=status]")).toBeNull());
    expect(container.querySelector('[data-state="empty"]')).toBeNull();
  });

  it("E39: with old Garmin rows and nothing entered, the group has its header and door but no empty line", async () => {
    const { group } = await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/workouts/manual": json({ workouts: [] }) }));
    await screen.findByRole("link", { name: /Basketball/ });
    expect(within(group()).getByRole("button", { name: "Training invoeren" })).toBeInTheDocument();
    expect(within(group()).queryByText("Nog geen trainingen. Voer je eerste in.")).not.toBeInTheDocument();
  });

  it("B12: without a Garmin the Kracht door shows only with advice or exercises; with a Garmin always", async () => {
    await open(base({ "GET /api/workouts": json(workoutListPage1) }));
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.queryByRole("link", { name: /Kracht/ })).not.toBeInTheDocument();
    cleanup();
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/strength": json({ advice: [], exercises: [{ id: 1 }] }) }));
    expect(await screen.findByRole("link", { name: /Kracht/ })).toBeInTheDocument();
    cleanup();
    await open(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }) }));
    expect(await screen.findByRole("link", { name: /Kracht/ })).toBeInTheDocument();
  });

  it("W6 (fix 2): while the mode is unknown only the lede and the manual group wait; the Garmin list renders at once", async () => {
    let answer: (r: Response) => void = () => undefined;
    serve(base({ "GET /api/workouts": json(workoutListPage1), "GET /api/functions": () => new Promise<Response>((r) => (answer = r)) as unknown as Response }));
    const view = render(<WorkoutList />);
    expect(await screen.findByRole("link", { name: /Basketball/ })).toBeInTheDocument(); // the list does not wait
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByText(/horloge/i)).not.toBeInTheDocument();
    expect(screen.queryByText("Trainingen die je zelf invoert.")).not.toBeInTheDocument();
    expect(view.container.querySelector(".wl-lede-hold")).not.toBeNull(); // the lede's line is reserved
    expect(screen.queryByRole("region", { name: "Zelf ingevoerd" })).not.toBeInTheDocument();
    answer(json(functionsNone()));
    expect(await screen.findByText("Trainingen die je zelf invoert.")).toBeInTheDocument();
    const own = await screen.findByRole("region", { name: "Zelf ingevoerd" });
    expect(own.compareDocumentPosition(view.container.querySelector(".ui-wlist")!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("W6: while the mode is unknown an empty Garmin list draws no Garmin empty line (it would be wrong for NONE)", async () => {
    let answer: (r: Response) => void = () => undefined;
    serve(base({ "GET /api/functions": () => new Promise<Response>((r) => (answer = r)) as unknown as Response }));
    const view = render(<WorkoutList />);
    await waitFor(() => expect(view.container.querySelector(".wl-status[role=status]")).toBeNull()); // the Garmin read landed
    await new Promise((r) => setTimeout(r, 30));
    expect(view.container.querySelector('[data-state="empty"]')).toBeNull();
    answer(json({ ...functionsNone(), garmin: "CONNECTED" }));
    await waitFor(() => expect(view.container.querySelector('[data-state="empty"]')).not.toBeNull());
  });

  it("C10 (E39): while the Garmin list loads, NONE with nothing entered shows no 'Nog geen trainingen' yet", async () => {
    let answer: (r: Response) => void = () => undefined;
    serve(base({ "GET /api/workouts": () => new Promise<Response>((r) => (answer = r)) as unknown as Response, "GET /api/workouts/manual": json({ workouts: [] }) }));
    render(<WorkoutList />);
    const own = await screen.findByRole("region", { name: "Zelf ingevoerd" });
    await new Promise((r) => setTimeout(r, 30));
    expect(within(own).queryByText("Nog geen trainingen. Voer je eerste in.")).not.toBeInTheDocument();
    answer(json(workoutListEmpty));
    expect(await within(own).findByText("Nog geen trainingen. Voer je eerste in.")).toBeInTheDocument();
  });
});
