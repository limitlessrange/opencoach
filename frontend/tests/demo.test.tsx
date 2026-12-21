// ADR 0044 section 5.1 D3, D11, D12 and section 5.2 (words): the login page of the public demo server ("Probeer de demo" with
// the account the session answer announces) and the one refusal sentence for every flow the demo refuses (403 DEMO_READ_ONLY).
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { LoginForm } from "@/components/auth/LoginForm";
import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import { TestButton } from "@/components/notify/TestButton";
import { userErrorText } from "@/components/settings/UsersCard";
import { ApiError, saveKey, sendFeedback } from "@/lib/api";
import { nav } from "@/lib/authRedirect";
import { dictionaries, type Lang } from "@/lib/i18n";
import { functionsAllOn } from "./functions/fixtures";
import { json, problem, serve } from "./week/fixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/login", useSearchParams: () => new URLSearchParams("") }));

const demoWords = (lang: Lang) => dictionaries[lang].auth.demo;
const t = dictionaries.en.auth.login;
const readOnly = dictionaries.en.auth.demo.readOnly;

// --- ADR 0044 section 5.2: the table is the source; FAILS (never skips) when the heading or the rows are missing ---
function adrRows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0044-beta-and-launch.md"), "utf8");
  const from = text.indexOf("#### 5.2 Words");
  expect(from, "ADR 0044 section 5.2 heading").toBeGreaterThanOrEqual(0);
  const next = text.indexOf("\n####", from + 5);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from, next === -1 ? undefined : next).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: c[1], en: c[2] };
  }
  return out;
}

describe("ADR 0044 section 5.2 words (web)", () => {
  const table = adrRows();
  const keys = { "demo.try": "try", "demo.note": "note", "demo.readOnly": "readOnly", "demo.unreachable": "unreachable" } as const;
  it("the table has the four web rows", () => {
    for (const key of Object.keys(keys)) expect(table[key], key).toBeDefined();
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: demo.try, demo.note, demo.readOnly and demo.unreachable are in the auth dictionary, verbatim`, () => {
      const words: Record<string, string> = demoWords(lang);
      for (const [key, prop] of Object.entries(keys)) expect(words[prop], `${lang} ${key}`).toBe(table[key][lang]);
      expect(Object.keys(demoWords(lang)).sort()).toEqual(["note", "readOnly", "try", "unreachable"]);
    });
  }
});

// --- the login page ---
let navTo: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  navTo = vi.spyOn(nav, "to").mockImplementation(() => {});
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const session = (demo?: unknown) => json({ authEnabled: true, authenticated: false, user: null, ...(demo === undefined ? {} : { demo }) });
const DEMO = { username: "demo", password: "shared demo password" };
/** The demo session answer, and a login that stays in flight until the test says so (`serve` routes cannot be async). */
const pendingLogin = (login: () => Promise<Response>) => {
  const fn = vi.fn<(path: string, init?: RequestInit) => Promise<Response>>(async (path) => (path === "/api/auth/session" ? session(DEMO) : login()));
  vi.stubGlobal("fetch", fn);
  return fn;
};
const loginPosts = (fn: ReturnType<typeof pendingLogin>) => fn.mock.calls.filter(([path]) => path === "/api/auth/login");

describe("login page on the demo server (D11)", () => {
  it("shows the note above the form fields and the button under the submit button", async () => {
    serve({ "GET /api/auth/session": session(DEMO) });
    render(<LoginForm />);
    expect(await screen.findByText(dictionaries.en.auth.demo.note)).toBeInTheDocument();
    const form = document.querySelector("form.auth-card") as HTMLFormElement;
    const kids = [...form.children].map((c) => `${c.tagName.toLowerCase()}.${c.className}`);
    expect(kids).toEqual(["h1.", "p.auth-intro", "p.auth-demo-note", "div.auth-field", "div.auth-field", "button.ui-btn", "button.ui-btn2"]);
    expect(screen.getByRole("button", { name: dictionaries.en.auth.demo.try })).toHaveAttribute("type", "button");
    expect(document.body.textContent).not.toContain(DEMO.password); // never rendered
  });

  it("a tap logs in with the announced account, once, and goes on", async () => {
    const fetchMock = serve({ "GET /api/auth/session": session(DEMO), "POST /api/auth/login": new Response(null, { status: 204 }) });
    render(<LoginForm />);
    const button = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    fireEvent.click(button);
    fireEvent.click(button); // a double tap
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    const posts = fetchMock.mock.calls.filter(([path, init]) => path === "/api/auth/login" && init?.method === "POST");
    expect(posts).toHaveLength(1);
    expect(JSON.parse(String(posts[0][1]?.body))).toEqual({ username: "demo", password: "shared demo password", client: "WEB" });
  });

  it("the demo button describes itself with the note", async () => {
    serve({ "GET /api/auth/session": session(DEMO) });
    render(<LoginForm />);
    const button = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    expect(button).toHaveAttribute("aria-describedby", "auth-demo-note");
    expect(document.getElementById("auth-demo-note")).toHaveTextContent(dictionaries.en.auth.demo.note);
  });

  it("busy belongs to the demo button: it says Logging in, keeps the focus, is aria-disabled; the Primary keeps its label", async () => {
    let finish: (r: Response) => void = () => {};
    pendingLogin(() => new Promise<Response>((r) => (finish = r)));
    render(<LoginForm />);
    const demo = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    demo.focus();
    fireEvent.click(demo);
    const busy = await screen.findByRole("button", { name: t.submitting });
    expect(busy).toBe(demo);
    expect(busy).toHaveAttribute("aria-disabled", "true");
    expect(busy).not.toBeDisabled();
    expect(document.activeElement).toBe(demo);
    const primary = screen.getByRole("button", { name: t.submit });
    expect(primary).toHaveAttribute("aria-disabled", "true");
    expect(primary).not.toBeDisabled();
    finish(problem(401, "INVALID_CREDENTIALS"));
    await screen.findByRole("alert");
    expect(document.activeElement).toBe(demo);
  });

  it("busy belongs to the Primary when the form was sent: the demo button keeps its label", async () => {
    pendingLogin(() => new Promise<Response>(() => {}));
    render(<LoginForm />);
    const primary = await screen.findByRole("button", { name: t.submit });
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "correct horse battery" } });
    primary.focus();
    fireEvent.click(primary);
    expect(await screen.findByRole("button", { name: t.submitting })).toBe(primary);
    expect(primary).not.toBeDisabled();
    expect(document.activeElement).toBe(primary);
    expect(screen.getByRole("button", { name: dictionaries.en.auth.demo.try })).toHaveAttribute("aria-disabled", "true");
  });

  it.each([
    ["a 401", () => problem(401, "INVALID_CREDENTIALS")],
    ["a 429", () => problem(429, "TOO_MANY_ATTEMPTS")],
    ["a network error", () => new Error("offline")],
  ])("%s on the demo login shows demo.unreachable under the demo button, never a login error, and leaves what the person typed", async (_name, answer) => {
    serve({ "GET /api/auth/session": session(DEMO), "POST /api/auth/login": answer() });
    render(<LoginForm />);
    const typed = await screen.findByLabelText(t.password);
    fireEvent.change(typed, { target: { value: "my own password" } });
    const demo = screen.getByRole("button", { name: dictionaries.en.auth.demo.try });
    fireEvent.click(demo);
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(dictionaries.en.auth.demo.unreachable);
    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(document.body.textContent).not.toContain(t.invalidCredentials);
    expect(document.body.textContent).not.toContain(t.somethingWrong);
    expect(demo.nextElementSibling).toBe(alert);
    expect(typed).toHaveValue("my own password");
    expect(screen.getByRole("button", { name: dictionaries.en.auth.demo.try })).not.toHaveAttribute("aria-disabled");
    expect(navTo).not.toHaveBeenCalled();
  });

  it("a typed-login error above the Primary stays exactly as it was while and after a demo attempt fails", async () => {
    let n = 0;
    let release: (r: Response) => void = () => {};
    pendingLogin(() => (++n === 1 ? Promise.resolve(problem(401, "INVALID_CREDENTIALS")) : new Promise<Response>((r) => (release = r))));
    render(<LoginForm />);
    const primary = await screen.findByRole("button", { name: t.submit });
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "wrong password 1" } });
    fireEvent.click(primary);
    const typedError = await screen.findByText(t.invalidCredentials);
    fireEvent.click(screen.getByRole("button", { name: dictionaries.en.auth.demo.try }));
    // while the demo login is in flight the line above is untouched ...
    expect(await screen.findByRole("button", { name: t.submitting })).toBeInTheDocument();
    expect(screen.getByText(t.invalidCredentials)).toBe(typedError);
    expect(screen.queryByText(dictionaries.en.auth.demo.unreachable)).toBeNull();
    // ... and after it failed, too
    release(problem(429, "TOO_MANY_ATTEMPTS"));
    expect(await screen.findByText(dictionaries.en.auth.demo.unreachable)).toBeInTheDocument();
    expect(screen.getByText(t.invalidCredentials)).toBe(typedError);
  });

  it.each([
    ["Inloggen", async () => fireEvent.click(await screen.findByRole("button", { name: t.submit }))],
    ["a second demo tap", async () => fireEvent.click(await screen.findByRole("button", { name: dictionaries.en.auth.demo.try }))],
  ])("%s after a failed demo clears demo.unreachable while its request is in flight", async (_name, next) => {
    let n = 0;
    pendingLogin(() => (++n === 1 ? Promise.resolve(problem(401, "INVALID_CREDENTIALS")) : new Promise<Response>(() => {})));
    render(<LoginForm />);
    const demo = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "correct horse battery" } });
    fireEvent.click(demo);
    expect(await screen.findByText(dictionaries.en.auth.demo.unreachable)).toBeInTheDocument();
    await next();
    await waitFor(() => expect(n).toBe(2)); // the second request is in flight
    expect(screen.queryByText(dictionaries.en.auth.demo.unreachable)).toBeNull();
  });

  it("Inloggen, then the demo in the same tick: one POST with the typed credentials, no demo login", async () => {
    const fetchMock = pendingLogin(() => new Promise<Response>(() => {}));
    render(<LoginForm />);
    const demo = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "correct horse battery" } });
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    fireEvent.click(demo);
    const posts = loginPosts(fetchMock);
    expect(posts).toHaveLength(1);
    expect(JSON.parse(String(posts[0][1]?.body))).toEqual({ username: "alex", password: "correct horse battery", client: "WEB" });
  });

  it("the demo, then Inloggen in the same tick: one POST with the demo account, none with the typed credentials", async () => {
    const fetchMock = pendingLogin(() => new Promise<Response>(() => {}));
    render(<LoginForm />);
    const demo = await screen.findByRole("button", { name: dictionaries.en.auth.demo.try });
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "correct horse battery" } });
    fireEvent.click(demo);
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    const posts = loginPosts(fetchMock);
    expect(posts).toHaveLength(1);
    expect(JSON.parse(String(posts[0][1]?.body))).toEqual({ username: "demo", password: "shared demo password", client: "WEB" });
  });

  it.each([["no block", undefined], ["a null block", null]])("%s: no note, no button, the form exactly as before", async (_name, demo) => {
    const fetchMock = serve({ "GET /api/auth/session": session(demo) });
    render(<LoginForm />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await screen.findByLabelText(t.username);
    const form = document.querySelector("form.auth-card") as HTMLFormElement;
    expect([...form.children].map((c) => `${c.tagName.toLowerCase()}.${c.className}`)).toEqual(["h1.", "p.auth-intro", "div.auth-field", "div.auth-field", "button.ui-btn"]);
    expect(screen.queryByText(dictionaries.en.auth.demo.note)).toBeNull();
    expect(screen.queryByRole("button", { name: dictionaries.en.auth.demo.try })).toBeNull();
  });
});

describe("login entry animation covers the demo parts (design review)", () => {
  const css = readFileSync(resolve(__dirname, "../components/auth/auth.css"), "utf8");
  const reduce = css.slice(css.indexOf("@media (prefers-reduced-motion: reduce)"));
  it("the demo button rises last (950 ms) and is switched off with the rest under reduce-motion", () => {
    const rise = css.slice(0, css.indexOf("animation: auth-rise 420ms"));
    expect(rise).toContain(".oc-intro .auth-card > .ui-btn2");
    expect(css).toMatch(/\.oc-intro \.auth-card > \.ui-btn2 \{ animation-delay: 950ms; \}/);
    expect(reduce.slice(0, reduce.indexOf("}"))).toContain(".oc-intro .auth-card > .ui-btn2");
  });
  it("the note rises with the intro (760 ms) and the first field after it keeps its 800 ms", () => {
    expect(css).toMatch(/\.auth-demo-note \{ animation-delay: 760ms; \}/);
    expect(css).toMatch(/\.auth-demo-note \+ \.auth-field \{ animation-delay: 800ms; \}/);
    expect(reduce.slice(0, reduce.indexOf("}"))).toContain(".oc-intro .auth-card > .auth-demo-note");
  });
  it("the demo failure line sits 8 px under the demo button; aria-disabled buttons get no hover or press cue", () => {
    expect(css).toMatch(/\.auth-card \.ui-btn2 \+ \.auth-error \{ margin-top: -8px; \}/);
    const ui = readFileSync(resolve(__dirname, "../app/ui.css"), "utf8");
    expect(ui).toContain('.ui-btn2:hover:not(:disabled):not([aria-disabled="true"])');
    expect(ui).toContain('.ui-btn:active:not(:disabled):not([aria-disabled="true"])');
    expect(ui).toContain('.ui-btn2:active:not(:disabled):not([aria-disabled="true"])');
    expect(ui).toMatch(/\.ui-btn\[aria-disabled="true"\], \.ui-btn2\[aria-disabled="true"\] \{ cursor: default; \}/);
  });
  it("the demo button sits 8 px under the Primary and the note is ink", () => {
    expect(css).toMatch(/\.auth-card \.ui-btn2 \{ margin-top: -8px; \}/);
    expect(css).toMatch(/\.auth-demo-note \{ color: var\(--ink\); font-size: var\(--fs-subhead\); \}/);
  });
});

// --- D12: the refusal in each flow's own error slot ---
describe("DEMO_READ_ONLY (D12)", () => {
  it("the password change shows the refusal in its line", async () => {
    serve({
      "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "demo", role: "ADMIN" } }),
      "PUT /api/auth/password": problem(403, "DEMO_READ_ONLY"),
    });
    render(<AccountCard />);
    const a = dictionaries.en.auth.account;
    fireEvent.change(await screen.findByLabelText(a.current), { target: { value: "old password 123" } });
    fireEvent.change(screen.getByLabelText(a.newPassword), { target: { value: "a brand new password" } });
    fireEvent.change(screen.getByLabelText(a.repeat), { target: { value: "a brand new password" } });
    fireEvent.click(screen.getByRole("button", { name: a.submit }));
    expect(await screen.findByRole("alert")).toHaveTextContent(readOnly);
  });

  it("a function switch shows the refusal, with no retry, and the switch is back where the server has it", async () => {
    serve({
      "GET /api/functions": json(functionsAllOn()),
      "GET /api/food/body": json({ body: null }),
      "PUT /api/functions/week": problem(403, "DEMO_READ_ONLY"),
    });
    render(<FunctionsSettings />);
    const o = dictionaries.en.onboarding.words;
    await userEvent.click(await screen.findByRole("switch", { name: o["fn.week"] }));
    expect(await screen.findByText(readOnly)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: o["fn.retry"] })).toBeNull();
    expect(screen.queryByText(o["fn.saveFailed"], { exact: false })).toBeNull();
    expect(screen.getByRole("switch", { name: o["fn.week"] })).toBeChecked();
  });

  it("the user admin's error line (create, disable, delete, reset password) is the refusal", () => {
    expect(userErrorText(new ApiError("x", 403, "DEMO_READ_ONLY"), dictionaries.en)).toBe(readOnly);
  });

  it("the push test button shows the refusal in its status line", async () => {
    serve({ "POST /api/notifications/devices/7/test": problem(403, "DEMO_READ_ONLY") });
    render(<TestButton deviceId={7} onGone={() => {}} />);
    await userEvent.click(screen.getByRole("button"));
    expect(await screen.findByRole("status")).toHaveTextContent(readOnly);
  });

  it("the Garmin key write carries the refusal as its message", async () => {
    serve({ "PUT /api/garmin/key": problem(403, "DEMO_READ_ONLY") });
    await expect(saveKey("a key")).rejects.toMatchObject({ message: readOnly, status: 403, code: "DEMO_READ_ONLY" });
  });

  it("the feedback send answers the refusal code", async () => {
    serve({ "POST /api/feedback": problem(403, "DEMO_READ_ONLY") });
    expect(await sendFeedback({ text: "hi", page: "/", appVersion: "1" })).toBe("DEMO_READ_ONLY");
  });
});
