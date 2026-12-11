import { describe, expect, it, vi } from "vitest";

// S6: lib/errors.ts must not read the dictionary while it is being evaluated. The active language loads lazily, so an
// import chain (PageState -> errors) can evaluate first: `Dictionary "nl" is not loaded yet` (seen in next dev --webpack).
describe("lib/errors.ts at module evaluation", () => {
  it("evaluates with no dictionary registered, and speaks once one is", async () => {
    vi.resetModules(); // fresh lib/i18n: its `dictionaries` is empty, as in a browser before loadDictionary resolves
    const errors = await import("@/lib/errors");
    expect(errors.UNREACHABLE).toBe("");
    expect(errors.plainError(null, "Mislukt.")).toBe("Mislukt."); // never an empty message before a dictionary loads
    const i18n = await import("@/lib/i18n");
    const { nl } = await import("@/lib/i18n/nl");
    i18n.registerDictionary("nl", nl);
    i18n.setActiveLang("nl");
    const text = errors.plainError(null, "Mislukt.");
    expect(text).toBe(nl.day.errors.unreachable);
    expect(errors.UNREACHABLE).toBe(text);
  });
});
