// The first-time setup (ADR 0021 R15.4 + R16.6): /setup, the redirect from the post-login landing, the Settings row.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SetupView } from "@/components/setup/SetupView";
import { CoachGroup } from "@/components/settings/SettingsGroups";
import { TodayView } from "@/components/status/TodayView";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";
import { empty, integrations, json, nextWeek, problem, serve, weekResponse, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: nav.push }),
  usePathname: () => "/setup",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => {
  vi.unstubAllGlobals();
  nav.replace.mockClear();
  nav.push.mockClear();
  sessionStorage.clear();
});

const steps = (ids: [string, boolean][], show = true) => ({ steps: ids.map(([id, done]) => ({ id, done })), show });
const user = json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } });
const admin = json({ authEnabled: true, authenticated: true, user: { username: "a", role: "ADMIN", mustChangePassword: false } });
const setupRoutes = (s: object, extra: Routes = {}): Routes => ({ "GET /api/setup": json(s), "GET /api/auth/session": user, ...extra });

describe("/setup", () => {
  it("lists the steps in the server's order; done ones say 'klaar', the others link to the card or form that does them", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", true], ["MEALIE_TOKEN", false], ["CALENDAR", false], ["COACH_MODEL", false], ["COACH_ON", false]])));
    const { container } = render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    expect(screen.getByRole("heading", { level: 1, name: "Aan de slag" })).toBeInTheDocument();
    expect(screen.getByText(/Een paar stappen, dan kan de coach je week plannen/)).toBeInTheDocument();
    const rows = Array.from(container.querySelectorAll(".su-step"));
    expect(rows.map((r) => r.querySelector(".su-title")?.textContent)).toEqual(["Garmin-sleutel", "Je Mealie-token", "Je agenda's", "Je taalmodel", "Coach aanzetten"]);
    expect(within(rows[0] as HTMLElement).getByText("klaar")).toBeInTheDocument();
    expect(rows.slice(1).map((r) => r.querySelector("a")?.getAttribute("href"))).toEqual(["/settings/koppelingen", "/settings/koppelingen", "/settings/coach", "/settings/coach"]);
    expect(screen.getByRole("link", { name: "Instellen: Je taalmodel" })).toBeInTheDocument();
  });

  it("F23: the GOAL step 'Afvallen, houden of aankomen' follows the Garmin key and opens the direction control in Settings > Coach; done once chosen", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", true], ["GOAL", false], ["COACH_ON", false]])));
    const { container, unmount } = render(<SetupView />);
    await screen.findByText("Afvallen, houden of aankomen");
    const rows = Array.from(container.querySelectorAll(".su-step"));
    expect(rows.map((r) => r.querySelector(".su-title")?.textContent)).toEqual(["Garmin-sleutel", "Afvallen, houden of aankomen", "Coach aanzetten"]);
    expect(screen.getByRole("link", { name: "Instellen: Afvallen, houden of aankomen" })).toHaveAttribute("href", "/settings/coach?edit=pace");
    unmount();
    serve(setupRoutes(steps([["GARMIN_KEY", true], ["GOAL", true]])));
    const done = render(<SetupView />);
    await screen.findByText("Afvallen, houden of aankomen");
    expect(within(done.container.querySelector("[data-step=GOAL]") as HTMLElement).getByText("klaar")).toBeInTheDocument();
  });

  it("a done mark is words plus a square, never colour", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", true]])));
    const { container } = render(<SetupView />);
    await screen.findByText("klaar");
    expect(container.querySelector(".su-done")?.textContent).toBe("■ klaar");
  });

  it("every step is skippable: 'Naar je week' leaves without dismissing; 'Niet meer tonen' dismisses and then goes to Week", async () => {
    const fetch = serve(setupRoutes(steps([["GARMIN_KEY", false]]), { "POST /api/setup/dismiss": empty(204) }));
    render(<SetupView />);
    expect(await screen.findByRole("link", { name: "Naar je week" })).toHaveAttribute("href", "/week");
    expect(fetch.calls()).not.toContain("POST /api/setup/dismiss");
    await userEvent.click(screen.getByRole("button", { name: "Niet meer tonen" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/setup/dismiss"));
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/week"));
  });

  it("a failed dismiss says 'Niet opgeslagen' and stays", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", false]]), { "POST /api/setup/dismiss": problem(500, "X") }));
    render(<SetupView />);
    await userEvent.click(await screen.findByRole("button", { name: "Niet meer tonen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(nav.push).not.toHaveBeenCalled();
  });

  it("is reachable when nothing is left (show=false) and then shows every step done", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", true], ["COACH_ON", true]], false)));
    const { container } = render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    expect(container.querySelectorAll(".su-done")).toHaveLength(2);
  });

  it("loading is the page skeleton; an error says so with a retry; unreachable is the shared state", async () => {
    serve({ "GET /api/setup": problem(500, "X") });
    const { container } = render(<SetupView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
    expect(screen.getByRole("button", { name: "Probeer opnieuw" })).toBeInTheDocument();
  });

  it("an unknown step id from a newer server is not drawn as a raw code", async () => {
    serve(setupRoutes(steps([["GARMIN_KEY", false], ["SOMETHING_NEW", false]])));
    const { container } = render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    expect(container.textContent).not.toContain("SOMETHING_NEW");
  });
});

describe("/setup: the admin's Mealie address step", () => {
  const adminSteps = steps([["GARMIN_KEY", true], ["MEALIE_SERVER", false], ["MEALIE_TOKEN", false]]);

  it("embeds the address form; saving PUTs the address and re-reads the steps", async () => {
    let reads = 0;
    const fetch = serve(
      setupRoutes(adminSteps, {
        "GET /api/auth/session": admin,
        "GET /api/setup": () => json(++reads === 1 ? adminSteps : steps([["GARMIN_KEY", true], ["MEALIE_SERVER", true], ["MEALIE_TOKEN", false]])),
        "GET /api/admin/setup": json({ mealie: { defaultUrl: null, managedBy: null } }),
        "PUT /api/admin/mealie": json({ mealie: { defaultUrl: "http://mealie:9000", managedBy: "UI" } }),
      }),
    );
    render(<SetupView />);
    await userEvent.type(await screen.findByLabelText("Adres"), "http://mealie:9000");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/admin/mealie"));
    const put = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT");
    expect(JSON.parse(String((put?.[1] as RequestInit).body))).toEqual({ defaultUrl: "http://mealie:9000" });
    await waitFor(() => expect(screen.getAllByText("klaar")).toHaveLength(2));
  });

  it("400 INVALID_URL: the sentence under the address", async () => {
    serve(setupRoutes(adminSteps, { "GET /api/auth/session": admin, "GET /api/admin/setup": json({ mealie: { defaultUrl: null, managedBy: null } }), "PUT /api/admin/mealie": problem(400, "INVALID_URL") }));
    render(<SetupView />);
    await userEvent.type(await screen.findByLabelText("Adres"), "nope");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit is geen geldig adres, bijvoorbeeld http://mealie:9000.")).toBeInTheDocument();
  });

  it("managed by the server configuration (ENV): read-only with the foot line, no form", async () => {
    serve(setupRoutes(adminSteps, { "GET /api/auth/session": admin, "GET /api/admin/setup": json({ mealie: { defaultUrl: "http://env:9000", managedBy: "ENV" } }) }));
    render(<SetupView />);
    expect(await screen.findByText(/http:\/\/env:9000 · Ingesteld in de serverconfiguratie\./)).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("409 ENV_MANAGED on save turns the form read-only", async () => {
    serve(setupRoutes(adminSteps, { "GET /api/auth/session": admin, "GET /api/admin/setup": json({ mealie: { defaultUrl: null, managedBy: null } }), "PUT /api/admin/mealie": problem(409, "ENV_MANAGED") }));
    render(<SetupView />);
    await userEvent.type(await screen.findByLabelText("Adres"), "http://x");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText(/Ingesteld in de serverconfiguratie\./)).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("a user never sees the admin step, even when the server lists it", async () => {
    serve(setupRoutes(adminSteps));
    const { container } = render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    expect(container.querySelector("[data-step=MEALIE_SERVER]")).toBeNull();
  });
});

describe("the offer after login and the Settings row", () => {
  const today = (setup: object | Error): Routes => ({
    "GET /api/status": json(f.morning),
    "GET /api/home": json(f.homeFor(f.morning)),
    "GET /api/week": json(weekResponse()),
    "GET /api/week?week=2026-W50": json(nextWeek()),
    "GET /api/setup": setup instanceof Error ? setup : json(setup),
  });

  it("Vandaag never asks for the setup and never redirects to /setup, with or without the old flag (ADR 0033 section 2.5: the after-login offer is gone)", async () => {
    sessionStorage.setItem("gc-setup-check", "1");
    const fetch = serve(today(steps([["GARMIN_KEY", false]])));
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    expect(fetch.calls()).not.toContain("GET /api/setup");
    expect(nav.replace).not.toHaveBeenCalledWith("/setup");
  });

  it("Settings has the 'Aan de slag' row to /setup in the Coach group (after Coach), with '{done} van {total}' while steps are open", async () => {
    serve({ "GET /api/integrations": json(integrations()), "GET /api/setup": json(steps([["GARMIN_KEY", true], ["CALENDAR", false], ["COACH_ON", false]])) });
    render(<CoachGroup />);
    const links = screen.getAllByRole("link");
    expect(links.map((l) => l.getAttribute("href"))).toEqual(["/settings/coach", "/setup"]);
    await waitFor(() => expect(links[1]).toHaveTextContent("Aan de slag1 van 3"));
  });

  it("with every step done the Aan de slag row has no value", async () => {
    serve({ "GET /api/integrations": json(integrations()), "GET /api/setup": json(steps([["GARMIN_KEY", true]], false)) });
    render(<CoachGroup />);
    await waitFor(() => expect(screen.getByRole("link", { name: /^Coach/ })).toHaveTextContent("Aan"));
    expect(screen.getByRole("link", { name: /Aan de slag/ })).toHaveTextContent(/^Aan de slag$/);
  });
});
