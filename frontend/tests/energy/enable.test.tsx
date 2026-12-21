// ADR 0034 sections 1.1, 2 and 9 (E8a): switching Energie on in Instellingen > Functies: the consent sheet first, then the
// medication question, then the switch; a refused switch shows the consent again; the start row under the switch.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import type { FunctionsView } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json, problem, serve, type Routes } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

const E = () => dictionaries.en.energy.words;
const O = () => dictionaries.en.onboarding.words;

const energyView = (on: boolean, consent: "NONE" | "CURRENT" | "OUTDATED"): FunctionsView => functionsAllOn({ energy: { on, why: null, consent }, onCountAll: on ? 5 : 4 });
const consentBody = (accepted: boolean) => ({ version: "energie-2", acceptedVersion: accepted ? "energie-2" : null, acceptedAt: accepted ? "2026-12-07T08:00:00Z" : null });
const displayBody = (start: "TODAY" | "ENERGY") => ({ largeText: false, startScreen: start, storedStartScreen: start });
const writes = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls
    .filter((c) => ((c[1] as RequestInit | undefined)?.method ?? "GET") !== "GET")
    .map((c) => `${(c[1] as RequestInit).method} ${c[0]} ${String((c[1] as RequestInit).body ?? "")}`);

function server(initial: FunctionsView, over: Routes = {}) {
  const state = { view: initial };
  const fetch = serve({
    "GET /api/functions": () => json(state.view),
    "GET /api/display": () => json(displayBody("TODAY")),
    "GET /api/energy/consent": () => json(consentBody(state.view.energy.consent === "CURRENT")),
    "POST /api/energy/consent": () => {
      state.view = { ...state.view, energy: { ...state.view.energy, consent: "CURRENT" } };
      return json(consentBody(true));
    },
    "PUT /api/energy/settings": (body) => json({ heartRateMedication: (body as { heartRateMedication?: boolean | null }).heartRateMedication ?? null, threshold: 25 }),
    "PUT /api/functions/energy": () => {
      state.view = { ...state.view, energy: { on: true, why: null, consent: "CURRENT" }, onCount: 4, onCountAll: 5 };
      return json(state.view);
    },
    "PUT /api/display": (body) => json(displayBody((body as { startScreen: "TODAY" | "ENERGY" }).startScreen)),
    ...over,
  });
  return { state, fetch };
}

const open = async (view: FunctionsView, over: Routes = {}) => {
  const s = server(view, over);
  render(<FunctionsSettings />);
  await screen.findByText(O()["fn.settings.lede"]);
  return s;
};
const energySwitch = () => screen.getByRole("switch", { name: E()["fn.energy"] });

describe("switching Energie on", () => {
  it("switching Energie on opens the consent first: no write until the person agrees and answers", async () => {
    const { fetch } = await open(energyView(false, "NONE"));
    await userEvent.click(energySwitch());
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByRole("heading", { name: E()["energy.consent.title"] })).toBeInTheDocument();
    // energie-2 (ADR 0035 4.1): the "what" row is battery.consent.what, not the energie-1 text
    expect(within(dialog).getByText(dictionaries.en.batteries.words["battery.consent.what"])).toBeInTheDocument();
    expect(within(dialog).queryByText(E()["energy.consent.what"])).not.toBeInTheDocument();
    expect(energySwitch()).not.toBeChecked(); // the switch waits behind the sheet
    expect(writes(fetch)).toEqual([]);

    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.consent.agree"] }));
    const question = await within(dialog).findByRole("heading", { name: E()["energy.med.question"] });
    expect(question).toHaveFocus(); // the pressed button is gone: focus lands on the new heading, which is announced
    expect(writes(fetch)).toEqual(['POST /api/energy/consent {"version":"energie-2"}']);

    expect(within(dialog).queryAllByRole("radio")).toEqual([]); // answer buttons, not a radio group
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.med.yes"] }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(writes(fetch)).toEqual(['POST /api/energy/consent {"version":"energie-2"}', 'PUT /api/energy/settings {"heartRateMedication":true}', 'PUT /api/functions/energy {"on":true}']);
    await waitFor(() => expect(energySwitch()).toBeChecked());
    expect(screen.getByRole("switch", { name: E()["fn.energy.start"] })).not.toBeChecked(); // the start row appears under the switch
    // Eten and Week are on too: six tabs, so the line says where Week went
    expect(screen.getByText(E()["fn.done.energy.onSixTabs"])).toBeInTheDocument();
  });

  it("Niet nu leaves Energie off and writes nothing", async () => {
    const { fetch } = await open(energyView(false, "NONE"));
    await userEvent.click(energySwitch());
    await userEvent.click(await screen.findByRole("button", { name: E()["energy.consent.later"] }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(energySwitch()).not.toBeChecked();
    expect(writes(fetch)).toEqual([]);
  });

  it("Weet ik niet saves null, says where to change it, and Verder switches Energie on", async () => {
    const { fetch } = await open(energyView(false, "NONE"));
    await userEvent.click(energySwitch());
    const dialog = await screen.findByRole("dialog");
    expect(writes(fetch)).toEqual([]);
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.consent.agree"] }));
    await userEvent.click(await within(dialog).findByRole("button", { name: E()["energy.med.unsure"] }));
    expect(await within(dialog).findByText(E()["energy.med.unsure.note"])).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: E()["energy.next"] })).toHaveFocus(); // "Weet ik niet" is gone: focus goes to Verder
    expect(writes(fetch)).toContain('PUT /api/energy/settings {"heartRateMedication":null}');
    expect(writes(fetch).some((w) => w.startsWith("PUT /api/functions/energy"))).toBe(false);
    await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.next"] }));
    await waitFor(() => expect(energySwitch()).toBeChecked());
  });

  it("a newer server text (400 CONSENT_VERSION_MISMATCH): the page reloads once, the POST stays energie-2, the second time the words and the failure line show", async () => {
    const reload = vi.fn();
    sessionStorage.clear();
    vi.stubGlobal("location", { ...window.location, reload });
    try {
      const { fetch } = await open(energyView(false, "NONE"), { "POST /api/energy/consent": () => problem(400, "CONSENT_VERSION_MISMATCH") });
      await userEvent.click(energySwitch());
      const dialog = await screen.findByRole("dialog");
      await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.consent.agree"] }));
      await waitFor(() => expect(reload).toHaveBeenCalledTimes(1));
      expect(within(dialog).queryByText(E()["energy.consent.changed"])).not.toBeInTheDocument(); // the reload is the answer
      // the page came back (the flag is kept in the session), he agrees again: the same answer, now no reload
      await userEvent.click(within(dialog).getByRole("button", { name: E()["energy.consent.agree"] }));
      expect(await within(dialog).findByText(E()["energy.consent.changed"])).toBeInTheDocument();
      expect(within(dialog).getByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
      expect(reload).toHaveBeenCalledTimes(1);
      expect(writes(fetch)).toEqual(['POST /api/energy/consent {"version":"energie-2"}', 'POST /api/energy/consent {"version":"energie-2"}']);
    } finally {
      vi.unstubAllGlobals();
      sessionStorage.clear();
    }
  });

  it("a refused switch shows the consent again: 409 ENERGY_CONSENT_REQUIRED re-reads and opens the sheet", async () => {
    // the page still holds CURRENT, but the text changed since (another device, a new version): the server refuses with 409
    // and from then on answers OUTDATED
    const holder: { state?: { view: FunctionsView } } = {};
    const s = await open(energyView(false, "CURRENT"), {
      "PUT /api/functions/energy": () => {
        if (holder.state) holder.state.view = energyView(false, "OUTDATED");
        return problem(409, "ENERGY_CONSENT_REQUIRED");
      },
    });
    holder.state = s.state;
    await userEvent.click(energySwitch());
    const dialog = await screen.findByRole("dialog");
    expect(writes(s.fetch)).toEqual(['PUT /api/functions/energy {"on":true}']);
    expect(await within(dialog).findByText(E()["energy.consent.changed"])).toBeInTheDocument(); // the consent again, with the reason
    expect(within(dialog).getByRole("heading", { name: E()["energy.consent.title"] })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument(); // no failure line: the consent is the answer
    expect(energySwitch()).not.toBeChecked();
  });
});

describe("the start row under Energie", () => {
  it("writes startScreen ENERGY on a tap and puts the switch back when the write fails", async () => {
    const { fetch } = await open(energyView(true, "CURRENT"));
    const start = await screen.findByRole("switch", { name: E()["fn.energy.start"] });
    await userEvent.click(start);
    await waitFor(() => expect(writes(fetch)).toContain('PUT /api/display {"startScreen":"ENERGY"}'));
    await waitFor(() => expect(screen.getByRole("switch", { name: E()["fn.energy.start"] })).toBeChecked());
  });

  it("a failed start write shows display.failed and the switch returns", async () => {
    await open(energyView(true, "CURRENT"), { "PUT /api/display": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("switch", { name: E()["fn.energy.start"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(E()["display.failed"]);
    await waitFor(() => expect(screen.getByRole("switch", { name: E()["fn.energy.start"] })).not.toBeChecked());
  });
});
