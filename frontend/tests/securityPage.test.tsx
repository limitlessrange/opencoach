// ADR 0046 section 1.5 and 5: the Veiligheid page (admin only), its Beheer row, and the client-side Verbinding check.
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "@/app/settings/page";
import { SecuritySettings } from "@/components/settings/SecuritySettings";
import { getSecurity, httpsState, type Security } from "@/lib/admin";
import { formatDateTime } from "@/lib/format";
import { dictionaries, dictionaryFor, setActiveLang } from "@/lib/i18n";
import { integrations, json, problem, serve, type Routes } from "./week/fixtures";

const page = vi.hoisted(() => ({ href: null as string | null }));
vi.mock("@/lib/admin", async (orig) => {
  const real = await orig<typeof import("@/lib/admin")>();
  return { ...real, pageHref: () => page.href ?? real.pageHref() };
});
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/settings/veiligheid",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/lib/i18n/server", () => ({ serverT: async () => dictionaryFor("en"), titleMeta: async () => ({ title: "" }) }));

const en = dictionaries.en.admin.security;
const nl = dictionaries.nl.admin.security;
const LAST = "2026-12-14T02:15:04Z";

beforeEach(() => {
  page.href = "https://coach.example.org/settings/veiligheid";
});
afterEach(() => {
  page.href = null;
  vi.unstubAllGlobals();
});

type Wire = { loginRole: { state: string }; backup: { state: string; lastAt: string | null }; secondFactor: { state: string; admins: number }; version: string };
const wire = (over: Partial<Wire> = {}): Wire => ({
  loginRole: { state: "OK" },
  backup: { state: "ACT", lastAt: LAST },
  secondFactor: { state: "NOT_AVAILABLE", admins: 2 },
  version: "0.1.0 461a6a8",
  ...over,
});
const answer = (body: Wire | Response): Routes => ({ "GET /api/admin/security": body instanceof Response ? body : json(body) });
const item = (title: string) => screen.getByRole("heading", { level: 2, name: title }).closest("section") as HTMLElement;

describe("httpsState (the Verbinding item)", () => {
  it("is OK for https, whatever the host", () => {
    expect(httpsState(new URL("https://coach.example.org/"))).toBe("OK");
    expect(httpsState(new URL("https://localhost/"))).toBe("OK");
  });
  it("is UNKNOWN on the server's own host over http: localhost, 127.0.0.1 and [::1]", () => {
    for (const u of ["http://localhost:3000/", "http://127.0.0.1:13001/", "http://[::1]:3000/"]) expect(httpsState(new URL(u)), u).toBe("UNKNOWN");
  });
  it("is ACT over http on any other host", () => {
    for (const u of ["http://coach.example.org/", "http://192.168.1.20:3000/", "http://localhost.example.org/"]) expect(httpsState(new URL(u)), u).toBe("ACT");
  });
});

describe("getSecurity", () => {
  it("shows a state it does not know as UNKNOWN and says so", async () => {
    serve(answer(wire({ loginRole: { state: "SOMETHING_NEW" }, secondFactor: { state: "OK", admins: 1 } })));
    const s: Security = await getSecurity();
    expect(s.loginRole).toEqual({ state: "UNKNOWN", unrecognised: true });
    expect(s.secondFactor).toMatchObject({ state: "UNKNOWN", unrecognised: true, admins: 1 });
    expect(s.backup).toMatchObject({ state: "ACT", unrecognised: false, lastAt: LAST });
  });
});

describe("Veiligheid page", () => {
  it("draws the intro and the five items in the fixed order, each with its words (en)", async () => {
    serve(answer(wire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    expect(screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent)).toEqual([
      en.https.title,
      en.loginRole.title,
      en.backup.title,
      en.secondFactor.title,
      en.version.title,
    ]);
    expect(within(item(en.https.title)).getByText(en.state.ok)).toBeInTheDocument();
    expect(within(item(en.https.title)).getByText(en.https.ok)).toBeInTheDocument();
    expect(within(item(en.loginRole.title)).getByText(en.state.ok)).toBeInTheDocument();
    expect(within(item(en.loginRole.title)).getByText(en.loginRole.ok)).toBeInTheDocument();
    expect(within(item(en.backup.title)).getByText(en.state.act)).toBeInTheDocument();
    expect(within(item(en.backup.title)).getByText(en.backup.act.replace("{date}", formatDateTime(LAST)))).toBeInTheDocument();
    expect(within(item(en.secondFactor.title)).getByText(en.state.notAvailable)).toBeInTheDocument();
    expect(within(item(en.secondFactor.title)).getByText(en.secondFactor.notAvailable.replace("{n}", "2"))).toBeInTheDocument();
    // Versie is information: its text, no state word
    const version = item(en.version.title);
    expect(within(version).getByText(en.version.text.replace("{version}", "0.1.0 461a6a8"))).toBeInTheDocument();
    for (const w of Object.values(en.state)) expect(within(version).queryByText(w)).toBeNull();
  });

  it("says the backup is fine with its date when the state is OK", async () => {
    serve(answer(wire({ backup: { state: "OK", lastAt: LAST } })));
    render(<SecuritySettings />);
    expect(await screen.findByText(en.backup.ok.replace("{date}", formatDateTime(LAST)))).toBeInTheDocument();
    expect(within(item(en.backup.title)).getByText(en.state.ok)).toBeInTheDocument();
  });

  it("says the database role ACT and the backup UNKNOWN (no date) in their own words", async () => {
    serve(answer(wire({ loginRole: { state: "ACT" }, backup: { state: "UNKNOWN", lastAt: null } })));
    render(<SecuritySettings />);
    expect(await screen.findByText(en.loginRole.act)).toBeInTheDocument();
    expect(within(item(en.loginRole.title)).getByText(en.state.act)).toBeInTheDocument();
    expect(within(item(en.backup.title)).getByText(en.backup.unknown)).toBeInTheDocument();
    expect(within(item(en.backup.title)).getByText(en.state.unknown)).toBeInTheDocument();
    expect(screen.queryByText(en.unknownState)).toBeNull();
  });

  it("says loginRole UNKNOWN in its own words", async () => {
    serve(answer(wire({ loginRole: { state: "UNKNOWN" } })));
    render(<SecuritySettings />);
    expect(await screen.findByText(en.loginRole.unknown)).toBeInTheDocument();
  });

  it("shows a state the app does not know as Unknown with security.unknownState (not the item's own unknown words)", async () => {
    serve(answer(wire({ loginRole: { state: "QUARANTINE" }, secondFactor: { state: "ACT", admins: 3 } })));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    const role = item(en.loginRole.title);
    expect(within(role).getByText(en.state.unknown)).toBeInTheDocument();
    expect(within(role).getByText(en.unknownState)).toBeInTheDocument();
    expect(within(role).queryByText(en.loginRole.unknown)).toBeNull();
    expect(within(item(en.secondFactor.title)).getByText(en.unknownState)).toBeInTheDocument();
  });

  it("Verbinding: http on another host asks for action; on the server's own host it says it cannot know", async () => {
    serve(answer(wire()));
    page.href = "http://192.168.1.20:3000/settings/veiligheid";
    const first = render(<SecuritySettings />);
    expect(await screen.findByText(en.https.act)).toBeInTheDocument();
    expect(within(item(en.https.title)).getByText(en.state.act)).toBeInTheDocument();
    first.unmount();
    page.href = "http://localhost:3000/settings/veiligheid";
    render(<SecuritySettings />);
    expect(await screen.findByText(en.https.unknown)).toBeInTheDocument();
    expect(within(item(en.https.title)).getByText(en.state.unknown)).toBeInTheDocument();
  });

  it("uses the Dutch words in Dutch", async () => {
    setActiveLang("nl");
    serve(answer(wire({ backup: { state: "OK", lastAt: LAST } })));
    render(<SecuritySettings />);
    expect(await screen.findByText(nl.intro)).toBeInTheDocument();
    expect(within(item(nl.https.title)).getByText(nl.https.ok)).toBeInTheDocument();
    expect(within(item(nl.backup.title)).getByText(nl.backup.ok.replace("{date}", formatDateTime(LAST)))).toBeInTheDocument();
    expect(within(item(nl.secondFactor.title)).getByText(nl.secondFactor.notAvailable.replace("{n}", "2"))).toBeInTheDocument();
  });

  it("is read only: no field, no button, no link", async () => {
    serve(answer(wire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    expect(screen.queryAllByRole("textbox")).toHaveLength(0);
    expect(screen.queryAllByRole("button")).toHaveLength(0);
    expect(screen.queryAllByRole("link")).toHaveLength(0);
  });

  it("a 403 says only an admin can do this, with nothing to retry", async () => {
    serve(answer(problem(403, "ADMIN_REQUIRED")));
    render(<SecuritySettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.admin.err.ADMIN_REQUIRED);
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("an unreachable backend shows the load error, and Retry reads again", async () => {
    const err = new TypeError("Failed to fetch");
    const routes = answer(wire());
    routes["GET /api/admin/security"] = err;
    const fn = serve(routes);
    render(<SecuritySettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.day.errors.unreachable);
    expect(screen.queryByText(en.intro)).toBeNull();
    serve(answer(wire()));
    fireEvent.click(screen.getByRole("button", { name: dictionaries.en.home.retry }));
    expect(await screen.findByText(en.intro)).toBeInTheDocument();
    expect(fn.calls()).toEqual(["GET /api/admin/security"]);
  });

  it("a server error shows the plain load error with Retry", async () => {
    serve(answer(problem(500, "BOOM")));
    render(<SecuritySettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.settings.somethingWrong);
    expect(screen.getByRole("button", { name: dictionaries.en.home.retry })).toBeInTheDocument();
  });
});

describe("Beheer row", () => {
  const settingsRoutes = (role: string): Routes => ({
    "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "x", role, mustChangePassword: false } }),
    "GET /api/integrations": json(integrations()),
    "GET /api/admin/users": json([]),
  });

  it("an admin gets a Security row in Beheer, directly below Users, that opens /settings/veiligheid", async () => {
    serve(settingsRoutes("ADMIN"));
    render(await SettingsPage());
    const link = await screen.findByRole("link", { name: new RegExp(`^${en.title}`) });
    expect(link).toHaveAttribute("href", "/settings/veiligheid");
    await screen.findByRole("heading", { level: 2, name: dictionaries.en.admin.users.title });
    const heads = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
    expect(heads[heads.indexOf(dictionaries.en.admin.users.title) + 1]).toBe(en.title);
  });

  it("a user without the admin role gets no row", async () => {
    const fn = serve(settingsRoutes("USER"));
    render(await SettingsPage());
    await waitFor(() => expect(fn.calls()).toContain("GET /api/auth/session"));
    await new Promise((r) => setTimeout(r, 30)); // let the session answer land
    expect(screen.queryByRole("link", { name: new RegExp(`^${en.title}`) })).toBeNull();
  });
});
