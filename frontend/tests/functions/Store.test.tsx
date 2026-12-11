// ADR 0033 E57 and E58 (O4 fix round): the shared functions store. Every functions request is numbered, only a newer answer
// applies, a write's 200 body is the view, a read has a timeout, the last known set is the gc-fn cookie (never localStorage),
// and sign-out or a change of user resets all of it.
import { act, render, screen } from "@testing-library/react";
import { hydrateRoot } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { afterEach, describe, expect, it, vi } from "vitest";
import { LoginForm } from "@/components/auth/LoginForm";
import { FunctionsSeed } from "@/components/ui/FunctionsSeed";
import { FUNCTIONS_TIMEOUT_MS, getFunctions, putFunction } from "@/lib/api";
import { login, logout, logoutAll } from "@/lib/auth";
import { parseFnCookie } from "@/lib/fnCookie";
import { forgetFunctions, refreshFunctions, resetFunctions, useFunctions } from "@/lib/functions";
import { empty, json, serve } from "../week/fixtures";
import { functionsAllOn, withOff } from "./fixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/login", useSearchParams: () => new URLSearchParams() }));

const Probe = () => {
  const { flags, status, view } = useFunctions();
  return <p data-testid="probe">{JSON.stringify({ ...flags, status, view: view !== null })}</p>;
};
const probe = () => JSON.parse(screen.getByTestId("probe").textContent ?? "null") as { week: boolean; food: boolean; weight: boolean; status: string; view: boolean };
const defer = () => {
  let resolve: (r: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => (resolve = r));
  return { promise: promise as unknown as Response, resolve };
};

afterEach(() => vi.useRealTimers());

describe("numbered requests (E58)", () => {
  it("a read sent before a write never overwrites the write's result", async () => {
    const stale = defer();
    let gets = 0;
    serve({
      "GET /api/functions": () => (gets++ === 0 ? stale.promise : json(functionsAllOn())),
      "PUT /api/functions/weight": json(withOff("weight")),
    });
    render(<Probe />);
    let read: Promise<void> = Promise.resolve();
    act(() => void (read = refreshFunctions())); // GET #1, still open
    await act(async () => void (await putFunction("weight", false))); // the write lands first
    expect(probe().weight).toBe(false);
    await act(async () => {
      stale.resolve(json(functionsAllOn())); // the old read answers with the state from before the write
      await read;
    });
    expect(probe().weight).toBe(false); // not flipped back
  });

  it("two quick taps end in the later tap's state, even when the answers arrive in reverse", async () => {
    const first = defer();
    const second = defer();
    serve({ "PUT /api/functions/food": () => first.promise as unknown as Response, "PUT /api/functions/weight": () => second.promise as unknown as Response });
    render(<Probe />);
    let p1: Promise<unknown> = Promise.resolve();
    let p2: Promise<unknown> = Promise.resolve();
    act(() => {
      p1 = putFunction("food", false);
      p2 = putFunction("weight", false);
    });
    await act(async () => {
      second.resolve(json(withOff("food", "weight"))); // the later write answers first: both off
      await p2;
    });
    await act(async () => {
      first.resolve(json(withOff("food"))); // the earlier answer is older: it must not bring weight back
      await p1;
    });
    expect(probe()).toMatchObject({ food: false, weight: false });
  });

  it("a read asked for after a write does not join a read that started before it", async () => {
    const open = defer();
    let gets = 0;
    const fetch = serve({
      "GET /api/functions": () => (gets++ === 0 ? open.promise : json(withOff("weight"))),
      "PUT /api/functions/weight": json(withOff("weight")),
    });
    render(<Probe />);
    act(() => void getFunctions().catch(() => undefined));
    await act(async () => void (await putFunction("weight", false)));
    await act(async () => void (await getFunctions()));
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(2);
    await act(async () => open.resolve(json(functionsAllOn())));
  });

  it("a read that is already open is joined (no storm of reads)", async () => {
    const fetch = serve({ "GET /api/functions": json(functionsAllOn()) });
    render(<Probe />);
    await act(async () => void (await Promise.all([refreshFunctions(), refreshFunctions(), getFunctions()])));
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });

  it("a failed write changes nothing in the store", async () => {
    serve({ "GET /api/functions": json(withOff("food")), "PUT /api/functions/weight": new Response("x", { status: 500 }) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    await act(async () => void (await putFunction("weight", false).catch(() => undefined)));
    expect(probe()).toMatchObject({ food: false, weight: true, view: true });
  });

  it("a write whose body is not the contract is a failed write", async () => {
    serve({ "GET /api/functions": json(withOff("food")), "PUT /api/functions/weight": json({ ok: true }) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    await expect(putFunction("weight", false)).rejects.toBeDefined();
    expect(probe()).toMatchObject({ food: false, weight: true });
  });
});

describe("the read has a timeout (B4)", () => {
  it("a read that never answers ends as a failed read after 10 s: everything on, the page can say so", async () => {
    vi.useFakeTimers();
    vi.stubGlobal(
      "fetch",
      (_url: string, init?: RequestInit) => new Promise<Response>((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted")))),
    );
    render(<Probe />);
    act(() => void refreshFunctions());
    expect(probe().status).toBe("loading");
    await act(async () => void (await vi.advanceTimersByTimeAsync(FUNCTIONS_TIMEOUT_MS + 1)));
    expect(probe()).toMatchObject({ status: "failed", week: true, food: true, weight: true });
  });

  it("a body that stalls after the headers is under the same 10 s", async () => {
    vi.useFakeTimers();
    vi.stubGlobal("fetch", (_url: string, init?: RequestInit) =>
      Promise.resolve({
        ok: true,
        status: 200,
        json: () => new Promise((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted")))),
      }),
    );
    render(<Probe />);
    act(() => void refreshFunctions());
    await act(async () => void (await vi.advanceTimersByTimeAsync(FUNCTIONS_TIMEOUT_MS + 1)));
    expect(probe()).toMatchObject({ status: "failed", week: true, food: true, weight: true });
  });
});

describe("the contract check (W5)", () => {
  it("an unknown Garmin mode is not the contract: a failed read", async () => {
    serve({ "GET /api/functions": json({ ...functionsAllOn(), garmin: "BOGUS" }) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    expect(probe()).toMatchObject({ status: "failed", view: false });
  });

  it("E60: a body with an unknown consent part is still a view (not rejected as malformed)", async () => {
    serve({ "GET /api/functions": json({ ...withOff("food"), coachSends: ["RECOVERY", "TELEMETRY"], coachOff: ["FOOD", "SLEEP"] }) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    expect(probe()).toMatchObject({ status: "ready", view: true, food: false });
  });
});

describe("the last known set is the gc-fn cookie (E57)", () => {
  it("parses three 0/1 characters, nothing else", () => {
    expect(parseFnCookie("101")).toEqual({ week: true, food: false, weight: true, energy: false });
    expect(parseFnCookie("1011")).toEqual({ week: true, food: false, weight: true, energy: true });
    for (const bad of [undefined, "", "10", "10100", "1x1", "true", "1010"]) expect(parseFnCookie(bad)).toBeNull();
  });

  it("the server render draws the seeded set (the first HTML has no Eten tab)", () => {
    const html = renderToString(
      <FunctionsSeed flags={{ week: true, food: false, weight: true, energy: false }}>
        <Probe />
      </FunctionsSeed>,
    );
    expect(html).toContain("&quot;food&quot;:false");
    expect(html).toContain("&quot;week&quot;:true");
  });

  it("hydration with seed 101 and cookie 101: no hydration warning, no Eten", async () => {
    forgetFunctions();
    document.cookie = "gc-fn=101";
    serve({});
    const tree = (
      <FunctionsSeed flags={{ week: true, food: false, weight: true, energy: false }}>
        <Probe />
      </FunctionsSeed>
    );
    const container = document.createElement("div");
    document.body.appendChild(container);
    container.innerHTML = renderToString(tree);
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    let root: ReturnType<typeof hydrateRoot> | undefined;
    await act(async () => {
      root = hydrateRoot(container, tree);
    });
    expect(errors).not.toHaveBeenCalled(); // a mismatch between the server HTML and the first client render logs here
    expect(container.textContent).toContain('"food":false');
    errors.mockRestore();
    act(() => root?.unmount());
    container.remove();
  });

  it("without a seed the server render draws all on", () => {
    expect(renderToString(<Probe />)).toContain("&quot;food&quot;:true");
  });

  it("the client draws the cookie before the read lands, and drops the old localStorage copy", () => {
    document.cookie = "gc-fn=011";
    localStorage.setItem("garmincoach.functions", JSON.stringify({ week: true, food: true, weight: true }));
    serve({});
    render(<Probe />);
    expect(probe()).toMatchObject({ week: false, food: true, weight: true });
    expect(localStorage.getItem("garmincoach.functions")).toBeNull();
  });

  it("a 200 view writes the cookie with gc-lang's attributes; a failed read leaves it", async () => {
    const set = vi.spyOn(document, "cookie", "set");
    serve({ "GET /api/functions": json(withOff("week")) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    expect(set).toHaveBeenCalledWith("gc-fn=011; path=/; max-age=31536000; samesite=lax");
    set.mockClear();
    serve({ "GET /api/functions": new Response("x", { status: 500 }) });
    await act(async () => void (await refreshFunctions()));
    expect(set).not.toHaveBeenCalled();
    set.mockRestore();
  });
});

describe("sign-out and change of user reset the store (B11)", () => {
  const known = async () => {
    serve({ "GET /api/functions": json(withOff("food")), "POST /api/auth/logout": empty(204), "POST /api/auth/logout-all": empty(204), "POST /api/auth/login": empty(204) });
    render(<Probe />);
    await act(async () => void (await refreshFunctions()));
    expect(probe()).toMatchObject({ food: false, view: true });
    expect(document.cookie).toContain("gc-fn=101");
  };

  it("logout clears the cookie and draws all five again", async () => {
    await known();
    await act(async () => void (await logout()));
    expect(document.cookie).not.toContain("gc-fn");
    expect(probe()).toMatchObject({ food: true, week: true, weight: true, view: false, status: "idle" });
  });

  it("logout-all clears the cookie and draws all five again", async () => {
    await known();
    await act(async () => void (await logoutAll()));
    expect(document.cookie).not.toContain("gc-fn");
    expect(probe()).toMatchObject({ food: true, week: true, weight: true, view: false, status: "idle" });
  });

  it("a successful login (another user) starts from nothing too", async () => {
    await known();
    await act(async () => void (await login("someone", "a long enough password")));
    expect(document.cookie).not.toContain("gc-fn");
    expect(probe().food).toBe(true);
  });

  it("the login page clears it on mount (an expired session ends there without a logout)", async () => {
    document.cookie = "gc-fn=001";
    serve({ "GET /api/auth/session": json({ authEnabled: true, authenticated: false, user: null }) });
    render(<LoginForm />);
    expect(document.cookie).not.toContain("gc-fn");
  });

  it("an answer of the previous user still on its way is dropped", async () => {
    const late = defer();
    serve({ "GET /api/functions": () => late.promise as unknown as Response });
    render(<Probe />);
    let read: Promise<void> = Promise.resolve();
    act(() => void (read = refreshFunctions()));
    act(() => resetFunctions());
    await act(async () => {
      late.resolve(json(withOff("food", "weight")));
      await read;
    });
    expect(probe()).toMatchObject({ food: true, weight: true, view: false });
  });
});
