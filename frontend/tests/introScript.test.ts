import { readFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { INTRO_CLASS, INTRO_FLAG, INTRO_SCRIPT } from "@/lib/introScript";

const css = readFileSync(join(__dirname, "..", "components", "auth", "auth.css"), "utf8");
const layout = readFileSync(join(__dirname, "..", "app", "layout.tsx"), "utf8");

function run() {
  // eslint-disable-next-line no-new-func
  new Function(INTRO_SCRIPT)();
}

beforeEach(() => {
  window.sessionStorage.clear();
  document.documentElement.className = "";
  window.history.pushState({}, "", "/login");
});
afterEach(() => vi.restoreAllMocks());

describe("intro script (once per tab session, decided before paint)", () => {
  it("flag absent on /login: adds the class and sets the flag", () => {
    run();
    expect(document.documentElement).toHaveClass(INTRO_CLASS);
    expect(window.sessionStorage.getItem(INTRO_FLAG)).toBe("1");
    expect(INTRO_FLAG).toBe("opencoach.introPlayed");
  });

  it("flag present: no class", () => {
    window.sessionStorage.setItem(INTRO_FLAG, "1");
    run();
    expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
  });

  it("/login followed by /password plays on /login only", () => {
    run();
    document.documentElement.className = "";
    window.history.pushState({}, "", "/password");
    run();
    expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
  });

  it("another page does not use the intro up and stores nothing", () => {
    window.history.pushState({}, "", "/today");
    run();
    expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("storage blocked outright (the sessionStorage getter throws, as Safari with site data blocked): no class, no error", () => {
    const own = Object.getOwnPropertyDescriptor(window, "sessionStorage");
    Object.defineProperty(window, "sessionStorage", {
      configurable: true,
      get: () => {
        throw new DOMException("denied", "SecurityError");
      },
    });
    try {
      expect(run).not.toThrow();
      expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
    } finally {
      if (own) Object.defineProperty(window, "sessionStorage", own);
    }
  });

  it("storage that throws on read: no class, no error", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    expect(run).not.toThrow();
    expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
  });

  it("storage that cannot write: no class, no error", () => {
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("quota");
    });
    expect(run).not.toThrow();
    expect(document.documentElement).not.toHaveClass(INTRO_CLASS);
  });

  it("the layout inlines it first in the body and tolerates the extra html class", () => {
    expect(layout).toContain("suppressHydrationWarning");
    expect(layout).toMatch(/<body>\s*<script dangerouslySetInnerHTML=\{\{ __html: INTRO_SCRIPT \}\} \/>/);
  });
});

describe("auth.css intro is opt-in", () => {
  it("no animation is declared outside the .oc-intro class", () => {
    const rules = [...css.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)];
    const animated = rules.filter((m) => /animation/.test(m[2]));
    expect(animated.length).toBeGreaterThan(8);
    for (const m of animated) {
      for (const sel of m[1].split(",")) expect(sel.trim(), sel).toMatch(/^\.oc-intro /);
    }
  });

  it("reduced motion switches off every animated selector", () => {
    const all = [...css.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .filter((m) => /animation:\s*(?!none)/.test(m[2]))
      .flatMap((m) => m[1].split(",").map((s) => s.trim()));
    const block = css.match(/@media \(prefers-reduced-motion: reduce\) \{([^}]*)\}/)?.[1] ?? "";
    const off = block.split("{")[0].split(",").map((s) => s.trim());
    expect(block).toMatch(/animation:\s*none/);
    for (const sel of new Set(all)) expect(off, sel).toContain(sel);
  });
});
