// Settings > Coach > Taalmodel: the model picker fed by the provider's list (ADR 0021 R34). Mocked fetch.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, NO_CONNECTION, problem, profile, serve, weight, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const MODELS = ["gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-pro"];
const LIST = "POST /api/coach/connection/models";
const routes = (conn = connection(), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations({ coach: { provider: conn.provider, available: conn.provider !== "none", enabled: true, providerName: conn.providerName } })),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(conn),
  "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
  "PUT /api/coach/connection": (b) => json(connection({ ...(b as object) })),
  [LIST]: json({ models: MODELS }),
  ...extra,
});
const open = async (conn = connection(), extra: Routes = {}) => {
  const fetch = serve(routes(conn, extra));
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ }));
  return fetch;
};
const sent = (fetch: ReturnType<typeof serve>, method: string, part: string) => {
  const c = fetch.mock.calls.findLast((x) => (x[1] as RequestInit | undefined)?.method === method && String(x[0]).includes(part));
  return c ? JSON.parse(String((c[1] as RequestInit).body)) : undefined;
};
const row = () => screen.getByRole("button", { name: "Model" });

describe("Taalmodel: the model picker", () => {
  it("the fields run Soort, Adres, API-sleutel, Model", async () => {
    await open();
    const order = ["Adres", "API-sleutel", "Model"].map((l) => screen.getByLabelText(l));
    for (let i = 1; i < order.length; i++) expect(order[i - 1].compareDocumentPosition(order[i]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByRole("radio", { name: "Anders" }).compareDocumentPosition(order[0]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("the row shows the current value; tapping loads the list once, marks the current model and picking one saves it", async () => {
    const fetch = await open();
    expect(row()).toHaveTextContent("gemini-2.5-flash");
    await userEvent.click(row());
    const list = await screen.findByRole("listbox", { name: "Model" });
    const options = within(list).getAllByRole("option");
    expect(options.map((o) => o.textContent)).toEqual([...MODELS.map((m) => (m === "gemini-2.5-flash" ? `${m}■` : m)), "Ander model…"]);
    expect(screen.getByRole("option", { name: /^gemini-2.5-flash/ })).toHaveAttribute("aria-selected", "true");
    await userEvent.click(screen.getByRole("option", { name: "gemini-2.5-pro" }));
    expect(screen.queryByRole("listbox")).toBeNull();
    expect(row()).toHaveTextContent("gemini-2.5-pro");
    await userEvent.click(row()); // reopening reuses the list
    await userEvent.keyboard("{Escape}");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Gekoppeld.");
    expect(sent(fetch, "PUT", "connection")).toMatchObject({ model: "gemini-2.5-pro", apiKey: null });
  });

  it("with a stored key and the same server the list request sends apiKey null", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(sent(fetch, "POST", "/models")).toEqual({ provider: "openai-compatible", baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/", apiKey: null });
  });

  it("a typed key is sent once for the list, not stored in the browser, and gone after Annuleren", async () => {
    const fetch = await open(NO_CONNECTION);
    await userEvent.type(screen.getByLabelText("API-sleutel"), "sk-secret");
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(sent(fetch, "POST", "/models")).toMatchObject({ apiKey: "sk-secret" });
    expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toContain("sk-secret");
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await userEvent.click(screen.getByRole("button", { name: /^Taalmodel koppelen/ }));
    expect(screen.getByLabelText("API-sleutel")).toHaveValue("");
  });

  it("the search field filters the list; 'Ander model…' stays last", async () => {
    await open();
    await userEvent.click(row());
    await userEvent.type(await screen.findByRole("combobox", { name: "Zoek een model" }), "PRO");
    expect(screen.getAllByRole("option").map((o) => o.textContent)).toEqual(["gemini-2.5-pro", "Ander model…"]);
  });

  it("the list is keyboard navigable: arrows move, Enter picks, Escape closes", async () => {
    await open();
    await userEvent.click(row());
    const search = await screen.findByRole("combobox", { name: "Zoek een model" });
    await userEvent.keyboard("{ArrowDown}"); // starts on the current value (row 1), so one step reaches -pro
    expect(search).toHaveAttribute("aria-activedescendant", screen.getByRole("option", { name: "gemini-2.5-pro" }).id);
    await userEvent.keyboard("{Enter}");
    expect(row()).toHaveTextContent("gemini-2.5-pro");
    await userEvent.click(row());
    await screen.findByRole("listbox");
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("'Ander model…' switches the row to a free-text field", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "Ander model…" }));
    expect(screen.queryByRole("listbox")).toBeNull();
    const free = screen.getByRole("textbox", { name: "Model" });
    await userEvent.clear(free);
    await userEvent.type(free, "my-model");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Gekoppeld.");
    expect(sent(fetch, "PUT", "connection")).toMatchObject({ model: "my-model" });
  });

  it("Gemini without any key: the row says to enter the key first and does not call the server", async () => {
    const fetch = await open(NO_CONNECTION);
    expect(row()).toBeDisabled();
    expect(screen.getByText("Vul eerst je API-sleutel in om de modellen te zien.")).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    expect(row()).toBeEnabled();
    expect(screen.queryByText("Vul eerst je API-sleutel in om de modellen te zien.")).toBeNull();
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(0);
  });

  it("INVALID_FORMAT for a list asked without a typed key says to fill in the key again (#196)", async () => {
    await open(connection(), { [LIST]: problem(400, "INVALID_FORMAT") });
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    await userEvent.click(row());
    expect(await screen.findByText("Vul de API-sleutel opnieuw in: het adres is veranderd.")).toHaveAttribute("role", "alert");
    expect(screen.queryByText("Het taalmodel kent deze sleutel niet.")).toBeNull();
  });

  it("a row that cannot be opened has no chevron, also while it loads; its words stay (#196)", async () => {
    let answer!: () => void;
    const held = new Promise<void>((r) => (answer = r));
    await open(NO_CONNECTION);
    const chevrons = () => [row(), screen.getByRole("button", { name: "Reservemodel" })].map((b) => b.querySelector(".wk-chevd") !== null);
    expect(chevrons()).toEqual([false, false]);
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    expect(chevrons()).toEqual([true, true]);
    const served = vi.mocked(fetch);
    const normal = served.getMockImplementation()!;
    served.mockImplementation(async (...a) => {
      await held;
      return normal(...a);
    });
    await userEvent.click(row());
    expect(row()).toHaveTextContent("Modellen ophalen…");
    expect(chevrons()).toEqual([false, false]);
    answer();
    await screen.findByRole("listbox");
    expect(chevrons()).toEqual([true, true]);
  });

  it("Ollama loads the list without a key", async () => {
    const fetch = await open(NO_CONNECTION);
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(row()).toBeEnabled();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(sent(fetch, "POST", "/models")).toEqual({ provider: "openai-compatible", baseUrl: "http://localhost:11434/v1/", apiKey: null });
  });

  it("an empty list says so and opens the free-text field", async () => {
    await open(NO_CONNECTION, { [LIST]: json({ models: [] }) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    expect(await screen.findByText("Deze server gaf geen modellen terug. Typ de naam zelf.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Model" })).toBeInTheDocument();
  });

  it.each([
    [400, "INVALID_URL", "Adres", "Dit adres kan niet. Gebruik https://, of http:// voor een server thuis, zoals http://localhost:11434/v1/."],
    [400, "INVALID_FORMAT", "API-sleutel", "Het taalmodel kent deze sleutel niet."], // a typed key (#196)
    [502, "COACH_UNREACHABLE", "Adres", "Niet bereikbaar op dit adres."],
    [422, "COACH_KEY_REJECTED", "API-sleutel", "Het taalmodel kent deze sleutel niet."],
  ])("%s %s: the words under the %s field, plus 'geen modellen' and the free-text field", async (status, code, field, words) => {
    await open(NO_CONNECTION, { [LIST]: problem(status, code) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    const message = await screen.findByText(words);
    expect(message).toHaveAttribute("role", "alert");
    expect(screen.getByLabelText(field)).toHaveAttribute("aria-describedby", message.id);
    expect(screen.getByText("Deze server gaf geen modellen terug. Typ de naam zelf.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Model" })).toBeInTheDocument();
  });

  it("503 SECRETS_KEY_MISSING: the server-level sentence, and the free-text field", async () => {
    await open(NO_CONNECTION, { [LIST]: problem(503, "SECRETS_KEY_MISSING") });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    expect(await screen.findByText("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Model" })).toBeInTheDocument();
  });

  it("409 ENV_MANAGED re-reads the connection into the read-only state", async () => {
    let reads = 0;
    await open(NO_CONNECTION, {
      [LIST]: problem(409, "ENV_MANAGED"),
      "GET /api/coach/connection": () => json(++reads === 1 ? NO_CONNECTION : connection({ managedBy: "ENV" })),
    });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    expect(await screen.findByText("Ingesteld in de serverconfiguratie.")).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("an empty address asks for the address without a request and says nothing about models (#297)", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByRole("radio", { name: "Anders" }));
    await userEvent.clear(screen.getByLabelText("Adres"));
    await userEvent.click(row());
    expect(await screen.findByText("Vul het adres van de server in.")).toBeInTheDocument();
    expect(screen.queryByText("Deze server gaf geen modellen terug. Typ de naam zelf.")).toBeNull();
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(0);
    // with the address there, the next tap asks that server
    await userEvent.type(screen.getByLabelText("Adres"), "https://example.org/v1/");
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(1);
  });

  it("editing the address drops the loaded list: the next tap loads again", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    await userEvent.keyboard("{Escape}");
    await userEvent.type(screen.getByLabelText("Adres"), "x");
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(2);
  });

  it("editing the key drops the loaded list too", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    await userEvent.keyboard("{Escape}");
    await userEvent.type(screen.getByLabelText("API-sleutel"), "n");
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(2);
    expect(sent(fetch, "POST", "/models")).toMatchObject({ apiKey: "n" });
  });

  it("changing Soort drops the loaded list too", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(screen.queryByRole("listbox")).toBeNull();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(2);
  });

  it("editing the address while the list is open: the row no longer claims to be expanded", async () => {
    await open();
    await userEvent.click(row());
    await screen.findByRole("listbox");
    expect(row()).toHaveAttribute("aria-expanded", "true");
    await userEvent.type(screen.getByLabelText("Adres"), "x");
    expect(row()).toHaveAttribute("aria-expanded", "false");
  });

  it("a stored key does not count for another address: Gemini says key first again", async () => {
    const fetch = await open();
    expect(row()).toBeEnabled();
    await userEvent.clear(screen.getByLabelText("Adres"));
    await userEvent.type(screen.getByLabelText("Adres"), "https://other.example.com/v1/");
    expect(row()).toBeDisabled();
    expect(screen.getByText("Vul eerst je API-sleutel in om de modellen te zien.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(0);
  });

  it("Anders may list without a key: the row is enabled and carries no key-first hint", async () => {
    await open(NO_CONNECTION);
    await userEvent.click(screen.getByRole("radio", { name: "Anders" }));
    expect(row()).toBeEnabled();
    expect(screen.queryByText("Vul eerst je API-sleutel in om de modellen te zien.")).toBeNull();
  });

  it("after a failed load the text box replaces the picker (one control per value); editing the key brings the picker back and a tap retries", async () => {
    let calls = 0;
    const fetch = await open(NO_CONNECTION, { [LIST]: () => (++calls === 1 ? problem(422, "COACH_KEY_REJECTED") : json({ models: MODELS })) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "bad");
    await userEvent.click(row());
    await screen.findByText("Het taalmodel kent deze sleutel niet.");
    expect(screen.queryByRole("button", { name: "Model" })).toBeNull();
    expect(screen.getAllByLabelText("Model")).toHaveLength(1);
    expect(screen.getByRole("textbox", { name: "Model" })).toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText("API-sleutel"));
    await userEvent.type(screen.getByLabelText("API-sleutel"), "good");
    expect(screen.queryByRole("textbox", { name: "Model" })).toBeNull();
    await userEvent.click(row());
    expect(await screen.findByRole("listbox")).toBeInTheDocument();
    expect(sent(fetch, "POST", "/models")).toMatchObject({ apiKey: "good" });
  });

  it("the failed state has no picker button and 'geen modellen' is the help line of the one Model box", async () => {
    await open(NO_CONNECTION, { [LIST]: json({ models: [] }) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    const hint = await screen.findByText("Deze server gaf geen modellen terug. Typ de naam zelf.");
    expect(screen.queryByRole("button", { name: "Model" })).toBeNull();
    expect(screen.getByRole("textbox", { name: "Model" })).toHaveAttribute("aria-describedby", hint.id);
  });

  it("changing Soort or editing the address after a failed load brings the picker back", async () => {
    await open(NO_CONNECTION, { [LIST]: problem(502, "COACH_UNREACHABLE") });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    await screen.findByRole("textbox", { name: "Model" });
    await userEvent.type(screen.getByLabelText("Adres"), "x");
    expect(row()).toBeInTheDocument();
    await userEvent.click(row());
    await screen.findByRole("textbox", { name: "Model" });
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(row()).toBeInTheDocument();
  });

  it("'Ander model…' is the one box too: no picker button, focused, keeps the current value without a search", async () => {
    await open();
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "Ander model…" }));
    expect(screen.queryByRole("button", { name: "Model" })).toBeNull();
    const free = screen.getByRole("textbox", { name: "Model" });
    expect(free).toHaveFocus();
    expect(free).toHaveValue("gemini-2.5-flash");
  });

  it("'Ander model…' after a search prefills the text box with the search text", async () => {
    await open();
    await userEvent.click(row());
    await userEvent.type(await screen.findByRole("combobox", { name: "Zoek een model" }), "my-new");
    await userEvent.click(screen.getByRole("option", { name: "Ander model…" }));
    expect(screen.getByRole("textbox", { name: "Model" })).toHaveValue("my-new");
  });

  it("'Ander model…' by keyboard after a search also prefills it", async () => {
    await open();
    await userEvent.click(row());
    await userEvent.type(await screen.findByRole("combobox", { name: "Zoek een model" }), "zzz{Enter}");
    expect(screen.getByRole("textbox", { name: "Model" })).toHaveValue("zzz");
  });

  it("the active option starts on the current value and is scrolled into view", async () => {
    const scrolled: string[] = [];
    const original = Element.prototype.scrollIntoView;
    Element.prototype.scrollIntoView = function (this: Element) {
      scrolled.push(this.textContent ?? "");
    };
    try {
      await open();
      await userEvent.click(row());
      const search = await screen.findByRole("combobox", { name: "Zoek een model" });
      const current = screen.getByRole("option", { name: /^gemini-2.5-flash/ });
      expect(search).toHaveAttribute("aria-activedescendant", current.id);
      expect(current).toHaveAttribute("data-active");
      expect(scrolled).toContain("gemini-2.5-flash■");
    } finally {
      Element.prototype.scrollIntoView = original;
    }
  });

  it("'Ander model…' stays the last option and is styled to stay pinned below the scrolling ids", async () => {
    await open();
    await userEvent.click(row());
    const options = within(await screen.findByRole("listbox", { name: "Model" })).getAllByRole("option");
    expect(options[options.length - 1]).toHaveTextContent("Ander model…");
    const css = readFileSync(resolve(__dirname, "../../components/settings/coach-settings.css"), "utf8");
    expect(css).toMatch(/\.cm-other\s*\{[^}]*position:\s*sticky;[^}]*bottom:\s*0/);
  });

  it.each([
    ["a network failure", new Error("down")],
    ["a 500 without a code", problem(500, "X")],
  ])("%s: the generic line, never 'geen modellen'; the free-text field stays available", async (_n, answer) => {
    await open(NO_CONNECTION, { [LIST]: answer });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    expect(await screen.findByText("Niet opgeslagen.")).toBeInTheDocument();
    expect(screen.queryByText("Deze server gaf geen modellen terug. Typ de naam zelf.")).toBeNull();
    expect(screen.getByRole("textbox", { name: "Model" })).toBeInTheDocument();
  });
});

describe("Taalmodel: the picked model's estimate (ADR 0043 section 7)", () => {
  const ESTIMATE = "POST /api/coach/connection/estimate";
  const cost = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0043-fixtures/estimate-response.json"), "utf8")) as { cost: unknown };

  it("picking a model from the list asks the estimate for THAT model and shows it under the price fields", async () => {
    const fetch = await open(NO_CONNECTION, { [ESTIMATE]: (b) => json((b as { model: string }).model === "gemini-2.5-pro" ? cost : { cost: null }) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "gemini-2.5-pro" }));
    expect(await screen.findByText("≈ € 0,94 per maand")).toBeInTheDocument();
    expect(sent(fetch, "POST", "/estimate")).toEqual({
      baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/",
      model: "gemini-2.5-pro",
      inputUsdPerMillion: null,
      outputUsdPerMillion: null,
    });
  });

  it("a failed list falls back to the text box and the estimate follows what is typed there", async () => {
    const fetch = await open(NO_CONNECTION, { [LIST]: problem(502, "COACH_UNREACHABLE"), [ESTIMATE]: json(cost) });
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(row());
    await userEvent.type(await screen.findByRole("textbox", { name: "Model" }), "gemini-3.1-flash-lite");
    expect(await screen.findByText("≈ € 0,94 per maand")).toBeInTheDocument();
    expect(sent(fetch, "POST", "/estimate")).toMatchObject({ model: "gemini-3.1-flash-lite" });
  });
});
