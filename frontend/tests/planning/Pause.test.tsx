// ADR 0051 step 2, section 8.2 (the paused row in Functies, look g and M11) and the door "Kies dagen" of section 9.2: Instellingen > Coach opens with
// the form at "Vaste trainingen".
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import type { CoachProfile, FunctionsView } from "@/lib/api";
import { connection, integrations, json, problem, profile, serve, weight, type Routes } from "../week/fixtures";
import { server, withPlanning, yesView } from "./harness";
import { held, O, P, plain, W, WK } from "./weekHarness";

const nav = vi.hoisted(() => ({ search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => nav.search }));

const pausedView = (): FunctionsView => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0051-fixtures/functions-planning-paused.json"), "utf8")) as FunctionsView;
const PLANNING = "PUT /api/functions/planning";
const user = () => userEvent.setup();
const row = () => document.querySelector('[data-fn="planning"]') as HTMLElement;
const sw = () => screen.getByRole("switch", { name: P()["planning.name"] });
const again = () => within(row()).getByRole("button", { name: W()["planning.resume"] });
const pauseLine = () => within(row()).queryByText(W()["planning.paused"]);

async function open(view: FunctionsView, over: Routes = {}) {
  const s = server(view, { "GET /api/food/body": json({ body: null }), ...over });
  render(<FunctionsSettings />);
  await screen.findByText(O()["fn.settings.lede"]);
  return s;
}

beforeEach(() => {
  localStorage.clear();
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-02T12:00:00")); // the Wednesday before the fixture's `nextOn`
});
afterEach(() => vi.useRealTimers());

describe("Functies while the proposal is paused", () => {
  it("the switch stays on; the line and 'Send again' stand under it, outside the switch's label", async () => {
    await open(pausedView());
    expect(sw()).toBeChecked();
    expect(pauseLine()).toBeInTheDocument();
    expect(again().closest("label")).toBeNull();
    expect(pauseLine()?.closest("label")).toBeNull();
    expect(again()).toHaveAccessibleDescription(W()["planning.paused"]);
  });

  it("the pause line is the only line and describes the switch; after 'Send again' the ordinary line does, with the result under it", async () => {
    await open(pausedView(), { [PLANNING]: () => json(withPlanning(pausedView(), { paused: false })) });
    expect(row().textContent).not.toContain(P()["planning.on"]);
    expect(row().textContent).not.toContain(P()["planning.off"]);
    expect(sw()).toHaveAccessibleDescription(W()["planning.paused"]);
    await user().click(again());
    expect(await screen.findByText(W()["planning.resumed"])).toBeInTheDocument();
    expect(within(row()).getByText(P()["planning.on"])).toHaveAttribute("data-shown", "true");
    expect(sw()).toHaveAccessibleDescription(P()["planning.on"]);
  });

  it("a tap on the pause line does not flip the switch", async () => {
    const s = await open(pausedView());
    await user().click(pauseLine() as HTMLElement);
    expect(sw()).toBeChecked();
    expect(s.fetch.calls()).not.toContain(PLANNING);
  });

  it.each([
    ["false", () => withPlanning(pausedView(), { paused: false })],
    ["missing (a server of step 1)", yesView],
  ])("paused %s: no pause line", async (_n, view) => {
    await open(view());
    expect(sw()).toBeChecked();
    expect(pauseLine()).toBeNull();
    expect(within(row()).queryByRole("button")).toBeNull();
  });

  it("'Send again' saves the yes; the answer ends the pause: the resumed words, and the focus goes to the switch", async () => {
    const sent: unknown[] = [];
    await open(pausedView(), {
      [PLANNING]: (body) => {
        sent.push(body);
        return json(withPlanning(pausedView(), { paused: false }));
      },
    });
    await user().click(again());
    expect(sent).toEqual([{ on: true }]);
    expect(await screen.findByText(W()["planning.resumed"])).toHaveAttribute("role", "status");
    expect(pauseLine()).toBeNull();
    expect(sw()).toBeChecked();
    await waitFor(() => expect(document.activeElement).toBe(sw()));
  });

  it("on the Sunday itself before 18:00: 'this evening'", async () => {
    vi.setSystemTime(new Date("2026-12-06T12:00:00"));
    await open(pausedView(), { [PLANNING]: () => json(withPlanning(pausedView(), { paused: false })) });
    await user().click(again());
    await waitFor(() => expect(plain(row().querySelector(".fn-result")?.textContent)).toBe(P()["planning.done.on.tonight"]));
  });

  it("while it saves the pause line stays and a second tap sends nothing", async () => {
    const { h, route } = held();
    await open(pausedView(), { [PLANNING]: route });
    await user().click(again());
    expect(pauseLine()).toBeInTheDocument();
    expect(again()).toHaveAttribute("aria-busy", "true");
    expect(again()).toHaveAttribute("aria-disabled", "true");
    await user().click(again());
    expect(h.asked).toBe(1);
    await h.release(json(withPlanning(pausedView(), { paused: false })));
    expect(pauseLine()).toBeNull();
  });

  it("an answer that lands while the person is on another switch leaves the focus there", async () => {
    const { h, route } = held();
    await open(pausedView(), { [PLANNING]: route });
    await user().click(again());
    const food = screen.getByRole("switch", { name: O()["fn.food"] });
    act(() => food.focus());
    await h.release(json(withPlanning(pausedView(), { paused: false })));
    expect(document.activeElement).toBe(food);
  });

  it("failed: 'Not saved.' and 'Try again', the pause line stays; again saves with the focus on 'Send again' first", async () => {
    let bad = true;
    const { h, route } = held();
    await open(pausedView(), { [PLANNING]: () => (bad ? problem(500, "INTERNAL_ERROR") : route()) });
    await user().click(again());
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    expect(pauseLine()).toBeInTheDocument();
    expect(sw()).toBeChecked();
    bad = false;
    await user().click(retry);
    expect(document.activeElement).toBe(again());
    await h.release(json(withPlanning(pausedView(), { paused: false })));
    expect(await screen.findByText(W()["planning.resumed"])).toBeInTheDocument();
  });

  it("switching the help off while it is paused: the pause goes at once, and the ordinary off line comes", async () => {
    const { h, route } = held();
    await open(pausedView(), { [PLANNING]: route });
    await user().click(sw());
    expect(pauseLine()).toBeNull();
    expect(sw()).toHaveAccessibleDescription(P()["planning.off"]);
    await h.release(json(withPlanning(pausedView(), { on: false, paused: false })));
    expect(await screen.findByText(P()["planning.done.off"])).toBeInTheDocument();
  });

  it("the switch turned on after 'Send again' says its own words, not those of the pause", async () => {
    await open(pausedView(), { [PLANNING]: (b) => json(withPlanning(pausedView(), { on: (b as { on: boolean }).on, paused: false })) });
    await user().click(again());
    await screen.findByText(W()["planning.resumed"]);
    await user().click(sw());
    await screen.findByText(P()["planning.done.off"]);
    await user().click(sw());
    await waitFor(() => expect(plain(row().querySelector(".fn-result")?.textContent)).toBe(P()["planning.done.on.sunday"]));
  });
});

describe("'Choose days' opens Instellingen > Coach at the fixed sessions", () => {
  const openCoach = async (p: CoachProfile, coachOff = false) => {
    serve({
      "GET /api/integrations": json(integrations(coachOff ? { coach: { provider: "openai-compatible", available: false, enabled: false, providerName: null } } : {})),
      "GET /api/coach/profile": json(p),
      "GET /api/coach/connection": json(connection()),
      "GET /api/weight": json(weight()),
    });
    render(<CoachSettings />);
    await screen.findByRole("heading", { name: WK()["profile.title"] });
  };
  const session = { weekday: "TUESDAY", start: "19:30", minutes: 90, kind: "BASKETBALL", intensity: "HARD" } as unknown as CoachProfile["fixedSessions"][number];

  it("the form is open with the focus on 'add', also with the coach off, and it scrolls there", async () => {
    const scrolled = vi.fn();
    Element.prototype.scrollIntoView = scrolled;
    nav.search = new URLSearchParams("edit=fixed");
    await openCoach(profile({ fixedSessions: [], enabled: false }), true);
    const add = await screen.findByRole("button", { name: WK()["profile.fixedAdd"] });
    await waitFor(() => expect(document.activeElement).toBe(add));
    expect((scrolled.mock.contexts[0] as HTMLElement).textContent).toContain(WK()["profile.fixedSessions"]);
  });

  it("with sessions in the list the focus is still on 'add', not on the first session", async () => {
    nav.search = new URLSearchParams("edit=fixed");
    await openCoach(profile({ fixedSessions: [session, session] }));
    const add = await screen.findByRole("button", { name: WK()["profile.fixedAdd"] });
    await waitFor(() => expect(document.activeElement).toBe(add));
  });

  it("a full list has no 'add': the focus goes to its first session", async () => {
    nav.search = new URLSearchParams("edit=fixed");
    await openCoach(profile({ fixedSessions: Array.from({ length: 10 }, () => session) }));
    await waitFor(() => expect(document.activeElement?.closest(".cs-fixed")).not.toBeNull());
  });

  it("without the door the profile is a summary, as before", async () => {
    await openCoach(profile({ fixedSessions: [] }));
    expect(screen.queryByRole("button", { name: WK()["profile.fixedAdd"] })).toBeNull();
  });
});
