// ADR 0033 section 5.5: "Gedaan" on a Week item opens the manual sheet prefilled when no Garmin is connected;
// "Alleen afvinken" keeps the existing PATCH; a connected user's tap is the PATCH as before.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import { getWeight } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { functionsNone } from "./fixtures";
import { integrations, json, nextWeek, problem, profile, serve, TODAY, weekResponse, weight, workout, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/week", useSearchParams: () => new URLSearchParams() }));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const routes = (more: Routes = {}): Routes => ({
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  ...more,
});
const saved = (over = {}) => ({ id: 9, date: TODAY, kind: "BASKETBALL", title: "Basketbal", minutes: 90, intensity: "HARD", distanceKm: null, planItem: 82, createdAt: "2026-12-01T10:00:00Z", ...over });
const tapDone = async () => {
  render(<WeekView />);
  await screen.findByRole("heading", { level: 1 });
  await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
};

describe("Gedaan without a connected Garmin", () => {
  it("opens the sheet prefilled from the item (kind, date, minutes, how hard, name) and does not PATCH", async () => {
    const fetch = serve(routes({ "GET /api/functions": json(functionsNone()) }));
    await tapDone();
    const sheet = await screen.findByRole("dialog", { name: "Training invoeren" });
    expect(within(within(sheet).getByRole("radiogroup", { name: "Soort" })).getByRole("radio", { name: "Basketbal" })).toHaveAttribute("aria-checked", "true");
    expect((within(sheet).getByLabelText("Datum") as HTMLInputElement).value).toBe(TODAY);
    expect((within(sheet).getByLabelText("Minuten") as HTMLInputElement).value).toBe("90");
    expect((within(sheet).getByLabelText(/^Naam/) as HTMLInputElement).value).toBe("Basketbal");
    expect(within(sheet).getByRole("radio", { name: "Zwaar" })).toHaveAttribute("aria-checked", "true");
    expect(fetch.calls().some((c) => c.startsWith("PATCH"))).toBe(false);
  });

  it("Opslaan POSTs the entry with the planItem, marks the row Gedaan and says '{title} staat op gedaan.'", async () => {
    const post = vi.fn(() => json(saved(), 201));
    serve(routes({ "GET /api/functions": json(functionsNone()), "POST /api/workouts/manual": post }));
    await tapDone();
    const sheet = await screen.findByRole("dialog", { name: "Training invoeren" });
    await userEvent.click(within(sheet).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0]).toEqual([{ date: TODAY, kind: "BASKETBALL", title: "Basketbal", minutes: 90, intensity: "HARD", distanceKm: null, planItem: 82 }, expect.any(String)]);
    expect(await screen.findByText("Basketbal staat op gedaan.")).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Gedaan" })).toHaveAttribute("aria-checked", "true");
  });

  it("'Alleen afvinken' keeps the existing PATCH and writes no manual workout", async () => {
    const fetch = serve(routes({ "GET /api/functions": json(functionsNone()), "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "DONE" })) }));
    await tapDone();
    await userEvent.click(await screen.findByRole("button", { name: "Alleen afvinken" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
    expect(fetch.calls().some((c) => c.startsWith("POST /api/workouts/manual"))).toBe(false);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("400 field planItem: the plan word under the sheet, the sheet stays", async () => {
    serve(routes({ "GET /api/functions": json(functionsNone()), "POST /api/workouts/manual": json({ code: "WORKOUT_INVALID", message: "x", field: "planItem" }, 400) }));
    await tapDone();
    const sheet = await screen.findByRole("dialog", { name: "Training invoeren" });
    await userEvent.click(within(sheet).getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit staat niet meer zo in je week. Probeer het opnieuw vanuit Week.")).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("409 GARMIN_CONNECTED: the sheet closes (the entry gives way) and B2's line says a Garmin is linked", async () => {
    serve(routes({ "GET /api/functions": json(functionsNone()), "POST /api/workouts/manual": problem(409, "GARMIN_CONNECTED") }));
    await tapDone();
    const sheet = await screen.findByRole("dialog", { name: "Training invoeren" });
    await userEvent.click(within(sheet).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(screen.getByRole("alert")).toHaveTextContent("Er is al een Garmin gekoppeld.");
  });

  it("W10: once the mode is known the tap opens the sheet at once, without a second read of /api/functions", async () => {
    const fetch = serve(routes({ "GET /api/functions": json(functionsNone()) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions")); // the one background read of the page
    await new Promise((r) => setTimeout(r, 20));
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    expect(await screen.findByRole("dialog", { name: "Training invoeren" })).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });

  it("W10 (fix 2): a tap while the page's warm-up read is still in flight joins that read: one GET /api/functions, then the sheet", async () => {
    let answer: (r: Response) => void = () => undefined;
    const fetch = serve(routes({ "GET /api/functions": () => new Promise<Response>((r) => (answer = r)) as unknown as Response }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions")); // the warm-up is in flight
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    await new Promise((r) => setTimeout(r, 20));
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
    answer(json(functionsNone()));
    expect(await screen.findByRole("dialog", { name: "Training invoeren" })).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });

  it("W10: an earlier GET /api/weight (Gewicht, Eten) that said canEnter is the hint: no read of /api/functions at all", async () => {
    const fetch = serve(routes({ "GET /api/weight": json({ ...weight(), canEnter: true }), "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response }));
    await getWeight(); // the client-side session visited a page that read the weight
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    expect(await screen.findByRole("dialog", { name: "Training invoeren" })).toBeInTheDocument();
    expect(fetch.calls()).not.toContain("GET /api/functions");
  });
});

describe("Gedaan with a connected Garmin", () => {
  it("is the existing PATCH, no sheet", async () => {
    const fetch = serve(routes({ "GET /api/functions": json({ ...functionsNone(), garmin: "CONNECTED" }), "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "DONE" })) }));
    await tapDone();
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("an older server without /api/functions reads as CONNECTED: the PATCH", async () => {
    const fetch = serve(routes({ "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "DONE" })) }));
    await tapDone();
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("only 'Gedaan' waits for the mode: Overgeslagen is the PATCH even while /api/functions never answers", async () => {
    // W10: the page warms the mode once in the background; a tap other than Gedaan never depends on it
    const fetch = serve(routes({ "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response, "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "SKIPPED" })) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("radio", { name: "Overgeslagen" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
    expect(fetch.calls().filter((c) => c === "GET /api/functions").length).toBeLessThanOrEqual(1); // the background read only
  });
});
