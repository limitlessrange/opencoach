// Persona test 2026-12-02 UX1 and UX8: words that were jargon or untrue are gone from both dictionaries. The ADR word tables
// pin the new text (the *WordsParity tests); this pins what must no longer appear anywhere. Keys are not words: only values.
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";

/** Every string value (functions are called with placeholders) of a dictionary subtree, joined. */
function values(node: unknown): string {
  if (typeof node === "string") return node;
  if (typeof node === "function") {
    try {
      return values((node as (...a: string[]) => unknown)("x", "x", "x"));
    } catch {
      return "";
    }
  }
  if (Array.isArray(node)) return node.map(values).join("\n");
  if (node && typeof node === "object") return Object.values(node).map(values).join("\n");
  return "";
}

describe("plain words (UX1, UX8)", () => {
  it("no NL food word says 'verbruik' (UX8)", () => {
    expect(values(dictionaries.nl.food)).not.toMatch(/verbruik/i);
  });
  it("no EN food word says 'expenditure' (UX8)", () => {
    expect(values(dictionaries.en.food)).not.toMatch(/expenditure/i);
  });
  it("the English weekly verdict no longer says 'Watch yourself'; 'In Over time' is 'See Over time'; the title stays (ADR 0020 W19)", () => {
    // ADR 0021 R41.5 changed `adjusted.week` too, so no English word says "watch yourself" in any case.
    expect(values(dictionaries.en)).not.toMatch(/watch yourself/i);
    expect(dictionaries.en.status.detail.inVerloop).toBe("See Over time");
    expect(values(dictionaries.en.status)).toContain("Fitter or careful");
  });
  it("no dictionary claims the data stays on the own network, or that what you ate is not sent (UX1)", () => {
    for (const lang of ["nl", "en"] as const) {
      const all = values(dictionaries[lang]).toLowerCase();
      expect(all).not.toContain("eigen netwerk");
      expect(all).not.toContain("own network");
      expect(all).not.toContain("zonder wat je at");
      expect(all).not.toContain("not what you ate");
    }
  });
});
