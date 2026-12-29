// public/sw.js (ADR 0031 section 7, D79 section 3): the file itself is evaluated against a fake worker scope, so these tests
// run the real push and notificationclick handlers.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it, vi } from "vitest";
import nextConfig from "../next.config";

type Handler = (event: unknown) => void;

function load() {
  const handlers: Record<string, Handler> = {};
  const openWindow = vi.fn(() => Promise.resolve(null));
  const matchAll = vi.fn<() => Promise<unknown[]>>(() => Promise.resolve([]));
  const showNotification = vi.fn(() => Promise.resolve());
  const fetch = vi.fn<(url: string, init: RequestInit) => Promise<{ ok: boolean }>>(() => Promise.resolve({ ok: true }));
  const scope = {
    addEventListener: (type: string, h: Handler) => {
      handlers[type] = h;
    },
    registration: { showNotification },
    clients: { matchAll, openWindow, claim: vi.fn(() => Promise.resolve()) },
    location: { origin: "https://coach.example" },
    fetch,
    skipWaiting: vi.fn(),
  };
  const source = readFileSync(resolve(__dirname, "../public/sw.js"), "utf8"); // throws (the test fails) when missing
  new Function("self", source)(scope);
  return { handlers, scope, openWindow, matchAll, showNotification, fetch };
}

const waited = () => {
  const promises: Promise<unknown>[] = [];
  return { waitUntil: (p: Promise<unknown>) => promises.push(p), done: () => Promise.all(promises) };
};

const pushEvent = (payload: unknown, wait = waited()) => ({ data: { json: () => payload }, ...wait });
const click = (action: string, data: unknown, wait = waited()) => {
  const notification = { data, close: vi.fn() };
  return { event: { notification, action, ...wait }, notification, wait };
};

describe("sw.js push", () => {
  it("shows the notification with tag, data and actions from the payload", async () => {
    const { handlers, showNotification } = load();
    const wait = waited();
    handlers.push(pushEvent({ type: "workout", title: "Training binnengekomen", body: "Hoe ging het?", tag: "workout", url: "/workouts/7?feel=1", activityId: 7, actions: [{ action: "GOOD", title: "Ging goed" }, { action: "HARD", title: "Zwaar" }] }, wait));
    await wait.done();
    expect(showNotification).toHaveBeenCalledWith(
      "Training binnengekomen",
      expect.objectContaining({
        body: "Hoe ging het?",
        tag: "workout",
        data: { url: "/workouts/7?feel=1", activityId: 7 },
        actions: [{ action: "GOOD", title: "Ging goed" }, { action: "HARD", title: "Zwaar" }],
      }),
    );
  });

  it("still shows something for an empty or unreadable payload (userVisibleOnly)", async () => {
    const { handlers, showNotification } = load();
    const wait = waited();
    handlers.push({ data: { json: () => { throw new Error("not json"); } }, ...wait });
    await wait.done();
    expect(showNotification).toHaveBeenCalledWith("OpenCoach", expect.objectContaining({ data: { url: "/", activityId: null }, actions: [] }));
  });
});

describe("sw.js notificationclick", () => {
  it("focuses an open OpenCoach window and navigates it to the url", async () => {
    const { handlers, matchAll, openWindow } = load();
    const focus = vi.fn(() => Promise.resolve());
    const navigate = vi.fn(() => Promise.resolve());
    matchAll.mockResolvedValueOnce([{ url: "https://other.example/x", focus: vi.fn(), navigate: vi.fn() }, { url: "https://coach.example/day", focus, navigate }]);
    const { event, notification, wait } = click("", { url: "/week", activityId: null });
    handlers.notificationclick(event);
    await wait.done();
    expect(notification.close).toHaveBeenCalled();
    expect(focus).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith("https://coach.example/week");
    expect(openWindow).not.toHaveBeenCalled();
  });

  describe("only same-origin paths are opened (ADR 0031 A3.7)", () => {
    it.each([
      ["https://evil.example/phish", "https://coach.example/"],
      ["https://evil.example", "https://coach.example/"],
      ["//evil.example", "https://coach.example/"],
      ["//evil.example/x", "https://coach.example/"],
      ["javascript:alert(1)", "https://coach.example/"],
      ["https://coach.example.evil.example/", "https://coach.example/"],
      ["/workouts/7?feel=1", "https://coach.example/workouts/7?feel=1"],
      ["/energie?check=1", "https://coach.example/energie?check=1"], // the evening reminder (ADR 0035 section 11.5, 11.13): the address is loaded in full
      ["https://coach.example/week?x=1#frag", "https://coach.example/week?x=1"],
    ])("%s opens %s", async (url, expected) => {
      const { handlers, openWindow } = load();
      const { event, wait } = click("", { url, activityId: null });
      handlers.notificationclick(event);
      await wait.done();
      expect(openWindow).toHaveBeenCalledWith(expected);
    });

    it("a focused window is navigated to the safe target only", async () => {
      const { handlers, matchAll, openWindow } = load();
      const navigate = vi.fn(() => Promise.resolve());
      matchAll.mockResolvedValueOnce([{ url: "https://coach.example/day", focus: vi.fn(), navigate }]);
      const { event, wait } = click("", { url: "//evil.example/steal", activityId: null });
      handlers.notificationclick(event);
      await wait.done();
      expect(navigate).toHaveBeenCalledWith("https://coach.example/");
      expect(openWindow).not.toHaveBeenCalled();
    });
  });

  it("opens a window when none is open", async () => {
    const { handlers, openWindow } = load();
    const { event, wait } = click("", { url: "/body/knee-left", activityId: null });
    handlers.notificationclick(event);
    await wait.done();
    expect(openWindow).toHaveBeenCalledWith("https://coach.example/body/knee-left");
  });

  for (const action of ["GOOD", "HARD"]) {
    it(`the ${action} action PUTs the feel same-origin as JSON with credentials, closes, and opens no window`, async () => {
      const { handlers, fetch, openWindow } = load();
      const { event, notification, wait } = click(action, { url: "/workouts/7?feel=1", activityId: 7 });
      handlers.notificationclick(event);
      await wait.done();
      expect(fetch).toHaveBeenCalledTimes(1);
      const [url, init] = fetch.mock.calls[0];
      expect(url).toBe("/api/workouts/7/feel");
      expect(init.method).toBe("PUT");
      expect(init.headers).toEqual({ "content-type": "application/json" });
      expect(init.credentials).toBe("include");
      expect(JSON.parse(init.body as string)).toEqual({ feel: action });
      expect(notification.close).toHaveBeenCalled();
      expect(openWindow).not.toHaveBeenCalled();
    });
  }

  it("a failed save opens /workouts/{id}?feel=1 instead, so the tap is never lost", async () => {
    for (const failure of [Promise.resolve({ ok: false }), Promise.reject(new Error("offline"))]) {
      const { handlers, fetch, openWindow } = load();
      fetch.mockReturnValueOnce(failure as Promise<{ ok: boolean }>);
      const { event, notification, wait } = click("HARD", { url: "/elsewhere", activityId: 9 });
      handlers.notificationclick(event);
      await wait.done();
      expect(notification.close).toHaveBeenCalled();
      expect(openWindow).toHaveBeenCalledWith("https://coach.example/workouts/9?feel=1");
    }
  });

  it("an unknown action only opens the url (it never PUTs)", async () => {
    const { handlers, fetch, openWindow } = load();
    const { event, wait } = click("OTHER", { url: "/week", activityId: 7 });
    handlers.notificationclick(event);
    await wait.done();
    expect(fetch).not.toHaveBeenCalled();
    expect(openWindow).toHaveBeenCalledWith("https://coach.example/week");
  });
});

describe("serving sw.js", () => {
  it("next.config serves /sw.js with Cache-Control: no-cache", async () => {
    const headers = await nextConfig.headers?.();
    expect(headers).toContainEqual({ source: "/sw.js", headers: [{ key: "Cache-Control", value: "no-cache" }] });
  });

  it("the Docker runner stage ships public/ (the standalone output does not)", () => {
    const docker = readFileSync(resolve(__dirname, "../Dockerfile"), "utf8");
    expect(docker).toMatch(/COPY --from=build [^\n]*\/app\/public \.\/public/);
  });

  it("there is no middleware that could block /sw.js", () => {
    for (const name of ["middleware.ts", "proxy.ts"]) expect(() => readFileSync(resolve(__dirname, "..", name))).toThrow();
  });
});
