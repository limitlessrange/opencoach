// ADR 0049 section 3.6, "the login's code step": every cell of the step table (state x tap Inloggen / second.back / other), the way in
// (SECOND_FACTOR_REQUIRED), the recovery field, the 5 minutes, and an old client's login byte for byte as before.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { IDLE_MS, LoginForm } from "@/components/auth/LoginForm";
import { nav } from "@/lib/authRedirect";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { stubApi, type Handler } from "../account/helpers";
import { deferred, problem, second } from "./helpers";

vi.mock("next/navigation", () => ({
  usePathname: () => "/login",
  useSearchParams: () => new URLSearchParams(""),
}));

const t = () => dictionaries.nl.auth.login;
const s = () => dictionaries.nl.second;
const LOGIN = "POST /api/auth/login";
const loggedOut: Record<string, Handler> = { "GET /api/auth/session": () => Response.json({ authEnabled: true, authenticated: false, user: null }) };
const noContent = () => new Response(null, { status: 204 });
const required = () => problem(401, "SECOND_FACTOR_REQUIRED");
const calls = (fetch: ReturnType<typeof stubApi>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST" && c[0] === "/api/auth/login");
const bodies = (fetch: ReturnType<typeof stubApi>) => calls(fetch).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const type = async (el: HTMLElement, value: string) => act(async () => void fireEvent.change(el, { target: { value } }));
const codeField = () => screen.getByLabelText(s().code) as HTMLInputElement;
const submit = () => screen.getByRole("button", { name: t().submit });

/** The first step filled in and sent; the server asks for the code. */
async function toCodeStep(routes: Record<string, Handler> = {}) {
  let first = true;
  const fetch = stubApi({ ...loggedOut, [LOGIN]: () => (first && !(first = false) ? required() : noContent()), ...routes });
  render(<LoginForm />);
  await type(screen.getByLabelText(t().username), "sam");
  await type(screen.getByLabelText(t().password), "correct horse battery");
  await tap(submit());
  await screen.findByRole("heading", { name: s().loginTitle });
  return fetch;
}
let navTo: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  setActiveLang("nl");
  navTo = vi.spyOn(nav, "to").mockImplementation(() => {});
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("the way in", () => {
  it("a login without a second step sends exactly the body it always did", async () => {
    const fetch = stubApi({ ...loggedOut, [LOGIN]: noContent });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "correct horse battery");
    await tap(submit());
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    expect(bodies(fetch)).toEqual([{ username: "sam", password: "correct horse battery", client: "WEB" }]);
  });

  it("401 SECOND_FACTOR_REQUIRED shows the code step on the same page: title, the field with the focus, one-time-code and a number keyboard", async () => {
    await toCodeStep();
    expect(codeField()).toHaveAttribute("autocomplete", "one-time-code");
    expect(codeField()).toHaveAttribute("inputmode", "numeric");
    expect(document.activeElement).toBe(codeField());
    expect(screen.queryByLabelText(t().username)).toBeNull();
    expect(screen.queryByLabelText(t().password)).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByRole("button", { name: s().useRecovery })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: s().back })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: s().back })).toHaveClass("auth-link"); // the two ways out are links; the one button is Inloggen
    expect(screen.getByRole("button", { name: s().useRecovery })).toHaveClass("auth-link");
  });

  it("the code step sends name, password and code: the digits without spaces; on success the browser goes on", async () => {
    const fetch = await toCodeStep();
    await type(codeField(), "123 456");
    await tap(submit());
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    expect(bodies(fetch)[1]).toEqual({ username: "sam", password: "correct horse battery", client: "WEB", code: "123456" });
  });
});

describe("a code typed behind the password", () => {
  it.each([
    ["SECOND_FACTOR_INVALID", 401, () => s().wrong],
    ["SECRETS_KEY_MISSING", 503, () => s().serverKey],
  ] as const)("%s says so on the first step, and the password goes", async (code, status, line) => {
    stubApi({ ...loggedOut, [LOGIN]: () => problem(status, code) });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "correct horse battery123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(line());
    expect(screen.getByLabelText(t().password)).toHaveValue("");
    expect(screen.getByLabelText(t().username)).toHaveValue("sam");
  });
});

describe("the step table: waiting for the code", () => {
  it("tap Inloggen: sends the three, and is busy while the answer is on its way", async () => {
    const hold = deferred<Response>();
    const fetch = await toCodeStep({ [LOGIN]: (() => { let n = 0; return () => (n++ === 0 ? required() : hold.promise); })() });
    await type(codeField(), "123456");
    await tap(submit());
    expect(screen.getByRole("button", { name: t().submitting })).toHaveAttribute("aria-disabled", "true");
    expect(calls(fetch)).toHaveLength(2);
    await act(async () => hold.resolve(noContent()));
  });

  it("tap second.back: name and password again, the password empty, name kept", async () => {
    await toCodeStep();
    await tap(screen.getByRole("button", { name: s().back }));
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
    expect(screen.getByLabelText(t().password)).toHaveFocus(); // the button that had it is gone (#200)
    expect((screen.getByLabelText(t().username) as HTMLInputElement).value).toBe("sam");
    expect(screen.queryByLabelText(s().code)).toBeNull();
  });

  it("an empty code says second.empty and sends nothing", async () => {
    const fetch = await toCodeStep();
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(s().empty);
    expect(calls(fetch)).toHaveLength(1); // only the first step's
    expect(document.activeElement).toBe(codeField());
  });
});

describe("the step table: busy", () => {
  async function busy() {
    const hold = deferred<Response>();
    let n = 0;
    const fetch = await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : hold.promise) });
    await type(codeField(), "123456");
    await tap(submit());
    return { fetch, hold };
  }

  it("tap Inloggen again: nothing is sent", async () => {
    const { fetch, hold } = await busy();
    await tap(screen.getByRole("button", { name: t().submitting }));
    expect(calls(fetch)).toHaveLength(2);
    await act(async () => hold.resolve(noContent()));
  });

  it("tap second.back: nothing happens, the step stays", async () => {
    const { hold } = await busy();
    await tap(screen.getByRole("button", { name: s().back }));
    expect(screen.getByLabelText(s().code)).toBeInTheDocument();
    expect(screen.queryByLabelText(t().password)).toBeNull();
    await act(async () => hold.resolve(noContent()));
  });
});

describe("the step table: SECOND_FACTOR_INVALID", () => {
  const wrong = () => problem(401, "SECOND_FACTOR_INVALID");

  it("tap Inloggen: the field is empty and focused, second.wrong; name and password stay and are sent again with the next code", async () => {
    let n = 0;
    const fetch = await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : n === 2 ? wrong() : noContent()) });
    await type(codeField(), "000000");
    act(() => submit().focus()); // a real tap leaves the focus on the button
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(s().wrong);
    expect(codeField().value).toBe("");
    expect(document.activeElement).toBe(codeField());
    await type(codeField(), "654321");
    await tap(submit());
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    expect(bodies(fetch)[2]).toEqual({ username: "sam", password: "correct horse battery", client: "WEB", code: "654321" });
  });

  it("in the recovery field the words are second.wrongRecovery", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : wrong()) });
    await tap(screen.getByRole("button", { name: s().useRecovery }));
    await type(screen.getByLabelText(s().recoveryCode), "0000-0000-0000-0000");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(s().wrongRecovery);
  });

  it("tap second.back afterwards: the first step, the password empty", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : wrong()) });
    await type(codeField(), "000000");
    await tap(submit());
    await screen.findByRole("alert");
    await tap(screen.getByRole("button", { name: s().back }));
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
  });
});

describe("the step table: INVALID_CREDENTIALS (changed meanwhile)", () => {
  it("tap Inloggen: back to the first step with today's words, the password empty", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : problem(401, "INVALID_CREDENTIALS")) });
    await type(codeField(), "123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(t().invalidCredentials);
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
    expect(screen.queryByLabelText(s().code)).toBeNull();
  });
});

describe("the step table: 429", () => {
  const limited = () => new Response(JSON.stringify({ status: 429, code: "TOO_MANY_ATTEMPTS" }), { status: 429, headers: { "content-type": "application/problem+json", "retry-after": "600" } });

  it("tap Inloggen: today's words, the step stays", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : limited()) });
    await type(codeField(), "123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(t().tooManyAttempts(10));
    expect(screen.getByLabelText(s().code)).toBeInTheDocument();
    expect(codeField().value).toBe(""); // the code is single-use, whatever the answer was
  });

  it("tap second.back afterwards works as always", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : limited()) });
    await type(codeField(), "123456");
    await tap(submit());
    await screen.findByRole("alert");
    await tap(screen.getByRole("button", { name: s().back }));
    expect(screen.getByLabelText(t().password)).toBeInTheDocument();
  });
});

describe("the step table: SECRETS_KEY_MISSING", () => {
  it("tap Inloggen: second.serverKey and the recovery field opens, with a text keyboard and the focus", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : problem(503, "SECRETS_KEY_MISSING")) });
    await type(codeField(), "123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(s().serverKey);
    const field = screen.getByLabelText(s().recoveryCode);
    expect(field).toHaveAttribute("inputmode", "text");
    expect(document.activeElement).toBe(field);
    expect(screen.queryByLabelText(s().code)).toBeNull();
  });

  it("tap second.back afterwards works as always", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : problem(503, "SECRETS_KEY_MISSING")) });
    await type(codeField(), "123456");
    await tap(submit());
    await screen.findByRole("alert");
    await tap(screen.getByRole("button", { name: s().back }));
    expect(screen.getByLabelText(t().username)).toBeInTheDocument();
  });
});

describe("the step table: no network", () => {
  const offline = () => {
    throw new TypeError("network");
  };

  it("tap Inloggen: today's words, name and password stay, the code is empty", async () => {
    let n = 0;
    const fetch = await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : n === 2 ? offline() : noContent()) });
    await type(codeField(), "123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(t().unreachable);
    expect(codeField().value).toBe("");
    await type(codeField(), "111222");
    await tap(submit());
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    expect(bodies(fetch)[2]).toMatchObject({ username: "sam", password: "correct horse battery", code: "111222" });
  });

  it("tap second.back afterwards works as always", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : offline()) });
    await type(codeField(), "123456");
    await tap(submit());
    await screen.findByRole("alert");
    await tap(screen.getByRole("button", { name: s().back }));
    expect(screen.getByLabelText(t().password)).toBeInTheDocument();
  });

  it("leaving or reloading starts from the start: a new form is the first step with nothing typed", async () => {
    const first = await toCodeStep();
    expect(first).toBeDefined();
    document.body.innerHTML = "";
    stubApi({ ...loggedOut });
    render(<LoginForm />);
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
    expect(screen.queryByLabelText(s().code)).toBeNull();
  });
});

describe("other refusals of the code step", () => {
  it("409 SECOND_FACTOR_NOT_STARTED says second.expired on the first step", async () => {
    let n = 0;
    await toCodeStep({ [LOGIN]: () => (n++ === 0 ? required() : problem(409, "SECOND_FACTOR_NOT_STARTED")) });
    await type(codeField(), "123456");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(s().expired);
    expect(screen.getByLabelText(t().password)).toBeInTheDocument();
  });

  it("a plain failure of the first step stays as it was: today's words, the password emptied", async () => {
    stubApi({ ...loggedOut, [LOGIN]: () => problem(401, "INVALID_CREDENTIALS") });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "wrong");
    await tap(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent(t().invalidCredentials);
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
  });
});

describe("the recovery field", () => {
  it("'Herstelcode gebruiken' swaps the field for 'Herstelcode' with a text keyboard; 'Code van je telefoon gebruiken' swaps it back; the typed text is dropped", async () => {
    await toCodeStep();
    await type(codeField(), "12");
    await tap(screen.getByRole("button", { name: s().useRecovery }));
    const rec = screen.getByLabelText(s().recoveryCode) as HTMLInputElement;
    expect(rec.value).toBe("");
    expect(rec).toHaveAttribute("inputmode", "text");
    expect(document.activeElement).toBe(rec);
    await tap(screen.getByRole("button", { name: s().usePhone }));
    expect(codeField()).toHaveAttribute("inputmode", "numeric");
    expect(document.activeElement).toBe(codeField());
  });

  it.each(second.recoverySpelling as { typed: string; reads: string }[])("a recovery code typed as '$typed' is sent as $reads", async ({ typed, reads }) => {
    const fetch = await toCodeStep();
    await tap(screen.getByRole("button", { name: s().useRecovery }));
    await type(screen.getByLabelText(s().recoveryCode), typed);
    await tap(submit());
    await waitFor(() => expect(navTo).toHaveBeenCalled());
    expect(bodies(fetch)[1].code).toBe(reads);
  });
});

describe("the password's five minutes", () => {
  it("after 5 minutes without a tap the password is gone: the first step, empty, with second.expired", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const fetch = stubApi({ ...loggedOut, [LOGIN]: required });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "correct horse battery");
    await tap(submit());
    expect(screen.getByRole("heading", { name: s().loginTitle })).toBeInTheDocument(); // (no waiting: the timers are fake)
    await act(async () => void vi.advanceTimersByTime(IDLE_MS - 1000));
    expect(screen.getByLabelText(s().code)).toBeInTheDocument();
    await act(async () => void vi.advanceTimersByTime(1500));
    expect(screen.getByLabelText(t().password)).toBeInTheDocument();
    expect((screen.getByLabelText(t().password) as HTMLInputElement).value).toBe("");
    expect(screen.getByRole("alert")).toHaveTextContent(s().expired);
    expect(calls(fetch)).toHaveLength(1);
  });

  it("a login that is still on its way when the five minutes pass is not cut off: the step stays, and its success leaves the page", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const held = deferred<Response>();
    let n = 0;
    stubApi({ ...loggedOut, [LOGIN]: () => (n++ === 0 ? required() : held.promise) });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "pw");
    await tap(submit());
    await type(codeField(), "123456");
    await tap(submit()); // the answer does not come
    await act(async () => void vi.advanceTimersByTime(IDLE_MS + 1000));
    expect(screen.getByRole("heading", { name: s().loginTitle })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
    await act(async () => held.resolve(noContent()));
    await act(async () => void vi.advanceTimersByTime(10));
    expect(navTo).toHaveBeenCalled();
  });

  it("a tap in the code step restarts the five minutes", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    stubApi({ ...loggedOut, [LOGIN]: required });
    render(<LoginForm />);
    await type(screen.getByLabelText(t().username), "sam");
    await type(screen.getByLabelText(t().password), "pw");
    await tap(submit());
    expect(screen.getByRole("heading", { name: s().loginTitle })).toBeInTheDocument();
    await act(async () => void vi.advanceTimersByTime(IDLE_MS - 1000));
    await type(codeField(), "1");
    await act(async () => void vi.advanceTimersByTime(IDLE_MS - 1000));
    expect(screen.getByLabelText(s().code)).toBeInTheDocument();
  });
});
