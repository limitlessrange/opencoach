// Web fix round 3 (ADR 0021 R22, R24.7-R24.9; design D50): one test per behaviour.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { LinksSettings } from "@/components/settings/LinksSettings";
import { SetupView } from "@/components/setup/SetupView";
import { WeekView } from "@/components/week/WeekView";
import { setActiveLang } from "@/lib/i18n";
import { typeModel } from "./modelForm";
import { connection, day, ICS, integrations, json, NO_CONNECTION, nextWeek, plan, problem, profile, serve, TODAY, weekResponse, weight, workout, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: nav.push }),
  usePathname: () => "/week",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  nav.replace.mockClear();
  nav.push.mockClear();
  sessionStorage.clear();
});

const admin = json({ authEnabled: true, authenticated: true, user: { username: "a", role: "ADMIN", mustChangePassword: false } });
const user = json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } });

describe("R22: RELINK", () => {
  const links = (data: ReturnType<typeof integrations>) => serve({ "GET /api/integrations": json(data), "GET /api/auth/session": user });

  it("a feed whose stored link no longer decrypts says 'koppel opnieuw', not 'niet bereikbaar'", async () => {
    links(integrations({ calendar: { feeds: [{ ...ICS, id: 4, label: "Privé", status: "FAILED", errorCode: "RELINK", lastFetchedAt: null }] } }));
    const { container } = render(<LinksSettings />);
    expect(await screen.findByText(/koppel opnieuw: de opgeslagen link is niet meer te lezen/)).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/niet bereikbaar|RELINK/);
  });

  it("a Mealie whose stored token no longer decrypts says 'koppel opnieuw'; NOT_MEALIE keeps 'fout bij ophalen'", async () => {
    links(integrations({ mealie: { configured: true, baseUrl: "http://m", status: "FAILED", errorCode: "RELINK", recipeCount: null, lastFetchedAt: null } }));
    const first = render(<LinksSettings />);
    expect(await screen.findByText("koppel opnieuw: de opgeslagen token is niet meer te lezen")).toBeInTheDocument();
    first.unmount();
    links(integrations({ mealie: { configured: true, baseUrl: "http://m", status: "FAILED", errorCode: "NOT_MEALIE", recipeCount: null, lastFetchedAt: null } }));
    render(<LinksSettings />);
    expect(await screen.findByText("fout bij ophalen")).toBeInTheDocument();
  });
});

describe("R24.8: secretsReason words", () => {
  it.each([
    ["UNWRITABLE", "Koppelingen staan uit: de server kan zijn sleutelbestand niet schrijven. Zet OPENCOACH_SECRETS_KEY of maak de map schrijfbaar."],
    ["INVALID_KEY_FILE", "Koppelingen staan uit: het sleutelbestand van de server is beschadigd. Zet OPENCOACH_SECRETS_KEY of herstel het bestand."],
    ["INVALID_ENV_KEY", "Koppelingen staan uit: OPENCOACH_SECRETS_KEY is geen geldige sleutel (32 bytes, base64)."],
  ] as const)("the admin sees the words of %s on Koppelingen", async (reason, words) => {
    serve({ "GET /api/integrations": json(integrations({ secretsReady: false, secretsReason: reason })), "GET /api/auth/session": admin });
    render(<LinksSettings />);
    expect(await screen.findByText(words)).toBeInTheDocument();
  });

  it("a user sees only the ask-your-admin sentence, whatever the reason", async () => {
    serve({ "GET /api/integrations": json(integrations({ secretsReady: false, secretsReason: "INVALID_ENV_KEY" })), "GET /api/auth/session": user });
    render(<LinksSettings />);
    expect(await screen.findByText("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.")).toBeInTheDocument();
  });

  it("the Taalmodel form shows the admin's words for the reason on a 503 SECRETS_KEY_MISSING", async () => {
    serve({
      "GET /api/integrations": json(integrations({ secretsReady: false, secretsReason: "INVALID_KEY_FILE" })),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
      "GET /api/coach/connection": json(NO_CONNECTION),
      "GET /api/auth/session": admin,
      "PUT /api/coach/connection": problem(503, "SECRETS_KEY_MISSING"),
      "POST /api/coach/connection/models": json({ models: ["a"] }),
    });
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /^Taalmodel koppelen/ }));
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText(/het sleutelbestand van de server is beschadigd/)).toBeInTheDocument();
  });
});

describe("R24.7: a 5xx without a code is read like a timeout", () => {
  const msg = (id: number, role: string, text: string, createdAt: string) => ({ id, role, text, createdAt, proposalIds: [], kind: "TEXT" });
  const chat = (extra: Routes = {}): Routes => ({
    "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }),
    "GET /api/coach/profile": json(profile()),
    "GET /api/week": json(weekResponse()),
    ...extra,
  });
  const send = async () => {
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Hoi coach");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
  };

  it("a 504 from the proxy: the client looks first; a stored turn replaces the temporary message and no retry is offered", async () => {
    let gets = 0;
    serve(
      chat({
        "GET /api/coach/messages?limit=30": () => {
          gets++;
          const now = new Date().toISOString();
          return json({ messages: gets === 1 ? [] : [msg(11, "USER", "Hoi coach", now), msg(12, "COACH", "Opgeslagen antwoord.", now)], hasMore: false });
        },
        "POST /api/coach/messages": new Response("gateway timeout", { status: 504 }),
      }),
    );
    render(<CoachChat />);
    await send();
    expect(await screen.findByText("Opgeslagen antwoord.")).toBeInTheDocument();
    expect(screen.getAllByText("Hoi coach")).toHaveLength(1);
    expect(screen.queryByRole("button", { name: "Opnieuw" })).toBeNull();
  });

  it("an identical older message does not count as the stored turn (the match uses the send-start clock)", async () => {
    const old = new Date(Date.now() - 3_600_000).toISOString();
    serve(
      chat({
        "GET /api/coach/messages?limit=30": json({ messages: [msg(3, "USER", "Hoi coach", old)], hasMore: false }),
        "POST /api/coach/messages": new Response("bad gateway", { status: 502 }),
      }),
    );
    render(<CoachChat />);
    await send();
    expect(await screen.findByRole("alert")).toHaveTextContent("De coach gaf geen antwoord.");
    expect(screen.getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
  });
});

describe("W22: the short chat placeholder below 480 px", () => {
  it("uses 'Vraag je coach' on a narrow screen and the long one otherwise", async () => {
    const stub = (matches: boolean) => vi.stubGlobal("matchMedia", (q: string) => ({ matches: q.includes("max-width") ? matches : false, addEventListener: () => {}, removeEventListener: () => {} }));
    const routes: Routes = { "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }), "GET /api/coach/profile": json(profile()), "GET /api/week": json(weekResponse()) };
    stub(true);
    serve(routes);
    const narrow = render(<CoachChat />);
    expect(await screen.findByPlaceholderText("Vraag je coach")).toBeInTheDocument();
    narrow.unmount();
    stub(false);
    serve(routes);
    render(<CoachChat />);
    expect(await screen.findByPlaceholderText("Vraag of vertel iets aan je coach")).toBeInTheDocument();
  });
});

describe("D50: no disclosure without content", () => {
  it("a workout whose expanded block would be empty is plain text: no button, no chevron", async () => {
    const days = weekResponse().days.map((d) =>
      d.date === "2026-12-02" ? day(d.date, { workouts: [workout({ id: 90, kind: "RUN", title: "", why: null, start: "07:00" })] }) : d,
    );
    serve({
      "GET /api/week": json(weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "DRAFT", source: "FALLBACK", fallbackReason: "OFF" }), days })),
      "GET /api/week?week=2026-W50": json(nextWeek()),
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
    });
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const row = container.querySelector("[data-workout='90']") as HTMLElement;
    expect(within(row).queryByRole("button")).toBeNull();
    expect(row.querySelector(".wk-chevd")).toBeNull();
    expect(row.querySelector(".wk-wplain")).not.toBeNull();
  });

  it("a workout with something to show keeps its disclosure", async () => {
    serve({
      "GET /api/week": json(weekResponse()),
      "GET /api/week?week=2026-W50": json(nextWeek()),
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
    });
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(within(container.querySelector("[data-workout='82']") as HTMLElement).getByRole("button", { name: /19:30/ })).toHaveAttribute("aria-expanded", "true");
  });
});

describe("W4-W7: Settings > Coach order and forms", () => {
  const routes = (conn = connection()): Routes => ({
    "GET /api/integrations": json(integrations()),
    "GET /api/coach/profile": json(profile()),
    "GET /api/weight": json(weight()),
    "GET /api/coach/connection": json(conn),
    "GET /api/auth/session": user,
    "PUT /api/coach/connection": (b) => json(connection({ ...(b as object) })),
    "POST /api/coach/connection/models": json({ models: ["a"] }),
  });

  it("the unlink verb is the last group of the page, after the profile", async () => {
    serve(routes());
    const { container } = render(<CoachSettings />);
    await screen.findByRole("region", { name: "Taalmodel" });
    const blocks = Array.from(container.querySelectorAll(".cs-page > section"));
    expect(blocks.at(-1)?.getAttribute("aria-label")).toBe("Taalmodel ontkoppelen");
    expect(blocks.at(-2)?.querySelector("#cs-focus-h")).not.toBeNull(); // ADR 0026: Workouts and Focus close the content groups
    expect(blocks.at(-3)?.querySelector("#cs-workouts-h")).not.toBeNull();
    expect(blocks.at(-4)?.querySelector("#cs-fixedmeals-h")).not.toBeNull(); // ADR 0022 F15: Vaste maaltijden sits after the profile
    expect(blocks.at(-5)?.querySelector("#cs-profile-h")).not.toBeNull();
  });

  it("every group head is one style: an h2 for Coach, Taalmodel, Wat de coach van je weet, Vaste maaltijden, Workouts and Focus", async () => {
    serve(routes());
    const { container } = render(<CoachSettings />);
    await screen.findByRole("region", { name: "Taalmodel" });
    expect(Array.from(container.querySelectorAll(".cs-page h2")).map((h) => h.textContent)).toEqual(["Coach", "Taalmodel", "Wat de coach van je weet", "Vaste maaltijden", "Workouts", "Focus"]);
  });

  it("opening the Taalmodel form closes the profile form and the other way round (one ink Opslaan)", async () => {
    serve(routes());
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    expect(screen.getAllByRole("button", { name: "Opslaan" })).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: /Koppeling wijzigen/ }));
    expect(screen.getAllByRole("button", { name: "Opslaan" })).toHaveLength(1);
    expect(screen.getByLabelText("Adres")).toBeInTheDocument();
    expect(screen.queryByLabelText("Wat je wilt bereiken")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen" }));
    expect(screen.queryByLabelText("Adres")).toBeNull();
    expect(screen.getByLabelText("Wat je wilt bereiken")).toBeInTheDocument();
  });

  it("Soort uses the settings segmented control (radios) like the Coach track", async () => {
    serve(routes());
    const { container } = render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Koppeling wijzigen/ }));
    expect(container.querySelectorAll(".ui-seg")).toHaveLength(2); // Coach track + Soort
    expect(screen.getByRole("radio", { name: "Google Gemini" })).toBeChecked();
  });

  it("a new link sends structuredOutput false (an unlinked connection may carry null); a linked one keeps its value", async () => {
    const fetch = serve(routes(NO_CONNECTION));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /^Taalmodel koppelen/ }));
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/connection"));
    const put = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT");
    expect(JSON.parse(String((put?.[1] as RequestInit).body)).structuredOutput).toBe(false);
  });
});

describe("W14-W15, W21: /setup rows", () => {
  const steps = (s: [string, boolean][], show = true) => ({ steps: s.map(([id, done]) => ({ id, done })), show });
  const base = (setup: object): Routes => ({ "GET /api/setup": json(setup), "GET /api/auth/session": user });

  it("the whole not-done row is the link; a done row is not a target; 'klaar' reserves the chevron column", async () => {
    serve(base(steps([["GARMIN_KEY", true], ["CALENDAR", false]])));
    const { container } = render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    const open = container.querySelector("[data-step=CALENDAR] a") as HTMLElement;
    expect(open).toHaveAttribute("href", "/settings/koppelingen");
    expect(open.textContent).toContain("Je agenda's");
    expect(open.textContent).toContain("Instellen");
    expect(container.querySelector("[data-step=GARMIN_KEY] a")).toBeNull();
    expect(container.querySelector("[data-step=GARMIN_KEY] .su-gap")).not.toBeNull();
  });

  it("'Niet meer tonen' is hidden when there is nothing to dismiss (show=false)", async () => {
    serve(base(steps([["GARMIN_KEY", true]], false)));
    render(<SetupView />);
    await screen.findByText("Garmin-sleutel");
    expect(screen.queryByRole("button", { name: "Niet meer tonen" })).toBeNull();
    expect(screen.getByRole("link", { name: "Naar je week" })).toBeInTheDocument();
  });

  it("reads the checklist again when the user comes back (focus), so a step done elsewhere is not stale", async () => {
    let reads = 0;
    serve({ "GET /api/auth/session": user, "GET /api/setup": () => json(steps([["CALENDAR", ++reads > 1]])) });
    const { container } = render(<SetupView />);
    await screen.findByText("Je agenda's");
    expect(container.querySelector("[data-step=CALENDAR] a")).not.toBeNull();
    await act(async () => {
      fireEvent.focus(window);
    });
    await waitFor(() => expect(container.querySelector("[data-step=CALENDAR] .su-done")).not.toBeNull());
  });
});

describe("R24.7 / action words: a past week", () => {
  it("400 PAST_WEEK says 'Deze week is al voorbij.'", async () => {
    serve({
      "GET /api/week": json(weekResponse({ view: "NONE", accepted: null })),
      "GET /api/week?week=2026-W50": json(nextWeek()),
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
      "POST /api/week/draft": problem(400, "PAST_WEEK"),
    });
    render(<WeekView />);
    await userEvent.click(await screen.findByRole("button", { name: "Maak een weekplan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze week is al voorbij.");
  });
});

describe("round 4: edges", () => {
  it("the fixed-session verbs sit on the column edges: 'Verwijderen' flush right, 'Vaste training toevoegen' flush left", async () => {
    serve({
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
      "GET /api/coach/connection": json(connection()),
      "GET /api/auth/session": user,
    });
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    expect(screen.getByRole("button", { name: "Verwijderen" })).toHaveClass("wk-flushr");
    expect(screen.getByRole("button", { name: "Vaste training toevoegen" })).toHaveClass("wk-flush", "cs-addverb");
  });

  it("the Soort control carries the class that stacks it below 30rem", async () => {
    serve({
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": json(profile()),
      "GET /api/weight": json(weight()),
      "GET /api/coach/connection": json(connection()),
      "GET /api/auth/session": user,
    });
    const { container } = render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Koppeling wijzigen/ }));
    expect(container.querySelector("fieldset.cm-kind")).not.toBeNull();
  });
});
