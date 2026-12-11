// ADR 0022 F22 / D76 (B5): Settings > Coach: the carb guide switch and the fixed-session minutes stepper.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { maxSessionMinutes, stepSessionMinutes } from "@/lib/planWeek";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, plain, profile, serve, weight, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => nav.search }));

beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
});
afterEach(() => vi.unstubAllGlobals());

const routes = (p = profile({ carbGuide: false }), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(p),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  "PUT /api/coach/profile": (b) => json(b),
  ...extra,
});
const putBody = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
const edit = async () => userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
const pairs = () => Object.fromEntries(Array.from(document.querySelectorAll(".cs-dl > div")).map((d) => [d.querySelector("dt")?.textContent, plain(d.querySelector("dd")?.textContent)]));

describe("Settings > Coach: the carb guide", () => {
  it("the read mode has a row 'Koolhydraten voor je training' with Uit or Aan", async () => {
    serve(routes());
    const { unmount } = render(<CoachSettings />);
    await screen.findByRole("button", { name: "Aanpassen" });
    expect(pairs()["Koolhydraten voor je training"]).toBe("Uit");
    unmount();
    serve(routes(profile({ carbGuide: true })));
    render(<CoachSettings />);
    await screen.findByRole("button", { name: "Aanpassen" });
    expect(pairs()["Koolhydraten voor je training"]).toBe("Aan");
  });

  it("the form has a checkbox with the note as its description, saved with Opslaan", async () => {
    const fetch = serve(routes());
    render(<CoachSettings />);
    await edit();
    const box = screen.getByRole("checkbox", { name: "Koolhydraten voor je training" });
    expect(box).not.toBeChecked();
    expect(box).toHaveAccessibleDescription(/^Een dagrichtlijn in grammen die meegaat met je training/);
    await userEvent.click(box);
    expect(fetch.mock.calls.some((c) => (c[1] as RequestInit | undefined)?.method === "PUT")).toBe(false); // not saved on tap
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Opgeslagen.");
    expect(putBody(fetch).carbGuide).toBe(true);
  });

  it("an older server (no carbGuide in the profile): no switch, no row, and the PUT does not invent the field", async () => {
    const old = profile();
    delete (old as { carbGuide?: boolean }).carbGuide;
    const fetch = serve(routes(old));
    render(<CoachSettings />);
    await edit();
    expect(screen.queryByRole("checkbox", { name: "Koolhydraten voor je training" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Opgeslagen.");
    expect("carbGuide" in putBody(fetch)).toBe(false);
  });

  it("?edit=carbs (the offer door) opens the form with the switch focused", async () => {
    nav.search = new URLSearchParams("edit=carbs");
    serve(routes());
    render(<CoachSettings />);
    // The focus moves in an effect after the switch renders; under CI load that lands after findByRole returns.
    const sw = await screen.findByRole("checkbox", { name: "Koolhydraten voor je training" });
    await waitFor(() => expect(sw).toHaveFocus());
  });
});

describe("the fixed-session minutes stepper (D76)", () => {
  it("steps by 5 up to 120 and by 15 from 120 to 300, never past the kind's maximum, never below 10", () => {
    expect(stepSessionMinutes(45, 1, "RUN")).toBe(50);
    expect(stepSessionMinutes(118, 1, "RUN")).toBe(120);
    expect(stepSessionMinutes(120, 1, "RUN")).toBe(135);
    expect(stepSessionMinutes(285, 1, "CYCLING")).toBe(300);
    expect(stepSessionMinutes(300, 1, "SWIM")).toBe(300);
    expect(stepSessionMinutes(135, -1, "WALK")).toBe(120);
    expect(stepSessionMinutes(120, -1, "WALK")).toBe(115);
    expect(stepSessionMinutes(10, -1, "WALK")).toBe(10);
    expect(stepSessionMinutes(120, 1, "STRENGTH")).toBe(120);
    expect(stepSessionMinutes(115, 1, "YOGA")).toBe(120);
  });
  it("an off-step value snaps to the grid like the app: 118 up → 120, 121 up → 135, 122 down → 120, 117 down → 115", () => {
    expect(stepSessionMinutes(118, 1, "RUN")).toBe(120);
    expect(stepSessionMinutes(121, 1, "RUN")).toBe(135);
    expect(stepSessionMinutes(122, -1, "RUN")).toBe(120);
    expect(stepSessionMinutes(117, -1, "RUN")).toBe(115);
  });
  it("300 for run, ride, swim and walk, 120 for every other kind", () => {
    for (const k of ["RUN", "CYCLING", "SWIM", "WALK"]) expect(maxSessionMinutes(k)).toBe(300);
    for (const k of ["STRENGTH", "BASKETBALL", "YOGA", "MOBILITY", "OTHER"]) expect(maxSessionMinutes(k)).toBe(120);
  });

  const group = () => screen.getByRole("group", { name: "Vaste training toevoegen" });
  const more = () => userEvent.click(within(group()).getByRole("button", { name: /Minuten: .*(meer|plus)/i }));
  const minutes = () => (within(group()).getByLabelText("Minuten") as HTMLInputElement).value;
  const openAdd = async () => {
    const fetch = serve(routes());
    render(<CoachSettings />);
    await edit();
    await userEvent.click(screen.getByRole("button", { name: "Vaste training toevoegen" }));
    return fetch;
  };

  it("the stepper in the add form: 45 -> 120 in 5s, then 135 for a run; a kind with a lower maximum clamps (run 240 -> yoga 120)", async () => {
    await openAdd();
    await userEvent.selectOptions(within(group()).getByLabelText("Soort"), "RUN");
    for (let i = 0; i < 15; i++) await more();
    expect(minutes()).toBe("120");
    await more();
    expect(minutes()).toBe("135");
    for (let i = 0; i < 7; i++) await more();
    expect(minutes()).toBe("240");
    await userEvent.selectOptions(within(group()).getByLabelText("Soort"), "YOGA");
    expect(minutes()).toBe("120");
  });

  it("a stepper for strength stops at 120", async () => {
    await openAdd();
    for (let i = 0; i < 20; i++) await more();
    expect(minutes()).toBe("120");
    expect(within(group()).getByRole("button", { name: /Minuten: .*(meer|plus)/i })).toBeDisabled();
  });

  it("a 240-minute ride is added and saved", async () => {
    const fetch = await openAdd();
    await userEvent.selectOptions(within(group()).getByLabelText("Soort"), "CYCLING");
    const input = within(group()).getByLabelText("Minuten");
    await userEvent.clear(input);
    await userEvent.type(input, "240");
    await userEvent.click(within(group()).getByRole("button", { name: "Toevoegen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Opgeslagen.");
    expect(putBody(fetch).fixedSessions.at(-1)).toMatchObject({ kind: "CYCLING", minutes: 240 });
  });

  it("a typed length out of range names the kind's own range: 300 for a ride, 120 for strength", async () => {
    await openAdd();
    const input = () => within(group()).getByLabelText("Minuten");
    await userEvent.selectOptions(within(group()).getByLabelText("Soort"), "CYCLING");
    await userEvent.clear(input());
    await userEvent.type(input(), "301");
    await userEvent.click(within(group()).getByRole("button", { name: "Toevoegen" }));
    expect(await within(group()).findByText("Kies 10 tot 300 minuten.")).toBeTruthy();
    await userEvent.selectOptions(within(group()).getByLabelText("Soort"), "STRENGTH");
    await userEvent.clear(input());
    await userEvent.type(input(), "121");
    await userEvent.click(within(group()).getByRole("button", { name: "Toevoegen" }));
    expect(await within(group()).findByText("Kies 10 tot 120 minuten.")).toBeTruthy();
  });
});
