import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";
import { PRIMARY } from "./ui/primary";

// Guards design v5 "Floodlight" (docs/design/v5/system.md, binding for the web from V5-1; v4's type, space and shell stay)
// and its V5-3 "Floodlight & Cobalt" revision (docs/design/v5/v5-3-floodlight-cobalt.md: slate/cobalt/cyan/volt day ladder,
// focus inside the day hero is the day's ink): one face (Archivo), the v5 §2 tokens in light, dark and increased contrast,
// the accent only where §2.7 says, no v1 palette or serif left behind.
const frontend = join(__dirname, "..");

/** Every file under app/ and components/ with one of the extensions, as [path relative to frontend/, content]. */
function sources(exts: string[]): [string, string][] {
  const out: [string, string][] = [];
  const walk = (dir: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const path = join(dir, entry.name);
      if (entry.isDirectory()) walk(path);
      else if (exts.some((e) => entry.name.endsWith(e))) out.push([relative(frontend, path), readFileSync(path, "utf8")]);
    }
  };
  walk(join(frontend, "app"));
  walk(join(frontend, "components"));
  return out;
}

const stylesheets = sources([".css"]);
const code = sources([".ts", ".tsx"]);
const globals = readFileSync(join(frontend, "app/globals.css"), "utf8");
const block = (re: RegExp) => re.exec(globals)?.[1] ?? "";
const light = block(/\n:root\s*\{([^}]*)\}/);
const dark = block(/@media \(prefers-color-scheme: dark\)\s*\{\s*:root\s*\{([^}]*)\}/);
const lightIc = block(/@media \(prefers-contrast: more\)\s*\{\s*:root\s*\{([^}]*)\}/);
const darkIc = block(/@media \(prefers-contrast: more\) and \(prefers-color-scheme: dark\)\s*\{\s*:root\s*\{([^}]*)\}/);

describe("one look, no prototype scaffolding", () => {
  it("finds the stylesheets it guards", () => {
    const paths = stylesheets.map(([p]) => p);
    for (const expected of ["app/globals.css", "app/ui.css", "app/settings/settings.css"]) {
      expect(paths).toContain(expected);
    }
  });

  it("has no data-direction selector, attribute or switch anywhere in app/ or components/", () => {
    for (const [path, src] of [...stylesheets, ...code]) {
      expect(src, path).not.toMatch(/data-direction|dataset\.direction|gc-direction|\?direction=/);
    }
  });

  it("declares exactly one face, Archivo with its width axis, self-hosted by next/font", () => {
    const fonts = readFileSync(join(frontend, "app/fonts.ts"), "utf8");
    expect(fonts).toMatch(/import \{ Archivo \} from "next\/font\/google"/);
    expect(fonts.match(/\bArchivo\(/g)).toHaveLength(1);
    expect(fonts).toMatch(/axes: \["wdth"\]/);
    expect(fonts).toMatch(/display: "swap"/);
    expect(fonts).not.toMatch(/Newsreader|Plex|Recursive|next\/font\/local/);
  });

  it("leaves no serif face and no v1 colour token anywhere", () => {
    for (const [path, src] of [...stylesheets, ...code]) {
      expect(src, path).not.toMatch(/Newsreader|IBM Plex|font-newsreader|font-plex|Georgia|--font-display/);
      expect(src, path).not.toMatch(/--c-(bg|surface|ink|rule|line|accent|focus|ready|moderate|easy|better|worse|spark|ref|viz|band)\b/);
    }
  });
});

describe("tokens (v5 system.md §2) in :root: light, dark, increased contrast", () => {
  // [token, dark, light, dark IC, light IC] exactly as in the v5 tables (§2.1 neutrals, §2.2 accent Volt, §2.3 day ramp,
  // §2.4 domains), typed from the spec, not from the CSS, so a typo in either side fails.
  const table: [string, string, string, string, string][] = [
    ["--bg", "#0B0E14", "#F2F5F8", "#000000", "#EBEFF4"],
    ["--surface", "#131822", "#FFFFFF", "#0E1219", "#FFFFFF"],
    ["--surface2", "#1C2230", "#E6EBF1", "#181E29", "#E0E6EE"],
    ["--hair", "#252C3B", "#D5DCE5", "#66718A", "#8A94A3"],
    ["--edge", "#6E7A90", "#74808F", "#BFC8D6", "#454E5D"],
    ["--ink", "#F2F5FA", "#0B0E14", "#FFFFFF", "#000000"],
    ["--ink2", "#B8C1D1", "#444C5C", "#DCE2EC", "#2A303C"],
    ["--ink3", "#929CAE", "#5A6374", "#C5CCD8", "#3A4250"],
    // V5-3 §2.5 (Ink & volt): in light and light IC the fill IS the mode's ink and the label the theme's hue (volt); dark unchanged
    ["--accent", "#CBFF33", "#0B0E14", "#CBFF33", "#000000"],
    ["--on-accent", "#0B0E14", "#CBFF33", "#000000", "#CBFF33"],
    ["--accent-text", "#CBFF33", "#3D5C00", "#D6FF5C", "#273A00"],
    ["--accent-tint", "#262E0E", "#EEF8D2", "#2B350C", "#E6F3C2"],
    // V5-3 step 2 (v5-3-floodlight-cobalt.md §4.3): the ladder slate, cobalt, cyan, volt; `ink` is the mode's ink on every day
    ["--day-rust-fill", "#161B26", "#E6EAF2", "#10151F", "#E6EAF2"],
    ["--day-rust-ink", "#F2F5FA", "#0B0E14", "#FFFFFF", "#000000"],
    ["--day-rust-ink2", "#ADB1B9", "#3F424A", "#C9CACD", "#131314"],
    ["--day-rust-sig", "#7E8BAE", "#4C6294", "#AFBEDF", "#384A75"],
    ["--day-rustig-fill", "#112238", "#DCEBFA", "#0B1B2F", "#DCEBFA"],
    ["--day-rustig-ink", "#F2F5FA", "#0B0E14", "#FFFFFF", "#000000"],
    ["--day-rustig-ink2", "#ACB4C0", "#3D434B", "#C8CCD2", "#111315"],
    ["--day-rustig-sig", "#5CB8FF", "#175D9B", "#9CD4FC", "#07447C"],
    ["--day-gewoon-fill", "#0E2930", "#D6F3F5", "#07222A", "#D6F3F5"],
    ["--day-gewoon-ink", "#F2F5FA", "#0B0E14", "#FFFFFF", "#000000"],
    ["--day-gewoon-ink2", "#ACB7BC", "#3B444A", "#C8CED0", "#101415"],
    ["--day-gewoon-sig", "#A6E6EE", "#0E5C63", "#ABE6ED", "#16434B"],
    ["--day-goed-fill", "#1D2E08", "#E4FAAD", "#182806", "#E4FAAD"], // the floodlight: dark `sig` IS the accent (accepted collision, §2.1)
    ["--day-goed-ink", "#F2F5FA", "#0B0E14", "#FFFFFF", "#000000"],
    ["--day-goed-ink2", "#B0B9B0", "#3E463B", "#CBD0C8", "#12150B"],
    ["--day-goed-sig", "#CBFF33", "#355202", "#CBFF33", "#273D03"],
    // V5-3 step 3 (v5-3-floodlight-cobalt.md §2.4, §4.4): three tones, cobalt (sleep, bb, weight), cyan (hrv), lime (rhr, load, food)
    ["--sleep", "#7099FF", "#194BCE", "#87B1FD", "#0D37AB"],
    ["--sleep-tint", "#1D263B", "#EEF3FD", "#1C2533", "#F4F7FC"],
    ["--hrv", "#23D4D4", "#077A87", "#2AC3BB", "#005E66"],
    ["--hrv-tint", "#172F35", "#F0F5F6", "#16272C", "#F5F8F8"],
    ["--rhr", "#96DC2C", "#4C7C00", "#96DC2C", "#2C5C0A"],
    ["--rhr-tint", "#223121", "#F2F6EF", "#1E2A22", "#F6F8F5"],
    ["--bb", "#7099FF", "#194BCE", "#87B1FD", "#0D37AB"],
    ["--bb-tint", "#1D263B", "#EEF3FD", "#1C2533", "#F4F7FC"],
    ["--load", "#96DC2C", "#4C7C00", "#96DC2C", "#2C5C0A"],
    ["--load-tint", "#223121", "#F2F6EF", "#1E2A22", "#F6F8F5"],
    ["--food", "#96DC2C", "#4C7C00", "#96DC2C", "#2C5C0A"],
    ["--food-tint", "#223121", "#F2F6EF", "#1E2A22", "#F6F8F5"],
    ["--weight", "#7099FF", "#194BCE", "#87B1FD", "#0D37AB"],
    ["--weight-tint", "#1D263B", "#EEF3FD", "#1C2533", "#F4F7FC"],
  ];

  it("maps metrics to three data tones in every one of the 12 palette blocks (V5-3 §2.4): sleep=bb=weight cobalt, rhr=load=food lime, hrv cyan", () => {
    const blocks = [...globals.matchAll(/\{([^{}]*--sleep:[^{}]*)\}/g)].map((m) => m[1]);
    expect(blocks).toHaveLength(12);
    const get = (body: string, name: string) => new RegExp(`(?<![\\w-])--${name}:\\s*(#[0-9A-Fa-f]{6})`).exec(body)?.[1];
    for (const body of blocks) {
      for (const suffix of ["", "-tint"]) {
        const [sleep, bb, weight, rhr, load, food, hrv] = ["sleep", "bb", "weight", "rhr", "load", "food", "hrv"].map((m) => get(body, m + suffix));
        expect(sleep).toBeDefined();
        expect(bb).toBe(sleep);
        expect(weight).toBe(sleep);
        expect(load).toBe(rhr);
        expect(food).toBe(rhr);
        expect(hrv).toBeDefined();
        expect(hrv).not.toBe(sleep);
        expect(hrv).not.toBe(rhr);
        expect(rhr).not.toBe(sleep);
      }
    }
  });

  it("the 14 data tokens hold the table's values in all 12 palette blocks: 12 blocks, exactly the 4 mode columns", () => {
    const names = table.map(([n]) => n).filter((n) => /^--(sleep|hrv|rhr|bb|load|food|weight)(-tint)?$/.test(n));
    expect(names).toHaveLength(14);
    const blocks = [...globals.matchAll(/\{([^{}]*--sleep:[^{}]*)\}/g)].map((m) => m[1]);
    expect(blocks).toHaveLength(12);
    const tuple = (body: string) => names.map((n) => new RegExp(`(?<![\\w-])${n}:\\s*(#[0-9A-Fa-f]{6})`).exec(body)?.[1]?.toUpperCase()).join(",");
    const columns = [1, 2, 3, 4].map((c) => names.map((n) => table.find(([t]) => t === n)![c].toUpperCase()).join(","));
    const counts = new Map<string, number>();
    for (const b of blocks) counts.set(tuple(b), (counts.get(tuple(b)) ?? 0) + 1);
    expect([...counts.keys()].sort()).toEqual([...columns].sort());
    expect([...counts.values()].reduce((a, b) => a + b, 0)).toBe(12);
  });

  it("has the 42 colour tokens of §8, each with four values", () => {
    expect(table).toHaveLength(42);
    for (const [name, mode] of [["light", light], ["dark", dark], ["light IC", lightIc], ["dark IC", darkIc]] as const) {
      const hex = [...mode.matchAll(/(?<![\w-])(--[a-z0-9-]+):\s*#[0-9a-fA-F]{6}\b/g)].map((m) => m[1]).filter((n) => n !== "--accent-press"); // the light pressed fill (V5-3 §2.5) is a rule, not a colour token
      expect(hex.sort(), name).toEqual(table.map(([n]) => n).sort());
    }
  });

  it("removes band, band-bg and edge-bg: no declaration and no reader anywhere (v5 §2)", () => {
    expect(globals).not.toMatch(/(?<![\w-])--(band|band-bg|edge-bg):/);
    for (const [path, src] of [...stylesheets, ...code]) expect(src, path).not.toMatch(/var\(--(band|band-bg|edge-bg)\)/);
  });

  it("the accent is the one interaction colour of v5 §2.7: focus is accent-text except inside the day hero (V5-3 §2.1 rule 2), selection is accent-tint", () => {
    expect(light).toMatch(/--focus: var\(--accent-text\);/);
    expect(globals).toMatch(/::selection \{[^}]*background: var\(--accent-tint\)/);
    // the ONE scoped override (V5-3 §2.1 rule 2): `--focus` is declared nowhere else but :root and the day hero
    const decls = [...stylesheets.flatMap(([path, src]) => [...src.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [path, m[1].trim().replace(/\s+/g, " "), m[2]] as const))]
      .filter(([, , body]) => /(?<![\w-])--focus\s*:/.test(body));
    expect(decls.map(([path, selector]) => `${path} :: ${selector}`).sort()).toEqual([
      "app/globals.css :: :root",
      "components/status/status.css :: .v3-verdict[data-day]",
    ]);
  });

  it("inside the day hero the focus ring is the day's ink; the pending hero (no data-day) keeps accent-text (V5-3 §2.1 rule 2)", () => {
    const status = readFileSync(join(frontend, "components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
    expect(status).toMatch(/\.v3-verdict\[data-day\]\s*\{\s*--focus:\s*var\(--day-ink\);\s*\}/);
    // no override on the bare hero, and none keyed to a single state: the pending hero inherits `--focus: var(--accent-text)`
    expect(status).not.toMatch(/\.v3-verdict\s*\{[^}]*--focus:/);
    expect(status).not.toMatch(/\.v3-verdict\[data-day="[a-z]+"\]\s*\{[^}]*--focus:/);
  });

  it("the Gereedheid link's focus ring is drawn inside its box, so the -8px margin cannot push it past the hero's rounded corner (V5-3 review)", () => {
    const status = readFileSync(join(frontend, "components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
    expect(status).toMatch(/\.v3-verdict \.v3-score:focus-visible\s*\{\s*outline-offset:\s*-2px;\s*\}/);
  });

  it("fills with the accent only on the primary buttons and the selected tab / sidebar item, never in a plot", () => {
    const rules = (src: string) => [...src.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim().replace(/\s+/g, " "), m[2]] as const);
    const allowed = [PRIMARY.join(", "),".ui-tabs a[aria-current]", ".ui-tabs a[aria-current], .ui-nav-settings[aria-current]", ".en-primary"];
    let seen = 0;
    for (const [path, src] of stylesheets) {
      for (const [selector, body] of rules(src)) {
        if (!/var\(--(accent|on-accent)\)/.test(body)) continue;
        if (path === "app/globals.css") continue; // the token definitions themselves
        seen++;
        expect(allowed, `${path} :: ${selector}`).toContain(selector);
        expect(selector, selector).not.toMatch(/\.ui-chart|\.v3-mini|\.v3-chart|\.v4-track|svg/);
      }
    }
    expect(seen).toBeGreaterThanOrEqual(3);
  });

  it("keeps hex colours out of every stylesheet and source file but the token block (and the three files that need a literal)", () => {
    const literal = /#[0-9a-fA-F]{6}\b/;
    const allowed = new Set(["app/globals.css", "app/layout.tsx", "app/manifest.ts", "app/apple-icon.tsx"]);
    for (const [path, src] of [...stylesheets, ...code]) {
      if (allowed.has(path)) continue;
      expect(src, path).not.toMatch(literal);
    }
  });

  it("<meta name=theme-color> is `bg` of the effective mode: the four values are the four --bg tokens", () => {
    const layout = readFileSync(join(frontend, "app/layout.tsx"), "utf8");
    // the system-following list (the forced-mode lists of V5-2 are checked in tests/settings/appearance.test.tsx)
    const entries = [...layout.matchAll(/\{ media: "(\(prefers-color-scheme[^"]+)", color: "(#[0-9A-Fa-f]{6})" \}/g)].map((m) => [m[1], m[2].toUpperCase()] as const);
    const bg = (block: string) => /(?<![\w-])--bg:\s*(#[0-9A-Fa-f]{6})/.exec(block)?.[1].toUpperCase();
    expect(Object.fromEntries(entries)).toEqual({
      "(prefers-color-scheme: dark) and (prefers-contrast: more)": bg(darkIc),
      "(prefers-color-scheme: light) and (prefers-contrast: more)": bg(lightIc),
      "(prefers-color-scheme: dark)": bg(dark),
      "(prefers-color-scheme: light)": bg(light),
    });
    // the manifest has no mode: the light `bg`
    const manifest = readFileSync(join(frontend, "app/manifest.ts"), "utf8");
    expect(manifest).toContain(`theme_color: "${bg(light)}"`);
  });

  it.each(table)("%s has its four values", (name, d, l, dic, lic) => {
    const value = (src: string) => new RegExp(`(?<![\\w-])${name}:\\s*(#[0-9A-Fa-f]{6})`).exec(src)?.[1]?.toUpperCase();
    expect(value(light)).toBe(l);
    expect(value(dark)).toBe(d);
    expect(value(lightIc)).toBe(lic);
    expect(value(darkIc)).toBe(dic);
  });

  it("themes (V5-2) can swap just the four accent tokens: they sit in every mode block, nothing else depends on a theme", () => {
    for (const [name, mode] of [["light", light], ["dark", dark], ["light IC", lightIc], ["dark IC", darkIc]] as const) {
      for (const t of ["--accent", "--on-accent", "--accent-text", "--accent-tint"]) expect(mode, `${name} ${t}`).toMatch(new RegExp(`(?<![\\w-])${t}:`));
    }
  });

  // V5-2 (system.md §2.2, §3): the theme blocks, typed from the spec: [accent, on-accent, accent-text, accent-tint] per
  // [dark, light, dark IC, light IC].
  const themes: Record<string, Record<"dark" | "light" | "darkIc" | "lightIc", [string, string, string, string]>> = {
    flare: {
      dark: ["#FF7A1A", "#0B0E14", "#F08944", "#33200F"],
      light: ["#0B0E14", "#FF7A1A", "#91380E", "#FDE9D9"],
      darkIc: ["#F08944", "#000000", "#F2AF90", "#3A240F"],
      lightIc: ["#000000", "#F08944", "#5F2D16", "#FCE3CF"],
    },
    pulse: {
      dark: ["#FD70A7", "#0B0E14", "#FD70A7", "#36142A"],
      light: ["#0B0E14", "#FD70A7", "#C2185F", "#FCE4EF"],
      darkIc: ["#FF5C89", "#000000", "#FF9ACB", "#3D1630"],
      lightIc: ["#000000", "#FF5C89", "#76183C", "#FADCE9"],
    },
  };
  const stripped = globals.replace(/\/\*[\s\S]*?\*\//g, "");
  /** Every rule as [selector, declarations]; @media wrappers are flattened (the inner rule is matched on its own). */
  const flat = [...stripped.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim().replace(/\s+/g, " "), m[2]] as const);
  const decl = (body: string) => Object.fromEntries([...body.matchAll(/(--[a-z0-9-]+):\s*([^;]+);/g)].map((m) => [m[1], m[2].trim()]));
  const themeRules = flat.filter(([sel]) => sel.includes("data-theme"));

  it("theme blocks set ONLY --accent, --on-accent, --accent-text and --accent-tint, nothing else inside them", () => {
    expect(themeRules.length).toBeGreaterThanOrEqual(24); // 2 themes x (4 OS-following + 4 forced mode + 4 large)
    for (const [sel, body] of themeRules) {
      expect(Object.keys(decl(body)).sort(), sel).toEqual(["--accent", "--accent-text", "--accent-tint", "--on-accent"]);
      expect(body.replace(/--[a-z0-9-]+:\s*[^;]+;/g, "").trim(), sel).toBe(""); // no other kind of property either
    }
  });

  it.each(Object.entries(themes))("%s has its four values in each mode: OS-following, forced mode and large text", (name, modes) => {
    const values = (sel: string) => {
      const found = flat.filter(([s]) => s === sel).map(([, b]) => decl(b));
      expect(found.length, sel).toBeGreaterThan(0);
      return found.map((d) => [d["--accent"], d["--on-accent"], d["--accent-text"], d["--accent-tint"]]);
    };
    const t = `html[data-theme="${name}"]`;
    // the same selector is used by two blocks when a media query splits it: every one of them must be a known palette
    const known = Object.values(modes);
    for (const sel of [t, `${t}[data-mode="dark"]`, `${t}[data-mode="light"]`, `${t}[data-display="large"]`, `${t}[data-mode="dark"][data-display="large"]`, `${t}[data-mode="light"][data-display="large"]`]) {
      for (const v of values(sel)) expect(known, sel).toContainEqual(v);
    }
    expect(values(`${t}[data-mode="dark"]`)).toEqual([modes.dark, modes.darkIc]);
    expect(values(`${t}[data-mode="light"]`)).toEqual([modes.light, modes.lightIc]);
    expect(values(`${t}[data-mode="dark"][data-display="large"]`)).toEqual([modes.darkIc]);
    expect(values(`${t}[data-mode="light"][data-display="large"]`)).toEqual([modes.lightIc]);
    expect(values(`${t}[data-display="large"]`)).toEqual([modes.lightIc, modes.darkIc]);
    expect(values(t)).toEqual([modes.light, modes.dark, modes.lightIc, modes.darkIc]);
  });

  it("html[data-mode] blocks carry the dark / light palettes and their IC twins; the large copies carry the IC palette", () => {
    const rules = (sel: string) => flat.filter(([s]) => s === sel).map(([, b]) => decl(b));
    // the colour tokens of an OS block (hex values and the two edge rules); type, space and --edge-w stay with the OS blocks
    const colours = (block: string) => Object.fromEntries(Object.entries(decl(block)).filter(([k, v]) => v.startsWith("#") || k === "--accent-press" || k === "--on-accent-press"));
    const [forcedDark, forcedDarkIc] = rules('html[data-mode="dark"]');
    const [forcedLight, forcedLightIc] = rules('html[data-mode="light"]');
    expect(Object.keys(forcedDark).length).toBe(44);
    expect(forcedDark).toEqual(colours(dark));
    expect(forcedLight).toEqual(colours(light));
    expect(forcedDarkIc).toEqual(colours(darkIc));
    expect(forcedLightIc).toEqual(colours(lightIc));
    expect(rules('html[data-mode="dark"][data-display="large"]')).toEqual([forcedDarkIc]);
    expect(rules('html[data-mode="light"][data-display="large"]')).toEqual([forcedLightIc]);
  });

  it("the mode and theme blocks come after the :root blocks and win by specificity: attribute selectors on html, never !important", () => {
    expect(stripped).not.toMatch(/!important/);
    const first = (needle: string) => stripped.indexOf(needle);
    expect(first('html[data-mode="dark"] {')).toBeGreaterThan(first(':root[data-display="large"]'));
    expect(first('html[data-theme="flare"] {')).toBeGreaterThan(first('html[data-mode="light"][data-display="large"] {'));
  });

  it("the Kleur swatches (--sw-*) equal each theme's hue (dark accent, light on-accent) for normal and increased contrast, and Volt's", () => {
    const sw = (re: RegExp) => decl(re.exec(stripped)?.[1] ?? "");
    const normal = sw(/\n:root \{( --sw-volt[^}]*)\}/);
    const ic = sw(/@media \(prefers-contrast: more\) \{ :root \{( --sw-[^}]*)\} \}/);
    const large = sw(/:root\[data-display="large"\] \{( --sw-[^}]*)\}/);
    expect(normal).toEqual({ "--sw-volt": "#CBFF33", "--sw-flare": themes.flare.dark[0], "--sw-pulse": themes.pulse.dark[0] });
    // §2.5: in light the hue moved from `accent` to `on-accent`; the swatch is the hue in every mode
    expect(themes.flare.light[1]).toBe(themes.flare.dark[0]);
    expect(themes.pulse.light[1]).toBe(themes.pulse.dark[0]);
    expect(ic).toEqual({ "--sw-flare": themes.flare.lightIc[1], "--sw-pulse": themes.pulse.lightIc[1] });
    expect(themes.flare.darkIc[0]).toBe(themes.flare.lightIc[1]);
    expect(themes.pulse.darkIc[0]).toBe(themes.pulse.lightIc[1]);
    expect(large).toEqual(ic);
    expect(light).toContain("--accent: #0B0E14;");
    expect(light).toContain("--on-accent: #CBFF33;");
  });

  it("no mode draws an edge on the Primary or the selected tab: --accent-edge exists nowhere (V5-3 §2.5)", () => {
    expect(globals).not.toContain("accent-edge");
    for (const sheet of ["app/ui.css", "app/globals.css"]) {
      expect(readFileSync(join(frontend, sheet), "utf8"), sheet).not.toContain("--accent-edge");
    }
  });

  it("Ink & volt (V5-3 §2.5): light and light IC Primary is the mode's ink with the volt label; pressed #2A303C in light, the fill itself in light IC", () => {
    expect(decl(light)["--accent"]).toBe("#0B0E14");
    expect(decl(light)["--on-accent"]).toBe("#CBFF33");
    expect(decl(light)["--accent"]).toBe(decl(light)["--ink"]); // the invariant: the fill is the mode's ink
    expect(decl(lightIc)["--accent"]).toBe("#000000");
    expect(decl(lightIc)["--on-accent"]).toBe("#CBFF33");
    expect(decl(lightIc)["--accent"]).toBe(decl(lightIc)["--ink"]);
    expect(decl(light)["--accent-press"]).toBe("#2A303C");
    expect(decl(lightIc)["--accent-press"]).toBe("var(--accent)"); // R1: scale only
    expect(decl(dark)["--accent-press"]).toBe("var(--accent)");
    expect(decl(darkIc)["--accent-press"]).toBe("var(--accent)");
    for (const [name, mode] of [["light", light], ["dark", dark], ["light IC", lightIc], ["dark IC", darkIc]] as const) {
      expect(decl(mode)["--on-accent-press"], name).toBe("var(--on-accent)");
    }
    // every palette block that sets a press fill sets the label with it, and #2A303C appears only in the two light blocks
    const pressDecls = flat.filter(([, b]) => b.includes("--accent-press:"));
    expect(pressDecls.length).toBe(12);
    for (const [sel, b] of pressDecls) expect(decl(b)["--on-accent-press"], sel).toBe("var(--on-accent)");
    expect(pressDecls.filter(([, b]) => decl(b)["--accent-press"] === "#2A303C").length).toBe(2); // :root and html[data-mode="light"]
  });

  it("increased contrast makes band edges solid 2 px (must-fix 8)", () => {
    expect(light).toMatch(/--edge-w: 1px;/);
    expect(light).toMatch(/--edge-dash: 3 2;/);
    expect(lightIc).toMatch(/--edge-w: 2px;/);
    expect(lightIc).toMatch(/--edge-dash: none;/);
  });

  it("sets Archivo with system fallbacks and the numeral width", () => {
    expect(light).toMatch(/--font-text:\s*var\(--font-archivo\),[^;]*sans-serif;/);
    expect(globals).toMatch(/\.num \{[^}]*font-variant-numeric: tabular-nums lining-nums;[^}]*font-stretch: 84%;/);
  });

  it("defines the type, radius and spacing tokens the rules are written against", () => {
    for (const name of ["--fs-score", "--fs-large-title", "--fs-call", "--fs-readout", "--r-panel", "--r-control", "--r-inner", "--sp-7", "--gutter"]) {
      expect(light, name).toContain(`${name}:`);
    }
  });

  it("sets the v4 §3 type roles: verdict 33 / 48, lede 28 / 36, answer word 25 / 30; radii panel 20, control 12", () => {
    const wide = /@media \(min-width: 900px\)\s*\{\s*:root\s*\{([^}]*)\}/.exec(globals)?.[1] ?? "";
    expect(light).toMatch(/--fs-verdict: 2\.0625rem;/);
    expect(wide).toMatch(/--fs-verdict: 3rem;/);
    expect(light).toMatch(/--fs-lede: 1\.75rem;/);
    expect(wide).toMatch(/--fs-lede: 2\.25rem;/);
    expect(light).toMatch(/--fs-word: 1\.5625rem;/);
    expect(wide).toMatch(/--fs-word: 1\.875rem;/);
    expect(light).toMatch(/--r-panel: 20px;/);
    expect(light).toMatch(/--r-control: 12px;/);
    expect(wide).toMatch(/--gutter: 40px;/);
  });
});

describe("control boundaries (WCAG 1.4.11)", () => {
  /** Every rule as [selector, declarations]; good enough for our flat stylesheets (no nesting). */
  const rules = (src: string) =>
    [...src.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim(), m[2]] as const);

  it.each(stylesheets)("%s borders no button, input, select or textarea with the decorative hairline", (_path, src) => {
    for (const [selector, body] of rules(src)) {
      if (!/\b(button|input|select|textarea)\b|Button\b|\.dayStep|\.todayButton/.test(selector)) continue;
      // an inactive control is exempt from 1.4.11, but only the disabled Secondary's own rule (§12): a 1 px `hair` outline
      if (/:disabled$/.test(selector) && /(^|;)\s*border: 1px solid var\(--hair\);/.test(body)) continue;
      expect(body, selector).not.toMatch(/border[^:]*:[^;]*var\(--hair\)/);
    }
  });
});

describe("one focus ring", () => {
  it("every focus outline in every stylesheet is the 2 px one", () => {
    const rings = stylesheets.flatMap(([path, src]) =>
      [...src.matchAll(/outline:\s*([^;]*--focus[^;]*);/g)].map((m) => [path, m[1].trim()]),
    );
    expect(rings.length).toBeGreaterThanOrEqual(1);
    for (const [path, ring] of rings) expect(ring, path).toBe("2px solid var(--focus)");
  });
});

describe("design-anti-patterns.md in every stylesheet", () => {
  // v4 §3 tightens the verdict and lede (negative tracking); letter-spaced (positive) labels stay out.
  it.each(stylesheets)("%s has no uppercase, gradient or positive letter-spacing", (_path, src) => {
    expect(src).not.toMatch(/text-transform:\s*uppercase|gradient\(/);
    for (const m of src.matchAll(/letter-spacing:\s*([^;]*);/g)) expect(m[1].trim(), "letter-spacing").toMatch(/^(-[\d.]+em|0|normal)$/);
  });

  // v4 §4: elevation only on floating chrome, and the web has none (D22: the phone bar is flat, no capsule or shadow).
  // Every box-shadow is a ring (0 0 0 n, or inset): a hairline drawn without changing the layout.
  it.each(stylesheets)("%s has no elevation at all", (_path, src) => {
    for (const m of src.matchAll(/box-shadow:\s*([^;]*);/g)) {
      const v = m[1].trim();
      const ring = /^(none|((inset\s+)?0 0 0 [\d.]+px [^,]+|inset [^,]+)(,\s*((inset\s+)?0 0 0 [\d.]+px [^,]+|inset [^,]+))*)$/.test(v);
      expect(ring, v).toBe(true);
    }
  });
});
