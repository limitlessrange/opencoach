import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { LinksSettings } from "@/components/settings/LinksSettings";
import { CoachGroup, LinksGroup } from "@/components/settings/SettingsGroups";
import { setActiveLang } from "@/lib/i18n";
import { connection, empty, ICS, integrations, json, NO_CONNECTION, plain, problem, profile, serve, weight, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-11-29T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const coachRoutes = (extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  ...extra,
});
const putBody = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));

describe("Settings: Coach and Koppelingen groups (ADR 0028 item 9)", () => {
  it("Coach: a navigating row with its value (Aan)", async () => {
    serve({ "GET /api/integrations": json(integrations()) });
    render(<CoachGroup />);
    const coach = screen.getByRole("link", { name: /^Coach/ });
    expect(coach).toHaveAttribute("href", "/settings/coach");
    await waitFor(() => expect(coach).toHaveTextContent("Aan"));
  });

  it("Koppelingen: Agenda's ('1 agenda') and Mealie (gekoppeld) both open /settings/koppelingen", async () => {
    serve({ "GET /api/integrations": json(integrations()) });
    render(<LinksGroup />);
    const cal = screen.getByRole("link", { name: /^Agenda's/ });
    const mealie = screen.getByRole("link", { name: /^Mealie/ });
    expect(cal).toHaveAttribute("href", "/settings/koppelingen");
    expect(mealie).toHaveAttribute("href", "/settings/koppelingen");
    await waitFor(() => expect(cal).toHaveTextContent("1 agenda"));
    expect(mealie).toHaveTextContent("gekoppeld");
  });

  it.each([
    [{ available: false, enabled: false }, "Niet gekoppeld"],
    [{ available: true, enabled: false }, "Uit"],
  ])("coach value %j reads %s", async (coach, word) => {
    serve({ "GET /api/integrations": json(integrations({ coach: { provider: "x", providerName: null, ...coach } })) });
    render(<CoachGroup />);
    await waitFor(() => expect(screen.getByRole("link", { name: /^Coach/ })).toHaveTextContent(word));
  });
});

describe("Settings > Coach: read mode and the toggle", () => {
  it("shows what the coach knows as label/value pairs, an em dash for empty values, the provider note", async () => {
    // ADR 0037 G1: with a profile goal the server says PROFILE, and Garmin's goal is not shown any more
    serve(coachRoutes({ "GET /api/weight": json(weight({ goalSource: "PROFILE" })) }));
    const { container } = render(<CoachSettings />);
    expect(await screen.findByText("Fitter worden")).toBeInTheDocument();
    const pairs = Object.fromEntries(Array.from(container.querySelectorAll(".cs-dl > div")).map((d) => [d.querySelector("dt")?.textContent, d.querySelector("dd")?.textContent]));
    expect(plain(pairs["Streefgewicht"])).toBe("80,0 kg vóór 1 mei");
    expect(container.querySelector(".cs-dl .cs-note")).toBeNull();
    expect(pairs["Trainingen per week"]).toBe("4");
    expect(plain(pairs["Vaste trainingen"])).toBe("Di 19:30 · Basketbal · Zwaar · 90 min");
    expect(plain(pairs["Tijden"])).toBe("06:30 – 21:30 · 30 min ruimte rond afspraken");
    expect(pairs["Maaltijden in je plan"]).toBe("Avondeten");
    expect(pairs["Verder nog"]).toBe("—");
    expect(screen.getByText("De coach gebruikt Google Gemini.")).toBeInTheDocument();
    expect(screen.queryByText(/De coach vult dit in tijdens/)).toBeNull();
  });

  it("ADR 0037 G3: without a profile goal Garmin's goal counts and the note says so, under its value in the same row", async () => {
    serve(coachRoutes({ "GET /api/coach/profile": json(profile({ weightGoalKg: null, weightGoalDate: null })), "GET /api/weight": json(weight({ goalKg: 93, goalSource: "GARMIN" })) }));
    const { container } = render(<CoachSettings />);
    expect(await screen.findByText("Fitter worden")).toBeInTheDocument();
    const pairs = Object.fromEntries(Array.from(container.querySelectorAll(".cs-dl > div")).map((d) => [d.querySelector("dt")?.textContent, d.querySelector("dd")?.textContent]));
    expect(plain(pairs["Streefgewicht"])).toBe("—Je streefgewicht in Garmin is 93,0 kg. Dat telt tot je hier zelf een streefgewicht invult.");
    expect(container.querySelector(".cs-dl > div:nth-child(2) .cs-note")).not.toBeNull();
  });

  it("ADR 0040 R4.2: the app's goal wins and Garmin has another: the summary says so in the same note slot, the Garmin-only note stays away", async () => {
    serve(coachRoutes({ "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE", garminGoalKg: 93 })) }));
    const { container } = render(<CoachSettings />);
    expect(await screen.findByText("Fitter worden")).toBeInTheDocument();
    const pairs = Object.fromEntries(Array.from(container.querySelectorAll(".cs-dl > div")).map((d) => [d.querySelector("dt")?.textContent, d.querySelector("dd")?.textContent]));
    expect(plain(pairs["Streefgewicht"])).toBe("80,0 kg vóór 1 meiIn Garmin staat nog 93,0 kg. Pas je streefgewicht daar ook aan.");
    expect(container.querySelectorAll(".cs-dl .cs-note")).toHaveLength(1);
    expect(container.textContent).not.toContain("telt tot je hier zelf");
  });

  it("ADR 0040 R4.2: equal goals show no note in the summary", async () => {
    serve(coachRoutes({ "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE", garminGoalKg: 80 })) }));
    const { container } = render(<CoachSettings />);
    expect(await screen.findByText("Fitter worden")).toBeInTheDocument();
    expect(container.querySelector(".cs-dl .cs-note")).toBeNull();
  });

  it("ADR 0040 R4.2: the editor shows the note under the goal field and describes the input with it", async () => {
    serve(coachRoutes({ "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE", garminGoalKg: 93 })) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    const input = screen.getByLabelText("Streefgewicht");
    const note = document.getElementById("cs-kg-note") as HTMLElement;
    expect(plain(note.textContent)).toBe("In Garmin staat nog 93,0 kg. Pas je streefgewicht daar ook aan.");
    expect(input).toHaveAttribute("aria-describedby", "cs-kg-note");
  });

  it("the intake note shows until the intake is done", async () => {
    serve(coachRoutes({ "GET /api/coach/profile": json(profile({ intakeDone: false, goalText: "" })) }));
    render(<CoachSettings />);
    expect(await screen.findByText("De coach vult dit in tijdens jullie eerste gesprek. Je kunt alles aanpassen.")).toBeInTheDocument();
  });

  it("off -> on opens the opt-in first; 'Zet aan' saves with enabled and says 'De coach staat aan.'", async () => {
    const fetch = serve(coachRoutes({ "GET /api/coach/profile": json(profile({ enabled: false })), "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Aan" }));
    expect(screen.getByRole("heading", { name: "Coach aanzetten" })).toBeInTheDocument();
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile"); // nothing is saved before "Zet aan"
    await userEvent.click(screen.getByRole("button", { name: "Zet aan" }));
    expect(await screen.findByText("De coach staat aan.")).toHaveAttribute("role", "status");
    expect(putBody(fetch)).toMatchObject({ enabled: true });
  });

  it("opt-in 'Annuleren' leaves the coach off and saves nothing", async () => {
    const fetch = serve(coachRoutes({ "GET /api/coach/profile": json(profile({ enabled: false })) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Aan" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.queryByRole("heading", { name: "Coach aanzetten" })).toBeNull();
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile");
  });

  it("on -> off saves at once without a question and says nothing goes to the provider any more", async () => {
    const fetch = serve(coachRoutes({ "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Uit" }));
    expect(await screen.findByText("De coach staat uit. Er gaat niets meer naar Google Gemini.")).toBeInTheDocument();
    expect(putBody(fetch)).toMatchObject({ enabled: false });
    expect(screen.getByText(/Uit: er gaat niets naar buiten/)).toBeInTheDocument();
  });

  it("not configured: no toggle, 'Niet ingesteld', the explanation; the profile stays readable and editable", async () => {
    serve(coachRoutes({ "GET /api/integrations": json(integrations({ coach: { provider: "none", available: false, enabled: false, providerName: null } })), "GET /api/coach/connection": json(NO_CONNECTION) }));
    render(<CoachSettings />);
    expect(await screen.findByText("Je hebt nog geen taalmodel gekoppeld.")).toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: "Aan" })).toBeNull();
    expect(screen.getByRole("button", { name: /Taalmodel koppelen/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Aanpassen" })).toBeInTheDocument();
  });

  it("a failed read says so with a retry", async () => {
    serve(coachRoutes({ "GET /api/coach/profile": problem(500, "X") }));
    render(<CoachSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
  });
});

describe("Settings > Coach: the profile form", () => {
  const open = async (extra: Routes = {}) => {
    const fetch = serve(coachRoutes({ "PUT /api/coach/profile": (b) => json(b), ...extra }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    return fetch;
  };

  it("saves every field with the SAVED enabled and language, and returns to read mode with 'Opgeslagen.'", async () => {
    const fetch = await open();
    const goal = screen.getByLabelText("Wat je wilt bereiken");
    await userEvent.clear(goal);
    await userEvent.type(goal, "Sterker");
    await userEvent.click(screen.getByLabelText("Liever niet eten", { selector: "textarea" }));
    await userEvent.click(screen.getByRole("checkbox", { name: "Lunch" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Opgeslagen.")).toBeInTheDocument();
    expect(putBody(fetch)).toMatchObject({ enabled: true, language: "nl", goalText: "Sterker", mealSlots: ["DINNER", "LUNCH"], sessionsPerWeek: 4, weightGoalKg: 80, earliest: "06:30", bufferMinutes: 30 });
    expect(screen.queryByRole("form")).toBeNull();
  });

  it("validates before the PUT: one line under the field, nothing is sent", async () => {
    const fetch = await open();
    await userEvent.clear(screen.getByLabelText("Streefgewicht"));
    await userEvent.type(screen.getByLabelText("Streefgewicht"), "5");
    await userEvent.clear(screen.getByLabelText("Trainingen per week"));
    await userEvent.type(screen.getByLabelText("Trainingen per week"), "20");
    await userEvent.clear(screen.getByLabelText("Vroegst om"));
    await userEvent.type(screen.getByLabelText("Vroegst om"), "22:00");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Vul een gewicht in van 30 tot 300 kg.")).toBeInTheDocument();
    expect(screen.getByText("Kies een aantal van 1 tot 14.")).toBeInTheDocument();
    expect(screen.getByText("Vroegst moet vóór uiterlijk klaar liggen.")).toBeInTheDocument();
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile");
  });

  it("'Verder nog' carries its hint (profile.notesHint, ADR 0021 R41.4) and the field is described by it", async () => {
    await open();
    const hint = screen.getByText("Bijvoorbeeld een aandoening, medicijnen of wisseldiensten. De coach houdt er rekening mee, maar geeft geen medisch advies.");
    expect(screen.getByLabelText("Verder nog")).toHaveAccessibleDescription(hint.textContent ?? "");
  });

  it("text over 500 characters is refused inline", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByLabelText("Verder nog"));
    await userEvent.paste("x".repeat(501));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Maximaal 500 tekens.")).toBeInTheDocument();
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile");
  });

  it("400 INVALID_PROFILE shows 'Dit kon niet worden opgeslagen…' above the buttons and keeps the form", async () => {
    await open({ "PUT /api/coach/profile": problem(400, "INVALID_PROFILE") });
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet worden opgeslagen. Kijk de tijden en aantallen na.");
    expect(screen.getByRole("button", { name: "Opslaan" })).toBeInTheDocument();
  });

  it("Annuleren discards the edits", async () => {
    await open();
    await userEvent.type(screen.getByLabelText("Wat je wilt bereiken"), " en meer");
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.getByText("Fitter worden")).toBeInTheDocument();
  });

  it("fixed sessions: remove without a question, add through the inline sub-form (max 10)", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    expect(screen.queryByText(/Di 19:30/)).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Vaste training toevoegen" }));
    await userEvent.selectOptions(screen.getByLabelText("Dag"), "THURSDAY");
    await userEvent.selectOptions(screen.getByLabelText("Soort"), "STRENGTH");
    await userEvent.click(screen.getByRole("radio", { name: "Gewoon" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Vaste training toevoegen" })).getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Do 07:00 · Kracht · Gewoon · 45 min")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Opgeslagen.");
    expect(putBody(fetch).fixedSessions).toEqual([{ weekday: "THURSDAY", start: "07:00", minutes: 45, kind: "STRENGTH", intensity: "NORMAL", title: "", workoutId: null }]);
  });
});

describe("Settings > Koppelingen", () => {
  const links = (data = integrations(), extra: Routes = {}) => serve({ "GET /api/integrations": json(data), "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }), ...extra });

  it("feeds and Mealie as status in words: filled square for OK, hollow with the error word and the 'last times' tail for FAILED", async () => {
    links(
      integrations({
        calendar: {
          feeds: [
            { ...ICS, id: 3, label: "Werk", status: "OK", errorCode: null, lastFetchedAt: "2026-11-29T09:30:00" },
            { ...ICS, id: 4, label: "Privé", status: "FAILED", errorCode: "UNREACHABLE", lastFetchedAt: null },
            { ...ICS, id: 5, label: "Oud", status: "FAILED", errorCode: "HTTP_404", lastFetchedAt: null },
            { ...ICS, id: 6, label: "Raar", status: "FAILED", errorCode: "HTTP_500", lastFetchedAt: null },
            { ...ICS, id: 7, label: "Nieuw", status: "PENDING", errorCode: null, lastFetchedAt: null },
          ],
        },
      }),
    );
    const { container } = render(<LinksSettings />);
    expect(await screen.findByText("bijgewerkt 09:30")).toBeInTheDocument();
    expect(screen.getByText("niet bereikbaar · we gebruiken de laatst opgehaalde tijden")).toBeInTheDocument();
    expect(screen.getByText("link werkt niet meer · we gebruiken de laatst opgehaalde tijden")).toBeInTheDocument();
    expect(screen.getByText("fout 500 van de server · we gebruiken de laatst opgehaalde tijden")).toBeInTheDocument();
    expect(screen.getByText("wordt opgehaald…")).toBeInTheDocument();
    expect(Array.from(container.querySelectorAll(".ls-feed .ls-sq")).map((s) => s.textContent)).toEqual(["■", "□", "□", "□", "□"]);
    expect(screen.getByText("http://mealie:9000")).toBeInTheDocument();
    expect(screen.getByText("124 recepten · bijgewerkt 06:00")).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/UNREACHABLE|HTTP_404/);
  });

  it("a Mealie that fails to fetch says 'fout bij ophalen'", async () => {
    links(integrations({ mealie: { configured: true, baseUrl: "http://m", status: "FAILED", errorCode: "X", recipeCount: null, lastFetchedAt: null } }));
    render(<LinksSettings />);
    expect(await screen.findByText("fout bij ophalen")).toBeInTheDocument();
  });

  it("adding a calendar: the link is a password field, sent once, cleared afterwards, never shown", async () => {
    const fetch = links(integrations(), { "POST /api/integrations/calendar/feeds": json({ ...ICS, id: 9, label: "Privé", status: "PENDING", errorCode: null, lastFetchedAt: null }, 201) });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Agenda toevoegen/ }));
    expect(screen.getByText(/Plak de geheime iCal-link van je agenda/)).toBeInTheDocument();
    const url = screen.getByLabelText("Link");
    expect(url).toHaveAttribute("type", "password");
    expect(url).toHaveValue("");
    await userEvent.type(screen.getByLabelText("Naam"), "Privé");
    await userEvent.type(url, "https://cal.example/secret.ics");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/integrations/calendar/feeds"));
    const post = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "POST");
    expect(JSON.parse(String((post?.[1] as RequestInit).body))).toEqual({ label: "Privé", url: "https://cal.example/secret.ics" });
    await waitFor(() => expect(screen.queryByLabelText("Link")).toBeNull());
    expect(document.body.innerHTML).not.toContain("secret.ics");
  });

  it("INVALID_URL: the sentence under the field, the link field is emptied", async () => {
    links(integrations(), { "POST /api/integrations/calendar/feeds": problem(400, "INVALID_URL") });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Agenda toevoegen/ }));
    await userEvent.type(screen.getByLabelText("Naam"), "X");
    await userEvent.type(screen.getByLabelText("Link"), "ftp://nope");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit is geen geldige link. Een agendalink begint met https://.")).toBeInTheDocument();
    expect(screen.getByLabelText("Link")).toHaveValue("");
  });

  it("TOO_MANY_FEEDS: 'Je hebt 5 agenda's gekoppeld' and the add row is gone; five feeds hide it up front", async () => {
    links(integrations(), { "POST /api/integrations/calendar/feeds": problem(409, "TOO_MANY_FEEDS") });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Agenda toevoegen/ }));
    await userEvent.type(screen.getByLabelText("Naam"), "X");
    await userEvent.type(screen.getByLabelText("Link"), "https://a.example/x.ics");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Je hebt 5 agenda's gekoppeld, het maximum.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Agenda toevoegen/ })).toBeNull();
  });

  it("removing a feed asks first (Annuleren first, outline verb) with the consequence, then DELETEs", async () => {
    const fetch = links(integrations(), { "DELETE /api/integrations/calendar/feeds/3": empty(204) });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Verwijderen: Werk" }));
    const dialog = screen.getByRole("alertdialog");
    expect(within(dialog).getByText("Daarna plannen we niet meer om deze agenda heen.")).toBeInTheDocument();
    expect(within(dialog).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Verwijderen"]);
    await userEvent.click(within(dialog).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/integrations/calendar/feeds/3"));
  });

  describe("device calendar sources (ADR 0023)", () => {
    const DEV = { kind: "DEVICE", status: "OK", errorCode: null } as const;
    const withDevices = () =>
      integrations({
        calendar: {
          feeds: [
            { ...ICS, id: 3, label: "Werk", status: "OK", errorCode: null, lastFetchedAt: "2026-11-29T09:30:00" },
            { ...DEV, id: 8, label: "iPhone", stale: false, installId: "0b1c2d3e-0000-4000-8000-000000000001", lastFetchedAt: "2026-11-29T10:30:00" },
            { ...DEV, id: 9, label: "iPad", stale: true, installId: "0b1c2d3e-0000-4000-8000-000000000002", lastFetchedAt: "2026-11-25T08:10:00" },
          ],
        },
      });

    it("lists device sources first (by label), then feeds, then the add row; the web note ends the group", async () => {
      links(withDevices());
      const { container } = render(<LinksSettings />);
      await screen.findByText("Agenda's op je iPhone");
      expect(Array.from(container.querySelectorAll(".ls-feed b")).map((b) => b.textContent)).toEqual(["Agenda's op je iPad", "Agenda's op je iPhone", "Werk"]);
      const group = screen.getByRole("heading", { name: "Agenda's" }).closest("section")!;
      const text = group.textContent ?? "";
      expect(text.indexOf("Werk")).toBeLessThan(text.indexOf("Agenda toevoegen"));
      const note = "Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze aan in de app.";
      expect(within(group).getByText(note)).toBeInTheDocument();
      expect(text.indexOf("Agenda toevoegen")).toBeLessThan(text.indexOf(note));
    });

    it("the web note shows without any device source too, and no control adds one", async () => {
      links(integrations());
      render(<LinksSettings />);
      expect(await screen.findByText(/Zet ze aan in de app\./)).toBeInTheDocument();
      expect(screen.queryByRole("button", { name: /Agenda's gebruiken/ })).toBeNull();
    });

    it("a fresh device row says 'bijgewerkt' like a feed (filled square); a stale one adds the D69 tail from the server's flag (hollow square)", async () => {
      links(withDevices());
      const { container } = render(<LinksSettings />);
      await screen.findByText("bijgewerkt 10:30");
      expect(screen.getByText(/bijgewerkt 25 nov\.?,? 08:10 · open de app op je iPad/)).toBeInTheDocument();
      expect(screen.queryByText(/bijgewerkt 10:30 · open de app/)).toBeNull();
      expect(Array.from(container.querySelectorAll(".ls-feed .ls-sq")).map((s) => s.textContent)).toEqual(["□", "■", "■"]);
    });

    it("no status line can start with a dot: a no-break space stands before every one, errors and Mealie too (#144)", async () => {
      links(
        integrations({
          calendar: {
            feeds: [
              { ...DEV, id: 9, label: "iPad", stale: true, installId: "0b1c2d3e-0000-4000-8000-000000000002", lastFetchedAt: "2026-11-25T08:10:00" },
              { ...ICS, id: 3, label: "Werk", status: "FAILED", errorCode: "HTTP_404", lastFetchedAt: null },
            ],
          },
          mealie: { configured: true, baseUrl: "http://m", status: "OK", errorCode: null, recipeCount: 3, lastFetchedAt: "2026-11-29T09:30:00" },
        }),
      );
      const { container } = render(<LinksSettings />);
      await screen.findByText("Agenda's op je iPad");
      const lines = Array.from(container.querySelectorAll(".ls-status")).map((l) => l.textContent ?? "").filter((t) => t.includes("·"));
      expect(lines).toHaveLength(3);
      for (const line of lines) expect(line.split("·").slice(0, -1).map((part) => part.charCodeAt(part.length - 1))).toEqual([0xa0]);
    });

    it('a device source FAILED with PUSH_REJECTED reads "bijwerken mislukt · we gebruiken de laatst opgehaalde tijden"', async () => {
      links(integrations({ calendar: { feeds: [{ ...DEV, status: "FAILED", errorCode: "PUSH_REJECTED", id: 8, label: "iPhone", stale: false, installId: "0b1c2d3e-0000-4000-8000-000000000001", lastFetchedAt: "2026-11-29T10:30:00" }] } }));
      const { container } = render(<LinksSettings />);
      await screen.findByText("Agenda's op je iPhone");
      expect(plain(container.textContent)).toContain("bijwerken mislukt · we gebruiken de laatst opgehaalde tijden");
      expect(container.textContent).not.toMatch(/niet bereikbaar|PUSH_REJECTED/);
    });

    it("stale comes from the server flag, never from the age of the timestamp", async () => {
      links(integrations({ calendar: { feeds: [{ ...DEV, id: 8, label: "iPhone", stale: false, installId: "0b1c2d3e-0000-4000-8000-000000000001", lastFetchedAt: "2026-01-02T08:00:00" }] } }));
      render(<LinksSettings />);
      expect(await screen.findByText(/^bijgewerkt 2 jan/)).toBeInTheDocument();
      expect(screen.queryByText(/open de app/)).toBeNull();
    });

    it("removing a device source asks with its own words (title, note naming the device, 'Niet meer gebruiken'), then DELETEs the feed id", async () => {
      const fetch = links(withDevices(), { "DELETE /api/integrations/calendar/feeds/9": empty(204) });
      render(<LinksSettings />);
      await userEvent.click(await screen.findByRole("button", { name: "Verwijderen: Agenda's op je iPad" }));
      const dialog = screen.getByRole("alertdialog");
      expect(within(dialog).getByText("Agenda's op je iPad niet meer gebruiken?")).toBeInTheDocument();
      expect(within(dialog).getByText("Er verdwijnt niets uit je agenda. Je zet ze weer aan in de app op je iPad.")).toBeInTheDocument();
      expect(within(dialog).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Niet meer gebruiken"]);
      await userEvent.click(within(dialog).getByRole("button", { name: "Niet meer gebruiken" }));
      await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/integrations/calendar/feeds/9"));
    });

    it("device sources do not count toward the five-link limit", async () => {
      const feeds = [1, 2, 3, 4].map((i) => ({ ...ICS, id: i, label: `F${i}`, status: "OK" as const, errorCode: null, lastFetchedAt: "2026-11-29T09:30:00" }));
      links(integrations({ calendar: { feeds: [...feeds, { ...DEV, id: 8, label: "iPhone", stale: false, installId: "0b1c2d3e-0000-4000-8000-000000000001", lastFetchedAt: "2026-11-29T10:30:00" }] } }));
      render(<LinksSettings />);
      expect(await screen.findByRole("button", { name: /Agenda toevoegen/ })).toBeInTheDocument();
    });

    it("device rows and the note stay when secretsReady is false (a device source has no secret)", async () => {
      links({ ...withDevices(), secretsReady: false });
      render(<LinksSettings />);
      expect(await screen.findByText("Agenda's op je iPhone")).toBeInTheDocument();
      expect(screen.getByText(/Zet ze aan in de app\./)).toBeInTheDocument();
    });
  });

  it("Mealie form: the address is prefilled, the token is not; it is sent once and cleared", async () => {
    const fetch = links(integrations(), { "PUT /api/integrations/mealie": json(integrations().mealie) });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Token vervangen/ }));
    expect(screen.getByLabelText("Adres")).toHaveValue("http://mealie:9000");
    const token = screen.getByLabelText("API-token");
    expect(token).toHaveAttribute("type", "password");
    expect(token).toHaveValue("");
    await userEvent.type(token, "tok-123");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/integrations/mealie"));
    expect(putBody(fetch)).toEqual({ baseUrl: "http://mealie:9000", token: "tok-123" });
    await waitFor(() => expect(screen.queryByLabelText("API-token")).toBeNull());
    expect(document.body.innerHTML).not.toContain("tok-123");
  });

  it.each([
    [400, "INVALID_URL", "Dit is geen geldig adres, bijvoorbeeld http://mealie:9000."],
    [422, "MEALIE_TOKEN_REJECTED", "Mealie kent deze token niet."],
    [502, "MEALIE_UNREACHABLE", "Mealie is niet bereikbaar op dit adres."],
  ])("Mealie %s %s: '%s' under the field and the token field is emptied", async (status, code, words) => {
    links(integrations(), { "PUT /api/integrations/mealie": problem(status, code) });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Token vervangen/ }));
    await userEvent.type(screen.getByLabelText("API-token"), "tok");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText(words)).toBeInTheDocument();
    expect(screen.getByLabelText("API-token")).toHaveValue("");
  });

  it("not configured: 'Mealie koppelen', no status rows, no 'ontkoppelen'", async () => {
    links(integrations({ mealie: { configured: false, baseUrl: "http://env:9000", status: null, errorCode: null, recipeCount: null, lastFetchedAt: null } }));
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Mealie koppelen/ }));
    expect(screen.getByLabelText("Adres")).toHaveValue("http://env:9000");
    expect(screen.queryByRole("button", { name: "Mealie ontkoppelen" })).toBeNull();
  });

  it("unlinking Mealie asks first, with the consequence, then DELETEs", async () => {
    const fetch = links(integrations(), { "DELETE /api/integrations/mealie": empty(204) });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Mealie ontkoppelen" }));
    expect(screen.getAllByText("Daarna plant de coach geen maaltijden meer. Je recepten in Mealie blijven staan.").length).toBeGreaterThan(0);
    await userEvent.click(within(screen.getByRole("alertdialog")).getByRole("button", { name: "Mealie ontkoppelen" }));
    await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/integrations/mealie"));
  });

  it("secretsReady=false: the missing-key sentence replaces the intro, no add or replace rows, existing status still shows", async () => {
    links(integrations({ secretsReady: false }));
    render(<LinksSettings />);
    expect(await screen.findByText("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Agenda toevoegen/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /Token vervangen/ })).toBeNull();
    expect(screen.getByText("Werk")).toBeInTheDocument();
  });

  it("secretsReady=false for an admin names OPENCOACH_SECRETS_KEY", async () => {
    links(integrations({ secretsReady: false, secretsReason: "UNWRITABLE" }), { "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "a", role: "ADMIN", mustChangePassword: false } }) });
    render(<LinksSettings />);
    expect(await screen.findByText("Koppelingen staan uit: de server kan zijn sleutelbestand niet schrijven. Zet OPENCOACH_SECRETS_KEY of maak de map schrijfbaar.")).toBeInTheDocument();
  });

  it("SECRETS_KEY_MISSING on a save re-reads the page into that state", async () => {
    let reads = 0;
    links(integrations(), { "GET /api/integrations": () => json(integrations({ secretsReady: ++reads < 2 })), "POST /api/integrations/calendar/feeds": problem(503, "SECRETS_KEY_MISSING") });
    render(<LinksSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Agenda toevoegen/ }));
    await userEvent.type(screen.getByLabelText("Naam"), "X");
    await userEvent.type(screen.getByLabelText("Link"), "https://a.example/x.ics");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByLabelText("Link")).toBeNull());
  });

  it("a failed read says so with a retry", async () => {
    serve({ "GET /api/integrations": problem(500, "X") });
    render(<LinksSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
  });
});
