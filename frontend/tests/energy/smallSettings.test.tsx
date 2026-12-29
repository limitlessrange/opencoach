// ADR 0035 section 12.7 (#362), the web: the switch "Iets kleins bij een laag cijfer" under "Vragen bij opvallende momenten" in Instellingen > Energie. It saves as
// the questions switch does (the two are one row component): shown at once, the last tap wins, a failure puts it back with its line; a save sends only its own field.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { EnergySettings } from "@/components/settings/EnergySettings";
import { dictionaries } from "@/lib/i18n";
import { functionsAllOn } from "../functions/fixtures";
import { json, serve } from "../week/fixtures";

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;

function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

type Stored = { questions?: boolean; exercises?: boolean };
const routes = (stored: Stored, put: (n: number) => Response | Error | Promise<Response | Error>) => {
  let n = 0;
  return serve({
    "GET /api/functions": json(functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 })),
    "GET /api/display": json({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" }),
    "GET /api/energy/settings": json({ heartRateMedication: null, threshold: 25, ...stored }),
    "GET /api/energy/consent": json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T08:00:00Z" }),
    "GET /api/notifications/settings": json({ enabled: true, types: { energyLow: false }, hidden: [], language: "en" }),
    "GET /api/energy/categories": json({ fixed: [], own: [], ownMax: 5 }),
    // the server answers with the settings after the save: the stored ones with the field that was sent
    "PUT /api/energy/settings": (body) => {
      const r = put(n++);
      return r instanceof Response && r.ok ? json({ heartRateMedication: null, threshold: 25, ...stored, ...(body as object) }) : (r as never);
    },
  });
};
const puts = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT").map((c) => String((c[1] as RequestInit).body));
const sw = () => screen.findByRole("switch", { name: b["battery.small.switch"] });

describe("Instellingen > Energie: the switch for something small (ADR 0035 12.7)", () => {
  beforeEach(() => vi.useRealTimers());

  it("no `exercises` from the server (an older one): no row; the questions switch is still there", async () => {
    routes({ questions: true }, () => json({}));
    render(<EnergySettings />);
    await screen.findByRole("switch", { name: e["energy.questions.switch"] });
    expect(screen.queryByText(b["battery.small.switch"])).not.toBeInTheDocument();
  });

  it("its row stands under the questions row in the same group, with its sub line", async () => {
    routes({ questions: true, exercises: true }, () => json({}));
    render(<EnergySettings />);
    const exercises = await sw();
    const questions = screen.getByRole("switch", { name: e["energy.questions.switch"] });
    expect(exercises).toBeChecked();
    expect(questions.compareDocumentPosition(exercises) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(questions.closest(".es-rows")).toBe(exercises.closest(".es-rows"));
    expect(screen.getByText(b["battery.small.switch.sub"])).toBeInTheDocument();
  });

  it("a tap shows at once and sends only its own field, never the other switch", async () => {
    const held = gate();
    const fetch = routes({ questions: true, exercises: true }, () => held.promise);
    render(<EnergySettings />);
    await userEvent.click(await sw());
    expect(screen.getByRole("switch", { name: b["battery.small.switch"] })).not.toBeChecked(); // before the 200
    expect(puts(fetch)).toEqual(['{"exercises":false}']);
    expect(screen.getByRole("switch", { name: e["energy.questions.switch"] })).toBeChecked();
    held.release(json({ heartRateMedication: null, threshold: 25, questions: true, exercises: false }));
    await waitFor(() => expect(screen.getByRole("switch", { name: b["battery.small.switch"] })).not.toBeChecked());
    // and the questions switch sends only its own field too
    await userEvent.click(screen.getByRole("switch", { name: e["energy.questions.switch"] }));
    await waitFor(() => expect(puts(fetch)).toEqual(['{"exercises":false}', '{"questions":false}']));
  });

  it("two quick taps: the last one wins, sent after the first", async () => {
    const first = gate();
    const fetch = routes({ exercises: true }, (n) => (n === 0 ? first.promise : json({})));
    render(<EnergySettings />);
    const s = await sw();
    await userEvent.click(s);
    await userEvent.click(s);
    expect(s).toBeChecked();
    first.release(json({ heartRateMedication: null, threshold: 25, exercises: false }));
    await waitFor(() => expect(puts(fetch)).toEqual(['{"exercises":false}', '{"exercises":true}']));
    await waitFor(() => expect(screen.getByRole("switch", { name: b["battery.small.switch"] })).toBeChecked());
  });

  it("a failure puts the switch back to what is stored and says so", async () => {
    routes({ exercises: true }, () => new Response(null, { status: 500 }));
    render(<EnergySettings />);
    await userEvent.click(await sw());
    expect(await screen.findByText(e["energy.saveFailed"])).toBeInTheDocument();
    expect(screen.getByRole("switch", { name: b["battery.small.switch"] })).toBeChecked();
  });
});
