import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { useFoodDay } from "@/components/food/useFoodDay";
import { coachRoutePath } from "@/lib/coachRoutes";
import { setActiveLang } from "@/lib/i18n";
import { json, problem, profile, serve, TODAY, weekResponse, type Routes } from "./fixtures";

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const card = (over: Record<string, unknown> = {}) => ({
  id: 41,
  kind: "FOOD_LOG",
  status: "OPEN",
  title: "Eten loggen · ontbijt, vandaag",
  lines: ["Havermout · 60 g · 220 kcal", "Samen 220 kcal, 8 g eiwit"],
  confirmLabel: "Toevoegen",
  dismissLabel: "Niet nu",
  doneText: null,
  refresh: ["food"],
  ...over,
});
const coachMsg = (over: Record<string, unknown> = {}) => ({ id: 2, role: "COACH", text: "Ik heb het klaargezet.", createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TEXT", actions: [card()], links: [], ...over });
const listing = (messages: unknown[]) => json({ messages, hasMore: false });
const routes = (messages: unknown[], extra: Routes = {}): Routes => ({
  "GET /api/coach/messages?limit=30": listing(messages),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
  ...extra,
});

function FoodProbe() {
  const { state } = useFoodDay(null);
  return <p data-testid="food">{state.kind}</p>;
}

describe("Coach actions: cards", () => {
  it("renders the server's title, lines and both buttons", async () => {
    serve(routes([coachMsg()]));
    render(<CoachChat />);
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    expect(within(group).getByText("Havermout · 60 g · 220 kcal")).toBeInTheDocument();
    expect(within(group).getByText("Samen 220 kcal, 8 g eiwit")).toBeInTheDocument();
    expect(within(group).getByRole("button", { name: "Toevoegen" })).toBeEnabled();
    expect(within(group).getByRole("button", { name: "Niet nu" })).toBeEnabled();
  });

  it("accept posts once, shows the done text with a check and no buttons, and tells the food readout to re-read", async () => {
    const accept = vi.fn(() => json({ action: card({ status: "DONE", doneText: "Toegevoegd bij ontbijt." }) }));
    const fetch = serve(routes([coachMsg()], { "POST /api/coach/actions/41/accept": accept, "GET /api/food": json({}) }));
    render(
      <>
        <FoodProbe />
        <CoachChat />
      </>,
    );
    await waitFor(() => expect(screen.getByTestId("food")).toHaveTextContent("ready"));
    const reads = () => fetch.calls().filter((c) => c === "GET /api/food").length;
    expect(reads()).toBe(1);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    await waitFor(() => expect(group).toHaveTextContent("✓ Toegevoegd bij ontbijt."));
    expect(within(group).queryByRole("button")).toBeNull();
    expect(accept).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(reads()).toBe(2));
  });

  it("accept of a profile card re-reads the coach profile", async () => {
    const fetch = serve(
      routes([coachMsg({ actions: [card({ kind: "PROFILE", refresh: ["profile"] })] })], {
        "POST /api/coach/actions/41/accept": json({ action: card({ kind: "PROFILE", refresh: ["profile"], status: "DONE", doneText: "Opgeslagen in je profiel." }) }),
      }),
    );
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/coach/profile")).toHaveLength(2));
  });

  it("dismiss posts and shows the dismissed text without a check or buttons", async () => {
    const dismiss = vi.fn(() => json({ action: card({ status: "DISMISSED", doneText: "Niet gedaan." }) }));
    const fetch = serve(routes([coachMsg()], { "POST /api/coach/actions/41/dismiss": dismiss }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Niet nu" }));
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    await waitFor(() => expect(group).toHaveTextContent("Niet gedaan."));
    expect(group).not.toHaveTextContent("✓");
    expect(within(group).queryByRole("button")).toBeNull();
    expect(dismiss).toHaveBeenCalledTimes(1);
    expect(fetch.calls().filter((c) => c.startsWith("GET /api/food"))).toHaveLength(0);
  });

  it("a closed card (409) on an old message re-reads that message, not the newest page, and shows its stored state", async () => {
    // the card sits on message 2; five newer messages push it out of any "latest" window
    const newer = [3, 4, 5, 6, 7].map((id) => coachMsg({ id, text: `Later ${id}`, actions: [] }));
    const fetch = serve(
      routes([coachMsg(), ...newer], {
        "GET /api/coach/messages?before=3&limit=1": listing([coachMsg({ actions: [card({ status: "DONE", doneText: "Toegevoegd bij ontbijt." })] })]),
        "POST /api/coach/actions/41/accept": problem(409, "ACTION_CLOSED"),
      }),
    );
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    await waitFor(() => expect(group).toHaveTextContent("Toegevoegd bij ontbijt."));
    expect(within(group).queryByRole("button")).toBeNull();
    expect(fetch.calls()).toContain("GET /api/coach/messages?before=3&limit=1");
  });

  it("a card the service rejected (422) shows the FAILED card from the problem without another read and without buttons", async () => {
    const failedCard = card({ status: "FAILED", doneText: "Dit lukte niet meer; er is niets veranderd." });
    const fetch = serve(routes([coachMsg()], { "POST /api/coach/actions/41/accept": json({ code: "ACTION_INVALID", action: failedCard }, 422) }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    await waitFor(() => expect(group).toHaveTextContent("Dit lukte niet meer; er is niets veranderd."));
    expect(within(group).queryByRole("button")).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(fetch.calls().filter((c) => c.startsWith("GET /api/coach/messages"))).toHaveLength(1);
  });

  it("a card that no longer exists (404) loses its buttons and never offers a retry loop", async () => {
    const accept = vi.fn(() => problem(404, "ACTION_NOT_FOUND"));
    serve(routes([coachMsg()], { "POST /api/coach/actions/41/accept": accept }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    await waitFor(() => expect(within(group).queryByRole("button")).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
    expect(accept).toHaveBeenCalledTimes(1);
  });

  it("moves focus to the status line when a card closes", async () => {
    serve(routes([coachMsg()], { "POST /api/coach/actions/41/accept": json({ action: card({ status: "DONE", doneText: "Toegevoegd bij ontbijt." }) }) }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const line = await screen.findByText(/Toegevoegd bij ontbijt\./);
    await waitFor(() => expect(line).toHaveFocus());
  });

  it("a failed card from the server shows its text and no buttons", async () => {
    serve(routes([coachMsg({ actions: [card({ status: "FAILED", doneText: "Dit lukte niet meer; er is niets veranderd." })] })]));
    render(<CoachChat />);
    const group = await screen.findByRole("group", { name: "Eten loggen · ontbijt, vandaag" });
    expect(group).toHaveTextContent("Dit lukte niet meer; er is niets veranderd.");
    expect(group).not.toHaveTextContent("✓");
    expect(within(group).queryByRole("button")).toBeNull();
  });

  it("a 5xx shows the generic save line with a retry that posts again", async () => {
    let n = 0;
    const accept = vi.fn(() => (++n === 1 ? problem(500, "X") : json({ action: card({ status: "DONE", doneText: "Toegevoegd bij ontbijt." }) })));
    serve(routes([coachMsg()], { "POST /api/coach/actions/41/accept": accept }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Niet opgeslagen.");
    await userEvent.click(within(alert).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(screen.getByRole("group", { name: "Eten loggen · ontbijt, vandaag" })).toHaveTextContent("Toegevoegd bij ontbijt."));
    expect(accept).toHaveBeenCalledTimes(2);
  });
});

describe("Coach actions: links", () => {
  it("renders the server's labels as links to the matching web pages and skips unknown routes", async () => {
    serve(
      routes([
        coachMsg({
          actions: [],
          links: [
            { route: "food:2026-11-29", label: "Open Eten" },
            { route: "workout:123", label: "Open deze training" },
            { route: "settings:coach", label: "Coach-instellingen" },
            { route: "nope", label: "Onbekend" },
          ],
        }),
      ]),
    );
    render(<CoachChat />);
    expect(await screen.findByRole("link", { name: "Open Eten" })).toHaveAttribute("href", "/food?date=2026-11-29");
    expect(screen.getByRole("link", { name: "Open deze training" })).toHaveAttribute("href", "/workouts/123");
    expect(screen.getByRole("link", { name: "Coach-instellingen" })).toHaveAttribute("href", "/settings/coach");
    expect(screen.queryByText("Onbekend")).toBeNull();
  });

  it("maps every route of the vocabulary", () => {
    expect(
      ["today", "food", "week", "weight", "days", "workouts", "journal", "strength", "settings:coach", "food:x", "workout:abc", "bogus"].map(coachRoutePath),
    ).toEqual(["/", "/food", "/week", "/week", "/verloop", "/workouts", "/journal", "/workouts/strength", "/settings/coach", null, null, null]);
  });

  it("a message without actions or links renders as before (no cards, no links)", async () => {
    serve(routes([{ id: 2, role: "COACH", text: "Goed bezig.", createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TEXT" }]));
    const { container } = render(<CoachChat />);
    expect(await screen.findByText("Goed bezig.")).toBeInTheDocument();
    expect(container.querySelector(".ch-action, .ch-links")).toBeNull();
  });
});
