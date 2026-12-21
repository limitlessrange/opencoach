import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, plain, profile, serve, weight, type Routes } from "../week/fixtures";

const nav = vi.hoisted(() => ({ params: new URLSearchParams(), push: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: nav.push }), usePathname: () => "/settings/coach", useSearchParams: () => nav.params }));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
});
afterEach(() => vi.unstubAllGlobals());

const routes = (extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  ...extra,
});
const putBody = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
const row = (label: string) => Array.from(document.querySelectorAll(".cs-dl > div")).find((d) => d.querySelector("dt")?.textContent === label);
const edit = async () => userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
const labels = (group: HTMLElement) => Array.from(group.querySelectorAll("label")).map((l) => l.textContent);
const save = async () => userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
const withEcho = () => serve(routes({ "PUT /api/coach/profile": (body) => json(body) }));

describe("Settings > Coach: Afvallen of aankomen (ADR 0022 F23, D77 section 2)", () => {
  it("reads as a row after Streefgewicht: 'Afvallen, 0,5 kg per week' (no-break space), 'Gewicht houden', 'Aankomen, 0,25 kg per week', 'Nog niet gekozen'", async () => {
    const cases: [object, string][] = [
      [{ weightDirection: "LOSE", weightPaceKgPerWeek: 0.5 }, "Afvallen, 0,5 kg per week"],
      [{ weightDirection: "HOLD", weightPaceKgPerWeek: 0 }, "Gewicht houden"],
      [{ weightDirection: "GAIN", weightPaceKgPerWeek: 0.25, weightGoalKg: 90 }, "Aankomen, 0,25 kg per week"],
      [{ weightDirection: null, weightPaceKgPerWeek: 0 }, "Nog niet gekozen"],
    ];
    for (const [over, text] of cases) {
      serve(routes({ "GET /api/coach/profile": json(profile(over)) }));
      const { unmount } = render(<CoachSettings />);
      await screen.findByText("Streefgewicht");
      const rowLabels = Array.from(document.querySelectorAll(".cs-dl dt")).map((d) => d.textContent);
      expect(rowLabels.indexOf("Afvallen of aankomen")).toBe(rowLabels.indexOf("Streefgewicht") + 1);
      expect(plain(row("Afvallen of aankomen")?.querySelector("dd")?.textContent)).toBe(text);
      if (text.includes("kg")) expect(row("Afvallen of aankomen")?.querySelector("dd")?.textContent).toContain(" ");
      unmount();
    }
  });

  it("an older server (no weightDirection) offers no Aankomen, a current one does", async () => {
    const old = profile({ weightPaceKgPerWeek: 0.5 });
    delete old.weightDirection;
    serve(routes({ "GET /api/coach/profile": json(old) }));
    const { unmount } = render(<CoachSettings />);
    await edit();
    expect(labels(screen.getByRole("group", { name: "Afvallen of aankomen" }))).toEqual(["Afvallen", "Houden"]);
    unmount();
    serve(routes({ "GET /api/coach/profile": json(profile()) }));
    render(<CoachSettings />);
    await edit();
    expect(labels(screen.getByRole("group", { name: "Afvallen of aankomen" }))).toEqual(["Afvallen", "Houden", "Aankomen"]);
  });

  it("an older server (no weightDirection): pace 0 reads as HOLD, a pace as LOSE, and the PUT sends no direction", async () => {
    const old = profile({ weightPaceKgPerWeek: 0.75 });
    delete old.weightDirection;
    const fetch = serve(routes({ "GET /api/coach/profile": json(old), "PUT /api/coach/profile": (body) => json(body) }));
    render(<CoachSettings />);
    await screen.findByText("Streefgewicht");
    expect(plain(row("Afvallen of aankomen")?.querySelector("dd")?.textContent)).toBe("Afvallen, 0,75 kg per week");
    await edit();
    await save();
    await waitFor(() => expect(putBody(fetch).weightPaceKgPerWeek).toBe(0.75));
    expect("weightDirection" in putBody(fetch)).toBe(false);
  });

  it("the form: a radio group 'Afvallen of aankomen' [Afvallen | Houden | Aankomen] with the STORED one selected; 'Hoe snel' with the LOSE paces and the spoken unit; the note", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightPaceKgPerWeek: 0.25 })) }));
    render(<CoachSettings />);
    await edit();
    const direction = screen.getByRole("group", { name: "Afvallen of aankomen" });
    expect(labels(direction)).toEqual(["Afvallen", "Houden", "Aankomen"]);
    expect(screen.getByRole("radio", { name: "Afvallen" })).toBeChecked();
    const pace = screen.getByRole("group", { name: "Hoe snel, kg per week" });
    expect(labels(pace)).toEqual(["0,25", "0,5", "0,75"]);
    expect(within(pace).getByRole("radio", { name: "0,25 kg per week" })).toBeChecked();
    expect(screen.getByText("kg per week")).toBeInTheDocument();
    expect(pace).toHaveAccessibleDescription("Hoe snel je wilt afvallen. Je dagdoel gaat nooit onder je ondergrens.");
  });

  it("switching to Aankomen pre-selects its default pace (0,25) when the pace is not allowed there, keeps 0,5 (allowed), shows the GAIN note and two paces", async () => {
    withEcho();
    render(<CoachSettings />);
    await edit();
    await userEvent.click(screen.getByRole("radio", { name: "Aankomen" }));
    const pace = screen.getByRole("group", { name: "Hoe snel, kg per week" });
    expect(labels(pace)).toEqual(["0,25", "0,5"]);
    expect(within(pace).getByRole("radio", { name: "0,5 kg per week" })).toBeChecked(); // LOSE 0,5 is allowed for GAIN: kept
    expect(screen.getByText("Hoe snel je wilt aankomen. Rustig aankomen geeft minder vet erbij. Je dagdoel gaat nooit meer dan 500 kcal boven wat je verbrandt.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "Afvallen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Hoe snel, kg per week" })).getByRole("radio", { name: "0,75 kg per week" }));
    await userEvent.click(screen.getByRole("radio", { name: "Aankomen" }));
    expect(within(screen.getByRole("group", { name: "Hoe snel, kg per week" })).getByRole("radio", { name: "0,25 kg per week" })).toBeChecked(); // 0,75 is not a GAIN pace: the default
  });

  it("Houden hides 'Hoe snel' and its note says what the target is; Opslaan sends HOLD with pace 0", async () => {
    const fetch = withEcho();
    render(<CoachSettings />);
    await edit();
    await userEvent.click(screen.getByRole("radio", { name: "Houden" }));
    expect(screen.queryByRole("group", { name: /Hoe snel/ })).toBeNull();
    expect(screen.getByText("Je dagdoel is wat je verbrandt, plus je training.")).toBeInTheDocument();
    await save();
    await waitFor(() => expect(putBody(fetch)).toMatchObject({ weightDirection: "HOLD", weightPaceKgPerWeek: 0, goalText: "Fitter worden", language: "nl", enabled: true }));
    await waitFor(() => expect(plain(row("Afvallen of aankomen")?.querySelector("dd")?.textContent)).toBe("Gewicht houden"));
  });

  it("Opslaan sends the direction AND the pace (GAIN 0,5 as numbers)", async () => {
    const fetch = withEcho();
    render(<CoachSettings />);
    await edit();
    await userEvent.click(screen.getByRole("radio", { name: "Aankomen" }));
    await userEvent.click(screen.getByRole("radio", { name: "0,5 kg per week" }));
    await save();
    await waitFor(() => expect(putBody(fetch)).toMatchObject({ weightDirection: "GAIN", weightPaceKgPerWeek: 0.5 }));
    await waitFor(() => expect(plain(row("Afvallen of aankomen")?.querySelector("dd")?.textContent)).toMatch(/^Aankomen, 0,5 kg per week/));
  });

  it("not chosen: no segment is selected, no 'Hoe snel'; saving without a choice sends an explicit null with pace 0", async () => {
    const fetch = serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: null, weightPaceKgPerWeek: 0 })), "PUT /api/coach/profile": (body) => json(body) }));
    render(<CoachSettings />);
    await edit();
    for (const r of within(screen.getByRole("group", { name: "Afvallen of aankomen" })).getAllByRole("radio")) expect(r).not.toBeChecked();
    expect(screen.queryByRole("group", { name: /Hoe snel/ })).toBeNull();
    await save();
    await waitFor(() => expect(putBody(fetch)).toMatchObject({ weightDirection: null, weightPaceKgPerWeek: 0 }));
  });

  it("the goal-reached note stands only on the reached side of avg7: LOSE with goal >= avg7 or GAIN with goal <= avg7, in the row and the form", async () => {
    // avg7 is 84,5 in the weight fixture
    serve(routes({ "GET /api/coach/profile": json(profile({ weightGoalKg: 85 })) }));
    const { unmount } = render(<CoachSettings />);
    await screen.findByText("Streefgewicht");
    expect(plain(row("Afvallen of aankomen")?.textContent)).toContain("Met 85,0 kg als streefgewicht ben je daar al: je dagdoel blijft op wat je verbrandt.");
    await edit();
    expect(plain(screen.getByTestId("goal-reached").textContent)).toContain("Met 85,0 kg als streefgewicht ben je daar al");
    unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightGoalKg: 80 })) })); // LOSE, goal below avg7: still on the way
    const second = render(<CoachSettings />);
    await screen.findByText("Streefgewicht");
    expect(row("Afvallen of aankomen")?.textContent).not.toContain("streefgewicht ben je daar al");
    second.unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: "GAIN", weightPaceKgPerWeek: 0.25, weightGoalKg: 84 })) }));
    const third = render(<CoachSettings />);
    await screen.findByText("Streefgewicht");
    expect(plain(row("Afvallen of aankomen")?.textContent)).toContain("Met 84,0 kg als streefgewicht ben je daar al");
    third.unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: "HOLD", weightPaceKgPerWeek: 0, weightGoalKg: 90 })) }));
    render(<CoachSettings />);
    await screen.findByText("Streefgewicht");
    expect(row("Afvallen of aankomen")?.textContent).not.toContain("streefgewicht ben je daar al");
  });

  it("opened from /gewicht (?from=gewicht) Opslaan returns there with ?saved=1; otherwise it confirms in place (ADR 0028 item 17)", async () => {
    nav.push.mockClear();
    nav.params = new URLSearchParams("edit=pace&from=gewicht");
    serve(routes({ "PUT /api/coach/profile": (body) => json(body) }));
    const { unmount } = render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "0,75 kg per week" }));
    await save();
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/gewicht?saved=1"));
    unmount();
    nav.push.mockClear();
    nav.params = new URLSearchParams("edit=pace");
    serve(routes({ "PUT /api/coach/profile": (body) => json(body) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "0,75 kg per week" }));
    await save();
    expect(await screen.findByText("Opgeslagen.")).toBeInTheDocument();
    expect(nav.push).not.toHaveBeenCalled();
  });

  it("?edit=pace (the Dagdoel door, the setup step) opens the form with the stored direction focused, or the first segment when none is chosen", async () => {
    nav.params = new URLSearchParams("edit=pace");
    serve(routes());
    const { unmount } = render(<CoachSettings />);
    const stored = await screen.findByRole("radio", { name: "Afvallen" });
    await waitFor(() => expect(stored).toHaveFocus());
    expect(stored).toBeChecked();
    unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: null, weightPaceKgPerWeek: 0 })) }));
    render(<CoachSettings />);
    const first = await screen.findByRole("radio", { name: "Afvallen" });
    await waitFor(() => expect(first).toHaveFocus());
    expect(first).not.toBeChecked();
  });
});
