import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthGate } from "@/components/auth/AuthGate";
import { LoginForm } from "@/components/auth/LoginForm";
import { PasswordForm } from "@/components/auth/PasswordForm";
import { AppShell } from "@/components/ui/AppShell";
import { UsersCard } from "@/components/settings/UsersCard";
import { removeKey } from "@/lib/api";
import { getSession } from "@/lib/auth";
import { nav } from "@/lib/authRedirect";
import { dictionaries } from "@/lib/i18n";
import type { AdminUser } from "@/lib/admin";

const route = vi.hoisted(() => ({ pathname: "/", search: "" }));
vi.mock("next/navigation", () => ({
  usePathname: () => route.pathname,
  useSearchParams: () => new URLSearchParams(route.search),
}));

const en = dictionaries.en;
const user = (over: Partial<AdminUser> = {}): AdminUser => ({
  id: 1,
  username: "owner",
  role: "ADMIN",
  createdAt: "2026-01-02T10:00:00Z",
  disabled: false,
  hasGarminKey: true,
  lastSyncAt: "2026-11-24T06:00:00Z",
  mustChangePassword: false,
  secondFactor: false,
  ...over,
});
const OWNER = user();
const SAM = user({ id: 2, username: "sam", role: "USER", hasGarminKey: false, lastSyncAt: null, mustChangePassword: true });

type Handler = (init?: RequestInit) => Response | Promise<Response>;
const problem = (status: number, code: string) =>
  new Response(JSON.stringify({ type: "about:blank", status, code }), { status, headers: { "content-type": "application/problem+json" } });
const session = (username = "owner", mustChangePassword?: boolean, role = "ADMIN") => () =>
  Response.json({ authEnabled: true, authenticated: true, user: { username, role, ...(mustChangePassword === undefined ? {} : { mustChangePassword }) } });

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
const bodyOf = (fn: ReturnType<typeof stubApi>, key: string) => {
  const call = fn.mock.calls.find(([url, init]) => `${init?.method ?? "GET"} ${url}` === key);
  return JSON.parse(String(call?.[1]?.body));
};

let navTo: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  route.pathname = "/";
  route.search = "";
  navTo = vi.spyOn(nav, "to").mockImplementation(() => {});
  window.history.replaceState(null, "", "/");
});
afterEach(() => vi.restoreAllMocks());

const list = (users: AdminUser[] = [OWNER, SAM]) => ({ "GET /api/admin/users": () => Response.json(users), "GET /api/auth/session": session() });
const rowOf = (name: string) => screen.getByRole("rowheader", { name: new RegExp(name) }).closest("tr") as HTMLElement;

describe("UsersCard states", () => {
  it("draws nothing while loading (no lone Loading line), then the table with every column and badge", async () => {
    stubApi(list());
    const { container } = render(<UsersCard />);
    expect(container).toBeEmptyDOMElement();
    expect(screen.queryByText(en.settings.loading)).toBeNull();
    await screen.findByRole("table");
    for (const h of [en.admin.users.col.username, en.admin.users.col.role, en.admin.users.col.status, en.admin.users.col.garmin, en.admin.users.col.lastSync, en.admin.users.col.created])
      expect(screen.getByRole("columnheader", { name: h })).toBeInTheDocument();
    const sam = rowOf("sam");
    expect(within(sam).getByText(en.admin.users.role.USER)).toBeInTheDocument();
    expect(within(sam).getByText(en.admin.users.status.active)).toBeInTheDocument();
    expect(within(sam).getByText(en.admin.users.garmin.none)).toBeInTheDocument();
    expect(within(sam).getByText(en.admin.users.lastSyncNever)).toBeInTheDocument();
    expect(within(sam).getByText(en.admin.users.mustChangeBadge)).toBeInTheDocument();
    const owner = rowOf("owner");
    expect(within(owner).getByText(en.admin.users.garmin.linked)).toBeInTheDocument();
    expect(within(owner).queryByText(en.admin.users.mustChangeBadge)).toBeNull();
  });

  it("a disabled user reads Disabled and offers Enable", async () => {
    stubApi(list([OWNER, user({ id: 3, username: "kim", disabled: true })]));
    render(<UsersCard />);
    await screen.findByRole("table");
    const kim = rowOf("kim");
    expect(within(kim).getByText(en.admin.users.status.disabled)).toBeInTheDocument();
    expect(within(kim).getByRole("button", { name: en.admin.users.enable })).toBeInTheDocument();
  });

  it("empty list says so", async () => {
    stubApi(list([]));
    render(<UsersCard />);
    expect(await screen.findByText(en.admin.users.extra.empty)).toBeInTheDocument();
  });

  it("a non-admin session draws nothing and never asks for the list", async () => {
    const fn = stubApi({ "GET /api/auth/session": session("sam", false, "USER") });
    const { container } = render(<UsersCard />);
    await waitFor(() => expect(fn).toHaveBeenCalledWith("/api/auth/session", expect.anything()));
    expect(container).toBeEmptyDOMElement();
    expect(fn.mock.calls.some(([u]) => String(u) === "/api/admin/users")).toBe(false);
  });

  it("a 404 (auth off or older backend) hides the section", async () => {
    stubApi({ "GET /api/admin/users": () => problem(404, "AUTH_DISABLED"), "GET /api/auth/session": session() });
    const { container } = render(<UsersCard />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    await waitFor(() => expect(container).toBeEmptyDOMElement());
  });

  it("a 403 ADMIN_REQUIRED hides the section", async () => {
    stubApi({ "GET /api/admin/users": () => problem(403, "ADMIN_REQUIRED"), "GET /api/auth/session": session("sam") });
    const { container } = render(<UsersCard />);
    await waitFor(() => expect(container).toBeEmptyDOMElement());
  });

  it("a server error shows a plain sentence with Retry, and Retry loads the list", async () => {
    let calls = 0;
    stubApi({
      "GET /api/admin/users": () => (++calls === 1 ? problem(500, "X") : Response.json([OWNER])),
      "GET /api/auth/session": session(),
    });
    render(<UsersCard />);
    expect(await screen.findByRole("alert")).toHaveTextContent(en.settings.somethingWrong);
    fireEvent.click(screen.getByRole("button", { name: en.settings.retry }));
    await screen.findByRole("table");
  });

  it("an unreachable backend says so", async () => {
    stubApi({ "GET /api/admin/users": () => { throw new TypeError("fail"); }, "GET /api/auth/session": session() });
    render(<UsersCard />);
    expect(await screen.findByRole("alert")).toHaveTextContent(en.day.errors.unreachable);
  });
});

describe("UsersCard add user", () => {
  it("creates the user, appends the row and shows the done text with the name", async () => {
    const fn = stubApi({ ...list([OWNER]), "POST /api/admin/users": () => Response.json(SAM, { status: 201 }) });
    render(<UsersCard />);
    await screen.findByRole("table");
    // closed at rest: the form is hidden until the "Add user" row is clicked
    expect(document.getElementById("usr-add-form")).toHaveAttribute("hidden");
    expect(screen.queryByRole("button", { name: en.admin.users.add.submit })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.add.title }));
    expect(document.getElementById("usr-add-form")).not.toHaveAttribute("hidden");
    // Settings has no ink button (D6, D49; ADR 0028 item 12): the form commits with the outline capsule
    expect(screen.getByRole("button", { name: en.admin.users.add.submit })).toHaveClass("ui-btn2");
    expect(document.querySelectorAll(".ui-btn, .wk-primary")).toHaveLength(0);
    expect(screen.getByText(en.admin.users.add.usernameHint)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(en.admin.users.col.username, { selector: "#usr-username" }), { target: { value: "sam" } });
    fireEvent.change(screen.getByLabelText(en.admin.users.add.password), { target: { value: "a long initial pw" } });
    fireEvent.change(screen.getByLabelText(en.admin.users.col.role, { selector: "select" }), { target: { value: "ADMIN" } });
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.add.submit }));
    expect(await screen.findByRole("status")).toHaveTextContent(en.admin.users.add.done("sam"));
    expect(bodyOf(fn, "POST /api/admin/users")).toEqual({ username: "sam", initialPassword: "a long initial pw", role: "ADMIN" });
    expect(rowOf("sam")).toBeInTheDocument();
    expect(screen.getByLabelText(en.admin.users.add.password)).toHaveValue("");
  });

  it.each([
    [400, "INVALID_USERNAME", en.admin.err.INVALID_USERNAME],
    [409, "USERNAME_TAKEN", en.admin.err.USERNAME_TAKEN],
    [400, "INVALID_USER", en.admin.err.INVALID_USER],
    [403, "ADMIN_REQUIRED", en.admin.err.ADMIN_REQUIRED],
    [400, "PASSWORD_TOO_SHORT", en.auth.account.tooShort(12)],
    [400, "PASSWORD_TOO_LONG", en.auth.account.tooLong],
  ])("%s %s shows its words and moves focus to the message", async (status, code, words) => {
    stubApi({ ...list([OWNER]), "POST /api/admin/users": () => problem(status, code) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.add.title }));
    fireEvent.change(screen.getByLabelText(en.admin.users.col.username, { selector: "#usr-username" }), { target: { value: "sam" } });
    fireEvent.change(screen.getByLabelText(en.admin.users.add.password), { target: { value: "x" } });
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.add.submit }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(words);
    // The focus effect runs after the commit findByRole sees: wait for it (still asserts focus).
    await waitFor(() => expect(alert).toHaveFocus());
    expect(screen.queryByRole("rowheader", { name: /sam/ })).toBeNull();
  });
});

describe("UsersCard row actions", () => {
  it("disable asks first with the confirm text, then calls PUT disabled and reads Disabled", async () => {
    const fn = stubApi({ ...list(), "PUT /api/admin/users/2/disabled": () => new Response(null, { status: 204 }) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.disable }));
    expect(screen.getByText(en.admin.users.disableConfirm("sam"))).toBeInTheDocument();
    expect(fn.mock.calls.some(([u]) => String(u).includes("/disabled"))).toBe(false);
    const group = screen.getByRole("group");
    fireEvent.click(within(group).getByRole("button", { name: en.admin.users.disable }));
    await waitFor(() => expect(within(rowOf("sam")).getByText(en.admin.users.status.disabled)).toBeInTheDocument());
    expect(bodyOf(fn, "PUT /api/admin/users/2/disabled")).toEqual({ disabled: true });
    expect(within(rowOf("sam")).getByRole("button", { name: en.admin.users.enable })).toBeInTheDocument();
  });

  it("enable goes straight through with disabled=false", async () => {
    const fn = stubApi({ ...list([OWNER, user({ id: 3, username: "kim", disabled: true })]), "PUT /api/admin/users/3/disabled": () => new Response(null, { status: 204 }) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("kim")).getByRole("button", { name: en.admin.users.enable }));
    await waitFor(() => expect(within(rowOf("kim")).getByText(en.admin.users.status.active)).toBeInTheDocument());
    expect(bodyOf(fn, "PUT /api/admin/users/3/disabled")).toEqual({ disabled: false });
  });

  it("cancel closes the confirm without a call", async () => {
    const fn = stubApi(list());
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.delete }));
    expect(screen.getByText(en.admin.users.deleteConfirm("sam"))).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.extra.cancel }));
    expect(screen.queryByText(en.admin.users.deleteConfirm("sam"))).toBeNull();
    expect(fn.mock.calls.filter(([, i]) => i?.method === "DELETE")).toHaveLength(0);
  });

  it("delete confirms with the destructive text, calls DELETE and removes the row", async () => {
    stubApi({ ...list(), "DELETE /api/admin/users/2": () => new Response(null, { status: 204 }) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.delete }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: en.admin.users.delete }));
    await waitFor(() => expect(screen.queryByRole("rowheader", { name: /sam/ })).toBeNull());
  });

  it.each([
    ["CANNOT_CHANGE_SELF", en.admin.err.CANNOT_CHANGE_SELF],
    ["LAST_ADMIN", en.admin.err.LAST_ADMIN],
    ["OWNER_PROTECTED", en.admin.err.OWNER_PROTECTED],
  ])("a 409 %s on delete shows its words, focuses them and keeps the row", async (code, words) => {
    stubApi({ ...list(), "DELETE /api/admin/users/2": () => problem(409, code) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.delete }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: en.admin.users.delete }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(words);
    // The focus effect runs after the commit findByRole sees: wait for it (still asserts focus).
    await waitFor(() => expect(alert).toHaveFocus());
    expect(rowOf("sam")).toBeInTheDocument();
  });

  it("a 409 OWNER_PROTECTED on disable shows the owner words", async () => {
    stubApi({ ...list(), "PUT /api/admin/users/2/disabled": () => problem(409, "OWNER_PROTECTED") });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.disable }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: en.admin.users.disable }));
    expect(await screen.findByRole("alert")).toHaveTextContent(en.admin.err.OWNER_PROTECTED);
  });

  it("404 USER_NOT_FOUND shows its words and reloads the list", async () => {
    let gets = 0;
    stubApi({
      "GET /api/admin/users": () => (++gets === 1 ? Response.json([OWNER, SAM]) : Response.json([OWNER])),
      "GET /api/auth/session": session(),
      "DELETE /api/admin/users/2": () => problem(404, "USER_NOT_FOUND"),
    });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.delete }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: en.admin.users.delete }));
    expect(await screen.findByRole("alert")).toHaveTextContent(en.admin.err.USER_NOT_FOUND);
    await waitFor(() => expect(screen.queryByRole("rowheader", { name: /sam/ })).toBeNull());
  });

  it("your own row has disabled actions and says why", async () => {
    stubApi(list());
    render(<UsersCard />);
    await screen.findByRole("table");
    const own = rowOf("owner");
    for (const name of [en.admin.users.disable, en.admin.users.resetPassword, en.admin.users.delete])
      expect(within(own).getByRole("button", { name })).toBeDisabled();
    expect(within(own).getByText(en.admin.err.CANNOT_CHANGE_SELF)).toBeInTheDocument();
    expect(within(rowOf("sam")).getByRole("button", { name: en.admin.users.delete })).toBeEnabled();
  });

  it("reset password sends the new initial password and shows the done text; the row gets the badge", async () => {
    const fn = stubApi({ ...list([OWNER, user({ id: 2, username: "sam", role: "USER" })]), "PUT /api/admin/users/2/password": () => new Response(null, { status: 204 }) });
    render(<UsersCard />);
    await screen.findByRole("table");
    expect(screen.queryByText(en.admin.users.mustChangeBadge)).toBeNull();
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.resetPassword }));
    fireEvent.change(screen.getByLabelText(en.admin.users.resetPassword, { selector: "input" }), { target: { value: "another initial pw" } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.submit }));
    expect(await screen.findByRole("status")).toHaveTextContent(en.admin.users.resetPasswordDone("sam"));
    expect(bodyOf(fn, "PUT /api/admin/users/2/password")).toEqual({ initialPassword: "another initial pw" });
    expect(screen.getByText(en.admin.users.mustChangeBadge)).toBeInTheDocument();
  });

  it("reset with a too-short password shows the existing too-short words", async () => {
    stubApi({ ...list(), "PUT /api/admin/users/2/password": () => problem(400, "PASSWORD_TOO_SHORT") });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.resetPassword }));
    fireEvent.change(screen.getByLabelText(en.admin.users.resetPassword, { selector: "input" }), { target: { value: "x" } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent(en.auth.account.tooShort(12));
  });

  it("a rejected reset password is cleared from the field", async () => {
    stubApi({ ...list(), "PUT /api/admin/users/2/password": () => problem(400, "PASSWORD_TOO_SHORT") });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: en.admin.users.resetPassword }));
    const input = screen.getByLabelText(en.admin.users.resetPassword, { selector: "input" });
    fireEvent.change(input, { target: { value: "x" } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.submit }));
    await screen.findByRole("alert");
    expect(screen.getByLabelText(en.admin.users.resetPassword, { selector: "input" })).toHaveValue("");
  });

  it("renders Dutch words in Dutch", async () => {
    const { setActiveLang } = await import("@/lib/i18n");
    setActiveLang("nl");
    stubApi(list());
    render(<UsersCard />);
    await screen.findByRole("table");
    expect(screen.getByRole("heading", { name: "Gebruikers" })).toBeInTheDocument();
  });
});

describe("PASSWORD_CHANGE_REQUIRED", () => {
  it("apiFetch on a 403 PASSWORD_CHANGE_REQUIRED goes to /password?next= with the current path", async () => {
    window.history.replaceState(null, "", "/day?date=2026-11-24");
    stubApi({ "DELETE /api/garmin/key": () => problem(403, "PASSWORD_CHANGE_REQUIRED") });
    await expect(removeKey()).rejects.toMatchObject({ status: 403 });
    expect(navTo).toHaveBeenCalledWith("/password?next=%2Fday%3Fdate%3D2026-11-24");
  });

  it("another 403 does not redirect", async () => {
    stubApi({ "DELETE /api/garmin/key": () => problem(403, "ADMIN_REQUIRED") });
    await expect(removeKey()).rejects.toMatchObject({ status: 403 });
    expect(navTo).not.toHaveBeenCalled();
  });

  it("does not redirect from /password itself (no loop)", async () => {
    window.history.replaceState(null, "", "/password?next=%2F");
    stubApi({ "DELETE /api/garmin/key": () => problem(403, "PASSWORD_CHANGE_REQUIRED") });
    await expect(removeKey()).rejects.toMatchObject({ status: 403 });
    expect(navTo).not.toHaveBeenCalled();
  });

  it("a session with mustChangePassword=true sends AuthGate to /password?next=", async () => {
    window.history.replaceState(null, "", "/settings");
    stubApi({ "GET /api/auth/session": session("sam", true) });
    render(<AuthGate />);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/password?next=%2Fsettings"));
  });

  it("a session without the field is read as false: no redirect", async () => {
    stubApi({ "GET /api/auth/session": session("sam") });
    expect((await getSession()).user?.mustChangePassword).toBe(false);
    render(<AuthGate />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    expect(navTo).not.toHaveBeenCalled();
  });

  it("login with an initial password goes to /password?next=", async () => {
    route.search = "next=%2Fday";
    stubApi({ "GET /api/auth/session": () => Response.json({ authEnabled: true, authenticated: false, user: null }) });
    render(<LoginForm />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    stubApi({
      "GET /api/auth/session": session("sam", true),
      "POST /api/auth/login": () => new Response(null, { status: 204 }),
    });
    fireEvent.change(screen.getByLabelText(en.auth.login.username), { target: { value: "sam" } });
    fireEvent.change(screen.getByLabelText(en.auth.login.password), { target: { value: "pw" } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.login.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/password?next=%2Fday"));
  });

  it("login without the flag goes straight to next", async () => {
    route.search = "next=%2Fday";
    stubApi({ "GET /api/auth/session": () => Response.json({ authEnabled: true, authenticated: false, user: null }) });
    render(<LoginForm />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    stubApi({
      "GET /api/auth/session": () => Response.json({ authEnabled: true, authenticated: true, user: { username: "sam", role: "USER" } }),
      "POST /api/auth/login": () => new Response(null, { status: 204 }),
    });
    fireEvent.change(screen.getByLabelText(en.auth.login.username), { target: { value: "sam" } });
    fireEvent.change(screen.getByLabelText(en.auth.login.password), { target: { value: "pw" } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.login.submit }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/day"));
    expect(navTo).not.toHaveBeenCalledWith(expect.stringContaining("/password"));
  });

  it("an already logged-in session with mustChangePassword on the login page goes to /password?next=", async () => {
    route.search = "next=%2Fday";
    stubApi({ "GET /api/auth/session": session("sam", true) });
    render(<LoginForm />);
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/password?next=%2Fday"));
  });

  it("the app shell is not drawn around /password", () => {
    route.pathname = "/password";
    render(<AppShell><p>x</p></AppShell>);
    expect(screen.queryByRole("navigation")).toBeNull();
  });
});

describe("PasswordForm", () => {
  const pwSession = { "GET /api/auth/session": session("sam", true, "USER") };
  const fill = (cur: string, a: string, b: string) => {
    fireEvent.change(screen.getByLabelText(en.admin.password.current), { target: { value: cur } });
    fireEvent.change(screen.getByLabelText(en.admin.password.new), { target: { value: a } });
    fireEvent.change(screen.getByLabelText(en.admin.password.repeat), { target: { value: b } });
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.submit }));
  };

  it("shows title and intro, changes the password and goes to next", async () => {
    route.search = "next=%2Fday%3Fdate%3D2026-11-24";
    const fn = stubApi({ ...pwSession, "PUT /api/auth/password": () => new Response(null, { status: 204 }) });
    render(<PasswordForm />);
    expect(screen.getByRole("heading", { name: en.admin.password.title })).toBeInTheDocument();
    expect(screen.getByText(en.admin.password.intro)).toBeInTheDocument();
    fill("initial password 1", "my own new password", "my own new password");
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/day?date=2026-11-24"));
    expect(bodyOf(fn, "PUT /api/auth/password")).toEqual({ currentPassword: "initial password 1", newPassword: "my own new password" });
  });

  it.each(["https://evil.example", "//evil.example", "/\\evil.example", "day", ""])("an unsafe next (%j) falls back to /", async (next) => {
    route.search = `next=${encodeURIComponent(next)}`;
    stubApi({ ...pwSession, "PUT /api/auth/password": () => new Response(null, { status: 204 }) });
    render(<PasswordForm />);
    fill("initial password 1", "my own new password", "my own new password");
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/"));
  });

  it("a mismatch shows the mismatch words, focused, with no request", async () => {
    const fn = stubApi(pwSession);
    render(<PasswordForm />);
    await waitFor(() => expect(fn).toHaveBeenCalled());
    fn.mockClear();
    fill("initial password 1", "my own new password", "something else here");
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(en.admin.password.mismatch);
    // The focus effect runs after the commit findByRole sees: wait for it (still asserts focus).
    await waitFor(() => expect(alert).toHaveFocus());
    expect(screen.getByLabelText(en.admin.password.repeat)).toHaveAttribute("aria-invalid", "true");
    expect(fn).not.toHaveBeenCalled();
  });

  it("PASSWORD_UNCHANGED shows its words and stays on the page", async () => {
    stubApi({ ...pwSession, "PUT /api/auth/password": () => problem(400, "PASSWORD_UNCHANGED") });
    render(<PasswordForm />);
    fill("initial password 1", "initial password 1", "initial password 1");
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(en.admin.err.PASSWORD_UNCHANGED);
    // The focus effect runs after the commit findByRole sees: wait for it (still asserts focus).
    await waitFor(() => expect(alert).toHaveFocus());
    expect(navTo).not.toHaveBeenCalled();
    expect(screen.getByLabelText(en.admin.password.current)).toHaveValue("initial password 1");
    expect(screen.getByLabelText(en.admin.password.new)).toHaveValue("");
    expect(screen.getByLabelText(en.admin.password.repeat)).toHaveValue("");
    expect(screen.getByLabelText(en.admin.password.new)).toHaveAttribute("aria-invalid", "true");
  });

  it("a wrong initial password shows the wrong-initial words and clears only that field", async () => {
    stubApi({ ...pwSession, "PUT /api/auth/password": () => problem(401, "INVALID_CREDENTIALS") });
    render(<PasswordForm />);
    fill("nope nope nope!", "my own new password", "my own new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(en.admin.password.wrongInitial);
    expect(screen.getByLabelText(en.admin.password.current)).toHaveValue("");
    expect(screen.getByLabelText(en.admin.password.current)).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByLabelText(en.admin.password.new)).toHaveValue("my own new password");
  });

  it("a short new password shows the existing too-short words", async () => {
    stubApi({});
    render(<PasswordForm />);
    fill("initial password 1", "short", "short");
    expect(await screen.findByRole("alert")).toHaveTextContent(en.auth.account.tooShort(12));
  });

  it("an unreachable backend shows the unreachable words", async () => {
    stubApi({ ...pwSession, "PUT /api/auth/password": () => { throw new TypeError("down"); } });
    render(<PasswordForm />);
    fill("initial password 1", "my own new password", "my own new password");
    expect(await screen.findByRole("alert")).toHaveTextContent(en.auth.account.unreachable);
  });

  it("has a hidden username field for password managers", async () => {
    stubApi(pwSession);
    const { container } = render(<PasswordForm />);
    await waitFor(() => expect(container.querySelector('input[autocomplete="username"]')).toHaveValue("sam"));
    const field = container.querySelector('input[autocomplete="username"]');
    expect(field).toHaveAttribute("readonly");
    expect(field).toHaveAttribute("hidden");
  });

  it("the log-out row ends the session and goes to /login", async () => {
    const fn = stubApi({ ...pwSession, "POST /api/auth/logout": () => new Response(null, { status: 204 }) });
    render(<PasswordForm />);
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.logout }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/login"));
    expect(fn).toHaveBeenCalledWith("/api/auth/logout", expect.objectContaining({ method: "POST" }));
  });

  it("the log-out row removes the kept food text from this device (ADR 0022 F26.4)", async () => {
    window.localStorage.setItem("gc.food.draft", "{}");
    stubApi({ ...pwSession, "POST /api/auth/logout": () => new Response(null, { status: 204 }) });
    render(<PasswordForm />);
    fireEvent.click(screen.getByRole("button", { name: en.auth.account.logout }));
    await waitFor(() => expect(navTo).toHaveBeenCalledWith("/login"));
    expect(window.localStorage.getItem("gc.food.draft")).toBeNull();
  });

  it("renders Dutch", async () => {
    const { setActiveLang } = await import("@/lib/i18n");
    setActiveLang("nl");
    render(<PasswordForm />);
    expect(screen.getByRole("heading", { name: dictionaries.nl.admin.password.title })).toBeInTheDocument();
  });
});
