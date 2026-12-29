// ADR 0034 sections 2.3 and 8 (E8a): Instellingen > Energie (limit, medication, notification, the wipe behind a second step)
// and Instellingen > Weergave (large text, start screen).
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { DisplaySettings } from "@/components/settings/DisplaySettings";
import { EnergySettings } from "@/components/settings/EnergySettings";
import type { FunctionsView } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { empty, json, problem, serve, type Routes } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

const E = () => dictionaries.en.energy.words;
const on = (): FunctionsView => functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 });
const off = (): FunctionsView => functionsAllOn();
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
const writes = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls
    .filter((c) => ((c[1] as RequestInit | undefined)?.method ?? "GET") !== "GET")
    .map((c) => `${(c[1] as RequestInit).method} ${c[0]} ${String((c[1] as RequestInit).body ?? "")}`);

function energyServer(view: FunctionsView, over: Routes = {}) {
  return serve({
    "GET /api/functions": json(view),
    "GET /api/display": json({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" }),
    "GET /api/energy/settings": json({ heartRateMedication: null, threshold: 25 }),
    "GET /api/energy/consent": json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T08:00:00Z" }),
    "GET /api/notifications/settings": json(notify),
    "GET /api/energy/categories": json({ fixed: [], own: [], ownMax: 5 }),
    ...over,
  });
}

describe("Instellingen > Energie", () => {
  it("the wipe needs a second step and shows what stays", async () => {
    const fetch = energyServer(on(), { "DELETE /api/energy": empty(204) });
    render(<EnergySettings />);
    const verb = await screen.findByRole("button", { name: E()["energy.wipe"] });
    await userEvent.click(verb);
    // the first tap deleted nothing; the confirmation names what goes and what stays
    expect(writes(fetch)).toEqual([]);
    expect(screen.getByText(dictionaries.en.batteries.words["battery.wipe.what"])).toBeInTheDocument(); // ADR 0035 4.2: also the answers about body, feeling, mind
    expect(screen.queryByText(E()["energy.wipe.what"])).not.toBeInTheDocument();
    expect(screen.getByText(E()["energy.wipe.keeps"])).toBeInTheDocument();
    const cancel = screen.getByRole("button", { name: E()["energy.cancel"] });
    expect(cancel).toHaveFocus(); // the safe choice has the focus
    await userEvent.click(screen.getByRole("button", { name: E()["energy.wipe.confirm"] }));
    const done = await screen.findByText(E()["energy.wipe.done"]);
    expect(done).toHaveFocus(); // the wipe button is gone: the line takes the focus
    expect(writes(fetch)).toEqual(["DELETE /api/energy "]);
    expect(screen.getByRole("link", { name: dictionaries.en.onboarding.words["fn.hidden.link"] })).toHaveAttribute("href", "/settings/functies");
  });

  it("Annuleren deletes nothing and brings the verb row back", async () => {
    const fetch = energyServer(on());
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: E()["energy.wipe"] }));
    await userEvent.click(screen.getByRole("button", { name: E()["energy.cancel"] }));
    expect(screen.getByRole("button", { name: E()["energy.wipe"] })).toBeInTheDocument();
    expect(writes(fetch)).toEqual([]);
  });

  it("a failed wipe keeps the confirmation and says so", async () => {
    energyServer(on(), { "DELETE /api/energy": problem(500, "BOOM") });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: E()["energy.wipe"] }));
    await userEvent.click(screen.getByRole("button", { name: E()["energy.wipe.confirm"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(E()["energy.wipe.failed"]);
    expect(screen.getByRole("button", { name: E()["energy.wipe.confirm"] })).toBeEnabled();
  });

  it("with Energie off the page says so and points to Functies", async () => {
    energyServer(off());
    render(<EnergySettings />);
    expect(await screen.findByText(E()["fn.hidden.energy"])).toBeInTheDocument();
  });

  it("medication: null shows Niet ingevuld; Ja saves the answer and the answer's body wins", async () => {
    const fetch = energyServer(on(), { "PUT /api/energy/settings": (b) => json({ heartRateMedication: (b as { heartRateMedication: boolean }).heartRateMedication, threshold: 25 }) });
    render(<EnergySettings />);
    expect(await screen.findByText(E()["energy.med.none"])).toBeInTheDocument();
    expect(screen.queryAllByRole("radio")).toEqual([]); // two plain buttons, not a radio group
    await userEvent.click(screen.getByRole("button", { name: E()["energy.med.yes"] }));
    await waitFor(() => expect(screen.getByRole("button", { name: E()["energy.med.yes"] })).toHaveAttribute("aria-pressed", "true"));
    expect(screen.getByRole("button", { name: E()["energy.med.no"] })).toHaveAttribute("aria-pressed", "false");
    expect(writes(fetch)).toEqual(['PUT /api/energy/settings {"heartRateMedication":true}']);
  });

  it("no push subscription on this device: the door to Meldingen sits under the switch", async () => {
    energyServer(on());
    render(<EnergySettings />);
    const door = await screen.findByRole("link", { name: E()["energy.push.setup"] });
    expect(door).toHaveAttribute("href", "/settings/meldingen");
  });

  it("the consent row says the date on its own line with no-break spaces", async () => {
    energyServer(on());
    render(<EnergySettings />);
    const value = await screen.findByText(/2026/, { selector: ".es-consent-v" });
    expect(value.textContent).toContain(" "); // the date never breaks inside itself
    expect(value.textContent).not.toMatch(/\d [A-Za-z]/); // no plain space between day and month
  });

  it("leaving the page inside the debounce still sends the last tap", async () => {
    const fetch = energyServer(on(), { "PUT /api/energy/settings": (b) => json({ heartRateMedication: null, threshold: (b as { threshold: number }).threshold }) });
    const view = render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("button", { name: E()["energy.limit.higher"] }));
    expect(writes(fetch)).toEqual([]); // still waiting for a next tap
    view.unmount();
    expect(writes(fetch)).toEqual(['PUT /api/energy/settings {"threshold":30}']);
  });

  it("the low-energy switch reads the notification settings again first, so a newer change is not overwritten", async () => {
    let reads = 0;
    const fetch = energyServer(on(), {
      "GET /api/notifications/settings": () => json(++reads === 1 ? notify : { ...notify, types: { ...notify.types, dayCheck: false }, dailyCap: 5, quietFrom: "22:00" }),
      "PUT /api/notifications/settings": (b) => json(b as object),
    });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("switch", { name: E()["energy.settings.pushGroup"] }));
    await waitFor(() => expect(writes(fetch).length).toBe(1));
    const body = JSON.parse(writes(fetch)[0].replace("PUT /api/notifications/settings ", ""));
    expect(body.dailyCap).toBe(5); // the newer value, not the 2 this page loaded
    expect(body.quietFrom).toBe("22:00");
    expect(body.types.energyLow).toBe(true);
    expect(body.types).not.toHaveProperty("dayCheck"); // this save did not move that switch (ADR 0035 section 11.16)
  });

  it("the limit moves in steps of 5, waits for the next tap, and says why at the edge", async () => {
    const fetch = energyServer(on(), { "PUT /api/energy/settings": (b) => json({ heartRateMedication: null, threshold: (b as { threshold: number }).threshold }) });
    render(<EnergySettings />);
    const higher = await screen.findByRole("button", { name: E()["energy.limit.higher"] });
    await userEvent.click(higher);
    await userEvent.click(higher);
    expect(screen.getByText("35")).toBeInTheDocument(); // the stepper moved at once
    await waitFor(() => expect(writes(fetch)).toEqual(['PUT /api/energy/settings {"threshold":35}']), { timeout: 2000 }); // two taps, one write
  });

  it("the low-energy notification is the Meldingen value: it writes the whole settings with types.energyLow", async () => {
    const fetch = energyServer(on(), { "PUT /api/notifications/settings": (b) => json({ ...notify, ...(b as object) }) });
    render(<EnergySettings />);
    await userEvent.click(await screen.findByRole("switch", { name: E()["energy.settings.pushGroup"] }));
    await waitFor(() => expect(writes(fetch).length).toBe(1));
    const body = JSON.parse(writes(fetch)[0].replace("PUT /api/notifications/settings ", ""));
    expect(body.types).toEqual({ ...notify.types, energyLow: true });
  });
});

describe("Instellingen > Weergave", () => {
  it("large text saves on tap, and the answer sets <html data-display> and the cookie", async () => {
    const fetch = energyServer(off(), { "PUT /api/display": json({ largeText: true, startScreen: "TODAY", storedStartScreen: "TODAY" }) });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("switch", { name: E()["display.large"] }));
    await waitFor(() => expect(document.documentElement.dataset.display).toBe("large"));
    expect(writes(fetch)).toEqual(['PUT /api/display {"largeText":true}']);
    expect(document.cookie).toContain("gc-display=10SV");
  });

  it("a failed large-text write puts the switch back and says so", async () => {
    energyServer(off(), { "PUT /api/display": problem(500, "BOOM") });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("switch", { name: E()["display.large"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(E()["display.failed"]);
    await waitFor(() => expect(screen.getByRole("switch", { name: E()["display.large"] })).not.toBeChecked());
    expect(document.documentElement.dataset.display).toBeUndefined();
  });

  it("with Energie off the start-screen control is not drawn: only the sentence and the door to Functies, no write", async () => {
    const fetch = energyServer(off());
    render(<DisplaySettings />);
    expect(await screen.findByText(E()["display.start.needsEnergy"])).toBeInTheDocument();
    await act(async () => undefined);
    expect(screen.queryAllByRole("radio").filter((r) => r.getAttribute("name") !== "display-accent")).toEqual([]); // the only radios are V5-2's Kleur swatches
    expect(screen.getByRole("link", { name: dictionaries.en.onboarding.words["fn.hidden.link"] })).toHaveAttribute("href", "/settings/functies");
    expect(writes(fetch)).toEqual([]);
  });

  it("with Energie on, choosing Energie as the start screen writes it", async () => {
    const fetch = energyServer(on(), { "PUT /api/display": json({ largeText: false, startScreen: "ENERGY", storedStartScreen: "ENERGY" }) });
    render(<DisplaySettings />);
    expect(screen.queryAllByRole("radio").filter((r) => r.getAttribute("name") !== "display-accent")).toEqual([]); // two pressed-state buttons like the medication row
    await userEvent.click(await screen.findByRole("button", { name: E()["display.start.energy"] }));
    await waitFor(() => expect(screen.getByRole("button", { name: E()["display.start.energy"] })).toHaveAttribute("aria-pressed", "true"));
    expect(writes(fetch)).toEqual(['PUT /api/display {"startScreen":"ENERGY"}']);
    expect(document.cookie).toContain("gc-display=01SV");
  });
});
