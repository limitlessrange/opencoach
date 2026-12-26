import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

// ADR 0028 items 12, 15 and 18: the web's components look like the app's. Buttons are capsules in the app's three roles
// (GcButton: Primary / Secondary / Plain) drawn in ONE place (app/ui.css); every segmented control follows v4 D23 as
// amended by D72 (the chosen knob one step lighter than its track in both schemes + `edge` ring + 640, never ink); text
// fields are the app's FormField, drawn in ONE block of app/ui.css. jsdom does no layout, so these pin the rules; the
// "one ink primary per view" rule is pinned by the page tests (TodayView, FoodDay, users, GarminConnectionCard).
const frontend = join(__dirname, "../..");
const ui = readFileSync(join(frontend, "app/ui.css"), "utf8");

function stylesheets(): [string, string][] {
  const out: [string, string][] = [];
  const walk = (dir: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const path = join(dir, entry.name);
      if (entry.isDirectory()) walk(path);
      else if (entry.name.endsWith(".css")) out.push([relative(frontend, path), readFileSync(path, "utf8")]);
    }
  };
  walk(join(frontend, "app"));
  walk(join(frontend, "components"));
  return out;
}
const sheets = stylesheets();

/** Every rule as [selector list, declarations], comments stripped; @media blocks are flattened (good enough for flat sheets). */
const rules = (src: string) =>
  [...src.replace(/\/\*[\s\S]*?\*\//g, "").replace(/@media[^{]*\{/g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim(), m[2]] as const);
const selectors = (list: string) => list.split(",").map((s) => s.trim());
/** The declarations of the ui.css rule whose selector list is exactly `list`. */
const uiRule = (list: string) => rules(ui).find(([sel]) => sel.replace(/\s+/g, " ") === list)?.[1] ?? "";

const PRIMARY = [".ui-btn", ".wk-primary", ".v3-btn", ".bm-actions .bm-primary"];
const SECONDARY = [".ui-btn2", ".wk-outline", ".st-outline", ".kr-done", ".kr-save", ".kr-reset", ".wh-done", ".bm-actions button"];
const PLAIN = [".wk-textbtn", ".v4-textbtn", ".v3-linkbtn", ".kr-dismiss", ".dp-today", ".bm-whole"];
const ROLE_CLASSES = [...PRIMARY, ...SECONDARY, ...PLAIN].map((s) => s.split(" ").pop() as string).filter((c) => c.startsWith("."));

describe("buttons: the app's three roles, capsules (ADR 0028 item 12)", () => {
  it("gives every role class the capsule radius, 44 px and the 640 label in one shared rule", () => {
    const shared = uiRule([...PRIMARY, ...SECONDARY, ...PLAIN].join(", "));
    expect(shared).toMatch(/border-radius: 999px;/);
    expect(shared).toMatch(/min-height: var\(--tap-min\);/); // 44 px, 56 px with large text (ADR 0034 section 1.5)
    expect(shared).toMatch(/font-weight: 640;/);
  });

  it("Primary = ink fill; the full-width .ui-btn is the app's 52 px fill", () => {
    const primary = uiRule(PRIMARY.join(", "));
    expect(primary).toMatch(/background: var\(--accent\);/); // v5 §2.7: the one accent fill
    expect(primary).toMatch(/color: var\(--on-accent\);/);
    expect(uiRule(".ui-btn")).toMatch(/min-height: max\(52px, var\(--tap-min\)\);/);
  });

  it("Primary (V5-3 §2.5 Ink & volt): one fill and label rule for every mode, no edge or other box-shadow; light is ink with the hue as label", () => {
    const primary = uiRule(PRIMARY.join(", "));
    expect(primary).not.toMatch(/box-shadow/); // flat: no edge, shadow, glow or gradient
    expect(primary).toMatch(/border: 0;/);
    const globals = readFileSync(join(frontend, "app/globals.css"), "utf8");
    const rootLight = /\n:root \{([^}]*)\}/.exec(globals)?.[1] ?? "";
    expect(rootLight).toMatch(/--accent: #0B0E14;/); // light fill = ink
    expect(rootLight).toMatch(/--on-accent: #CBFF33;/); // light label = the hue
    expect(rootLight).not.toMatch(/--accent-edge/);
    const rootDark = /@media \(prefers-color-scheme: dark\) \{\s*:root \{([^}]*)\}/.exec(globals)?.[1] ?? "";
    expect(rootDark).toMatch(/--accent: #CBFF33;/);
    expect(rootDark).toMatch(/--on-accent: #0B0E14;/);
    const rootIc = /@media \(prefers-contrast: more\) \{\s*:root \{([^}]*)\}/.exec(globals)?.[1] ?? "";
    expect(rootIc).toMatch(/--accent: #000000;/);
    expect(rootIc).toMatch(/--on-accent: #CBFF33;/);
    // §12 (Round 3): the Secondary is a thin grey `edge` outline with no fill
    expect(uiRule(SECONDARY.join(", "))).toMatch(/border: 1px solid var\(--edge\);/);
    expect(uiRule(SECONDARY.join(", "))).toMatch(/background: transparent;/);
  });

  it("pressed Primary is --accent-press with --on-accent-press as label (light #2A303C, else the fill itself); disabled has no edge", () => {
    const pressed = rules(ui).find(([sel]) => sel.includes(".ui-btn:active:not(:disabled)") && !sel.includes(".ui-btn2"))?.[1] ?? "";
    expect(pressed).toMatch(/background: var\(--accent-press\);/);
    expect(pressed).toMatch(/color: var\(--on-accent-press\);/);
    expect(/\n:root \{([^}]*)\}/.exec(readFileSync(join(frontend, "app/globals.css"), "utf8"))?.[1]).toMatch(/--accent-press: #2A303C;/);
    const disabled = rules(ui).find(([sel]) => sel.includes(".ui-shell .ui-btn:disabled"))?.[1] ?? "";
    expect(disabled).toMatch(/box-shadow: none;/);
    expect(disabled).toMatch(/background: var\(--surface2\);/);
  });

  it("the selected tab and sidebar item are the accent fill with the on-accent label and no edge (V5-3 §2.5)", () => {
    const tab = /\.ui-tabs a\[aria-current\] \{([^}]*)\}/.exec(ui)?.[1] ?? "";
    const side = /\.ui-tabs a\[aria-current\], \.ui-nav-settings\[aria-current\] \{([^}]*)\}/.exec(ui)?.[1] ?? "";
    for (const body of [tab, side]) {
      expect(body).toMatch(/background: var\(--accent\);/);
      expect(body).toMatch(/color: var\(--on-accent\);/);
      expect(body).not.toMatch(/box-shadow/);
    }
  });

  it("a selected filter chip keeps its `surface` label on the ink fill: the hue label belongs to the Primary and the selected tab alone", () => {
    const chip = uiRule('.ui-chip[aria-pressed="true"]');
    expect(chip).toMatch(/background: var\(--ink\);/);
    expect(chip).toMatch(/color: var\(--surface\);/);
    expect(chip).not.toMatch(/on-accent/);
  });

  it("the Energie Primary is a Primary like the app's GcButton: accent fill, on-accent label, the same press (not an ink chip)", () => {
    const energy = rules(readFileSync(join(frontend, "components/energy/energy.css"), "utf8"));
    const rule = (sel: string) => energy.find(([s]) => s === sel)?.[1] ?? "";
    expect(rule(".en-primary")).toMatch(/background: var\(--accent\);/);
    expect(rule(".en-primary")).toMatch(/color: var\(--on-accent\);/);
    expect(rule(".en-primary:active:not(:disabled)")).toMatch(/background: var\(--accent-press\);/);
    expect(rule(".en-primary:active:not(:disabled)")).toMatch(/color: var\(--on-accent-press\);/);
  });

  it("Secondary = 1 px edge outline on nothing (the ink edge is the Primary's alone, §12); Plain = accent-text without a box", () => {
    const secondary = uiRule(SECONDARY.join(", "));
    expect(secondary).toMatch(/border: 1px solid var\(--edge\);/);
    expect(secondary).not.toMatch(/1\.5px/);
    expect(secondary).toMatch(/background: transparent;/);
    const plain = uiRule(PLAIN.join(", "));
    expect(plain).toMatch(/border: 0;/);
    expect(plain).toMatch(/background: transparent;/);
    expect(plain).toMatch(/color: var\(--accent-text\);/); // v5 §2.7: text buttons read as links
  });

  it("a disabled Secondary is a 1 px hair outline with an ink3 label", () => {
    const [, body] = rules(ui).find(([sel]) => sel.includes(".ui-shell .ui-btn2:disabled")) ?? ["", ""];
    expect(body).toMatch(/border: 1px solid var\(--hair\);/);
    expect(body).toMatch(/color: var\(--ink3\);/);
  });

  it("dims a disabled button with tokens, never with opacity, and keeps its label", () => {
    const disabled = rules(ui).filter(([sel]) => /(?<!:not\():disabled/.test(sel) && ROLE_CLASSES.some((c) => sel.includes(c)));
    expect(disabled.length).toBeGreaterThanOrEqual(3);
    for (const [sel, body] of disabled) {
      expect(body, sel).not.toMatch(/opacity|visibility|display: none/);
      expect(body, sel).toMatch(/color: var\(--ink[23]\)/);
    }
  });

  it.each(sheets.filter(([p]) => p !== "app/ui.css"))("%s does not redraw a role (no fill, border or radius on a bare role class)", (_path, src) => {
    for (const [list, body] of rules(src)) {
      for (const sel of selectors(list)) {
        const last = sel.split(/[\s>]+/).pop() ?? "";
        // the element the rule draws carries a role class and no state ([aria-pressed]) or pseudo-class (:hover)
        if (/[[:]/.test(last)) continue;
        const classes = last.split(".").filter(Boolean).map((c) => `.${c}`);
        if (!classes.some((c) => ROLE_CLASSES.includes(c))) continue;
        expect(body, sel).not.toMatch(/(^|;)\s*(background|border|border-radius)\s*:/);
      }
    }
  });
});

describe("rows and steppers as the app's", () => {
  const read = (p: string) => readFileSync(join(frontend, p), "utf8");

  it("a button row between hairlines has straight ends (no global button radius under its hairline)", () => {
    expect(read("components/body/body-map.css")).toMatch(/\.bm-chip,\s*\.bm-marked-item \{[^}]*border-top: 1px solid var\(--hair\);[^}]*border-radius: 0;/);
    expect(read("components/week/week.css")).toMatch(/\.wk-pastrow, \.wk-nextrow, \.wk-wbtn \{ border-radius: 0; \}/);
  });

  it("the − and + steppers are the app's 44 px round outline (GcStepper), not squares", () => {
    for (const [path, sel] of [["components/food/food.css", ".fa-stepper button"], ["components/settings/coach-settings.css", ".cs-stepper button"]] as const) {
      const body = rules(read(path)).find(([s]) => s === sel)?.[1] ?? "";
      expect(body, path).toMatch(/width: var\(--tap-min\); height: var\(--tap-min\);/);
      expect(body, path).toMatch(/border: 1px solid var\(--edge\);/);
      expect(body, path).toMatch(/border-radius: 50%;/);
    }
  });
});

describe("segmented controls follow v4 D23 everywhere (ADR 0028 item 12)", () => {
  const SEGMENTED = /\.(ui-seg|ui-track|ui-switch|ui-switch4|wk-seg|bm-choice|v3-seg)\b/;
  const CHOSEN = /:checked|\[aria-checked="true"\]|\[aria-pressed="true"\]|\[aria-current\]/;
  const chosenRules = sheets.flatMap(([path, src]) =>
    rules(src)
      .filter(([sel]) => SEGMENTED.test(sel) && CHOSEN.test(sel) && !/ui-seg-text|:not\(:checked\)/.test(sel))
      .map(([sel, body]) => [path, sel, body] as const),
  );

  it("finds the chosen state of every segmented control (check-in, settings, week, Verloop, range, body)", () => {
    const all = chosenRules.map(([, sel]) => sel).join("\n");
    for (const name of ["ui-seg", "ui-track", "ui-switch", "ui-switch4", "bm-choice", "v3-seg"]) expect(all).toContain(`.${name}`);
  });

  it.each(chosenRules)("%s: %s is the knob + edge ring + 640, never ink", (_path, _sel, body) => {
    expect(body).not.toMatch(/background(-color)?:\s*var\(--ink\)/);
    expect(body).toMatch(/background:\s*var\(--seg-knob\)/);
    expect(body).toMatch(/box-shadow:\s*0 0 0 1\.5px var\(--accent-text\)/); // v5 §2.7: the chosen ring is the accent text colour
    expect(body).toMatch(/font-weight:\s*640/);
  });

  it("draws every track on the segment track token with a hair ring", () => {
    for (const track of [".ui-seg > div", ".ui-switch", ".ui-track", ".ui-switch4"]) {
      const body = uiRule(track);
      expect(body, track).toMatch(/background: var\(--seg-track\)/);
      expect(body, track).toMatch(/box-shadow: inset 0 0 0 1px var\(--hair\)/);
    }
    const all = sheets.flatMap(([, src]) => rules(src));
    for (const track of [".v3-seg", ".bm-choice label"]) {
      const fills = all.filter(([sel, body]) => sel.trim() === track && /background:/.test(body)).map(([, body]) => body);
      expect(fills.length, track).toBeGreaterThan(0);
      for (const body of fills) expect(body, track).toMatch(/background: var\(--seg-track\)/);
    }
  });

  it("D72: the knob is one step lighter than its track in both schemes (surface on surface2; dark surface2 on bg)", () => {
    const globals = readFileSync(join(frontend, "app/globals.css"), "utf8");
    const root = globals.match(/:root \{([\s\S]*?)\n\}/)?.[1] ?? "";
    expect(root).toMatch(/--seg-track: var\(--surface2\);/);
    expect(root).toMatch(/--seg-knob: var\(--surface\);/);
    // v5: the dark surfaces step up bg < surface < surface2, so the same pair is right in every mode (declared once in :root)
    expect(globals.match(/--seg-track:/g)).toHaveLength(1);
    expect(globals.match(/--seg-knob:/g)).toHaveLength(1);
  });

  it("keeps each option at least 44 px to touch", () => {
    expect(uiRule(".ui-seg label")).toMatch(/min-height: var\(--tap-min\)/);
    expect(uiRule(".ui-track")).toMatch(/min-height: max\(48px, var\(--tap-min\)\)/);
    // the switch is 38 drawn + 3 px above and below through its ::after
    expect(uiRule(".ui-switch a, .ui-switch button")).toMatch(/min-height: max\(38px, var\(--tap-min\)\)/);
    expect(uiRule(".ui-switch a::after, .ui-switch button::after")).toMatch(/inset: -3px 0/);
    // the week switch is 32 + 2 x 6 through its radio
    const week = readFileSync(join(frontend, "components/week/week.css"), "utf8");
    expect(week).toMatch(/\.wk-seg label \{[^}]*min-height: max\(32px, var\(--tap-min\)\)/);
    expect(week).toMatch(/\.wk-seg input \{ inset: -6px 0; \}/);
  });

  it("V5-2 §15.2: segments take their label's width (auto, never 1fr), 12 px each side, one line, spare width shared", () => {
    const sw = uiRule(".ui-switch");
    expect(sw).toMatch(/grid-auto-columns: auto;/);
    expect(sw).not.toMatch(/1fr/);
    expect(uiRule(".ui-switch a, .ui-switch button")).toMatch(/white-space: nowrap;/);
    expect(uiRule(".ui-switch a, .ui-switch button")).not.toMatch(/ellipsis/);
    const seg4 = rules(ui).find(([sel]) => sel.replace(/\s+/g, " ") === ".ui-switch4 > a, .ui-switch4 > button")?.[1] ?? "";
    expect(seg4).toMatch(/flex: 1 1 auto;/);
    expect(seg4).not.toMatch(/flex: 1;/);
    expect(seg4).toMatch(/padding: 0 12px;/);
    expect(seg4).toMatch(/white-space: nowrap;/);
    expect(seg4).not.toMatch(/ellipsis/);
    expect(uiRule(".ui-switch4")).toMatch(/display: flex;/);
    // the domain switcher keeps the 12 px padding (it once overrode it with 6)
    const status = readFileSync(join(frontend, "components/status/status.css"), "utf8");
    expect(/\.v4-switcher > a \{([^}]*)\}/.exec(status)?.[1]).toMatch(/padding: 0 12px;/);
    expect(uiRule(".ui-switch [aria-current], .ui-switch [aria-pressed=\"true\"]")).toMatch(/box-shadow: 0 0 0 1\.5px var\(--accent-text\)/);
  });

  it("V5-2 §15.5 tap targets: .ui-switch4, .ui-switch and the sync button are at least 44 px (CSS pins)", () => {
    expect(uiRule(".ui-switch4")).toMatch(/min-height: max\(36px, var\(--tap-min\)\)/);
    expect(uiRule(".ui-switch4.ui-range")).toMatch(/min-height: max\(32px, var\(--tap-min\)\)/);
    expect(uiRule(".ui-switch a, .ui-switch button")).toMatch(/min-height: max\(38px, var\(--tap-min\)\)/);
    expect(uiRule(".ui-switch a, .ui-switch button")).toMatch(/min-width: var\(--tap-min\)/);
    const globals = readFileSync(join(frontend, "app/globals.css"), "utf8");
    expect(globals).toMatch(/--tap-min: 44px;/); // the token every pin above resolves to
    const status = readFileSync(join(frontend, "components/status/status.css"), "utf8");
    expect(/\.v4-sync \{([^}]*)\}/.exec(status)?.[1]).toMatch(/min-height: var\(--tap-min\)/);
  });

  it("#180: a wide domain page has two columns that run on by themselves, never rows with a hole beside a tall card", () => {
    const status = readFileSync(join(frontend, "components/status/status.css"), "utf8");
    const wide = rules(status).filter(([sel]) => sel.trim() === ".v4-cards").map(([, body]) => body);
    expect(wide.at(-1)).toMatch(/display: block; columns: 2;/);
    expect(status).toMatch(/\.v4-cards > \*, \.v4-cards > \.v4-doors-box \{[^}]*break-inside: avoid;/);
    expect(status).toMatch(/\.v4-cards > \.v3-card \+ \.v3-card \{ border-top: 0; \}/);
    // the doors under the weight card stay where they are when it arrives: the block looks at its own width, as the card does
    expect(status).toMatch(/\.v4-cards > \.wk-weight-skel::before \{[^}]*height: 11rem; \}/);
    expect(status).toMatch(/@container \(min-width: 512px\) \{ \.v4-cards > \.wk-weight-skel::before \{ height: 15\.25rem; \} \}/);
  });

  it("#181: the lines of the weight and body-composition charts keep their width where the drawing shrinks", () => {
    const weight = readFileSync(join(frontend, "components/weight/weight.css"), "utf8");
    expect(readFileSync(join(frontend, "components/week/week.css"), "utf8")).toMatch(/\.wk-mini-wide svg :is\(line, path\) \{ vector-effect: non-scaling-stroke; \}/);
    expect(weight).toMatch(/\.gw-comp-chart svg :is\(line, path\) \{ vector-effect: non-scaling-stroke; \}/);
  });

  it("scopes the workout zone bar, so it never restyles an answer track", () => {
    const detail = readFileSync(join(frontend, "components/workouts/workout-detail.css"), "utf8");
    for (const [list] of rules(detail)) for (const sel of selectors(list)) if (/\.ui-track\b/.test(sel)) expect(sel).toMatch(/^\.ui-zones /);
  });
});

describe("text fields are the app's FormField, drawn in ONE block of ui.css (ADR 0028 item 15)", () => {
  /** Split a selector list on top-level commas only (`:where(a, b)` stays one selector). */
  const split = (list: string) => {
    const out: string[] = [];
    let depth = 0;
    let cur = "";
    for (const ch of list) {
      if (ch === "(") depth++;
      if (ch === ")") depth--;
      if (ch === "," && depth === 0) {
        out.push(cur.trim());
        cur = "";
      } else cur += ch;
    }
    return [...out, cur.trim()].filter(Boolean);
  };
  const fieldRules = rules(ui).filter(([sel]) => sel.startsWith(":where(input"));
  const boxRule = fieldRules.find(([sel]) => /textarea, select\),\s*\.cm-pick$/.test(sel.replace(/\s+/g, " ")));
  const box = boxRule?.[1] ?? "";

  it("draws the box as the app's GcTextField: surface2, a 1 px edge outline, r-control corners, 48 px", () => {
    expect(box).toMatch(/background: var\(--surface2\);/);
    expect(box).toMatch(/border: 1px solid var\(--edge\);/);
    expect(box).toMatch(/border-radius: var\(--r-control\);/);
    expect(box).toMatch(/min-height: max\(48px, var\(--tap-min\)\);/);
    expect(box).toMatch(/color: var\(--ink\);/);
  });

  it("covers text inputs, textareas and selects at zero specificity, never checkboxes or radios", () => {
    const sel = boxRule?.[0] ?? "";
    expect(split(sel)[0].startsWith(":where(input:not(")).toBe(true);
    for (const type of ["checkbox", "radio", "hidden"]) expect(sel).toContain(`[type="${type}"]`);
  });

  it("marks an invalid field with a 2 px ink outline and keeps the focus ring", () => {
    const invalid = fieldRules.find(([sel]) => sel.includes('[aria-invalid="true"]'))?.[1] ?? "";
    expect(invalid).toMatch(/border-color: var\(--ink\);/);
    expect(invalid).toMatch(/box-shadow: inset 0 0 0 1px var\(--ink\);/);
    const focus = fieldRules.find(([sel]) => sel.includes(":focus"))?.[1] ?? "";
    expect(focus).toMatch(/border-color: var\(--ink2\);/);
    expect(focus).not.toMatch(/outline/);
    expect(readFileSync(join(frontend, "app/globals.css"), "utf8")).toMatch(/:focus-visible \{\s*outline: 2px solid var\(--focus\);/);
  });

  it("puts the label above in ink2 and the error under the field in words", () => {
    expect(rules(ui).find(([sel]) => sel.startsWith(".auth-field > label"))?.[1] ?? "").toMatch(/color: var\(--ink2\);/);
    expect(rules(ui).find(([sel]) => sel.startsWith(".cs-field > .cs-err"))?.[1] ?? "").toMatch(/color: var\(--ink\);/);
  });

  // The chat composer is its own box (the app's chat composer too, CoachLine.kt), so its textarea sits bare inside it.
  const EXEMPT = new Set([".ch-composer textarea"]);
  const FIELD = /(^|\s)(input|textarea|select)(?![\w-])|\.cm-pick\b|\.cm-search\b/;
  it.each(sheets.filter(([p]) => p !== "app/ui.css"))("%s draws no field look (no fill, border, radius or ring on a field)", (_path, src) => {
    for (const [list, body] of rules(src)) {
      for (const sel of split(list)) {
        const last = sel.split(/\s+|>/).pop() ?? "";
        if (!FIELD.test(` ${last}`) || EXEMPT.has(sel) || /::placeholder|^input\[type="(checkbox|radio)"\]/.test(last)) continue; // positive match only: `:not([type=checkbox])` is a field
        expect(body, sel).not.toMatch(/(^|;)\s*(background(-color)?|border(-color|-width)?|border-radius|box-shadow)\s*:/);
      }
    }
  });
});
