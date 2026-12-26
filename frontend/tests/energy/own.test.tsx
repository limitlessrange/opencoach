// ADR 0034 section 4.4 and design 6.3: "Eigen activiteiten · n van 5" in Instellingen > Energie (list, edit, delete behind a second
// step, 404 re-reads) and the grid's full-limit line that leads there.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { LogGridSheet } from "@/components/energy/EnergyLogSheets";
import { EnergySettings } from "@/components/settings/EnergySettings";
import type { EnergyOwnCategory, FunctionsView } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json, problem, serve, empty, type Routes } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

const E = () => dictionaries.en.energy.words;
const on = (): FunctionsView => functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 });
const notify = {
  enabled: true,
  types: { workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: false },
  weighCadence: "WEEKLY",
  suggestedWeighCadence: "WEEKLY",
  weighDays: [],
  hidden: [],
  quietFrom: "21:30",
  quietTo: "07:00",
  dailyCap: 2,
  details: false,
  pausedUntil: null,
  language: "en",
};
const FIXED = ["VISIT", "GROCERIES", "THERAPY", "NAP", "REST", "SCREEN"];
const walk: EnergyOwnCategory = { id: 1, name: "Wandelen", icon: "WALK" };
const read: EnergyOwnCategory = { id: 2, name: "Lezen", icon: "BOOK" };
const cats = (own: EnergyOwnCategory[]) => json({ fixed: FIXED, own, ownMax: 5 });
const writes = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls
    .filter((c) => ((c[1] as RequestInit | undefined)?.method ?? "GET") !== "GET")
    .map((c) => `${(c[1] as RequestInit).method} ${c[0]} ${String((c[1] as RequestInit).body ?? "")}`);
const reads = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => c[0] === "/api/energy/categories" && ((c[1] as RequestInit | undefined)?.method ?? "GET") === "GET").length;

function server(over: Routes = {}) {
  return serve({
    "GET /api/functions": json(on()),
    "GET /api/display": json({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" }),
    "GET /api/energy/settings": json({ heartRateMedication: null, threshold: 25 }),
    "GET /api/energy/consent": json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T08:00:00Z" }),
    "GET /api/notifications/settings": json(notify),
    ...over,
  });
}
const heading = (n: number) => screen.findByRole("heading", { name: `${E()["energy.own.listTitle"]} · ${E()["energy.own.count"].replace("{n}", String(n))}` });

/** The second step of the delete: a group named after the verb and the activity. */
const confirm = (dialog: HTMLElement) => within(dialog).getByRole("group", { name: new RegExp(`^${E()["energy.delete"]}`) });

afterEach(() => {
  window.location.hash = "";
});

describe("Instellingen > Energie > Eigen activiteiten", () => {
  it("lists the active own activities with their count", async () => {
    server({ "GET /api/energy/categories": cats([walk, read]) });
    render(<EnergySettings />);
    expect(await heading(2)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Wandelen" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lezen" })).toBeInTheDocument();
    expect(screen.queryByText(E()["energy.own.limitHere"])).toBeNull();
  });

  it("at five the section says so", async () => {
    const five = [1, 2, 3, 4, 5].map((id): EnergyOwnCategory => ({ id, name: `Eigen ${id}`, icon: "STAR" }));
    server({ "GET /api/energy/categories": cats(five) });
    render(<EnergySettings />);
    expect(await heading(5)).toBeInTheDocument();
    expect(screen.getByText(E()["energy.own.limitHere"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: E()["energy.cat.add"] })).toBeNull();
  });

  it("without an own activity there is the count and the add row; making one saves it and logs nothing", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([]), "POST /api/energy/categories": (b) => json({ id: 7, ...(b as object) }, 201) });
    render(<EnergySettings />);
    expect(await heading(0)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: E()["energy.cat.add"] }));
    const dialog = screen.getByRole("dialog");
    expect(within(dialog).queryByRole("button", { name: E()["energy.own.saveLog"] })).toBeNull();
    expect(within(dialog).queryByText(E()["energy.own.after"].split("{name}")[1].trim(), { exact: false })).toBeNull();
    await userEvent.type(within(dialog).getByLabelText(E()["energy.own.name"]), "Lezen");
    await userEvent.click(within(dialog).getByRole("radio", { name: E()["energy.own.icon.BOOK"] }));
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.save"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await heading(1)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lezen" })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['POST /api/energy/categories {"name":"Lezen","icon":"BOOK"}']);
    expect(reads(fetch)).toBe(1); // the answer is the new list state: no follow-up read
  });

  it("a fifth one made on another device: the form says there are five and the list reads them", async () => {
    const four = [1, 2, 3, 4].map((id): EnergyOwnCategory => ({ id, name: `Eigen ${id}`, icon: "STAR" }));
    let n = 0;
    server({
      "GET /api/energy/categories": () => cats(++n === 1 ? four : [...four, { id: 5, name: "Eigen 5", icon: "STAR" }]),
      "POST /api/energy/categories": problem(409, "CATEGORY_LIMIT"),
    });
    render(<EnergySettings />);
    await heading(4);
    await userEvent.click(screen.getByRole("button", { name: E()["energy.cat.add"] }));
    const dialog = screen.getByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText(E()["energy.own.name"]), "Lezen");
    await userEvent.click(within(dialog).getByRole("radio", { name: E()["energy.own.icon.BOOK"] }));
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.save"] }));
    expect(await within(dialog).findByText(E()["energy.own.limitHere"])).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole("button", { name: E()["energy.cat.add"], hidden: true })).toBeNull());
    expect(screen.getByRole("dialog")).toBeInTheDocument(); // what was typed stays
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.cancel"] }));
    await waitFor(async () => expect(await heading(5)).toHaveFocus()); // the add row it was opened from is gone
  });

  it("an empty new form says both things that are missing at once", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([]) });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: E()["energy.cat.add"] }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.save"] }));
    expect(within(dialog).getByText(E()["energy.own.error.name"])).toBeInTheDocument();
    expect(within(dialog).getByText(E()["energy.own.error.icon"])).toBeInTheDocument();
    expect(writes(fetch)).toEqual([]);
  });

  it("the late answer of a form that was cancelled leaves the form that is open now alone", async () => {
    let answer: (r: Response) => void = () => undefined;
    server({ "GET /api/energy/categories": cats([walk]), "POST /api/energy/categories": (() => new Promise<Response>((r) => (answer = r))) as never });
    render(<EnergySettings />);
    await heading(1);
    await userEvent.click(screen.getByRole("button", { name: E()["energy.cat.add"] }));
    await userEvent.type(screen.getByLabelText(E()["energy.own.name"]), "Lezen");
    await userEvent.click(screen.getByRole("radio", { name: E()["energy.own.icon.BOOK"] }));
    await userEvent.click(screen.getByRole("button", { name: E()["energy.save"] }));
    await userEvent.click(screen.getByRole("button", { name: E()["energy.cancel"] }));
    await userEvent.click(screen.getByRole("button", { name: "Wandelen" }));
    const name = screen.getByLabelText(E()["energy.own.name"]);
    await userEvent.clear(name);
    await userEvent.type(name, "Wandeling");
    answer(json({ id: 7, name: "Lezen", icon: "BOOK" }, 201));
    await waitFor(() => expect(screen.getByRole("button", { name: "Lezen", hidden: true })).toBeInTheDocument());
    await new Promise((r) => setTimeout(r, 5)); // the focus would move after a tick
    expect(screen.getByLabelText(E()["energy.own.name"])).toHaveValue("Wandeling");
    expect(name).toHaveFocus();
  });

  it("a failed read says so and retries", async () => {
    let n = 0;
    server({ "GET /api/energy/categories": () => (++n === 1 ? problem(500, "BOOM") : cats([walk])) });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: dictionaries.en.home.retry }));
    expect(await heading(1)).toBeInTheDocument();
  });

  it("a row opens the form prefilled; Opslaan does a PUT and the list shows the answer", async () => {
    const fetch = server({
      "GET /api/energy/categories": cats([walk, read]),
      "PUT /api/energy/categories/1": (b) => json({ id: 1, ...(b as object) }),
    });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    const dialog = screen.getByRole("dialog");
    const name = within(dialog).getByLabelText(E()["energy.own.name"]);
    expect(name).toHaveValue("Wandelen");
    expect(within(dialog).getByRole("radio", { name: E()["energy.own.icon.WALK"] })).toBeChecked();
    await userEvent.clear(name);
    await userEvent.type(name, "Fietsen");
    await userEvent.click(within(dialog).getByRole("radio", { name: E()["energy.own.icon.CAR"] }));
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.save"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(writes(fetch)).toEqual(['PUT /api/energy/categories/1 {"name":"Fietsen","icon":"CAR"}']);
    expect(screen.getByRole("button", { name: "Fietsen" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Wandelen" })).toBeNull();
    expect(reads(fetch)).toBe(1); // the write's 200 is the new state: no follow-up read
  });

  it("an existing name is said under the field and the sheet stays", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([walk, read]), "PUT /api/energy/categories/1": problem(409, "CATEGORY_EXISTS") });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    await userEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: E()["energy.save"] }));
    expect(await screen.findByText(E()["energy.own.error.exists"])).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(writes(fetch)).toHaveLength(1);
    expect(reads(fetch)).toBe(1); // a refusal changed nothing: no re-read
  });

  it("a 5xx on delete says so, keeps the confirm step and sends one read", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([walk]), "DELETE /api/energy/categories/1": problem(500, "BOOM") });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    await userEvent.click(within(confirm(dialog)).getByRole("button", { name: E()["energy.delete"] }));
    expect(await screen.findByText(E()["energy.saveFailed"])).toBeInTheDocument();
    expect(confirm(dialog)).toBeInTheDocument();
    await waitFor(() => expect(reads(fetch)).toBe(2));
    expect(writes(fetch)).toEqual(["DELETE /api/energy/categories/1 "]);
  });

  it("a failed save whose re-read shows the activity gone closes the sheet", async () => {
    let n = 0;
    server({
      "GET /api/energy/categories": () => (++n === 1 ? cats([walk, read]) : cats([read])),
      "PUT /api/energy/categories/1": problem(500, "BOOM"),
    });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    await userEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: E()["energy.save"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(screen.queryByRole("button", { name: "Wandelen" })).toBeNull();
  });

  it("a failed save says so, keeps the sheet and sends one read", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([walk]), "PUT /api/energy/categories/1": problem(500, "BOOM") });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    await userEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: E()["energy.save"] }));
    expect(await screen.findByText(E()["energy.saveFailed"])).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    await waitFor(() => expect(reads(fetch)).toBe(2));
  });

  it("delete needs a second step, says what stays, and only then does the DELETE", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([walk, read]), "DELETE /api/energy/categories/1": empty(204) });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    expect(writes(fetch)).toEqual([]); // the first tap deleted nothing
    expect(within(dialog).getByText(E()["energy.own.delete.note"])).toBeInTheDocument();
    expect(within(confirm(dialog)).getByRole("button", { name: E()["energy.cancel"] })).toHaveFocus(); // the safe choice has the focus
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(writes(fetch)).toEqual(["DELETE /api/energy/categories/1 "]);
    expect(screen.queryByRole("button", { name: "Wandelen" })).toBeNull();
    expect(await heading(1)).toBeInTheDocument();
    expect(reads(fetch)).toBe(1);
  });

  it("Annuleren in the second step deletes nothing and brings the verb back", async () => {
    const fetch = server({ "GET /api/energy/categories": cats([walk]) });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    await userEvent.click(within(confirm(dialog)).getByRole("button", { name: E()["energy.cancel"] }));
    expect(within(dialog).getByRole("button", { name: E()["energy.delete"] })).toBeInTheDocument();
    expect(within(dialog).queryByText(E()["energy.own.delete.note"])).toBeNull();
    expect(writes(fetch)).toEqual([]);
  });

  it("a 404 on delete means it is gone: the list is read again and the sheet closes", async () => {
    let n = 0;
    const fetch = server({
      "GET /api/energy/categories": () => (++n === 1 ? cats([walk, read]) : cats([read])), // gone on another device
      "DELETE /api/energy/categories/1": problem(404, "CATEGORY_NOT_FOUND"),
    });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Wandelen" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.delete"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await heading(1)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Wandelen" })).toBeNull();
    expect(reads(fetch)).toBe(2);
  });

  it("the deep link #eigen puts the focus on the section heading", async () => {
    window.location.hash = "#eigen";
    server({ "GET /api/energy/categories": cats([walk]) });
    render(<EnergySettings />);
    const h = await heading(1);
    await waitFor(() => expect(h).toHaveFocus());
  });

  it("without the deep link the heading does not take the focus", async () => {
    server({ "GET /api/energy/categories": cats([walk]) });
    render(<EnergySettings />);
    const h = await heading(1);
    expect(h).not.toHaveFocus();
  });
});

describe("the grid at the limit", () => {
  it("the full-limit line is a link to the own-activities section", () => {
    const own = [1, 2, 3, 4, 5].map((id): EnergyOwnCategory => ({ id, name: `Eigen ${id}`, icon: "STAR" }));
    render(<LogGridSheet cats={{ fixed: FIXED as never, own, ownMax: 5 }} yesterday={false} onPick={() => undefined} onAdd={() => undefined} onClose={() => undefined} />);
    expect(screen.getByRole("link", { name: E()["energy.log.limit"] })).toHaveAttribute("href", "/settings/energie#eigen");
    expect(screen.queryByRole("button", { name: E()["energy.cat.add"] })).toBeNull();
  });
});
