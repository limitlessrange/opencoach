// Settings > Coach > Taalmodel: the backup model row (ADR 0021 R39.5). Mocked fetch.
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, profile, serve, weight, type Routes } from "./fixtures";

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
const putBody = (fetch: ReturnType<typeof serve>) => {
  const c = fetch.mock.calls.findLast((x) => (x[1] as RequestInit | undefined)?.method === "PUT" && String(x[0]).includes("connection"));
  return c ? JSON.parse(String((c[1] as RequestInit).body)) : undefined;
};
const row = () => screen.getByRole("button", { name: "Reservemodel" });
const save = async () => {
  await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
  await screen.findByText("Gekoppeld.");
};

describe("Taalmodel: the backup model row", () => {
  it("sits after Model with its hint, and shows 'Geen' when none is stored", async () => {
    await open();
    const model = screen.getByRole("button", { name: "Model" });
    expect(model.compareDocumentPosition(row()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(row()).toHaveTextContent("Geen");
    expect(screen.getByText("Neemt het over als je model overbelast is of te traag antwoordt.")).toBeInTheDocument();
  });

  it("none saves null", async () => {
    const fetch = await open();
    await save();
    expect(putBody(fetch)).toMatchObject({ fallbackModel: null });
  });

  it("the list has 'Geen' first, the same models and 'Ander model…'; one list load serves both rows; a pick is saved", async () => {
    const fetch = await open();
    await userEvent.click(row());
    const list = await screen.findByRole("listbox", { name: "Reservemodel" });
    expect(within(list).getAllByRole("option").map((o) => o.textContent)).toEqual(["Geen■", ...MODELS, "Ander model…"]);
    await userEvent.click(screen.getByRole("option", { name: "gemini-2.5-pro" }));
    expect(row()).toHaveTextContent("gemini-2.5-pro");
    await userEvent.click(screen.getByRole("button", { name: "Model" })); // the model row reuses the loaded list
    await screen.findByRole("listbox", { name: "Model" });
    await userEvent.keyboard("{Escape}");
    expect(fetch.calls().filter((c) => c === LIST)).toHaveLength(1);
    await save();
    expect(putBody(fetch)).toMatchObject({ model: "gemini-2.5-flash", fallbackModel: "gemini-2.5-pro" });
  });

  it("switching Soort drops the backup, which belongs to the old server", async () => {
    await open(connection({ fallbackModel: "gemini-2.0-flash" }));
    expect(row()).toHaveTextContent("gemini-2.0-flash");
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(row()).toHaveTextContent("Geen");
  });

  it("choosing 'Geen' again after a stored backup saves null", async () => {
    const fetch = await open(connection({ fallbackModel: "gemini-2.0-flash" }));
    expect(row()).toHaveTextContent("gemini-2.0-flash");
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "Geen" }));
    await save();
    expect(putBody(fetch)).toMatchObject({ fallbackModel: null });
  });

  it("'Ander model…' makes the row a free-text field whose text is saved", async () => {
    const fetch = await open();
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "Ander model…" }));
    await userEvent.type(screen.getByRole("textbox", { name: "Reservemodel" }), "my-backup");
    await save();
    expect(putBody(fetch)).toMatchObject({ fallbackModel: "my-backup" });
  });

  it("is read-only for a model managed by the server configuration: no form, the value is shown", async () => {
    serve(routes(connection({ managedBy: "ENV", fallbackModel: "gemini-2.0-flash" })));
    render(<CoachSettings />);
    const term = await screen.findByText("Reservemodel");
    expect(term.nextElementSibling).toHaveTextContent("gemini-2.0-flash");
    expect(screen.queryByRole("button", { name: "Reservemodel" })).toBeNull();
    expect(screen.queryByRole("textbox", { name: "Reservemodel" })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Koppeling wijzigen/ })).toBeNull();
  });

  it("the backup and the model's price travel in the same PUT; the backup is not priced on its own (no field, no estimate for it)", async () => {
    const fetch = await open(connection(), { "POST /api/coach/connection/estimate": json({ cost: null }) });
    await userEvent.type(screen.getByLabelText("Invoer per miljoen tokens, in dollar"), "0,5");
    await userEvent.type(screen.getByLabelText("Uitvoer per miljoen tokens, in dollar"), "3");
    await userEvent.click(row());
    await userEvent.click(await screen.findByRole("option", { name: "gemini-2.5-pro" }));
    await new Promise((r) => setTimeout(r, 600));
    const asked = fetch.mock.calls.filter((c) => String(c[0]).endsWith("/estimate")).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
    expect(asked.length).toBeGreaterThan(0);
    expect(asked.every((b: { model: string }) => b.model === "gemini-2.5-flash")).toBe(true);
    await save();
    expect(putBody(fetch)).toMatchObject({ model: "gemini-2.5-flash", fallbackModel: "gemini-2.5-pro", inputUsdPerMillion: 0.5, outputUsdPerMillion: 3 });
  });

  it("switching Soort clears the backup AND the price fields together", async () => {
    await open(connection({ fallbackModel: "gemini-2.0-flash", price: { inputUsdPerMillion: 0.35, outputUsdPerMillion: 2.8 } }));
    expect(screen.getByLabelText("Invoer per miljoen tokens, in dollar")).toHaveValue("0,35");
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(row()).toHaveTextContent("Geen");
    expect(screen.getByLabelText("Invoer per miljoen tokens, in dollar")).toHaveValue("");
    expect(screen.getByLabelText("Uitvoer per miljoen tokens, in dollar")).toHaveValue("");
  });
});
