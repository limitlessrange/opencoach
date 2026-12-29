// Instellingen > Meldingen (D79, ADR 0031): the status line, the six "this device" states, the subscribe flow, the devices, and
// every control saving on its own. fetch, serviceWorker, PushManager and Notification are mocked.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NotificationSettings } from "@/components/notify/NotificationSettings";
import type { NotificationDevice, NotificationSettings as Settings } from "@/lib/api";
import { activeLocale, dictionaries } from "@/lib/i18n";
import { DEVICE_ID_KEY } from "@/lib/notify";
import { empty, json, serve, type Routes } from "../week/fixtures";

const N = () => dictionaries.en.notify;
const W = () => dictionaries.en.week.words;
const V = () => dictionaries.en.weigh;

const settings = (over: Partial<Settings> = {}): Settings => ({
  enabled: true,
  types: { workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: false },
  weighCadence: "WEEKLY",
  suggestedWeighCadence: "WEEKLY",
  weighDays: [],
  quietFrom: "21:30",
  quietTo: "07:00",
  dailyCap: 2,
  details: false,
  pausedUntil: null,
  language: "en",
  ...over,
});
const device = (over: Partial<NotificationDevice> = {}): NotificationDevice => ({ id: 1, label: "iPhone · Home Screen", enabled: true, createdAt: "2026-12-01T09:00:00", lastSuccessAt: null, lastFailureAt: null, ...over });

const CHROME_MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
const SAFARI_MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15";
const SAFARI_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";

interface BrowserOptions {
  ua?: string;
  standalone?: boolean;
  /** false = no Push API at all */
  push?: boolean;
  permission?: NotificationPermission;
  subscribed?: boolean;
}

/** A fake browser: navigator, serviceWorker, PushManager, Notification, matchMedia. */
function stubBrowser(o: BrowserOptions = {}) {
  const { ua = CHROME_MAC, standalone = false, push = true, permission = "default", subscribed = false } = o;
  const subscription = {
    endpoint: "https://push.example/abc",
    toJSON: () => ({ endpoint: "https://push.example/abc", keys: { p256dh: "P256", auth: "AUTH" } }),
    unsubscribe: vi.fn(() => Promise.resolve(true)),
  };
  let current: typeof subscription | null = subscribed ? subscription : null;
  const pushManager = {
    getSubscription: vi.fn(() => Promise.resolve(current)),
    subscribe: vi.fn((opts: unknown) => {
      void opts;
      current = subscription;
      return Promise.resolve(subscription);
    }),
  };
  const registration = { pushManager };
  const serviceWorker = {
    getRegistration: vi.fn(() => Promise.resolve(registration)),
    register: vi.fn(() => Promise.resolve(registration)),
    ready: Promise.resolve(registration),
  };
  const nav: Record<string, unknown> = { userAgent: ua, maxTouchPoints: 0, standalone: ua === SAFARI_IPHONE ? standalone : undefined };
  if (push) nav.serviceWorker = serviceWorker;
  vi.stubGlobal("navigator", nav);
  vi.stubGlobal("matchMedia", (q: string) => ({ matches: standalone && q.includes("standalone") }));
  const notification = { permission, requestPermission: vi.fn(() => Promise.resolve("granted" as NotificationPermission)) };
  notification.requestPermission.mockImplementation(() => {
    notification.permission = "granted";
    return Promise.resolve("granted");
  });
  if (push) {
    vi.stubGlobal("PushManager", class {});
    vi.stubGlobal("Notification", notification);
  } else {
    vi.stubGlobal("PushManager", undefined);
    // `"PushManager" in window` must be false: remove it again
    Reflect.deleteProperty(globalThis, "PushManager");
  }
  return { subscription, pushManager, serviceWorker, notification };
}

interface Server {
  puts: Settings[];
  patches: { path: string; body: unknown }[];
  routes: Routes;
}
/** The notification routes with a stateful settings object; `over` replaces or adds routes. */
function server(initial: Settings, devices: NotificationDevice[], over: Routes = {}): Server {
  const s: Server = { puts: [], patches: [], routes: {} };
  s.routes = {
    "GET /api/notifications/settings": () => json(initial),
    "GET /api/notifications/devices": () => json(devices),
    "GET /api/notifications/vapid-key": json({ publicKey: "BPublicKey_-Test" }),
    "PUT /api/notifications/settings": (body) => {
      s.puts.push(body as Settings);
      // ADR 0031 A1: the effective settings, with types.weighIn derived from the cadence
      const b = body as Settings;
      return json({ ...initial, ...b, suggestedWeighCadence: initial.suggestedWeighCadence, types: { ...b.types, weighIn: b.weighCadence !== "OFF" } });
    },
    "PATCH /api/notifications/devices/1": (body, path) => {
      s.patches.push({ path, body });
      return json({ ...devices[0], ...(body as object) });
    },
    "DELETE /api/notifications/devices/1": empty(204),
    ...over,
  };
  serve(s.routes);
  return s;
}

const ready = async () => {
  render(<NotificationSettings />);
  await waitFor(() => expect(document.querySelector('[data-state="ready"]')).not.toBeNull());
  // Run the effects of what just mounted (its focus listener): on a busy machine they come after the first paint and a focus was lost.
  await act(async () => {});
};
const calls = () => (fetch as unknown as { mock: { calls: [string, RequestInit?][] } }).mock.calls.map((c) => `${c[1]?.method ?? "GET"} ${c[0]}`);
const lastPut = (s: Server) => s.puts[s.puts.length - 1];

beforeEach(() => {
  localStorage.clear();
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(2026, 11, 2, 10, 0, 0)); // Wednesday 2 December 2026, 10:00 local
});
afterEach(() => {
  vi.useRealTimers();
  Reflect.deleteProperty(globalThis, "PushManager");
});

describe("the status line", () => {
  it("says on for 1 device, on for n devices, and none", async () => {
    stubBrowser();
    server(settings(), [device()]);
    await ready();
    expect(screen.getByText(N()["notify.status.on.one"])).toBeInTheDocument();
  });

  it("n devices", async () => {
    stubBrowser();
    server(settings(), [device(), device({ id: 2, label: "Mac · Safari" }), device({ id: 3, enabled: false })]);
    await ready();
    expect(screen.getByText("On for 2 devices.")).toBeInTheDocument();
  });

  it("no enabled device: Nog op geen apparaat aan", async () => {
    stubBrowser();
    server(settings(), [device({ enabled: false })]);
    await ready();
    expect(screen.getByText(N()["notify.status.none"])).toBeInTheDocument();
  });

  it("paused: says until when and Hervatten posts the resume", async () => {
    stubBrowser();
    const s = server(settings({ pausedUntil: "2026-12-03T07:00:00" }), [device()], {
      "POST /api/notifications/pause": (body) => json(settings({ pausedUntil: null, ...(body as object) })),
    });
    await ready();
    expect(screen.getAllByText("Quiet until tomorrow 07:00.").length).toBeGreaterThan(0);
    await userEvent.setup().click(screen.getAllByRole("button", { name: N()["notify.resume"] })[0]);
    await waitFor(() => expect(screen.getByText(N()["notify.status.on.one"])).toBeInTheDocument());
    expect(calls()).toContain("POST /api/notifications/pause");
    expect(s.puts).toHaveLength(0);
  });

  it("everything off: says so, and Alles weer aan saves enabled", async () => {
    stubBrowser();
    const s = server(settings({ enabled: false }), [device()]);
    await ready();
    expect(screen.getByText(N()["notify.status.off"])).toBeInTheDocument();
    await userEvent.setup().click(screen.getAllByRole("button", { name: N()["notify.allOn"] })[0]);
    await waitFor(() => expect(lastPut(s).enabled).toBe(true));
    expect(screen.getByText(N()["notify.status.on.one"])).toBeInTheDocument();
  });
});

describe("Op dit apparaat: one state at a time", () => {
  const here = () => document.querySelector(".nf-here") as HTMLElement;
  const enableButton = () => screen.queryByRole("button", { name: N()["notify.enable"] });

  it("iPhone Safari outside the home screen: the install hint, no button, no permission prompt", async () => {
    const b = stubBrowser({ ua: SAFARI_IPHONE, standalone: false });
    server(settings(), []);
    await ready();
    expect(await within(here()).findByText(N()["notify.install"])).toBeInTheDocument();
    expect(within(here()).getByText(N()["notify.install.more"])).toBeInTheDocument();
    expect(enableButton()).toBeNull();
    expect(b.notification.requestPermission).not.toHaveBeenCalled();
  });

  it("no Push API: the browser can not receive notifications, no button", async () => {
    stubBrowser({ push: false });
    server(settings(), []);
    await ready();
    expect(await within(here()).findByText(N()["notify.unsupported"])).toBeInTheDocument();
    expect(enableButton()).toBeNull();
  });

  it.each([
    ["iOS home screen", SAFARI_IPHONE, true, "notify.blocked.ios"],
    ["Safari on a Mac", SAFARI_MAC, false, "notify.blocked.macSafari"],
    ["any other browser", CHROME_MAC, false, "notify.blocked.browser"],
  ] as const)("permission blocked (%s): says so and how to allow it again", async (_name, ua, standalone, key) => {
    stubBrowser({ ua, standalone, permission: "denied" });
    server(settings(), []);
    await ready();
    expect(await within(here()).findByText(N()["notify.blocked"])).toBeInTheDocument();
    expect(within(here()).getByText(N()[key])).toBeInTheDocument();
    expect(enableButton()).toBeNull();
  });

  it("blocked, then allowed in the system settings: coming back to the page offers the button (re-check on focus)", async () => {
    const b = stubBrowser({ permission: "denied" });
    server(settings(), []);
    await ready();
    expect(await within(here()).findByText(N()["notify.blocked"])).toBeInTheDocument();
    expect(enableButton()).toBeNull();
    b.notification.permission = "default";
    act(() => {
      window.dispatchEvent(new Event("focus"));
    });
    expect(await screen.findByRole("button", { name: N()["notify.enable"] })).toBeInTheDocument();
  });

  it("not subscribed here: the intro with the cap and the one Primary; nothing is asked until the tap", async () => {
    const b = stubBrowser();
    server(settings({ dailyCap: 3 }), [device()]);
    await ready();
    expect(await within(here()).findByText("At most 3 a day, and never during your quiet hours.")).toBeInTheDocument();
    const button = await screen.findByRole("button", { name: N()["notify.enable"] });
    expect(button).toHaveClass("ui-btn");
    expect(b.notification.requestPermission).not.toHaveBeenCalled();
    expect(b.serviceWorker.register).not.toHaveBeenCalled();
  });

  it("a subscription the browser lost: the list still has the id, the page offers to turn it on again", async () => {
    stubBrowser({ subscribed: false });
    localStorage.setItem(DEVICE_ID_KEY, "1");
    server(settings(), [device()]);
    await ready();
    expect(await screen.findByRole("button", { name: N()["notify.enable"] })).toBeInTheDocument();
  });

  it("subscribed with the device on: says so and offers the test", async () => {
    stubBrowser({ subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, "1");
    server(settings(), [device()]);
    await ready();
    expect(await within(here()).findByText(N()["notify.here.on"])).toBeInTheDocument();
    expect(within(here()).getByRole("button", { name: N()["notify.test"] })).toBeInTheDocument();
    expect(enableButton()).toBeNull();
  });

  it("subscribed with the device off: says so and Aanzetten patches enabled", async () => {
    stubBrowser({ subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, "1");
    const s = server(settings(), [device({ enabled: false })]);
    await ready();
    expect(await within(here()).findByText(N()["notify.here.off"])).toBeInTheDocument();
    await userEvent.setup().click(within(here()).getByRole("button", { name: N()["notify.here.turnOn"] }));
    await waitFor(() => expect(within(here()).getByText(N()["notify.here.on"])).toBeInTheDocument());
    expect(s.patches).toEqual([{ path: "/api/notifications/devices/1", body: { enabled: true } }]);
  });
});

describe("turning notifications on (the subscribe flow)", () => {
  it("a tap asks the permission, gets the VAPID key, subscribes with userVisibleOnly, POSTs the device with a label and the language", async () => {
    const b = stubBrowser({ ua: SAFARI_IPHONE, standalone: true });
    let posted: unknown = null;
    server(settings(), [], {
      "POST /api/notifications/devices": (body) => {
        posted = body;
        return json(device({ id: 7, label: (body as { label: string }).label }));
      },
    });
    await ready();
    expect(b.notification.requestPermission).not.toHaveBeenCalled();
    await userEvent.setup().click(await screen.findByRole("button", { name: N()["notify.enable"] }));

    expect(await screen.findByText(N()["notify.here.on"])).toBeInTheDocument();
    expect(b.notification.requestPermission).toHaveBeenCalledTimes(1);
    expect(b.serviceWorker.register).toHaveBeenCalledWith("/sw.js");
    expect(b.pushManager.subscribe).toHaveBeenCalledTimes(1);
    const options = b.pushManager.subscribe.mock.calls[0][0] as { userVisibleOnly: boolean; applicationServerKey: Uint8Array };
    expect(options.userVisibleOnly).toBe(true);
    expect(options.applicationServerKey).toBeInstanceOf(Uint8Array);
    expect([...options.applicationServerKey]).toEqual([...Buffer.from("BPublicKey_-Test", "base64url")]);
    expect(posted).toEqual({ endpoint: "https://push.example/abc", keys: { p256dh: "P256", auth: "AUTH" }, label: "iPhone · Home Screen", language: "en" });
    expect(localStorage.getItem(DEVICE_ID_KEY)).toBe("7");
    // the order of the calls: key, then the device
    const order = calls().filter((c) => c.includes("vapid-key") || c.startsWith("POST /api/notifications/devices"));
    expect(order).toEqual(["GET /api/notifications/vapid-key", "POST /api/notifications/devices"]);
    // the new device is in the list and marked as this one
    expect(screen.getByText(N()["notify.device.thisOne"])).toBeInTheDocument();
  });

  it("the label of a browser tab is the device and the browser", async () => {
    stubBrowser({ ua: SAFARI_MAC });
    let label = "";
    server(settings(), [], {
      "POST /api/notifications/devices": (body) => {
        label = (body as { label: string }).label;
        return json(device({ id: 8, label }));
      },
    });
    await ready();
    await userEvent.setup().click(await screen.findByRole("button", { name: N()["notify.enable"] }));
    await screen.findByText(N()["notify.here.on"]);
    expect(label).toBe("Mac · Safari");
  });

  it("a refusal in the prompt subscribes nothing", async () => {
    const b = stubBrowser();
    b.notification.requestPermission.mockImplementation(() => {
      b.notification.permission = "denied";
      return Promise.resolve("denied");
    });
    server(settings(), []);
    await ready();
    await userEvent.setup().click(await screen.findByRole("button", { name: N()["notify.enable"] }));
    expect(await screen.findByText(N()["notify.blocked"])).toBeInTheDocument();
    expect(b.pushManager.subscribe).not.toHaveBeenCalled();
    expect(calls().some((c) => c.startsWith("POST /api/notifications/devices"))).toBe(false);
  });

  it("INVALID_SUBSCRIPTION (a push host outside the allow-list) says Aanzetten lukte niet", async () => {
    stubBrowser();
    server(settings(), [], { "POST /api/notifications/devices": json({ code: "INVALID_SUBSCRIPTION" }, 400) });
    await ready();
    await userEvent.setup().click(await screen.findByRole("button", { name: N()["notify.enable"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(N()["notify.enable.failed"]);
    expect(localStorage.getItem(DEVICE_ID_KEY)).toBeNull();
  });

  it("a failure says Aanzetten lukte niet and leaves the button", async () => {
    stubBrowser();
    server(settings(), [], { "POST /api/notifications/devices": json({ code: "X" }, 500) });
    await ready();
    await userEvent.setup().click(await screen.findByRole("button", { name: N()["notify.enable"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(N()["notify.enable.failed"]);
    expect(screen.getByRole("button", { name: N()["notify.enable"] })).toBeEnabled();
    expect(localStorage.getItem(DEVICE_ID_KEY)).toBeNull();
  });
});

describe("Apparaten", () => {
  const open = async (name: string) => {
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(name) }));
    return user;
  };

  it("lists the devices with their line and value, and the note; empty says so", async () => {
    stubBrowser();
    server(settings(), [device({ lastFailureAt: "2026-12-01T12:00:00" }), device({ id: 2, label: "Mac · Safari", enabled: false })]);
    await ready();
    const row = screen.getByRole("button", { name: /iPhone · Home Screen/ });
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(row).toHaveTextContent(N()["notify.device.failing"]);
    expect(row).toHaveTextContent(N()["notify.on"]);
    expect(screen.getByRole("button", { name: /Mac · Safari/ })).toHaveTextContent("Added 1 Dec");
    expect(screen.getByRole("button", { name: /Mac · Safari/ })).toHaveTextContent(N()["notify.off"]);
    expect(screen.getByText(N()["notify.devices.note"])).toBeInTheDocument();
  });

  it("no devices: Nog geen apparaten", async () => {
    stubBrowser();
    server(settings(), []);
    await ready();
    expect(screen.getByText(N()["notify.devices.empty"])).toBeInTheDocument();
  });

  it("a row opens in place; the receive toggle patches enabled; a failed patch puts it back with Niet opgeslagen", async () => {
    stubBrowser();
    const s = server(settings(), [device()]);
    await ready();
    const user = await open("iPhone");
    expect(screen.getByRole("button", { name: /iPhone/ })).toHaveAttribute("aria-expanded", "true");
    const toggle = screen.getByRole("switch", { name: N()["notify.device.receive"] });
    expect(toggle).toBeChecked();
    await user.click(toggle);
    await waitFor(() => expect(s.patches).toEqual([{ path: "/api/notifications/devices/1", body: { enabled: false } }]));
    expect(screen.queryByRole("button", { name: N()["notify.test"] })).toBeNull(); // the test is only for a device that is on

    s.routes["PATCH /api/notifications/devices/1"] = json({ code: "X" }, 500);
    await user.click(screen.getByRole("switch", { name: N()["notify.device.receive"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    expect(screen.getByRole("switch", { name: N()["notify.device.receive"] })).not.toBeChecked();
  });

  it("removing asks first, then deletes and the row leaves", async () => {
    stubBrowser();
    server(settings(), [device(), device({ id: 2, label: "Mac · Safari" })], { "DELETE /api/notifications/devices/1": empty(204) });
    await ready();
    const user = await open("iPhone");
    await user.click(screen.getByRole("button", { name: N()["notify.device.remove"] }));
    expect(screen.getByText("Remove iPhone · Home Screen?")).toBeInTheDocument();
    expect(screen.getByText(N()["notify.device.removeBody"])).toBeInTheDocument();
    expect(calls().some((c) => c.startsWith("DELETE"))).toBe(false);
    const group = screen.getByRole("group", { name: "Remove iPhone · Home Screen?" });
    await user.click(within(group).getByRole("button", { name: N()["notify.device.remove"] }));
    await waitFor(() => expect(screen.queryByRole("button", { name: /iPhone/ })).toBeNull());
    expect(calls()).toContain("DELETE /api/notifications/devices/1");
    expect(screen.getByRole("button", { name: /Mac · Safari/ })).toBeInTheDocument();
  });

  it("removing THIS browser also unsubscribes it and forgets the id", async () => {
    const b = stubBrowser({ subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, "1");
    server(settings(), [device()]);
    await ready();
    const user = await open("iPhone");
    await user.click(screen.getByRole("button", { name: N()["notify.device.remove"] }));
    await user.click(within(screen.getByRole("group", { name: /Remove/ })).getByRole("button", { name: N()["notify.device.remove"] }));
    await waitFor(() => expect(b.subscription.unsubscribe).toHaveBeenCalled());
    expect(localStorage.getItem(DEVICE_ID_KEY)).toBeNull();
    expect(await screen.findByRole("button", { name: N()["notify.enable"] })).toBeInTheDocument();
  });

  describe("Testmelding sturen", () => {
    const result = async (reply: Response | Error) => {
      stubBrowser();
      server(settings(), [device()], { "POST /api/notifications/devices/1/test": reply });
      await ready();
      const user = await open("iPhone");
      await user.click(screen.getByRole("button", { name: N()["notify.test"] }));
      return user;
    };
    const live = () => document.querySelector(".nf-result") as HTMLElement;

    it("sent", async () => {
      await result(json({ ok: true, status: 201, reason: null }));
      await waitFor(() => expect(live()).toHaveTextContent(N()["notify.test.sent"]));
      expect(live()).toHaveAttribute("aria-live", "polite");
    });

    it("gone (404/410): the row leaves and the sentence stays", async () => {
      await result(json({ ok: false, status: 410, reason: "Gone" }));
      expect(await screen.findByText(N()["notify.test.gone"])).toBeInTheDocument();
      expect(screen.queryByRole("button", { name: /iPhone/ })).toBeNull();
    });

    it("refused: the status and the reason as sent", async () => {
      await result(json({ ok: false, status: 403, reason: "BadJwtToken" }));
      await waitFor(() => expect(live()).toHaveTextContent("The push service refused the notification (403): BadJwtToken"));
    });

    it("wait (429)", async () => {
      await result(json({ ok: false, status: 429, reason: "slow down" }));
      await waitFor(() => expect(live()).toHaveTextContent(N()["notify.test.wait"]));
    });

    it("failed (network)", async () => {
      await result(new Error("offline"));
      await waitFor(() => expect(live()).toHaveTextContent(N()["notify.test.failed"]));
    });

    it("is busy while it runs", async () => {
      stubBrowser();
      let release: (r: Response) => void = () => undefined;
      server(settings(), [device()], {});
      const gate = new Promise<Response>((r) => (release = r));
      const original = fetch as unknown as (p: string, i?: RequestInit) => Promise<Response>;
      vi.stubGlobal("fetch", (p: string, i?: RequestInit) => (p.endsWith("/test") ? gate : original(p, i)));
      await ready();
      const user = await open("iPhone");
      await user.click(screen.getByRole("button", { name: N()["notify.test"] }));
      expect(screen.getByRole("button", { name: N()["notify.test"] })).toBeDisabled();
      expect(screen.getByRole("button", { name: N()["notify.test"] })).toHaveAttribute("aria-busy", "true");
      release(json({ ok: true, status: 201, reason: null }));
      await waitFor(() => expect(screen.getByRole("button", { name: N()["notify.test"] })).toBeEnabled());
    });
  });
});

describe("every control saves on its own", () => {
  it("each type toggle PUTs the whole settings with the UI language", async () => {
    stubBrowser();
    const s = server(settings(), [device()]);
    await ready();
    const user = userEvent.setup();
    await user.click(screen.getByRole("switch", { name: N()["notify.type.T1"] }));
    await waitFor(() => expect(s.puts).toHaveLength(1));
    const { suggestedWeighCadence, pausedUntil, weighDays, ...sent } = settings({ types: { workout: false, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: false } });
    void suggestedWeighCadence; // read-only: never sent
    void weighDays; // read-only echo (ADR 0031 A6): never sent
    void pausedUntil; // ADR 0031 A3.5: a pause changes only through POST /pause, so PUT never carries it
    expect(lastPut(s)).toEqual(sent);
    await user.click(screen.getByRole("switch", { name: N()["notify.type.T3"] }));
    await user.click(screen.getByRole("switch", { name: N()["notify.type.T4"] }));
    await user.click(screen.getByRole("switch", { name: N()["notify.type.T5"] }));
    await waitFor(() => expect(s.puts).toHaveLength(4));
    // the toggles build on each other: the last PUT holds all four changes
    expect(lastPut(s).types).toEqual({ workout: false, weighIn: true, bodyCheck: false, garmin: false, week: true, energyLow: false });
    expect(lastPut(s).language).toBe("en");
  });

  it("the low-energy row (ADR 0034 section 6) saves types.energyLow with the rest of the types", async () => {
    stubBrowser();
    const s = server(settings(), []);
    await ready();
    await userEvent.setup().click(screen.getByRole("switch", { name: dictionaries.en.energy.words["notify.type.energyLow"] }));
    await waitFor(() => expect(s.puts).toHaveLength(1));
    expect(lastPut(s).types).toEqual({ workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: true });
  });

  it("the low-energy row is not drawn when the server lists energyLow in hidden (Energie is off)", async () => {
    stubBrowser();
    server(settings({ hidden: ["energyLow"] }), []);
    await ready();
    expect(screen.queryByRole("switch", { name: dictionaries.en.energy.words["notify.type.energyLow"] })).not.toBeInTheDocument();
    expect(screen.getByRole("switch", { name: N()["notify.type.T1"] })).toBeInTheDocument();
  });

  describe("the evening reminder row (ADR 0035 section 11.8)", () => {
    const DC = () => dictionaries.en.batteries.words;
    const withDayCheck = (over: Partial<Settings> = {}): Settings =>
      settings({ types: { workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: true, dayCheck: true }, dayCheckAt: "20:00", reachesDevice: true, ...over });

    it("stands directly under 'Lage energie', with its label and its sub line (the time of the answer)", async () => {
      stubBrowser();
      server(withDayCheck({ dayCheckAt: "19:30" }), []);
      await ready();
      const row = screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] });
      expect(row).toBeChecked();
      expect(screen.getByText(DC()["notify.type.dayCheck.sub"].replace("{time}", "19:30"))).toBeInTheDocument();
      const low = screen.getByRole("switch", { name: dictionaries.en.energy.words["notify.type.energyLow"] });
      const all = screen.getAllByRole("switch");
      expect(all.indexOf(row)).toBe(all.indexOf(low) + 1);
    });

    it("an older server (no dayCheckAt): no row", async () => {
      stubBrowser();
      server(withDayCheck({ dayCheckAt: undefined }), []);
      await ready();
      expect(screen.queryByRole("switch", { name: DC()["notify.type.dayCheck"] })).not.toBeInTheDocument();
    });

    it("hidden holds dayCheck: no row", async () => {
      stubBrowser();
      server(withDayCheck({ hidden: ["dayCheck"] }), []);
      await ready();
      expect(screen.queryByRole("switch", { name: DC()["notify.type.dayCheck"] })).not.toBeInTheDocument();
    });

    it("types.dayCheck missing reads as off", async () => {
      stubBrowser();
      server(withDayCheck({ types: { workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: true } }), []);
      await ready();
      expect(screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] })).not.toBeChecked();
    });

    it("the switch goes through the page's own save: the whole settings with the new types.dayCheck, never dayCheckAt or reachesDevice", async () => {
      stubBrowser();
      const s = server(withDayCheck(), []);
      await ready();
      await userEvent.setup().click(screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] }));
      await waitFor(() => expect(s.puts).toHaveLength(1));
      expect(lastPut(s).types).toEqual({ workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: true, dayCheck: false });
      expect(lastPut(s)).not.toHaveProperty("dayCheckAt");
      expect(lastPut(s)).not.toHaveProperty("reachesDevice");
      expect(lastPut(s).language).toBe("en");
    });

    it("a save of something else leaves the switch out; it goes along only while a save that moved it is open (section 11.16)", async () => {
      stubBrowser();
      const held: (() => void)[] = [];
      const stored = withDayCheck({ types: { ...withDayCheck().types, dayCheck: false } });
      const s = server(stored, []);
      const answer = s.routes["PUT /api/notifications/settings"] as (body: unknown, path: string) => unknown;
      s.routes["PUT /api/notifications/settings"] = ((body: unknown, path: string) => new Promise((done) => held.push(() => done(answer(body, path) as never)))) as never;
      await ready();
      const user = userEvent.setup();
      const low = () => screen.getByRole("switch", { name: dictionaries.en.energy.words["notify.type.energyLow"] });
      const settle = async (n: number) => {
        await waitFor(() => expect(held).toHaveLength(n));
        await act(async () => held[n - 1]());
        await waitFor(() => expect(s.puts).toHaveLength(n));
      };
      await user.click(low());
      await settle(1);
      expect(s.puts[0].types).not.toHaveProperty("dayCheck");
      expect(s.puts[0].types.energyLow).toBe(false);
      await user.click(screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] }));
      await user.click(low());
      await waitFor(() => expect(held).toHaveLength(3));
      await act(async () => held.slice(1).forEach((go) => go()));
      await waitFor(() => expect(s.puts).toHaveLength(3));
      expect(s.puts.slice(1).map((p) => p.types.dayCheck)).toEqual([true, true]);
      await user.click(low());
      await settle(4);
      expect(s.puts[3].types).not.toHaveProperty("dayCheck");
    });

    it("a failed save puts the switch back and says so", async () => {
      stubBrowser();
      server(withDayCheck(), [], { "PUT /api/notifications/settings": json({ code: "BOOM" }, 500) });
      await ready();
      await userEvent.setup().click(screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] }));
      expect(await screen.findByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
      expect(screen.getByRole("switch", { name: DC()["notify.type.dayCheck"] })).toBeChecked();
    });
  });

  it("each type has one line", async () => {
    stubBrowser();
    server(settings(), []);
    await ready();
    for (const t of ["T1", "T2", "T3", "T4", "T5"] as const) expect(screen.getByText(N()[`notify.type.${t}.sub`])).toBeInTheDocument(); // no plan: T2 is the R-1 sentence
  });

  it("Weegmoment without weigh days: the row shows the cadence only; the cadence saves; the Weegdagen door says no set days", async () => {
    stubBrowser();
    const s = server(settings(), []);
    await ready();
    const user = userEvent.setup();
    const row = screen.getByRole("button", { name: new RegExp(N()["notify.type.T2"]) });
    expect(row).toHaveTextContent("Every week");
    expect(row).not.toHaveTextContent("·");
    await user.click(row);
    expect(screen.getByText(N()["notify.weigh.note"])).toBeInTheDocument();
    const door = screen.getByRole("link", { name: new RegExp(V()["profile.weighDays"]) });
    expect(door).toHaveAttribute("href", "/settings/coach?edit=weighDays&from=meldingen");
    expect(door).toHaveTextContent(V()["profile.weighDays.none"]);
    expect(screen.queryByLabelText(V()["notify.weigh.PLAN"])).toBeNull();

    await user.selectOptions(screen.getByLabelText(N()["notify.weigh.often"]), "BIWEEKLY");
    await waitFor(() => expect(lastPut(s)).toMatchObject({ weighCadence: "BIWEEKLY" }));
    expect(row).toHaveTextContent("Every 2 weeks");
    expect(lastPut(s)).not.toHaveProperty("weighDays"); // the echo is read-only
    expect(lastPut(s)).not.toHaveProperty("weighDay"); // retired (ADR 0022 F25.3)

    await user.selectOptions(screen.getByLabelText(N()["notify.weigh.often"]), "OFF");
    await waitFor(() => expect(lastPut(s)).toMatchObject({ weighCadence: "OFF" }));
    expect(lastPut(s).types.weighIn).toBe(true); // types.weighIn is derived by the server: the web never rewrites it
    expect(row).toHaveTextContent(N()["notify.weigh.OFF"]);
  });

  it("Weegmoment with weigh days: one list Op je weegdagen | Uit, the days row, the plan sentences; no cadence picker", async () => {
    stubBrowser();
    const s = server(settings({ weighDays: [1, 3, 5], weighCadence: "WEEKLY", suggestedWeighCadence: "BIWEEKLY" }), []);
    await ready();
    const user = userEvent.setup();
    const row = screen.getByRole("button", { name: new RegExp(N()["notify.type.T2"]) });
    expect(row).toHaveTextContent("On your weigh days · Mon, Wed, Fri");
    expect(screen.getByText(V()["notify.type.T2.sub.plan"])).toBeInTheDocument();
    expect(screen.queryByText(N()["notify.type.T2.sub"])).toBeNull();
    await user.click(row);
    expect(screen.queryByLabelText(N()["notify.weigh.often"])).toBeNull(); // the cadence picker only without a plan
    const list = screen.getByLabelText(N()["notify.type.T2"]);
    expect(within(list).getAllByRole("option").map((o) => o.textContent)).toEqual([V()["notify.weigh.PLAN"], N()["notify.weigh.OFF"]]);
    const door = screen.getByRole("link", { name: new RegExp(V()["profile.weighDays"]) });
    expect(door).toHaveAttribute("href", "/settings/coach?edit=weighDays&from=meldingen");
    expect(door).toHaveTextContent("Mon, Wed, Fri");
    expect(screen.getByText(`${V()["notify.weigh.planNote"]} ${N()["notify.weigh.note"]}`)).toBeInTheDocument();

    await user.selectOptions(list, "OFF");
    await waitFor(() => expect(lastPut(s)).toMatchObject({ weighCadence: "OFF" }));
    expect(row).toHaveTextContent(N()["notify.weigh.OFF"]);
    expect(lastPut(s)).not.toHaveProperty("weighDays");
    // from Uit, Op je weegdagen writes the suggestion (the stored cadence is OFF)
    await user.selectOptions(list, "PLAN");
    await waitFor(() => expect(lastPut(s)).toMatchObject({ weighCadence: "BIWEEKLY" }));
    expect(row).toHaveTextContent("On your weigh days · Mon, Wed, Fri");
  });

  it("Weegmoment on an older server (no weighDays): the cadence picker as before, no Weegdagen row", async () => {
    stubBrowser();
    server({ ...settings(), weighDays: undefined, weighDay: 7 } as Settings, []);
    await ready();
    const user = userEvent.setup();
    const row = screen.getByRole("button", { name: new RegExp(N()["notify.type.T2"]) });
    expect(row).toHaveTextContent("Every week");
    await user.click(row);
    expect(screen.getByLabelText(N()["notify.weigh.often"])).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: new RegExp(V()["profile.weighDays"]) })).toBeNull();
  });

  it("quiet hours: Van and Tot save, in 15-minute times", async () => {
    stubBrowser();
    const s = server(settings(), []);
    await ready();
    const from = screen.getByLabelText(N()["notify.quiet.from"]);
    const to = screen.getByLabelText(N()["notify.quiet.to"]);
    expect(from).toHaveAttribute("step", "900");
    expect(from).toHaveValue("21:30");
    expect(screen.getByText(N()["notify.quiet.note"])).toBeInTheDocument();
    fireEvent.change(from, { target: { value: "22:15" } });
    await waitFor(() => expect(lastPut(s).quietFrom).toBe("22:15"));
    fireEvent.change(to, { target: { value: "06:45" } });
    await waitFor(() => expect(lastPut(s)).toMatchObject({ quietFrom: "22:15", quietTo: "06:45" }));
    fireEvent.change(to, { target: { value: "22:15" } });
    await waitFor(() => expect(screen.getByText(N()["notify.quiet.none"])).toBeInTheDocument());
  });

  it("Stil tot morgenochtend and Pauze 7 dagen name the exact end and POST the pause", async () => {
    stubBrowser();
    const posted: unknown[] = [];
    server(settings(), [device()], {
      "POST /api/notifications/pause": (body) => {
        posted.push(body);
        return json(settings({ pausedUntil: "2026-12-03T07:00:00" }));
      },
    });
    await ready();
    const morning = screen.getByRole("button", { name: /Quiet until morning/ });
    expect(morning).toHaveTextContent("Until tomorrow 07:00");
    const week = new Date(2026, 11, 9).toLocaleDateString(activeLocale(), { weekday: "long", day: "numeric", month: "long" });
    expect(screen.getByRole("button", { name: /Pause for 7 days/ })).toHaveTextContent(`Until ${week}`);
    await userEvent.setup().click(morning);
    await waitFor(() => expect(posted).toEqual([{ until: "morning" }]));
    // during the pause the two rows give way to the status and Resume
    await waitFor(() => expect(screen.queryByRole("button", { name: /Pause for 7 days/ })).toBeNull());
    expect(screen.getAllByText("Quiet until tomorrow 07:00.")).toHaveLength(2);
  });

  it("Pauze 7 dagen posts 7d", async () => {
    stubBrowser();
    const posted: unknown[] = [];
    server(settings(), [device()], { "POST /api/notifications/pause": (body) => (posted.push(body), json(settings({ pausedUntil: "2026-12-09T10:00:00" }))) });
    await ready();
    await userEvent.setup().click(screen.getByRole("button", { name: /Pause for 7 days/ }));
    await waitFor(() => expect(posted).toEqual([{ until: "7d" }]));
  });

  it("Hoeveel per dag: 1 | 2 | 3 saves dailyCap", async () => {
    stubBrowser();
    const s = server(settings(), []);
    await ready();
    const group = screen.getByRole("group", { name: N()["notify.cap.title"] });
    expect(within(group).getByRole("radio", { name: "2" })).toBeChecked();
    await userEvent.setup().click(within(group).getByRole("radio", { name: "3" }));
    await waitFor(() => expect(lastPut(s).dailyCap).toBe(3));
    expect(screen.getByText(N()["notify.cap.note"])).toBeInTheDocument();
  });

  it("Trainingscijfers tonen saves details, and the never-list is always shown", async () => {
    stubBrowser();
    const s = server(settings(), []);
    await ready();
    expect(screen.getByText(N()["notify.details.never"])).toBeInTheDocument();
    await userEvent.setup().click(screen.getByRole("switch", { name: N()["notify.details.toggle"] }));
    await waitFor(() => expect(lastPut(s).details).toBe(true));
    expect(screen.getByText(N()["notify.details.never"])).toBeInTheDocument();
  });

  it("Alles uit saves enabled=false and keeps the choices; the button then reads Alles weer aan and undoes it", async () => {
    stubBrowser();
    const s = server(settings(), [device()]);
    await ready();
    expect(screen.getByText(N()["notify.privacy"])).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: N()["notify.allOff"] }));
    await waitFor(() => expect(lastPut(s)).toMatchObject({ enabled: false, dailyCap: 2, quietFrom: "21:30", weighCadence: "WEEKLY" }));
    expect(lastPut(s)).not.toHaveProperty("suggestedWeighCadence");
    expect(screen.getByText(N()["notify.status.off"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: N()["notify.allOff"] })).toBeNull();
    const all = screen.getAllByRole("button", { name: N()["notify.allOn"] });
    await user.click(all[all.length - 1]);
    await waitFor(() => expect(lastPut(s).enabled).toBe(true));
  });

  it("a failed save puts the control back and says Niet opgeslagen in its section", async () => {
    stubBrowser();
    server(settings(), [], { "PUT /api/notifications/settings": json({ code: "X" }, 500) });
    await ready();
    const toggle = screen.getByRole("switch", { name: N()["notify.type.T1"] });
    await userEvent.setup().click(toggle);
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    expect(screen.getByRole("switch", { name: N()["notify.type.T1"] })).toBeChecked();
    expect(screen.getByRole("alert").closest("section")).toContainElement(toggle);
  });
});

describe("overlapping saves (#359, ADR 0035 section 11.16)", () => {
  /** A server that holds every PUT until the test lets it end; a PUT that ends well stores its body, one that fails stores nothing. GET answers what is stored. */
  function overlap() {
    const stored = { current: settings() };
    const puts: { body: Settings; end: (ok: boolean) => void }[] = [];
    const reads: { release: (r: Response) => void }[] = [];
    let holdReads = false;
    const s = server(stored.current, [], {
      "GET /api/notifications/settings": () => {
        if (!holdReads || reads.length > 0) return json(stored.current);
        return new Promise<Response>((r) => reads.push({ release: r }));
      },
      "PUT /api/notifications/settings": (body) =>
        new Promise<Response>((resolve) => {
          const b = body as Settings;
          puts.push({
            body: b,
            end: (ok) => {
              if (ok) stored.current = { ...b, suggestedWeighCadence: "WEEKLY" };
              resolve(ok ? json(stored.current) : json({ code: "X" }, 500));
            },
          });
        }),
    });
    const gets = () => calls().filter((c) => c === "GET /api/notifications/settings").length;
    return { s, puts, reads, gets, stored, holdReads: () => (holdReads = true) };
  }
  type Key = keyof ReturnType<typeof N>;
  const sw = (key: Key) => screen.getByRole("switch", { name: N()[key] });
  const tap = (key: Key) => fireEvent.click(sw(key));

  it("the first save fails last: the page reads once and shows what the second stored, with Niet opgeslagen at the first's section", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1"); // A: Training off
    tap("notify.type.T3"); // B: Lichaam off, its body holds A's value too
    await waitFor(() => expect(o.puts).toHaveLength(2));
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.gets()).toBe(2));
    await waitFor(() => expect(sw("notify.type.T1")).not.toBeChecked()); // the server's value, not the restored old one
    expect(sw("notify.type.T3")).not.toBeChecked();
    expect(screen.getByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    expect(screen.getByRole("alert").closest("section")).toContainElement(sw("notify.type.T1"));
  });

  it("the first save fails first: the read comes only after the second has ended", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    await act(async () => o.puts[0].end(false));
    await act(async () => undefined);
    expect(o.gets()).toBe(1); // the second is still open
    await act(async () => o.puts[1].end(true));
    await waitFor(() => expect(o.gets()).toBe(2));
    await waitFor(() => expect(sw("notify.type.T1")).not.toBeChecked());
    expect(screen.getByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
  });

  it("three saves, one fails in the middle: one read after the last of them", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    tap("notify.type.T4");
    await waitFor(() => expect(o.puts).toHaveLength(3));
    await act(async () => o.puts[1].end(false));
    await act(async () => o.puts[2].end(true));
    await act(async () => undefined);
    expect(o.gets()).toBe(1);
    await act(async () => o.puts[0].end(true));
    await waitFor(() => expect(o.gets()).toBe(2));
    await act(async () => undefined);
    expect(o.gets()).toBe(2);
    expect(screen.getByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
  });

  it("a single failed save reads nothing", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    await waitFor(() => expect(o.puts).toHaveLength(1));
    await act(async () => o.puts[0].end(false));
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    await act(async () => undefined);
    expect(o.gets()).toBe(1);
    expect(sw("notify.type.T1")).toBeChecked();
  });

  it("overlapping saves that all succeed read nothing", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    await act(async () => o.puts[0].end(true));
    await act(async () => o.puts[1].end(true));
    await act(async () => undefined);
    expect(o.gets()).toBe(1);
  });

  it("an edit made while the read is out is not overwritten by it", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    o.holdReads();
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.reads).toHaveLength(1));
    tap("notify.type.T4"); // the person edits while the read is out
    expect(sw("notify.type.T4")).not.toBeChecked();
    await waitFor(() => expect(o.puts).toHaveLength(3));
    await act(async () => o.reads[0].release(json(o.stored.current))); // older than the edit: Gesprek over Garmin still on
    await act(async () => undefined);
    expect(sw("notify.type.T4")).not.toBeChecked();
    await act(async () => o.puts[2].end(true));
    expect(sw("notify.type.T4")).not.toBeChecked();
    expect(o.stored.current.types.garmin).toBe(false);
    expect(sw("notify.type.T1").hasAttribute("checked") || (sw("notify.type.T1") as HTMLInputElement).checked).toBe(o.stored.current.types.workout); // the page ends equal to the server
  });

  it("a read dropped because of an edit stays due: it follows when that edit has ended, also when the edit failed alone", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    o.holdReads();
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.reads).toHaveLength(1));
    tap("notify.type.T4"); // an edit while the read is out
    await waitFor(() => expect(o.puts).toHaveLength(3));
    await act(async () => o.reads[0].release(json(o.stored.current))); // dropped
    await act(async () => undefined);
    expect(o.gets()).toBe(2);
    await act(async () => o.puts[2].end(false)); // the edit fails alone
    await waitFor(() => expect(o.gets()).toBe(3)); // the dropped read follows
    await waitFor(() => expect(sw("notify.type.T4")).toBeChecked()); // the server's value
  });

  it("a pause is an edit for the late read: a read under way never lands over it, and follows when the pause has ended", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    o.holdReads();
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.reads).toHaveLength(1));
    let answer: (r: Response) => void = () => undefined;
    o.s.routes["POST /api/notifications/pause"] = () => new Promise<Response>((r) => (answer = r));
    fireEvent.click(screen.getByRole("button", { name: new RegExp(`^${N()["notify.pause.morning"]}`) }));
    await act(async () => o.reads[0].release(json(o.stored.current))); // older than the pause: pausedUntil null
    await act(async () => undefined);
    expect(screen.queryByRole("button", { name: N()["notify.resume"] })).toBeNull();
    expect(o.gets()).toBe(2); // the pause is still out
    o.stored.current = { ...o.stored.current, pausedUntil: "2026-12-03T07:00:00" };
    await act(async () => answer(json(o.stored.current)));
    await waitFor(() => expect(o.gets()).toBe(3));
    expect(screen.getAllByRole("button", { name: N()["notify.resume"] }).length).toBeGreaterThan(0);
  });

  it("a pause that has already ended when an older read lands: the read does not land over it, and a new one follows", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    o.holdReads();
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.reads).toHaveLength(1));
    const older = json(o.stored.current); // pausedUntil null
    o.stored.current = { ...o.stored.current, pausedUntil: "2026-12-03T07:00:00" };
    o.s.routes["POST /api/notifications/pause"] = () => json(o.stored.current);
    fireEvent.click(screen.getByRole("button", { name: new RegExp(`^${N()["notify.pause.morning"]}`) }));
    await waitFor(() => expect(screen.getAllByRole("button", { name: N()["notify.resume"] }).length).toBeGreaterThan(0));
    await act(async () => o.reads[0].release(older));
    await waitFor(() => expect(o.gets()).toBe(3));
    expect(screen.getAllByRole("button", { name: N()["notify.resume"] }).length).toBeGreaterThan(0);
  });

  it("the read itself fails: what shows stays, with Niet opgeslagen", async () => {
    stubBrowser();
    const o = overlap();
    await ready();
    tap("notify.type.T1");
    tap("notify.type.T3");
    await waitFor(() => expect(o.puts).toHaveLength(2));
    o.holdReads();
    await act(async () => o.puts[1].end(true));
    await act(async () => o.puts[0].end(false));
    await waitFor(() => expect(o.reads).toHaveLength(1));
    await act(async () => o.reads[0].release(json({ code: "X" }, 500)));
    await act(async () => undefined);
    expect(screen.getByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    // what the failed save restored (a types save restores the whole types object) stays; no read changes it
    expect(sw("notify.type.T3")).toBeChecked();
    expect(sw("notify.type.T1")).toBeChecked();
  });
});

describe("loading, errors", () => {
  it("shows a loading state first", async () => {
    stubBrowser();
    server(settings(), []);
    render(<NotificationSettings />);
    expect(document.querySelector('[data-state="loading"]')).not.toBeNull();
    await waitFor(() => expect(document.querySelector('[data-state="ready"]')).not.toBeNull());
  });

  it("a load failure says so with Probeer opnieuw, which reads again", async () => {
    stubBrowser();
    server(settings(), [], { "GET /api/notifications/devices": json({ code: "X" }, 500) });
    render(<NotificationSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(N()["notify.loadError"]);
    const s = server(settings(), [device()]);
    await userEvent.setup().click(screen.getByRole("button", { name: dictionaries.en.home.retry }));
    await waitFor(() => expect(screen.getByText(N()["notify.status.on.one"])).toBeInTheDocument());
    expect(s.puts).toHaveLength(0);
  });

  it("an unreachable backend (network error) is a load failure too", async () => {
    stubBrowser();
    server(settings(), [], { "GET /api/notifications/settings": new Error("offline") });
    render(<NotificationSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(N()["notify.loadError"]);
  });
});

describe("ADR 0031 A1: the server's answer is what shows", () => {
  it("renders the effective settings the PUT returns, not the optimistic state", async () => {
    stubBrowser();
    // the server clamps the cap to 1 whatever was asked
    server(settings(), [], { "PUT /api/notifications/settings": (body) => json({ ...(body as Settings), suggestedWeighCadence: "WEEKLY", dailyCap: 1 }) });
    await ready();
    const group = screen.getByRole("group", { name: N()["notify.cap.title"] });
    await userEvent.setup().click(within(group).getByRole("radio", { name: "3" }));
    await waitFor(() => expect(within(group).getByRole("radio", { name: "1" })).toBeChecked());
  });

  it("turning Weegmoment on from Uit lists the server's suggestion first (HOLD: Elke 2 weken)", async () => {
    stubBrowser();
    server(settings({ weighCadence: "OFF", suggestedWeighCadence: "BIWEEKLY" }), []);
    await ready();
    await userEvent.setup().click(screen.getByRole("button", { name: new RegExp(N()["notify.type.T2"]) }));
    const options = within(screen.getByLabelText(N()["notify.weigh.often"])).getAllByRole("option").map((o) => o.textContent);
    expect(options).toEqual(["Every 2 weeks", "Every week", "Off"]);
  });

  it("an expired pause stops showing when the page gets focus again", async () => {
    stubBrowser();
    server(settings({ pausedUntil: "2026-12-02T11:00:00" }), [device()]);
    await ready();
    expect(screen.getAllByText("Quiet until 11:00.").length).toBeGreaterThan(0);
    vi.setSystemTime(new Date(2026, 11, 2, 11, 30, 0));
    act(() => {
      window.dispatchEvent(new Event("focus"));
    });
    await waitFor(() => expect(screen.getByText(N()["notify.status.on.one"])).toBeInTheDocument());
  });
});
