// Settings > Coach > Taalmodel (ADR 0021 R16.3, design 10.1): every state and error code.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { setActiveLang } from "@/lib/i18n";
import { typeModel } from "./modelForm";
import { connection, empty, integrations, json, NO_CONNECTION, plain, problem, profile, serve, weight, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const routes = (conn = connection(), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations({ coach: { provider: conn.provider, available: conn.provider !== "none", enabled: true, providerName: conn.providerName } })),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(conn),
  "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
  "POST /api/coach/connection/models": json({ models: ["gemini-2.5-flash"] }),
  ...extra,
});
const group = async () => within(await screen.findByRole("region", { name: "Taalmodel" }));
const body = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT" && String(c[0]).includes("connection"))?.[1] as RequestInit).body));

describe("Taalmodel: read mode", () => {
  it("linked and working: the model row, the status row with a filled square and the check time, 'Koppeling wijzigen'", async () => {
    serve(routes());
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Google Gemini · gemini-2.5-flash")).toBeInTheDocument();
    expect(g.getByText("werkt · gecontroleerd 10:30")).toBeInTheDocument();
    expect(document.querySelector("[data-model=linked] .ls-sq")?.textContent).toBe("■");
    expect(g.getByRole("button", { name: /Koppeling wijzigen/ })).toBeInTheDocument();
    // the destructive verb is the last group of the page, not part of the Taalmodel group (design W4)
    expect(g.queryByRole("button", { name: "Taalmodel ontkoppelen" })).toBeNull();
    expect(screen.getByRole("button", { name: "Taalmodel ontkoppelen" })).toBeInTheDocument();
  });

  it("a failed check shows a hollow square and the error word, never the code", async () => {
    serve(routes(connection({ lastCheck: { ok: false, at: "2026-12-01T10:30:00", errorCode: "COACH_KEY_REJECTED" } })));
    const { container } = render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Het taalmodel kent deze sleutel niet.")).toBeInTheDocument();
    expect(container.querySelector("[data-model=linked] .ls-sq")?.textContent).toBe("□");
    expect(container.textContent).not.toContain("COACH_KEY_REJECTED");
  });

  it("a model without a display name says 'je taalmodel', never the adapter id", async () => {
    serve(routes(connection({ providerName: null })));
    const { container } = render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("je taalmodel · gemini-2.5-flash")).toBeInTheDocument();
    expect(container.textContent).not.toContain("openai-compatible");
  });

  it("not linked: only 'Taalmodel koppelen', no status rows, no disconnect, the Coach track is hidden and its row says 'Niet gekoppeld'", async () => {
    serve(routes(NO_CONNECTION));
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByRole("button", { name: /Taalmodel koppelen/ })).toBeInTheDocument();
    expect(g.queryByRole("button", { name: "Taalmodel ontkoppelen" })).toBeNull();
    expect(g.queryByText("Status")).toBeNull();
    expect(screen.queryByRole("radio", { name: "Aan" })).toBeNull();
    // W7: the Coach group head, then the sentence as a foot line; no bold floating line
    expect(screen.getByRole("heading", { level: 2, name: "Coach" })).toBeInTheDocument();
    expect(screen.getByText("Je hebt nog geen taalmodel gekoppeld.")).toHaveClass("cs-hint");
    expect(screen.queryByRole("form")).toBeNull(); // the form opens on tap, never by itself
  });

  it("managed by the server configuration (ENV): read-only rows, one foot line, no form row and no verb", async () => {
    serve(routes(connection({ managedBy: "ENV" })));
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Ingesteld in de serverconfiguratie.")).toBeInTheDocument();
    expect(g.getByText("Google Gemini · gemini-2.5-flash")).toBeInTheDocument();
    expect(g.queryByRole("button")).toBeNull();
  });

  it("loading is a band skeleton, a failed read says 'Dit kon niet geladen worden.' with the shared retry", async () => {
    serve(routes(connection(), { "GET /api/coach/profile": problem(500, "X") }));
    const { container } = render(<CoachSettings />);
    expect(container.querySelector(".cs-skel-row")).not.toBeNull();
    expect(container.textContent).not.toContain("Bezig");
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
    expect(screen.getByRole("button", { name: "Probeer opnieuw" })).toBeInTheDocument();
  });
});

describe("Taalmodel: the form", () => {
  const open = async (conn = NO_CONNECTION, extra: Routes = {}) => {
    const fetch = serve(routes(conn, { "PUT /api/coach/connection": (b) => json(connection({ ...(b as object) })), ...extra }));
    render(<CoachSettings />);
    await userEvent.click((await (await group()).findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ })));
    return fetch;
  };

  it("presets only fill the fields: Gemini fills address and name, Lokaal fills a local address, Anders empties and shows 'Naam'", async () => {
    await open();
    const url = screen.getByLabelText("Adres") as HTMLInputElement;
    expect(url.value).toBe("https://generativelanguage.googleapis.com/v1beta/openai/");
    expect(screen.queryByLabelText("Naam")).toBeNull();
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(url.value).toBe("http://localhost:11434/v1/");
    await userEvent.click(screen.getByRole("radio", { name: "Anders" }));
    expect(url.value).toBe("");
    expect(screen.getByLabelText("Naam")).toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: /Claude/ })).toBeNull(); // absent until its adapter exists
  });

  it("the key is a password field, never prefilled; with a stored key the hint says leave empty to keep", async () => {
    await open(connection());
    const key = screen.getByLabelText("API-sleutel");
    expect(key).toHaveAttribute("type", "password");
    expect(key).toHaveValue("");
    expect(screen.getByText("Er staat een sleutel. Leeg laten = houden.")).toBeInTheDocument();
    expect(screen.getByLabelText("Adres")).toHaveValue("https://generativelanguage.googleapis.com/v1beta/openai/"); // the address IS prefilled
  });

  it("saving with an empty key sends apiKey null (keep); with a key sends it once and clears the field; says 'Gekoppeld.'", async () => {
    const fetch = await open(connection());
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Gekoppeld.")).toHaveAttribute("role", "status");
    expect(body(fetch)).toMatchObject({ provider: "openai-compatible", model: "gemini-2.5-flash", apiKey: null, providerName: "Google Gemini", structuredOutput: true });
    vi.unstubAllGlobals();
    const second = serve(routes(connection(), { "PUT /api/coach/connection": problem(422, "COACH_KEY_REJECTED") }));
    await userEvent.click((await (await group()).findByRole("button", { name: /wijzigen/ })));
    await userEvent.type(screen.getByLabelText("API-sleutel"), "sk-secret");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Het taalmodel kent deze sleutel niet.");
    expect(body(second)).toMatchObject({ apiKey: "sk-secret" });
    expect(screen.getByLabelText("API-sleutel")).toHaveValue("");
    expect(document.body.innerHTML).not.toContain("sk-secret");
  });

  it("a new link needs an address and a model name before anything is sent", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Vul de naam van het model in.")).toBeInTheDocument();
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it.each([
    [400, "INVALID_URL", "Adres", "Dit is geen geldig adres, bijvoorbeeld http://localhost:11434/v1/."],
    [502, "COACH_UNREACHABLE", "Adres", "Niet bereikbaar op dit adres."],
    [422, "COACH_KEY_REJECTED", "API-sleutel", "Het taalmodel kent deze sleutel niet."],
  ])("%s %s: the words under the %s field", async (status, code, field, words) => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(status, code) });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const message = await screen.findByText(words);
    expect(message).toHaveAttribute("role", "alert");
    expect(screen.getByLabelText(field)).toHaveAttribute("aria-describedby", message.id);
  });

  it("409 ENV_MANAGED re-reads the connection into the read-only state", async () => {
    let reads = 0;
    await open(NO_CONNECTION, {
      "PUT /api/coach/connection": problem(409, "ENV_MANAGED"),
      "GET /api/coach/connection": () => json(++reads === 1 ? NO_CONNECTION : connection({ managedBy: "ENV" })),
    });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Ingesteld in de serverconfiguratie.")).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("503 SECRETS_KEY_MISSING: the server-level sentence above the buttons (user wording; the admin sees the key file sentence)", async () => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(503, "SECRETS_KEY_MISSING") });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.")).toBeInTheDocument();
  });

  it("any other failure says 'Niet opgeslagen'", async () => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(500, "X") });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Niet opgeslagen.")).toBeInTheDocument();
  });

  it("linking turns the Coach track on offer: it shows after a successful save", async () => {
    await open();
    await typeModel("gemini-2.5-flash");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("radio", { name: "Aan" })).toBeInTheDocument();
  });
});

describe("Taalmodel: unlink", () => {
  it("asks first (Annuleren first, outline verb) with the consequence, then DELETEs and the model is gone", async () => {
    const fetch = serve(routes(connection(), { "DELETE /api/coach/connection": empty(204) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Taalmodel ontkoppelen" }));
    const dialog = screen.getByRole("alertdialog");
    expect(plain(dialog.textContent)).toContain("Daarna plant de coach niet meer");
    expect(within(dialog).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Taalmodel ontkoppelen"]);
    await userEvent.click(within(dialog).getByRole("button", { name: "Taalmodel ontkoppelen" }));
    await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/coach/connection"));
    expect(await screen.findByText("Je hebt nog geen taalmodel gekoppeld.")).toBeInTheDocument();
  });
});
