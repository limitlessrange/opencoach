// V5-2 (ADR 0034 section 17): Instellingen > Weergave gets "Licht of donker" (3 choices) and "Kleur" (Volt, Flare, Pulse as swatch
// radios). A tap sets <html data-mode / data-theme> at once and PUTs; a failed PUT puts them back and says so.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { DisplaySettings } from "@/components/settings/DisplaySettings";
import { forgetDisplay, previewLook } from "@/lib/display";
import { dictionaries, setActiveLang, type Lang } from "@/lib/i18n";
import { json, problem, serve, type Routes } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";
import { decodeAdrCell } from "../adrCell";

const html = document.documentElement;
const view = (over: object = {}) => ({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT", ...over });
const writes = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls
    .filter((c) => ((c[1] as RequestInit | undefined)?.method ?? "GET") !== "GET")
    .map((c) => `${(c[1] as RequestInit).method} ${c[0]} ${String((c[1] as RequestInit).body ?? "")}`);
const server = (get: unknown, over: Routes = {}) => serve({ "GET /api/functions": json(functionsAllOn()), "GET /api/display": json(get), ...over });

beforeEach(() => {
  forgetDisplay();
  setActiveLang("en");
});
afterEach(() => {
  cleanup();
  setActiveLang("en");
  forgetDisplay();
});

describe("the two rows, with the ADR words", () => {
  it.each(["nl", "en"] as Lang[])("draws Licht of donker and Kleur with the exact %s words", async (lang) => {
    setActiveLang(lang);
    server(view());
    render(<DisplaySettings />);
    const w = dictionaries[lang].energy.words;
    const mode = await screen.findByRole("group", { name: w["display.mode"] });
    expect(within(mode).getAllByRole("button").map((b) => b.textContent)).toEqual([w["display.mode.system"], w["display.mode.dark"], w["display.mode.light"]]);
    expect(screen.getByText(w["display.mode.sub"])).toBeInTheDocument();
    const accent = screen.getByRole("radiogroup", { name: w["display.accent"] });
    expect(within(accent).getAllByRole("radio").map((r) => r.closest("label")?.textContent)).toEqual([w["display.accent.volt"], w["display.accent.flare"], w["display.accent.pulse"]]);
    expect(screen.getByText(w["display.accent.sub"])).toBeInTheDocument();
  });

  it("uses the web words of ADR 0034 section 17 verbatim (parsed from the ADR, in nl and en)", () => {
    const text = readFileSync(resolve(__dirname, "../../../docs/adr/0034-energy-balance.md"), "utf8");
    const start = text.indexOf("### 17. Amendment");
    expect(start).toBeGreaterThanOrEqual(0);
    const rows: Record<string, { nl: string; en: string }> = {};
    for (const line of text.slice(start, text.indexOf("## Consequences", start)).split("\n")) {
      const m = /^\| (display\.[a-z.]+) \| (.+) \| (.+) \|$/.exec(line);
      if (m) rows[m[1]] = { nl: decodeAdrCell(m[2].trim()), en: decodeAdrCell(m[3].trim()) };
    }
    expect(Object.keys(rows)).toHaveLength(10);
    for (const lang of ["nl", "en"] as Lang[]) {
      const words = dictionaries[lang].energy.words as Record<string, string>;
      for (const [key, row] of Object.entries(rows)) expect(words[key], `${lang} ${key}`).toBe(row[lang]);
    }
  });

  it("an old server without the keys shows Automatisch and Volt selected, and is not an error", async () => {
    setActiveLang("nl");
    server({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" });
    render(<DisplaySettings />);
    const w = dictionaries.nl.energy.words;
    expect(w["display.mode.system"]).toBe("Automatisch");
    expect(w["display.mode.sub"]).toBe("Automatisch volgt de instelling van je telefoon of computer.");
    expect(Object.keys(w)).not.toContain("display.mode.system.web");
    expect(await screen.findByRole("button", { name: "Automatisch" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Donker" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByRole("radio", { name: "Volt" })).toBeChecked();
    expect(screen.getByRole("radio", { name: "Flare" })).not.toBeChecked();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(html.dataset.mode).toBeUndefined();
    expect(html.dataset.theme).toBeUndefined();
  });

  it("shows what the server stored: Licht and Pulse", async () => {
    server(view({ colourMode: "LIGHT", accent: "PULSE" }));
    render(<DisplaySettings />);
    expect(await screen.findByRole("button", { name: "Light" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("radio", { name: "Pulse" })).toBeChecked();
    await waitFor(() => expect(html.dataset.mode).toBe("light")); // the GET's answer applies the attributes too
    expect(html.dataset.theme).toBe("pulse");
  });
});

describe("a change applies at once and is saved", () => {
  it("choosing Donker sets data-mode=dark and PUTs only colourMode", async () => {
    const fetch = server(view(), { "PUT /api/display": json(view({ colourMode: "DARK" })) });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Dark" }));
    expect(html.dataset.mode).toBe("dark");
    await waitFor(() => expect(screen.getByRole("button", { name: "Dark" })).toHaveAttribute("aria-pressed", "true"));
    expect(writes(fetch)).toEqual(['PUT /api/display {"colourMode":"DARK"}']);
    expect(document.cookie).toContain("gc-display=00DV");
    expect(html.dataset.mode).toBe("dark");
  });

  it("applies the attributes before the PUT has answered", async () => {
    let answer: (r: Response) => void = () => undefined;
    server(view(), { "PUT /api/display": (() => new Promise<Response>((r) => (answer = r))) as never });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Flare" }));
    expect(html.dataset.theme).toBe("flare"); // the PUT is still open
    expect(screen.getByRole("radio", { name: "Flare" })).toBeChecked();
    await act(async () => answer(json(view({ accent: "FLARE" }))));
    await waitFor(() => expect(document.cookie).toContain("gc-display=00SF"));
  });

  it("choosing Pulse sets data-theme=pulse and PUTs only accent; Volt takes the attribute off again", async () => {
    const fetch = server(view(), {
      "PUT /api/display": (body) => json(view(body as object)),
    });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Pulse" }));
    await waitFor(() => expect(document.cookie).toContain("gc-display=00SP"));
    expect(html.dataset.theme).toBe("pulse");
    await userEvent.click(screen.getByRole("radio", { name: "Volt" }));
    await waitFor(() => expect(html.dataset.theme).toBeUndefined());
    expect(writes(fetch)).toEqual(['PUT /api/display {"accent":"PULSE"}', 'PUT /api/display {"accent":"VOLT"}']);
  });

  it("each swatch is drawn from its own --sw token, so Volt does not show the chosen theme", () => {
    const css = readFileSync(resolve(__dirname, "../../components/settings/appearance.css"), "utf8");
    expect(css).toMatch(/\.ds-dot \{[^}]*background: var\(--sw-volt\)/);
    expect(css).toMatch(/\.ds-dot\[data-accent="flare"\] \{ background: var\(--sw-flare\); \}/);
    expect(css).toMatch(/\.ds-dot\[data-accent="pulse"\] \{ background: var\(--sw-pulse\); \}/);
    expect(css).not.toMatch(/#[0-9a-fA-F]{6}/);
  });
});

describe("a failed write", () => {
  it("puts the attributes back and shows the settings error (before the follow-up read answers)", async () => {
    let reads = 0;
    server(view({ colourMode: "LIGHT" }), {
      // the first read loads the page; the one a failed write sends never answers, so only the revert can put the attribute back
      "GET /api/display": (() => (++reads === 1 ? json(view({ colourMode: "LIGHT" })) : new Promise<Response>(() => undefined))) as never,
      "PUT /api/display": problem(500, "BOOM"),
    });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Dark" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.energy.words["display.failed"]);
    expect(html.dataset.mode).toBe("light"); // back to what the server has
    await waitFor(() => expect(screen.getByRole("button", { name: "Light" })).toHaveAttribute("aria-pressed", "true"));
    expect(screen.getByRole("button", { name: "Dark" })).toHaveAttribute("aria-pressed", "false");
  });

  it("a rejected accent goes back to the stored one (400 DISPLAY_INVALID)", async () => {
    server(view({ accent: "FLARE" }), { "PUT /api/display": problem(400, "DISPLAY_INVALID") });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("radio", { name: "Pulse" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(html.dataset.theme).toBe("flare");
    expect(screen.getByRole("radio", { name: "Flare" })).toBeChecked();
  });

  it("only the newest tap may revert: an older failure arriving after a newer success changes nothing", async () => {
    const answers: ((r: Response) => void)[] = [];
    let stored = view();
    server(view(), {
      "GET /api/display": (() => json(stored)) as never, // what the one read after a failed write sees: the newer save
      "PUT /api/display": (() => new Promise<Response>((r) => answers.push(r))) as never,
    });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Dark" }));
    await userEvent.click(screen.getByRole("button", { name: "Light" }));
    expect(html.dataset.mode).toBe("light");
    stored = view({ colourMode: "LIGHT" });
    await act(async () => answers[1](json(stored)));
    await act(async () => answers[0](problem(500, "BOOM")));
    expect(html.dataset.mode).toBe("light");
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("theme-color follows a mode tap (V5-2 F1)", () => {
  // what app/layout.tsx renders for the system mode: four entries, most specific first
  const SYSTEM_LIST = [
    ["(prefers-color-scheme: dark) and (prefers-contrast: more)", "#000000"],
    ["(prefers-color-scheme: light) and (prefers-contrast: more)", "#EBEFF4"],
    ["(prefers-color-scheme: dark)", "#0B0E14"],
    ["(prefers-color-scheme: light)", "#F2F5F8"],
  ] as const;
  const metas = () => [...document.head.querySelectorAll('meta[name="theme-color"]')] as HTMLMetaElement[];
  const contents = () => metas().map((m) => m.getAttribute("content"));
  beforeEach(() => {
    for (const [media, color] of SYSTEM_LIST) {
      const m = document.createElement("meta");
      m.name = "theme-color";
      m.setAttribute("media", media);
      m.content = color;
      document.head.append(m);
    }
  });
  afterEach(() => metas().forEach((m) => m.remove()));

  it("Donker with the OS light puts the dark colours in every tag (more contrast: black), and Licht the light ones", async () => {
    server(view(), { "PUT /api/display": (b) => json(view(b as object)) });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Dark" }));
    expect(contents()).toEqual(["#000000", "#000000", "#0B0E14", "#0B0E14"]);
    await userEvent.click(screen.getByRole("button", { name: "Light" }));
    expect(contents()).toEqual(["#EBEFF4", "#EBEFF4", "#F2F5F8", "#F2F5F8"]);
  });

  it("Automatisch gives every tag the colour its own media names again", async () => {
    server(view({ colourMode: "DARK" }), { "PUT /api/display": (b) => json(view(b as object)) });
    render(<DisplaySettings />);
    await waitFor(() => expect(contents()).toEqual(["#000000", "#000000", "#0B0E14", "#0B0E14"])); // the GET's mode applies too
    await userEvent.click(screen.getByRole("button", { name: "Automatic" }));
    expect(contents()).toEqual(SYSTEM_LIST.map(([, c]) => c));
  });

  it("a failed write restores the four media-based entries", async () => {
    let reads = 0;
    server(view(), {
      "GET /api/display": (() => (++reads === 1 ? json(view()) : new Promise<Response>(() => undefined))) as never,
      "PUT /api/display": problem(500, "BOOM"),
    });
    render(<DisplaySettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Dark" }));
    await screen.findByRole("alert");
    expect(contents()).toEqual(SYSTEM_LIST.map(([, c]) => c));
  });

  it("lib/themeColor.ts holds the four --bg tokens of globals.css", () => {
    const css = readFileSync(resolve(__dirname, "../../app/globals.css"), "utf8");
    const bg = (re: RegExp) => /--bg:\s*(#[0-9A-Fa-f]{6})/.exec(re.exec(css)?.[1] ?? "")?.[1].toUpperCase();
    const src = readFileSync(resolve(__dirname, "../../lib/themeColor.ts"), "utf8");
    const value = (k: string) => new RegExp(`${k}: "(#[0-9A-Fa-f]{6})"`).exec(src)?.[1].toUpperCase();
    expect(value("dark")).toBe(bg(/@media \(prefers-color-scheme: dark\)\s*\{\s*:root\s*\{([^}]*)\}/));
    expect(value("light")).toBe(bg(/\n:root\s*\{([^}]*)\}/));
    expect(value("darkIc")).toBe(bg(/@media \(prefers-contrast: more\) and \(prefers-color-scheme: dark\)\s*\{\s*:root\s*\{([^}]*)\}/));
    expect(value("lightIc")).toBe(bg(/@media \(prefers-contrast: more\)\s*\{\s*:root\s*\{([^}]*)\}/));
  });
});

describe("previewLook keeps large text", () => {
  it("never drops data-display=large that the server rendered, while the view has not loaded", () => {
    html.dataset.display = "large";
    previewLook({ colourMode: "DARK", accent: "FLARE" });
    expect(html.dataset.display).toBe("large");
    expect(html.dataset.mode).toBe("dark");
    expect(html.dataset.theme).toBe("flare");
    delete html.dataset.display;
    delete html.dataset.mode;
    delete html.dataset.theme;
  });

  it("with a loaded view the view's large text wins", async () => {
    server(view({ largeText: true }));
    render(<DisplaySettings />);
    await screen.findByRole("button", { name: "Dark" });
    previewLook({ colourMode: "LIGHT", accent: "VOLT" });
    expect(html.dataset.display).toBe("large");
  });
});
