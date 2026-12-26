import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { AuthGate } from "@/components/auth/AuthGate";
import { LoginForm } from "@/components/auth/LoginForm";
import { updateDraft } from "@/components/food/addDraft";
import { AppShell } from "@/components/ui/AppShell";
import { getSyncStatus, removeKey } from "@/lib/api";
import { changePassword, logout } from "@/lib/auth";
import { nav, safeNext } from "@/lib/authRedirect";
import { dictionaries, setActiveLang } from "@/lib/i18n";

const route = vi.hoisted(() => ({ pathname: "/", search: "" }));
vi.mock("next/navigation", () => ({
  usePathname: () => route.pathname,
  useSearchParams: () => new URLSearchParams(route.search),
}));

type Handler = (init?: RequestInit) => Response | Promise<Response>;
const problem = (status: number, code: string, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify({ type: "about:blank", status, code }), {
    status,
    headers: { "content-type": "application/problem+json", ...headers },
  });
const sessionOf = (authEnabled: boolean, authenticated: boolean, user: unknown = null) => () =>
  Response.json({ authEnabled, authenticated, user });

function stubApi(routes: Record<string, Handler>) {
  const fn = vi.fn(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const h = routes[key];
    if (!h) throw new Error(`unexpected fetch ${key}`);
    return h(init);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

let navTo: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  route.pathname = "/";
  route.search = "";
  navTo = vi.spyOn(nav, "to").mockImplementation(() => {});
  window.history.replaceState(null, "", "/");
});
afterEach(() => vi.restoreAllMocks());

describe("safeNext", () => {
  it("keeps a same-origin relative path with its query", () => {
    expect(safeNext("/day?date=2026-11-24")).toBe("/day?date=2026-11-24");
  });
  it("falls back to / for a control character", () => {
    expect(safeNext("/day\n//evil.example")).toBe("/");
  });
  it.each(["https://evil.example", "//evil.example", "javascript:alert(1)", "/\\evil.example", "", null, undefined, "day"])(
    "falls back to / for %s",
    (value) => {
      expect(safeNext(value)).toBe("/");
    },
  );
});

describe("401 UNAUTHENTICATED", () => {
  it("redirects to /login with the current path and query encoded", async () => {
    window.history.replaceState(null, "", "/day?date=2026-11-24");
    stubApi({ "GET /api/sync/status": () => problem(401, "UNAUTHENTICATED") });
    await expect(getSyncStatus()).rejects.toMatchObject({ status: 401, code: "UNAUTHENTICATED" });
    expect(navTo).toHaveBeenCalledWith("/login?next=%2Fday%3Fdate%3D2026-11-24");
  });

  it("does not redirect for another 401 code (Garmin INVALID_CREDENTIALS on the key page)", async () => {
    stubApi({ "DELETE /api/garmin/key": () => problem(401, "INVALID_CREDENTIALS") });
    await expect(removeKey()).rejects.toMatchObject({ status: 401 });
    expect(navTo).not.toHaveBeenCalled();
  });

  it.each([
    ["PUT", "/api/auth/password", () => changePassword("old password 123", "a brand new password")],
    ["POST", "/api/auth/logout", () => logout()],
  ])("a mutation (%s %s) answering 401 UNAUTHENTICATED leads to /login", async (method, path, call) => {
    window.history.replaceState(null, "", "/settings");
    stubApi({ [`${method} ${path}`]: () => problem(401, "UNAUTHENTICATED") });
    await expect(call()).rejects.toMatchObject({ code: "UNAUTHENTICATED" });
    expect(navTo).toHaveBeenCalledWith("/login?next=%2Fsettings");
  });

  it("does not redirect while already on /login", async () => {
    window.history.replaceState(null, "", "/login");
    stubApi({ "GET /api/sync/status": () => problem(401, "UNAUTHENTICATED") });
    await expect(getSyncStatus()).rejects.toBeTruthy();
    expect(navTo).not.toHaveBeenCalled();
  });
});

describe("AuthGate", () => {
  it("sends an anonymous visitor to /login when auth is enabled", async () => {
    window.history.replaceState(null, "", "/journal");
    stubApi({ "GET /api/auth/session": sessionOf(true, false) });
    render(<AuthGate />);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/login?next=%2Fjournal"));
  });

  it.each([
    ["the username", sessionOf(true, true, { username: "anna", role: "USER", mustChangePassword: false }), "anna"],
    ["the empty owner on a server without logins", sessionOf(false, true), ""],
  ])("names %s as the owner of the kept food text (ADR 0022 F26.3)", async (_n, session, owner) => {
    stubApi({ "GET /api/auth/session": session });
    render(<AuthGate />);
    await waitFor(() => {
      updateDraft("2026-12-03", { text: "soep" });
      expect(JSON.parse(window.localStorage.getItem("gc.food.draft") ?? "null")?.owner).toBe(owner);
    });
  });

  it("does nothing when auth is disabled", async () => {
    const fetchMock = stubApi({ "GET /api/auth/session": sessionOf(false, true) });
    render(<AuthGate />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await Promise.resolve();
    expect(navTo).not.toHaveBeenCalled();
  });
});

describe("an older backend without /api/auth/session (404)", () => {
  it("AuthGate does not redirect", async () => {
    const fetchMock = stubApi({ "GET /api/auth/session": () => problem(404, "NOT_FOUND") });
    render(<AuthGate />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(navTo).not.toHaveBeenCalled();
  });

  it("AccountCard renders nothing", async () => {
    const fetchMock = stubApi({ "GET /api/auth/session": () => problem(404, "NOT_FOUND") });
    const { container } = render(<AccountCard />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(container).toBeEmptyDOMElement();
  });
});

describe("AppShell", () => {
  it("has no navigation on the login page", () => {
    route.pathname = "/login";
    render(
      <AppShell>
        <main>login</main>
      </AppShell>,
    );
    expect(screen.queryByRole("navigation")).toBeNull();
  });
});

describe("LoginForm", () => {
  const t = dictionaries.en.auth.login;
  const fill = () => {
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "correct horse battery" } });
  };
  const loggedOut = { "GET /api/auth/session": sessionOf(true, false) };

  it("idle: empty fields with the right autocomplete, a password field, an enabled button", () => {
    stubApi(loggedOut);
    render(<LoginForm />);
    expect(screen.getByLabelText(t.username)).toHaveAttribute("autocomplete", "username");
    const pw = screen.getByLabelText(t.password);
    expect(pw).toHaveAttribute("type", "password");
    expect(pw).toHaveAttribute("autocomplete", "current-password");
    expect(screen.getByRole("button", { name: t.submit })).toBeEnabled();
    expect(screen.queryByRole("alert")).toBeNull();
    // People would otherwise type their Garmin Connect password here (design review, same line as the app).
    expect(screen.getByText(t.intro)).toBeInTheDocument();
  });

  it("submits WEB credentials, disables the button while waiting and then goes to next", async () => {
    route.search = "next=%2Fday%3Fdate%3D2026-11-24";
    let finish: (r: Response) => void = () => {};
    const fetchMock = stubApi({
      ...loggedOut,
      "POST /api/auth/login": () => new Promise<Response>((r) => (finish = r)),
    });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("button", { name: t.submitting })).toHaveAttribute("aria-disabled", "true"); // aria-disabled, not disabled: the focus stays (ADR 0044 D11)
    const post = fetchMock.mock.calls.find(([, init]) => init?.method === "POST");
    expect(JSON.parse(String(post?.[1]?.body))).toEqual({ username: "alex", password: "correct horse battery", client: "WEB" });
    finish(new Response(null, { status: 204 }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/day?date=2026-11-24"));
  });

  it("ignores an unsafe next and goes to /", async () => {
    route.search = "next=https%3A%2F%2Fevil.example";
    stubApi({ ...loggedOut, "POST /api/auth/login": () => new Response(null, { status: 204 }) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/"));
  });

  it("a login never sets the old after-login /setup offer flag (ADR 0033 section 2.5)", async () => {
    sessionStorage.clear();
    stubApi({ ...loggedOut, "POST /api/auth/login": () => new Response(null, { status: 204 }) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/"));
    expect(sessionStorage.getItem("gc-setup-check")).toBeNull();
  });

  const onboarding = (show: boolean) => () => Response.json({ show, step: "WELCOME", completedAt: null, completedVia: null });

  it("a login goes to /welkom while the server says show, whatever next was (ADR 0033 section 2.5)", async () => {
    route.search = "next=%2Fday%3Fdate%3D2026-11-24";
    stubApi({ ...loggedOut, "POST /api/auth/login": () => new Response(null, { status: 204 }), "GET /api/onboarding": onboarding(true) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/welkom"));
  });

  it("a login goes to next when show is false", async () => {
    route.search = "next=%2Fday%3Fdate%3D2026-11-24";
    stubApi({ ...loggedOut, "POST /api/auth/login": () => new Response(null, { status: 204 }), "GET /api/onboarding": onboarding(false) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/day?date=2026-11-24"));
  });

  it("any non-200 of GET /api/onboarding is no flow: the login goes to next", async () => {
    stubApi({ ...loggedOut, "POST /api/auth/login": () => new Response(null, { status: 204 }), "GET /api/onboarding": () => problem(404, "NOT_FOUND") });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/"));
  });

  it("shows the same text for a wrong password and clears the password", async () => {
    stubApi({ ...loggedOut, "POST /api/auth/login": () => problem(401, "INVALID_CREDENTIALS") });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Username or password is wrong");
    expect(screen.getByLabelText(t.password)).toHaveValue("");
    expect(screen.getByLabelText(t.password)).toHaveFocus(); // the emptied field is the next thing to do (#200)
    expect(screen.getByLabelText(t.password)).toHaveAccessibleDescription(t.invalidCredentials);
    expect(screen.getByRole("button", { name: t.submit })).toBeEnabled();
    expect(navTo).not.toHaveBeenCalled();
  });

  it("says how many minutes to wait when throttled", async () => {
    stubApi({ ...loggedOut, "POST /api/auth/login": () => problem(429, "TOO_MANY_ATTEMPTS", { "retry-after": "540" }) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Try again in 9 minutes");
  });

  it("treats a 429 without a code as throttled, and says the server refused on ORIGIN_NOT_ALLOWED / INVALID_LOGIN", async () => {
    const answers = [new Response(null, { status: 429 }), problem(403, "ORIGIN_NOT_ALLOWED"), problem(400, "INVALID_LOGIN")];
    stubApi({ ...loggedOut, "POST /api/auth/login": () => answers.shift() as Response });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Too many attempts");
    for (let i = 0; i < 2; i++) {
      fill();
      fireEvent.click(screen.getByRole("button", { name: t.submit }));
      await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent(t.refused));
    }
  });

  it("shows a plain sentence when the server cannot be reached", async () => {
    stubApi({ ...loggedOut, "POST /api/auth/login": () => Promise.reject(new TypeError("down")) });
    render(<LoginForm />);
    fill();
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t.unreachable);
  });

  it("is in Dutch with the specified wording", async () => {
    setActiveLang("nl");
    stubApi({ ...loggedOut, "POST /api/auth/login": () => problem(401, "INVALID_CREDENTIALS") });
    render(<LoginForm />);
    fireEvent.change(screen.getByLabelText("Gebruikersnaam"), { target: { value: "x" } });
    fireEvent.change(screen.getByLabelText("Wachtwoord"), { target: { value: "y" } });
    fireEvent.click(screen.getByRole("button", { name: "Inloggen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Gebruikersnaam of wachtwoord klopt niet");
  });

  it("leaves the login page when auth is off", async () => {
    stubApi({ "GET /api/auth/session": sessionOf(false, true) });
    render(<LoginForm />);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/"));
  });
});

describe("AccountCard", () => {
  const t = dictionaries.en.auth.account;
  const { account } = dictionaries.en;
  const user = { username: "alex", role: "ADMIN" };
  const signedIn = { "GET /api/auth/session": sessionOf(true, true, user) };
  const passwordPuts = (fetchMock: ReturnType<typeof stubApi>) => fetchMock.mock.calls.filter(([url, init]) => url === "/api/auth/password" && init?.method === "PUT").length;
  const fillPasswords = (current: string, next: string, repeat: string) => {
    fireEvent.change(screen.getByLabelText(t.current), { target: { value: current } });
    fireEvent.change(screen.getByLabelText(t.newPassword), { target: { value: next } });
    fireEvent.change(screen.getByLabelText(t.repeat), { target: { value: repeat } });
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
  };

  /** Taps the log-out row, and for "everywhere" the same verb in the question under it. */
  const leaveWith = async (label: string) => {
    fireEvent.click(await screen.findByRole("button", { name: label }));
    if (label === t.logoutAll) fireEvent.click(within(screen.getByRole("group", { name: label })).getByRole("button", { name: label }));
  };

  it("renders nothing when auth is disabled", async () => {
    const fetchMock = stubApi({ "GET /api/auth/session": sessionOf(false, true) });
    const { container } = render(<AccountCard />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await Promise.resolve();
    expect(container).toBeEmptyDOMElement();
  });

  it("changes the password and says other devices are logged out", async () => {
    const fetchMock = stubApi({ ...signedIn, "PUT /api/auth/password": () => new Response(null, { status: 204 }) });
    render(<AccountCard />);
    expect(await screen.findByText(t.signedInAs("alex"))).toBeInTheDocument();
    expect(screen.getByLabelText(t.current)).toHaveAttribute("autocomplete", "current-password");
    expect(screen.getByLabelText(t.newPassword)).toHaveAttribute("autocomplete", "new-password");
    fillPasswords("old password 123", "a brand new password", "a brand new password");
    expect(await screen.findByText(/logged out on your other devices/)).toBeInTheDocument();
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === "PUT");
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ currentPassword: "old password 123", newPassword: "a brand new password" });
    expect(screen.getByLabelText(t.newPassword)).toHaveValue("");
  });

  // #200: an empty form that stays open under "changed" asks for the passwords again
  it("after a change the form closes, the line stands outside it and the row has the focus; a refusal leaves it open", async () => {
    let answer = () => problem(401, "INVALID_CREDENTIALS");
    stubApi({ ...signedIn, "PUT /api/auth/password": () => answer() });
    render(<AccountCard />);
    const row = (await screen.findByLabelText(t.current)).closest("details")!;
    const status = screen.getByRole("status"); // there before its text, so it is read out
    row.open = true;
    fillPasswords("wrong password!", "a brand new password", "a brand new password");
    expect(row).toContainElement(await screen.findByRole("alert"));
    expect(row.open).toBe(true);
    answer = () => new Response(null, { status: 204 });
    fillPasswords("old password 123", "a brand new password", "a brand new password");
    const done = await screen.findByText(t.changed);
    expect(row.open).toBe(false);
    expect(row).not.toContainElement(done);
    expect(status).toContainElement(done);
    expect(row.querySelector("summary")).toHaveFocus();
  });

  it("a password change that ends while the log-out question is open leaves the focus in the question", async () => {
    let finish!: (r: Response) => void;
    stubApi({ ...signedIn, "PUT /api/auth/password": () => new Promise<Response>((r) => (finish = r)) });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fireEvent.click(screen.getByRole("button", { name: t.logoutAll }));
    fillPasswords("old password 123", "a brand new password", "a brand new password");
    const cancel = within(screen.getByRole("group", { name: t.logoutAll })).getByRole("button", { name: "Cancel" });
    await waitFor(() => expect(cancel).toBeDisabled());
    const other = screen.getByRole("link", { name: account.delete.title });
    other.focus();
    finish(new Response(null, { status: 204 }));
    await screen.findByText(t.changed);
    expect(other).toHaveFocus();
  });

  it("'Log out everywhere' asks first: nothing is sent, Cancel has the focus and closes the question", async () => {
    const fetchMock = stubApi({ ...signedIn, "POST /api/auth/logout-all": () => new Response(null, { status: 204 }) });
    render(<AccountCard />);
    const row = await screen.findByRole("button", { name: t.logoutAll });
    fireEvent.click(row);
    const ask = screen.getByRole("group", { name: t.logoutAll });
    expect(ask).toHaveTextContent(t.logoutAllNote);
    expect(screen.getAllByText(t.logoutAllNote)).toHaveLength(1);
    const cancel = within(ask).getByRole("button", { name: "Cancel" });
    expect(cancel).toHaveFocus();
    fireEvent.click(cancel);
    expect(screen.queryByRole("group", { name: t.logoutAll })).toBeNull();
    expect(row).toHaveFocus();
    expect(fetchMock.mock.calls.some(([url]) => url === "/api/auth/logout-all")).toBe(false);
  });

  it("'Log out everywhere' that fails keeps the question open and says so", async () => {
    stubApi({ ...signedIn, "POST /api/auth/logout-all": () => Promise.reject(new TypeError("down")) });
    render(<AccountCard />);
    fireEvent.click(await screen.findByRole("button", { name: t.logoutAll }));
    fireEvent.click(within(screen.getByRole("group", { name: t.logoutAll })).getByRole("button", { name: t.logoutAll }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t.logoutFailed);
    expect(screen.getByRole("group", { name: t.logoutAll })).toBeInTheDocument();
    expect(navTo).not.toHaveBeenCalled();
  });

  it("refuses a mismatch without calling the backend", async () => {
    const fetchMock = stubApi(signedIn);
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fillPasswords("old password 123", "a brand new password", "another new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(t.mismatch);
    expect(passwordPuts(fetchMock)).toBe(0); // the rows of ADR 0049 section 3.6 read their own state; no password change is sent
  });

  it("refuses a password under 12 characters, and shows the backend's PASSWORD_TOO_SHORT too", async () => {
    stubApi({ ...signedIn, "PUT /api/auth/password": () => problem(400, "PASSWORD_TOO_SHORT") });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fillPasswords("old password 123", "short", "short");
    expect(await screen.findByRole("alert")).toHaveTextContent(t.tooShort(12));
    fillPasswords("old password 123", "twelve chars!", "twelve chars!");
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent(t.tooShort(12)));
  });

  it("refuses a new password over 72 bytes before calling the backend, and shows the backend's PASSWORD_TOO_LONG too", async () => {
    const fetchMock = stubApi({ ...signedIn, "PUT /api/auth/password": () => problem(400, "PASSWORD_TOO_LONG") });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    const accented = "é".repeat(37); // 37 characters, but 74 UTF-8 bytes (ADR 0018 R4)
    fillPasswords("old password 123", accented, accented);
    expect(await screen.findByRole("alert")).toHaveTextContent(t.tooLong);
    expect(passwordPuts(fetchMock)).toBe(0); // nothing is sent for a password of 74 bytes
    fillPasswords("old password 123", "a".repeat(72), "a".repeat(72));
    await waitFor(() => expect(passwordPuts(fetchMock)).toBe(1));
    expect(await screen.findByRole("alert")).toHaveTextContent(t.tooLong);
  });

  it("shows the wait in minutes when wrong current passwords are throttled (429, ADR 0018 R8)", async () => {
    stubApi({ ...signedIn, "PUT /api/auth/password": () => problem(429, "TOO_MANY_ATTEMPTS", { "retry-after": "540" }) });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fillPasswords("wrong password!", "a brand new password", "a brand new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(t.tooMany(9));
  });

  it("does not invent a wait when a throttled password change has no Retry-After", async () => {
    stubApi({ ...signedIn, "PUT /api/auth/password": () => problem(429, "TOO_MANY_ATTEMPTS") });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fillPasswords("wrong password!", "a brand new password", "a brand new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(t.tooManyNoTime);
  });

  it("says the current password is wrong on 401 INVALID_CREDENTIALS, without leaving the page", async () => {
    stubApi({ ...signedIn, "PUT /api/auth/password": () => problem(401, "INVALID_CREDENTIALS") });
    render(<AccountCard />);
    await screen.findByLabelText(t.current);
    fillPasswords("wrong password!", "a brand new password", "a brand new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(t.wrongCurrent);
    expect(navTo).not.toHaveBeenCalled();
  });

  it.each([
    [t.logout, "/api/auth/logout"],
    [t.logoutAll, "/api/auth/logout-all"],
  ])("%s calls %s and goes to /login", async (label, path) => {
    const fetchMock = stubApi({ ...signedIn, [`POST ${path}`]: () => new Response(null, { status: 204 }) });
    render(<AccountCard />);
    await leaveWith(label);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/login"));
    expect(fetchMock.mock.calls.some(([url, init]) => url === path && init?.method === "POST")).toBe(true);
  });

  it.each([
    [t.logout, "/api/auth/logout"],
    [t.logoutAll, "/api/auth/logout-all"],
  ])("%s removes the kept food text from this device (ADR 0022 F26.4)", async (label, path) => {
    window.localStorage.setItem("gc.food.draft", "{}");
    stubApi({ ...signedIn, [`POST ${path}`]: () => new Response(null, { status: 204 }) });
    render(<AccountCard />);
    await leaveWith(label);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/login"));
    expect(window.localStorage.getItem("gc.food.draft")).toBeNull();
  });

  it("stays and says so when logging out fails", async () => {
    stubApi({ ...signedIn, "POST /api/auth/logout": () => Promise.reject(new TypeError("down")) });
    render(<AccountCard />);
    fireEvent.click(await screen.findByRole("button", { name: t.logout }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t.logoutFailed);
    expect(navTo).not.toHaveBeenCalled();
  });
});
