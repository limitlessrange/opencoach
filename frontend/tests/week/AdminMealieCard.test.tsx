// ADR 0028 section 5: Settings > the admin's server-wide Mealie address (PUT /api/admin/mealie), same words and error lines as
// the app's "mealie-server" page. Admin only.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AdminMealieCard } from "@/components/settings/AdminMealieCard";
import { setActiveLang } from "@/lib/i18n";
import { json, problem, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/settings",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const session = (role: "ADMIN" | "USER") => json({ authEnabled: true, authenticated: true, user: { username: "x", role, mustChangePassword: false } });
const open = json({ mealie: { defaultUrl: null, managedBy: null } });
const admin = (extra: Routes = {}): Routes => ({ "GET /api/auth/session": session("ADMIN"), "GET /api/admin/setup": open, ...extra });
const title = "Mealie-adres voor deze server";

describe("AdminMealieCard", () => {
  it("a user sees nothing and never asks for the admin setup", async () => {
    const fetch = serve({ "GET /api/auth/session": session("USER"), "GET /api/admin/setup": open });
    const { container } = render(<AdminMealieCard />);
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/auth/session"));
    await new Promise((r) => setTimeout(r, 0));
    expect(container).toBeEmptyDOMElement();
    expect(fetch.calls()).not.toContain("GET /api/admin/setup");
  });

  it("an admin sees the titled form with the current address", async () => {
    serve(admin({ "GET /api/admin/setup": json({ mealie: { defaultUrl: "http://mealie:9000", managedBy: "UI" } }) }));
    render(<AdminMealieCard />);
    expect(await screen.findByRole("heading", { level: 2, name: title })).toBeInTheDocument();
    expect(await screen.findByLabelText("Adres")).toHaveValue("http://mealie:9000");
  });

  it("saving PUTs the trimmed address, an empty one clears it (null), and says Opgeslagen", async () => {
    const fetch = serve(admin({ "PUT /api/admin/mealie": json({ mealie: { defaultUrl: "http://mealie:9000", managedBy: "UI" } }) }));
    render(<AdminMealieCard />);
    await userEvent.type(await screen.findByLabelText("Adres"), "  http://mealie:9000 ");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Opgeslagen.");
    const bodies = () => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
    expect(bodies()).toEqual([{ defaultUrl: "http://mealie:9000" }]);
    await userEvent.clear(screen.getByLabelText("Adres"));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(bodies()).toEqual([{ defaultUrl: "http://mealie:9000" }, { defaultUrl: null }]));
  });

  it("400 INVALID_URL: the app's sentence under the address, and no 'Opgeslagen'", async () => {
    serve(admin({ "PUT /api/admin/mealie": problem(400, "INVALID_URL") }));
    render(<AdminMealieCard />);
    await userEvent.type(await screen.findByLabelText("Adres"), "nope");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit is geen geldig adres, bijvoorbeeld http://mealie:9000.")).toBeInTheDocument();
    expect(screen.queryByText("Opgeslagen.")).toBeNull();
  });

  it("409 ENV_MANAGED turns the form read-only with the server-configuration line", async () => {
    serve(admin({ "PUT /api/admin/mealie": problem(409, "ENV_MANAGED") }));
    render(<AdminMealieCard />);
    await userEvent.type(await screen.findByLabelText("Adres"), "http://x");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText(/Ingesteld in de serverconfiguratie\./)).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("managed by ENV from the start: read-only, no form", async () => {
    serve(admin({ "GET /api/admin/setup": json({ mealie: { defaultUrl: "http://env:9000", managedBy: "ENV" } }) }));
    render(<AdminMealieCard />);
    expect(await screen.findByText(/http:\/\/env:9000 · Ingesteld in de serverconfiguratie\./)).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("any other failure on save says 'Niet opgeslagen.' and keeps the form", async () => {
    serve(admin({ "PUT /api/admin/mealie": problem(500, "X") }));
    render(<AdminMealieCard />);
    await userEvent.type(await screen.findByLabelText("Adres"), "http://x");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen.");
    expect(screen.getByLabelText("Adres")).toBeInTheDocument();
  });

  it("an unreadable setup says so with a retry that reads again", async () => {
    let reads = 0;
    serve(admin({ "GET /api/admin/setup": () => (++reads === 1 ? problem(500, "X") : open) }));
    render(<AdminMealieCard />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByLabelText("Adres")).toBeInTheDocument();
  });
});
