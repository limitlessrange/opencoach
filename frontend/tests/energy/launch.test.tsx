// ADR 0034 section 1.3 and 1.5 (E8a): the `gc-display` cookie, the launch redirect of the root page (server side, no flash),
// the `<html data-display>` of the first paint, and the Vandaag tab that never redirects.
import { render, screen, waitFor } from "@testing-library/react";
import { isValidElement, type ReactElement } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";
import { FunctionsSeed } from "@/components/ui/FunctionsSeed";
import { dataDisplayOf, displayCookieValue, launchRedirect, parseDisplayCookie } from "@/lib/displayCookie";
import { json, serve } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

const jar = vi.hoisted(() => ({ values: {} as Record<string, string> }));
vi.mock("next/headers", () => ({ cookies: async () => ({ get: (name: string) => (name in jar.values ? { name, value: jar.values[name] } : undefined) }) }));
vi.mock("next/navigation", () => ({
  usePathname: () => "/",
  redirect: (to: string) => {
    throw new Error(`NEXT_REDIRECT ${to}`);
  },
}));
vi.mock("@/app/fonts", () => ({ fontVariables: "" }));
vi.mock("@/components/status/TodayView", () => ({ TodayView: () => <p>today view</p>, TodayLoading: () => <p>today loading</p> }));
vi.mock("@/components/auth/AuthGate", () => ({ AuthGate: () => null }));

beforeEach(() => {
  jar.values = {};
});

describe("the gc-display cookie", () => {
  it("parses the four characters (large text, effective start: 1 = ENERGY, mode S|D|L, accent V|F|P)", () => {
    expect(parseDisplayCookie("10SV")).toEqual({ largeText: true, startScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" });
    expect(parseDisplayCookie("01DF")).toEqual({ largeText: false, startScreen: "ENERGY", colourMode: "DARK", accent: "FLARE" });
    expect(parseDisplayCookie("11LP")).toEqual({ largeText: true, startScreen: "ENERGY", colourMode: "LIGHT", accent: "PULSE" });
    expect(parseDisplayCookie("00SV")).toEqual({ largeText: false, startScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" });
  });

  it("reads the two-character value of before V5-2 with the missing characters as S and V", () => {
    expect(parseDisplayCookie("10")).toEqual({ largeText: true, startScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" });
    expect(parseDisplayCookie("01")).toEqual({ largeText: false, startScreen: "ENERGY", colourMode: "SYSTEM", accent: "VOLT" });
    expect(parseDisplayCookie("11")).toMatchObject({ largeText: true, startScreen: "ENERGY" });
    expect(parseDisplayCookie("00")).toMatchObject({ largeText: false, startScreen: "TODAY" });
  });

  it("is null for a missing or malformed value, and a bad 3rd or 4th character reads as S / V", () => {
    for (const bad of [undefined, null, "", "1", "111", "12", "ab", "SV", "large=1&start=ENERGY", "10SVX"]) expect(parseDisplayCookie(bad)).toBeNull();
    expect(parseDisplayCookie("10XQ")).toEqual({ largeText: true, startScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" });
    expect(parseDisplayCookie("10DQ")).toMatchObject({ colourMode: "DARK", accent: "VOLT" });
    expect(parseDisplayCookie("10sv")).toMatchObject({ colourMode: "SYSTEM", accent: "VOLT" }); // lower case is not a letter of the format
  });

  it("round-trips through displayCookieValue (what the web writes is what the server reads)", () => {
    for (const largeText of [true, false])
      for (const startScreen of ["TODAY", "ENERGY"] as const)
        for (const colourMode of ["SYSTEM", "DARK", "LIGHT"] as const)
          for (const accent of ["VOLT", "FLARE", "PULSE"] as const)
            expect(parseDisplayCookie(displayCookieValue({ largeText, startScreen, colourMode, accent }))).toEqual({ largeText, startScreen, colourMode, accent });
    expect(displayCookieValue({ largeText: true, startScreen: "TODAY" })).toBe("10SV"); // a caller without the V5-2 keys writes S and V
    expect(displayCookieValue({ largeText: false, startScreen: "ENERGY", colourMode: "LIGHT", accent: "PULSE" })).toBe("01LP");
  });
});

describe("the launch", () => {
  it("the start screen opens Energie only on a launch", () => {
    const energy = "01";
    expect(launchRedirect("1", energy)).toBe("/energie");
    expect(launchRedirect(undefined, energy)).toBeNull(); // the Vandaag tab: `/` without launch
    expect(launchRedirect("0", energy)).toBeNull();
    expect(launchRedirect("1", "00")).toBeNull();
    expect(launchRedirect("1", undefined)).toBeNull(); // no cookie: Vandaag
  });

  it("the root page redirects on the server only for launch=1 with the Energie start screen", async () => {
    const { default: Today } = await import("@/app/page");
    jar.values["gc-display"] = "01";
    await expect(Today({ searchParams: Promise.resolve({ launch: "1" }) })).rejects.toThrow("NEXT_REDIRECT /energie");
    jar.values["gc-display"] = "00";
    expect(isValidElement(await Today({ searchParams: Promise.resolve({ launch: "1" }) }))).toBe(true);
  });

  it("the Vandaag tab always shows Vandaag: / without launch never redirects, whatever the start screen", async () => {
    const { default: Today } = await import("@/app/page");
    jar.values["gc-display"] = "11";
    const page = await Today({ searchParams: Promise.resolve({}) });
    expect(isValidElement(page)).toBe(true);
  });

  it("the Vandaag tab links to / (no launch parameter) and the manifest starts at /?launch=1", async () => {
    serve({ "GET /api/functions": json(functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" } })) });
    render(
      <FunctionsSeed flags={{ week: true, food: true, weight: true, energy: true }} start="ENERGY">
        <AppShell>
          <main>page</main>
        </AppShell>
      </FunctionsSeed>,
    );
    const hrefs = () => Array.from(document.querySelectorAll("nav ul a")).map((a) => a.getAttribute("href"));
    await waitFor(() => expect(hrefs()[0]).toBe("/energie")); // Energie is first while it is the start screen
    expect(hrefs()).toContain("/");
    expect(screen.getAllByRole("link").some((l) => (l.getAttribute("href") ?? "").includes("launch"))).toBe(false);
    const manifest = (await import("@/app/manifest")).default();
    expect(manifest.start_url).toBe("/?launch=1");
  });
});

describe("the cookie is written on a new device and cleared on logout", () => {
  const cookie = () => document.cookie.split("; ").find((c) => c.startsWith("gc-display="));

  it("large text sets data-display on the first paint from the cookie: cookie absent, then the first GET /api/display writes it", async () => {
    document.cookie = "gc-display=; path=/; max-age=0";
    expect(cookie()).toBeUndefined();
    serve({ "GET /api/display": json({ largeText: true, startScreen: "ENERGY", storedStartScreen: "ENERGY" }) });
    const { refreshDisplay } = await import("@/lib/display");
    await refreshDisplay();
    expect(cookie()).toBe("gc-display=11SV"); // an answer without the V5-2 keys (an old server) is S and V
    expect(document.documentElement.dataset.display).toBe("large");
  });

  it("a login reads /api/display even with a next, so the new device gets the cookie", async () => {
    document.cookie = "gc-display=; path=/; max-age=0";
    const fetch = serve({
      "GET /api/onboarding": json({ show: false, step: "WELCOME" }),
      "GET /api/display": json({ largeText: true, startScreen: "TODAY", storedStartScreen: "TODAY" }),
    });
    const { afterAuthUrl } = await import("@/lib/onboarding");
    expect(await afterAuthUrl("/week")).toBe("/week");
    expect(fetch.calls()).toContain("GET /api/display");
    expect(cookie()).toBe("gc-display=10SV");
  });

  it("a missing session (401 or the AuthGate) clears gc-display before the redirect to /login", async () => {
    document.cookie = "gc-display=11DF; path=/";
    document.documentElement.dataset.display = "large";
    document.documentElement.dataset.mode = "dark";
    document.documentElement.dataset.theme = "flare";
    const { nav, redirectOnUnauthenticated } = await import("@/lib/authRedirect");
    const to = vi.spyOn(nav, "to").mockImplementation(() => undefined);
    redirectOnUnauthenticated();
    expect(to).toHaveBeenCalledWith(expect.stringContaining("/login"));
    expect(cookie()).toBeUndefined();
    expect(document.documentElement.dataset.display).toBeUndefined();
    expect(document.documentElement.dataset.mode).toBeUndefined(); // the next person starts with the phone's mode and Volt
    expect(document.documentElement.dataset.theme).toBeUndefined();
    to.mockRestore();
  });

  it("logout clears gc-display and data-display: the next account on this browser starts in normal text", async () => {
    serve({ "GET /api/display": json({ largeText: true, startScreen: "ENERGY", storedStartScreen: "ENERGY" }), "POST /api/auth/logout": json({}) });
    const { refreshDisplay, lastDisplayView } = await import("@/lib/display");
    await refreshDisplay();
    expect(cookie()).toBe("gc-display=11SV");
    const { logout } = await import("@/lib/auth");
    await logout();
    expect(cookie()).toBeUndefined();
    expect(document.documentElement.dataset.display).toBeUndefined();
    expect(lastDisplayView()).toBeNull();
  });
});

describe("large text on the first paint", () => {
  const layout = async (cookie?: string) => {
    jar.values = cookie === undefined ? {} : { "gc-display": cookie };
    const { default: RootLayout } = await import("@/app/layout");
    const html = (await RootLayout({ children: null } as never)) as ReactElement<{ "data-display"?: string }>;
    return html;
  };

  it("large text sets data-display on the first paint from the cookie", async () => {
    expect((await layout("10")).props["data-display"]).toBe("large");
    expect((await layout("00")).props["data-display"]).toBeUndefined();
    expect((await layout("garbage")).props["data-display"]).toBeUndefined();
    expect((await layout(undefined)).props["data-display"]).toBeUndefined();
    expect(dataDisplayOf("11")).toBe("large");
  });
  it("the 4-character cookie also gives large text (data-display stays independent of mode and accent)", async () => {
    expect((await layout("10DF")).props["data-display"]).toBe("large");
    expect((await layout("01LP")).props["data-display"]).toBeUndefined();
  });
});

describe("colour mode and accent on the first paint (V5-2)", () => {
  type Props = { "data-mode"?: string; "data-theme"?: string };
  const html = async (cookie?: string) => {
    jar.values = cookie === undefined ? {} : { "gc-display": cookie };
    const { default: RootLayout } = await import("@/app/layout");
    return ((await RootLayout({ children: null } as never)) as ReactElement<Props>).props;
  };
  const colours = async (cookie?: string) => {
    jar.values = cookie === undefined ? {} : { "gc-display": cookie };
    const { generateViewport } = await import("@/app/layout");
    return ((await generateViewport()).themeColor ?? []) as { media?: string; color: string }[];
  };

  it.each([
    ["10DF", "dark", "flare"],
    ["01LP", "light", "pulse"],
    ["00SV", undefined, undefined],
    ["00DV", "dark", undefined],
    ["00SP", undefined, "pulse"],
  ])("renders data-mode / data-theme for %s", async (cookie, mode, theme) => {
    const p = await html(cookie);
    expect(p["data-mode"]).toBe(mode);
    expect(p["data-theme"]).toBe(theme);
  });

  it("a 2-character, missing or malformed cookie renders neither attribute", async () => {
    for (const c of ["10", "01", undefined, "garbage", ""]) {
      const p = await html(c);
      expect(p["data-mode"], String(c)).toBeUndefined();
      expect(p["data-theme"], String(c)).toBeUndefined();
    }
  });

  it("theme-color follows the system with four entries, most specific first, while the mode is the system's", async () => {
    for (const c of [undefined, "00SV", "00SF", "10"]) {
      const list = await colours(c);
      expect(list.map((e) => e.color), String(c)).toEqual(["#000000", "#EBEFF4", "#0B0E14", "#F2F5F8"]);
      expect(list.every((e) => e.media?.includes("prefers-color-scheme")), String(c)).toBe(true);
    }
  });

  it("a forced mode lists only that mode's colour (normal and increased contrast)", async () => {
    expect(await colours("00DV")).toEqual([{ media: "(prefers-contrast: more)", color: "#000000" }, { color: "#0B0E14" }]);
    expect(await colours("00LF")).toEqual([{ media: "(prefers-contrast: more)", color: "#EBEFF4" }, { color: "#F2F5F8" }]);
  });
});
