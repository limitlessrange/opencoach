// Settings > Coach > Taalmodel: the Perplexity kind (ADR 0021 R48). Mocked fetch.
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { ModelGroup } from "@/components/settings/ModelGroup";
import { NBSP } from "@/lib/allSpotsRow";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, NO_CONNECTION, problem, profile, serve, weight, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const BASE = "https://api.perplexity.ai/orchestrator/v1/";
const LIST = "POST /api/coach/connection/models";
const PUT = "PUT /api/coach/connection";
const routes = (conn = connection(), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations({ coach: { provider: conn.provider, available: conn.provider !== "none", enabled: true, providerName: conn.providerName } })),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(conn),
  "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
  [PUT]: (b) => json(connection({ ...(b as object) })),
  [LIST]: json({ models: ["google/gemini-3.5-flash-lite", "perplexity/glm-5.3-flash"] }),
  ...extra,
});
const open = async (conn = NO_CONNECTION, extra: Routes = {}) => {
  const fetch = serve(routes(conn, extra));
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ }));
  return fetch;
};
const sent = (fetch: ReturnType<typeof serve>, method: string, part: string) => {
  const c = fetch.mock.calls.findLast((x) => (x[1] as RequestInit | undefined)?.method === method && String(x[0]).includes(part));
  return c ? JSON.parse(String((c[1] as RequestInit).body)) : undefined;
};
const choosePerplexity = () => userEvent.click(screen.getByRole("radio", { name: "Perplexity" }));
const perplexityConn = (over = {}) =>
  connection({ baseUrl: BASE, model: "stored/model", fallbackModel: "stored/backup", providerName: "Perplexity", ...over });

describe("Taalmodel: Perplexity", () => {
  it("the kinds run Gemini, Perplexity, Ollama, Anders", async () => {
    await open();
    const labels = screen.getAllByRole("radio").map((r) => (r as HTMLInputElement).labels?.[0]?.textContent);
    expect(labels).toEqual(["Google Gemini", "Perplexity", "Lokaal (Ollama)", "Anders"]);
  });

  it("choosing Perplexity hides Address and Name and shows the help line and a console link that opens in a new tab", async () => {
    await open();
    await choosePerplexity();
    expect(screen.queryByLabelText("Adres")).toBeNull();
    expect(screen.queryByLabelText("Naam")).toBeNull();
    expect(screen.getByText(/Maak een sleutel aan bij Perplexity en plak hem hier\./)).toBeInTheDocument();
    const link = screen.getByRole("link", { name: /^Sleutel aanmaken/ });
    expect(link).toHaveAttribute("href", "https://console.perplexity.ai");
    expect(link).toHaveAttribute("target", "_blank");
    expect(link.getAttribute("rel")).toContain("noopener");
    expect(screen.getByLabelText("API-sleutel").getAttribute("aria-describedby")).toContain(screen.getByText(/Maak een sleutel aan/).id);
  });

  it("choosing Perplexity fills Model and Backup; a key and Opslaan send the preset without opening a picker", async () => {
    const fetch = await open();
    await choosePerplexity();
    expect(screen.getByRole("button", { name: "Model" })).toHaveTextContent("google/gemini-3.5-flash-lite");
    expect(screen.getByRole("button", { name: "Reservemodel" })).toHaveTextContent("perplexity/glm-5.3-flash");
    await userEvent.type(screen.getByLabelText("API-sleutel"), "pplx-secret");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Gekoppeld.")).toBeInTheDocument();
    expect(sent(fetch, "PUT", "/api/coach/connection")).toMatchObject({
      provider: "openai-compatible",
      baseUrl: BASE,
      model: "google/gemini-3.5-flash-lite",
      fallbackModel: "perplexity/glm-5.3-flash",
      providerName: "Perplexity",
      apiKey: "pplx-secret",
    });
  });

  it("saving with Perplexity and no key (none stored) says 'Plak eerst je API-sleutel.' on the key row and sends nothing", async () => {
    const fetch = await open();
    await choosePerplexity();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Plak eerst je API-sleutel.");
    expect(screen.getByLabelText("API-sleutel").getAttribute("aria-describedby")).toContain(alert.id);
    expect(fetch.calls().filter((c) => c === PUT)).toHaveLength(0);
  });

  it("a linked Perplexity connection opens as Perplexity with its stored model and backup, and its stored key lets Opslaan work untyped", async () => {
    const fetch = await open(perplexityConn());
    expect(screen.getByRole("radio", { name: "Perplexity" })).toBeChecked();
    expect(screen.queryByLabelText("Adres")).toBeNull();
    expect(screen.getByRole("button", { name: "Model" })).toHaveTextContent("stored/model");
    expect(screen.getByRole("button", { name: "Reservemodel" })).toHaveTextContent("stored/backup");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Gekoppeld.")).toBeInTheDocument();
    expect(sent(fetch, "PUT", "/api/coach/connection")).toMatchObject({ baseUrl: BASE, model: "stored/model", fallbackModel: "stored/backup", apiKey: null, providerName: "Perplexity" });
  });

  it("a look-alike host is not Perplexity", async () => {
    await open(connection({ baseUrl: "https://example.com/api.perplexity.ai/v1/" }));
    expect(screen.getByRole("radio", { name: "Anders" })).toBeChecked();
  });

  it("Gemini to Perplexity and back: Gemini shows its address again and the backup is cleared", async () => {
    await open();
    await choosePerplexity();
    await userEvent.click(screen.getByRole("radio", { name: "Google Gemini" }));
    expect(screen.getByLabelText("Adres")).toHaveValue("https://generativelanguage.googleapis.com/v1beta/openai/");
    expect(screen.queryByRole("link", { name: /Sleutel aanmaken/ })).toBeNull();
    expect(screen.getByRole("button", { name: "Reservemodel" })).toHaveTextContent("Geen");
    expect(screen.getByRole("button", { name: "Model" })).not.toHaveTextContent("google/gemini-3.5-flash-lite");
  });

  it("with no key the picker rows are disabled; with a key the list is asked for the Perplexity address and slash ids pick", async () => {
    const fetch = await open();
    await choosePerplexity();
    expect(screen.getByRole("button", { name: "Model" })).toBeDisabled();
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(screen.getByRole("button", { name: "Model" }));
    await screen.findByRole("listbox");
    expect(sent(fetch, "POST", "/models")).toEqual({ provider: "openai-compatible", baseUrl: BASE, apiKey: "k" });
    await userEvent.click(screen.getByRole("option", { name: /^perplexity\/glm-5\.3/ }));
    expect(screen.getByRole("button", { name: "Model" })).toHaveTextContent("perplexity/glm-5.3-flash");
  });

  const describedTargets = (el: HTMLElement) => (el.getAttribute("aria-describedby") ?? "").split(" ").filter(Boolean).map((id) => document.getElementById(id));

  it.each([
    ["save", PUT, "typed"],
    ["list", LIST, "list"],
  ])("COACH_UNREACHABLE on %s shows the Perplexity line on the key row, in its description", async (_n, route, how) => {
    await open(NO_CONNECTION, { [route]: problem(502, "COACH_UNREACHABLE") });
    await choosePerplexity();
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(screen.getByRole("button", { name: how === "list" ? "Model" : "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Perplexity is nu niet bereikbaar. Probeer het later opnieuw.");
    expect(describedTargets(screen.getByLabelText("API-sleutel"))).toContain(alert);
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("a linked Gemini key is not offered for Perplexity: no PUT, 'Plak eerst je API-sleutel.' and no 'Er staat een sleutel'", async () => {
    const fetch = await open(connection());
    expect(screen.getByText("Er staat een sleutel. Leeg laten = houden.")).toBeInTheDocument();
    await choosePerplexity();
    expect(screen.queryByText("Er staat een sleutel. Leeg laten = houden.")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Plak eerst je API-sleutel.");
    expect(fetch.calls().filter((c) => c === PUT)).toHaveLength(0);
  });

  it("every id in the key row's description exists", async () => {
    await open(perplexityConn());
    const key = screen.getByLabelText("API-sleutel");
    const targets = describedTargets(key);
    expect(targets.length).toBe(2); // the help line and the stored-key hint
    expect(targets.every((t) => t !== null)).toBe(true);
  });

  it("a second tap on Perplexity keeps a typed model", async () => {
    await open();
    await choosePerplexity();
    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    await userEvent.click(screen.getByRole("button", { name: "Model" }));
    await userEvent.click(await screen.findByRole("option", { name: "Ander model…" }));
    const box = await screen.findByRole("textbox", { name: "Model" });
    await userEvent.clear(box);
    await userEvent.type(box, "my/model");
    await userEvent.click(screen.getByRole("radio", { name: "Perplexity" }));
    expect(screen.getByRole("textbox", { name: "Model" })).toHaveValue("my/model");
  });

  it.each(["Lokaal (Ollama)", "Anders"])("leaving Perplexity for %s empties Model and the backup", async (kind) => {
    await open();
    await choosePerplexity();
    await userEvent.click(screen.getByRole("radio", { name: kind }));
    expect(screen.getByRole("button", { name: "Model" })).toHaveTextContent(/^Kies een model$/);
    expect(screen.getByRole("button", { name: "Reservemodel" })).toHaveTextContent(/^Geen$/);
  });

  it("a subdomain look-alike of the Perplexity host opens as Anders", async () => {
    await open(connection({ baseUrl: "https://api.perplexity.ai.evil.invalid/" }));
    expect(screen.getByRole("radio", { name: "Anders" })).toBeChecked();
  });

  it("without a key one line says the model is chosen and that another one needs the key first; with a key the row opens and the line is the plain one", async () => {
    await open();
    await choosePerplexity();
    expect(screen.queryByText("Vul eerst je API-sleutel in om de modellen te zien.")).toBeNull();
    const why = screen.getByText("Al voor je gekozen. Wil je een ander model? Vul dan eerst je API-sleutel in.");
    const model = screen.getByRole("button", { name: "Model" });
    expect(describedTargets(model)).toContain(why);
    expect(model).toBeDisabled();
    expect(model).toHaveAttribute("data-preset", "perplexity");

    await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
    expect(screen.queryByText(/Vul dan eerst je API-sleutel in/)).toBeNull();
    expect(model).toBeEnabled();
    expect(describedTargets(model)).toContain(screen.getByText("Al voor je gekozen; je hoeft hier niets te doen."));
  });

  it("a stored Perplexity key counts: the row is open and the line does not ask for a key", async () => {
    await open(perplexityConn());
    expect(screen.getByRole("button", { name: "Model" })).toBeEnabled();
    expect(screen.queryByText(/Vul dan eerst je API-sleutel in/)).toBeNull();
  });

  it("the console link has a hidden new-tab note and a hidden-from-readers arrow", async () => {
    await open();
    await choosePerplexity();
    const link = screen.getByRole("link", { name: /Sleutel aanmaken/ });
    expect(link).toHaveAccessibleName(`Sleutel aanmaken${NBSP}(opent in een nieuw tabblad)`); // the no-break space keeps the ↗ on the last word's line
    expect(link.querySelector('[aria-hidden="true"]')).toHaveTextContent("↗");
    expect(link.querySelector(".ui-sr")).toHaveTextContent("(opent in een nieuw tabblad)");
  });

  it("a rejected key shows on the key row", async () => {
    await open(NO_CONNECTION, { [PUT]: problem(422, "COACH_KEY_REJECTED") });
    await choosePerplexity();
    await userEvent.type(screen.getByLabelText("API-sleutel"), "bad");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Het taalmodel kent deze sleutel niet.");
    expect(screen.getByLabelText("API-sleutel").getAttribute("aria-describedby")).toContain(alert.id);
  });

  it("a form open from the start (onboarding step 3) starts as Gemini with its address filled, and Perplexity can be chosen", async () => {
    serve(routes());
    render(<ModelGroup connection={NO_CONNECTION} onChanged={vi.fn()} open onOpenChange={vi.fn()} />);
    expect(screen.getByRole("radio", { name: "Google Gemini" })).toBeChecked();
    expect(screen.getByLabelText("Adres")).toHaveValue("https://generativelanguage.googleapis.com/v1beta/openai/");
    await choosePerplexity();
    expect(screen.getByRole("radio", { name: "Perplexity" })).toBeChecked();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });
});
