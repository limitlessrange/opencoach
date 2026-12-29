// ADR 0051 H5 and 8.2 (the switch "Hulp bij plannen" in Instellingen > Functies, look g): directly under Weekplan, hidden while Weekplan is off or
// the server sends no `planning`; a tap saves; the result line says what comes (M5); a failed save has "Opnieuw" with the focus on the switch.
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import type { FunctionsView } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json, problem, type Routes } from "../week/fixtures";
import { askView, neverView, noView, server, weekOffView, withoutPlanning, withPlanning, writes, yesView } from "./harness";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => new URLSearchParams() }));

const P = () => dictionaries.en.planning.words;
const O = () => dictionaries.en.onboarding.words;
const user = () => userEvent.setup();
const sw = () => screen.getByRole("switch", { name: P()["planning.name"] });
const rowOf = () => document.querySelector('[data-fn="planning"]') as HTMLElement;

async function open(view: FunctionsView, over: Routes = {}) {
  const s = server(view, {
    "GET /api/food/body": json({ body: null }),
    "PUT /api/functions/week": (body) => {
      const on = (body as { on: boolean }).on;
      s.state.view = { ...s.state.view, week: { on, why: null } };
      return json(s.state.view);
    },
    ...over,
  });
  render(<FunctionsSettings />);
  await screen.findByText(O()["fn.settings.lede"]);
  return s;
}

beforeEach(() => {
  localStorage.clear();
  vi.useFakeTimers({ toFake: ["Date"] }); // the words depend on the weekday: a Friday
  vi.setSystemTime(new Date("2027-01-08T12:00:00"));
});
afterEach(() => vi.useRealTimers());

describe("the row", () => {
  it("sits directly under Weekplan, before Eten, with its two consequence lines", async () => {
    await open(neverView());
    const week = document.querySelector('[data-fn="week"]') as HTMLElement;
    expect(week.contains(rowOf())).toBe(true);
    expect(within(rowOf()).getByText(P()["planning.on"])).toBeInTheDocument();
    expect(within(rowOf()).getByText(P()["planning.off"])).toBeInTheDocument();
  });

  it("reflects the stored answer: on, off", async () => {
    await open(yesView());
    expect(sw()).toBeChecked();
  });
  it("off when the stored answer is off", async () => {
    await open(noView());
    expect(sw()).not.toBeChecked();
  });

  it("hidden while Weekplan is off", async () => {
    await open(weekOffView());
    expect(screen.queryByRole("switch", { name: P()["planning.name"] })).toBeNull();
  });

  it("no row for a server without `planning`", async () => {
    await open(withoutPlanning(yesView()));
    expect(rowOf()).toBeNull();
  });

  it("Weekplan's own tap: the row goes with the answer and comes back if the save fails", async () => {
    let fail = false;
    await open(yesView(), { "PUT /api/functions/week": () => (fail ? problem(500, "INTERNAL_ERROR") : json(weekOffView())) });
    fail = true;
    await user().click(screen.getByRole("switch", { name: O()["fn.week"] }));
    await screen.findByText(O()["fn.saveFailed"], { exact: false });
    expect(sw()).toBeInTheDocument();
  });

  it("Weekplan turned off: the row goes with the answer", async () => {
    await open(yesView(), { "PUT /api/functions/week": () => json(weekOffView()) });
    await user().click(screen.getByRole("switch", { name: O()["fn.week"] }));
    await waitFor(() => expect(screen.queryByRole("switch", { name: P()["planning.name"] })).toBeNull());
  });
});

describe("a tap", () => {
  it("on saves {on:true} and the line says when the proposal comes (Friday, nextOn Sunday: sunday)", async () => {
    const s = await open(neverView());
    await user().click(sw());
    await waitFor(() => expect(sw()).toBeChecked());
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":true}']);
    const done = await screen.findByText(P()["planning.done.on.sunday"]);
    expect(done.textContent).toContain(`Sunday around${String.fromCharCode(0xa0)}18:00`); // "rond 18:00" never breaks over two lines
  });

  it("off saves {on:false} with the off line", async () => {
    const s = await open(yesView());
    await user().click(sw());
    await waitFor(() => expect(sw()).not.toBeChecked());
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":false}']);
    expect(await screen.findByText(P()["planning.done.off"])).toBeInTheDocument();
  });

  it("Weekplan off: there is no row to tap (the 'both turned on' line belongs to the card, see Once.test.tsx)", async () => {
    await open(weekOffView());
    expect(rowOf()).toBeNull();
  });

  it("the words follow the day: on the day itself 'this evening', on a Sunday 'next Sunday'", async () => {
    vi.setSystemTime(new Date("2027-01-08T12:00:00"));
    const a = await open(withPlanning(neverView(), { nextOn: "2027-01-08" }));
    await user().click(sw());
    expect(await screen.findByText(P()["planning.done.on.tonight"])).toBeInTheDocument();
    void a;
    cleanup();
    vi.setSystemTime(new Date("2027-01-10T12:00:00"));
    await open(withPlanning(neverView(), { nextOn: "2027-01-17" }));
    await user().click(sw());
    expect(await screen.findByText(P()["planning.done.on.next"])).toBeInTheDocument();
  });

  it("one result line at a time: a late help answer after a Weekplan tap does not write its line", async () => {
    let release: (r: Response) => void = () => undefined;
    await open(neverView(), {
      "PUT /api/functions/planning": () => new Promise<Response>((r) => (release = r)),
      "PUT /api/functions/week": () => json(neverView()),
    });
    const u = user();
    await u.click(sw());
    await u.click(screen.getByRole("switch", { name: O()["fn.week"] }));
    await act(async () => release(json(withPlanning(neverView(), { on: true, chosen: true, ask: false }))));
    await waitFor(() => expect(document.querySelectorAll(".fn-result").length).toBe(1));
    expect(screen.queryByText(P()["planning.done.on.sunday"])).toBeNull();
  });

  it("one result line at a time: Energie switched on through its consent sheet takes the help line away", async () => {
    const E = dictionaries.en.energy.words;
    const s = await open(neverView(), {
      "GET /api/display": json({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" }),
      "GET /api/energy/consent": json({ version: "energie-2", acceptedVersion: null, acceptedAt: null }),
      "POST /api/energy/consent": json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T08:00:00Z" }),
      "PUT /api/energy/settings": json({ heartRateMedication: true, threshold: 25 }),
      "PUT /api/functions/energy": () => {
        s.state.view = { ...s.state.view, energy: { on: true, why: null, consent: "CURRENT" } };
        return json(s.state.view);
      },
    });
    const u = user();
    await u.click(sw());
    expect(await screen.findByText(P()["planning.done.on.sunday"])).toBeInTheDocument();
    await u.click(screen.getByRole("switch", { name: E["fn.energy"] }));
    const dialog = await screen.findByRole("dialog");
    await u.click(within(dialog).getByRole("button", { name: E["energy.consent.agree"] }));
    await u.click(await within(dialog).findByRole("button", { name: E["energy.med.yes"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await waitFor(() => expect(screen.getByRole("switch", { name: E["fn.energy"] })).toBeChecked());
    expect(document.querySelectorAll(".fn-result").length).toBe(1);
    expect(screen.queryByText(P()["planning.done.on.sunday"])).toBeNull();
  });

  it("a failed save: 'Opnieuw' with the focus on the switch; the retry saves", async () => {
    let fail = true;
    await open(neverView(), {
      "PUT /api/functions/planning": (body) => (fail ? problem(500, "INTERNAL_ERROR") : json(withPlanning(askView(), { on: (body as { on: boolean }).on, chosen: true, ask: false }))),
    });
    await user().click(sw());
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    fail = false;
    await user().click(retry);
    expect(await screen.findByText(P()["planning.done.on.sunday"])).toBeInTheDocument();
    expect(document.activeElement).toBe(sw());
  });

  it("the demo server refuses: the demo line, not 'Opnieuw'", async () => {
    await open(neverView(), { "PUT /api/functions/planning": () => json({ code: "DEMO_READ_ONLY" }, 403) });
    await user().click(sw());
    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toBe(dictionaries.en.auth.demo.readOnly);
    expect(screen.queryByRole("button", { name: O()["fn.retry"] })).toBeNull();
  });

  it("the newest tap owns the line: on then off ends with the off line only", async () => {
    await open(neverView());
    const u = user();
    await u.click(sw());
    await u.click(sw());
    await waitFor(() => expect(sw()).not.toBeChecked());
    expect(await screen.findByText(P()["planning.done.off"])).toBeInTheDocument();
    expect(screen.queryByText(P()["planning.done.on.sunday"])).toBeNull();
  });
});
