// ADR 0046 section 1.5 and 5: the Veiligheid page (admin only), its Beheer row, and the client-side Verbinding check.
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "@/app/settings/page";
import { SecuritySettings } from "@/components/settings/SecuritySettings";
import { getSecurity, httpsState, securityVerdict, type Security } from "@/lib/admin";
import { NBSP } from "@/lib/allSpotsRow";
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

type Wire = { loginRole: { state: string }; backup: { state: string; lastAt: string | null }; secondFactor: { state: string; admins: number; adminsWithout?: number }; version: string };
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
    serve(answer(wire({ loginRole: { state: "SOMETHING_NEW" }, secondFactor: { state: "FUTURE", admins: 1 } })));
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
    serve(answer(wire({ loginRole: { state: "QUARANTINE" }, secondFactor: { state: "FUTURE", admins: 3 } })));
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

  it("is read only: no field and no button (the guides are the only links)", async () => {
    serve(answer(wire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    expect(screen.queryAllByRole("textbox")).toHaveLength(0);
    expect(screen.queryAllByRole("button")).toHaveLength(0);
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

const README = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md";
const okWire = (over: Partial<Wire> = {}) => wire({ backup: { state: "OK", lastAt: LAST }, ...over });
const NEW_TAB = dictionaries.en.week.words["model.keyLink.newTab"];

describe("securityVerdict (ADR 0046 section 5)", () => {
  const sec = (over: Partial<Security> = {}): Security => ({
    loginRole: { state: "OK", unrecognised: false },
    backup: { state: "OK", unrecognised: false, lastAt: LAST },
    secondFactor: { state: "NOT_AVAILABLE", unrecognised: false, admins: 1, adminsWithout: null },
    version: "1",
    ...over,
  });
  const act = { state: "ACT", unrecognised: false } as const;
  it("counts ACT among Verbinding, Rechten and Back-up", () => {
    expect(securityVerdict(sec(), "OK")).toEqual({ kind: "ok" });
    expect(securityVerdict(sec({ loginRole: act }), "OK")).toEqual({ kind: "act", n: 1 });
    expect(securityVerdict(sec(), "ACT")).toEqual({ kind: "act", n: 1 });
    expect(securityVerdict(sec({ loginRole: act, backup: { ...act, lastAt: LAST } }), "ACT")).toEqual({ kind: "act", n: 3 });
  });
  it("is unknown with no ACT but an UNKNOWN, the client's own https and a state the client does not know included", () => {
    expect(securityVerdict(sec({ loginRole: { state: "UNKNOWN", unrecognised: false } }), "OK")).toEqual({ kind: "unknown" });
    expect(securityVerdict(sec(), "UNKNOWN")).toEqual({ kind: "unknown" });
    expect(securityVerdict(sec({ secondFactor: { state: "UNKNOWN", unrecognised: true, admins: 1, adminsWithout: null } }), "OK")).toEqual({ kind: "unknown" });
  });
  it("lets an ACT win over an UNKNOWN, and never counts NOT_AVAILABLE", () => {
    expect(securityVerdict(sec({ loginRole: { state: "UNKNOWN", unrecognised: false }, backup: { ...act, lastAt: LAST } }), "OK")).toEqual({ kind: "act", n: 1 });
    expect(securityVerdict(sec({ secondFactor: { state: "NOT_AVAILABLE", unrecognised: false, admins: 9, adminsWithout: null } }), "OK")).toEqual({ kind: "ok" });
  });
});

describe("Veiligheid overview line", () => {
  it.each([
    ["one ACT", wire(), "https://coach.example.org/", en.summary.actOne],
    ["two ACT", wire({ loginRole: { state: "ACT" } }), "https://coach.example.org/", en.summary.act.replace("{n}", "2")],
    ["two ACT, one of them the client's own http", okWire({ backup: { state: "ACT", lastAt: LAST } }), "http://192.168.1.20:3000/", en.summary.act.replace("{n}", "2")],
    ["only UNKNOWN", okWire({ loginRole: { state: "UNKNOWN" } }), "https://coach.example.org/", en.summary.unknown],
    ["a state the client does not know", okWire({ loginRole: { state: "QUARANTINE" } }), "https://coach.example.org/", en.summary.unknown],
    ["loopback http (the client's own UNKNOWN)", okWire(), "http://localhost:3000/", en.summary.unknown],
    ["all OK over https", okWire(), "https://coach.example.org/", en.summary.ok],
  ])("%s", async (_name, body, href, line) => {
    page.href = href;
    serve(answer(body));
    render(<SecuritySettings />);
    expect(await screen.findByText(line)).toBeInTheDocument();
    expect(document.querySelectorAll(".sec-summary")).toHaveLength(1);
  });

  it("sits under the intro and its guide link, above the first item, and says it in Dutch", async () => {
    setActiveLang("nl");
    serve(answer(okWire()));
    render(<SecuritySettings />);
    const line = await screen.findByText(nl.summary.ok);
    const lead = line.previousElementSibling as HTMLElement; // ADR 0046 §5: the intro and its link belong together
    expect(lead).toHaveTextContent(nl.intro);
    expect(lead).toContainElement(screen.getAllByRole("link")[0]);
    expect(line.nextElementSibling).toHaveTextContent(nl.https.title);
  });

  it("is not drawn on a failed read", async () => {
    serve(answer(problem(500, "BOOM")));
    render(<SecuritySettings />);
    await screen.findByRole("alert");
    expect(document.querySelectorAll(".sec-summary")).toHaveLength(0);
  });
});

describe("Veiligheid guides", () => {
  const guideIn = (title: string) => within(item(title)).queryAllByRole("link");
  const expectGuide = (link: HTMLElement, text: string, anchor: string) => {
    expect(link).toHaveAttribute("href", README + anchor);
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
    expect(link).toHaveAccessibleName(`${text}${NBSP}${NEW_TAB}`); // the no-break space keeps the ↗ on the last word's line
    expect(link.querySelector('[aria-hidden="true"]')).toHaveTextContent("↗");
  };

  it("the intro always links to the disk guide", async () => {
    serve(answer(okWire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    const intro = screen.getByText(en.intro);
    expectGuide(within(intro.nextElementSibling as HTMLElement).getByRole("link"), en.guide.disk, "#encrypt-the-servers-disk");
  });

  it("Verbinding links to the https guide when ACT, and to nothing when OK or UNKNOWN", async () => {
    serve(answer(okWire()));
    page.href = "http://192.168.1.20:3000/";
    const first = render(<SecuritySettings />);
    await screen.findByText(en.https.act);
    const links = guideIn(en.https.title);
    expect(links).toHaveLength(1);
    expectGuide(links[0], en.guide.https, "#one-time-setup");
    first.unmount();
    for (const href of ["https://coach.example.org/", "http://localhost:3000/"]) {
      page.href = href;
      const again = render(<SecuritySettings />);
      await screen.findByText(en.intro);
      expect(guideIn(en.https.title), href).toHaveLength(0);
      again.unmount();
    }
  });

  it.each([
    ["loginRole", "ACT", en.loginRole.title, en.guide.loginRole, "#the-apps-rights-in-the-database"],
    ["loginRole", "UNKNOWN", en.loginRole.title, en.guide.loginRole, "#the-apps-rights-in-the-database"],
    ["backup", "ACT", en.backup.title, en.guide.backup, "#backups"],
    ["backup", "UNKNOWN", en.backup.title, en.guide.backup, "#backups"],
  ])("%s %s links to its guide", async (field, state, title, text, anchor) => {
    serve(answer(okWire({ [field]: { state, lastAt: state === "UNKNOWN" ? null : LAST } } as Partial<Wire>)));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    const links = guideIn(title);
    expect(links).toHaveLength(1);
    expectGuide(links[0], text, anchor);
  });

  it.each([
    ["loginRole", en.loginRole.title],
    ["backup", en.backup.title],
  ])("%s OK has no link, and nor has a state the client does not know", async (field, title) => {
    serve(answer(okWire()));
    const ok = render(<SecuritySettings />);
    await screen.findByText(en.intro);
    expect(guideIn(title)).toHaveLength(0);
    ok.unmount();
    serve(answer(okWire({ [field]: { state: "QUARANTINE", lastAt: null } } as Partial<Wire>)));
    render(<SecuritySettings />);
    await screen.findByText(en.unknownState);
    expect(guideIn(title)).toHaveLength(0);
  });

  it("Versie always links to the update guide; the second step never links", async () => {
    serve(answer(okWire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    const links = guideIn(en.version.title);
    expect(links).toHaveLength(1);
    expectGuide(links[0], en.guide.version, "#day-to-day");
    expect(guideIn(en.secondFactor.title)).toHaveLength(0);
  });

  it("all OK over https: only the intro and Versie link", async () => {
    serve(answer(okWire()));
    render(<SecuritySettings />);
    await screen.findByText(en.intro);
    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toEqual([README + "#encrypt-the-servers-disk", README + "#day-to-day"]);
  });
});

describe("Beheer row value", () => {
  const settingsRoutes = (security: Response | Error | null, role = "ADMIN"): Routes => ({
    "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "x", role, mustChangePassword: false } }),
    "GET /api/integrations": json(integrations()),
    "GET /api/admin/users": json([]),
    ...(security ? { "GET /api/admin/security": security } : {}),
  });
  const row = async () => (await screen.findByRole("link", { name: new RegExp(`^${en.title}`) })) as HTMLElement;
  const words = Object.values({ a: en.state.ok, b: en.state.act, c: en.state.unknown });

  it.each([
    ["Needs action", wire(), en.state.act],
    ["Unknown", okWire({ loginRole: { state: "UNKNOWN" } }), en.state.unknown],
    ["OK", okWire(), en.state.ok],
  ])("shows the page's verdict: %s", async (_n, body, word) => {
    serve(settingsRoutes(json(body)));
    render(await SettingsPage());
    const value = await waitFor(() => within(screen.getByRole("link", { name: new RegExp(`^${en.title}`) })).getByText(word));
    expect(value.classList.contains("st-act")).toBe(word === en.state.act); // #281: only "needs action" is heavier
  });

  it("has no value while the read loads, and still opens the page", async () => {
    serve(settingsRoutes(new Promise<Response>(() => undefined) as unknown as Response));
    render(await SettingsPage());
    const link = await row();
    await new Promise((r) => setTimeout(r, 30));
    for (const w of words) expect(within(link).queryByText(w)).toBeNull();
    expect(link).toHaveAttribute("href", "/settings/veiligheid");
  });

  it("has no value when the read fails (unreachable or 500), and still opens the page", async () => {
    const fn = serve(settingsRoutes(new TypeError("Failed to fetch")));
    render(await SettingsPage());
    const link = await row();
    await waitFor(() => expect(fn.calls()).toContain("GET /api/admin/security"));
    await new Promise((r) => setTimeout(r, 30));
    for (const w of words) expect(within(link).queryByText(w)).toBeNull();
    expect(link).toHaveAttribute("href", "/settings/veiligheid");
    expect(within(link.closest("section") as HTMLElement).queryByRole("alert")).toBeNull(); // nothing announces it
  });

  it("counts the client's own http: all OK on the server's own host says Unknown", async () => {
    page.href = "http://localhost:3000/settings";
    serve(settingsRoutes(json(okWire())));
    render(await SettingsPage());
    await waitFor(() => expect(within(screen.getByRole("link", { name: new RegExp(`^${en.title}`) })).getByText(en.state.unknown)).toBeInTheDocument());
  });

  it("a non-admin makes no security read", async () => {
    const fn = serve(settingsRoutes(json(wire()), "USER"));
    render(await SettingsPage());
    await waitFor(() => expect(fn.calls()).toContain("GET /api/auth/session"));
    await new Promise((r) => setTimeout(r, 30));
    expect(fn.calls()).not.toContain("GET /api/admin/security");
  });

  it("#43: with the login off there is no Users and no Security row, and no security read", async () => {
    const fn = serve({
      "GET /api/auth/session": json({ authEnabled: false, authenticated: false, user: null }),
      "GET /api/integrations": json(integrations()),
      "GET /api/admin/security": problem(404, "AUTH_DISABLED"),
    });
    render(await SettingsPage());
    await waitFor(() => expect(fn.calls()).toContain("GET /api/auth/session"));
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByRole("link", { name: new RegExp(`^${en.title}`) })).toBeNull();
    expect(screen.queryByRole("heading", { level: 2, name: dictionaries.en.admin.users.title })).toBeNull();
    expect(fn.calls()).not.toContain("GET /api/admin/security");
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
