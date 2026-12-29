// ADR 0022 F26.8: the unsent describe text survives a reload (localStorage `gc.food.draft`); the photo never does.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const KEY = "gc.food.draft";
const DATE = "2026-12-03";
const NEXT = "2026-12-04";
const NOW = new Date("2026-12-03T10:00:00");
type Mod = typeof import("@/components/food/addDraft");

/** A fresh module over the same storage: what a page reload does. */
async function reload(owner: string | null = "anna"): Promise<Mod> {
  vi.resetModules();
  const m = await import("@/components/food/addDraft");
  m.setDraftOwner(owner);
  return m;
}
const stored = () => JSON.parse(window.localStorage.getItem(KEY) ?? "null");

beforeEach(() => {
  window.localStorage.clear();
  vi.useFakeTimers({ toFake: ["Date"], now: NOW });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  window.localStorage.clear();
});

describe("the kept describe text (F26)", () => {
  it("typed text survives a reload on the same date and opens Beschrijven", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "twee boterhammen met kaas", method: "DESCRIBE" });
    const b = await reload();
    const d = b.draftFor(DATE);
    expect(d.text).toBe("twee boterhammen met kaas");
    expect(d.method).toBe("DESCRIBE");
    expect(b.hasKeptInput(d)).toBe(true);
  });

  it("stores exactly the five keys, and never the photo or an estimate", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "een bier" });
    a.updateDraft(DATE, { photo: { mimeType: "image/jpeg", data: "QUJD" } });
    a.updateDraft(DATE, {
      estimate: { result: { items: [], dropped: 0, droppedNames: [] }, items: null, handled: [] },
      slot: "DINNER",
      method: "DESCRIBE",
    });
    const rec = stored();
    expect(Object.keys(rec).sort()).toEqual(["at", "date", "owner", "text", "v"]);
    expect(rec).toEqual({ v: 1, owner: "anna", date: DATE, at: NOW.getTime(), text: "een bier" });
    expect(window.localStorage.getItem(KEY)).not.toContain("QUJD");
  });

  it("a server without logins keeps text under the empty owner", async () => {
    const a = await reload("");
    a.updateDraft(DATE, { text: "soep" });
    expect(stored().owner).toBe("");
    expect((await reload("")).draftFor(DATE).text).toBe("soep");
  });

  it("a record older than 3 hours is not restored and is removed", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    vi.setSystemTime(new Date(NOW.getTime() + 3 * 60 * 60 * 1000 + 1000));
    const b = await reload();
    expect(b.draftFor(DATE).text).toBe("");
    expect(window.localStorage.getItem(KEY)).toBeNull();
  });

  it("another owner's record is not restored and is removed", async () => {
    const a = await reload("anna");
    a.updateDraft(DATE, { text: "soep" });
    const b = await reload("bram");
    expect(b.draftFor(DATE).text).toBe("");
    expect(window.localStorage.getItem(KEY)).toBeNull();
  });

  it("another date never shows it; it waits for its own date, in memory and on the device (F26.9)", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep", photo: { mimeType: "image/jpeg", data: "QUJD" }, method: "DESCRIBE" });
    expect(a.hasKeptInput(a.draftFor(NEXT))).toBe(false);
    expect(stored().date).toBe(DATE);
    expect(a.draftFor(DATE)).toMatchObject({ text: "soep", photo: { data: "QUJD" }, method: "DESCRIBE" });

    const b = await reload();
    expect(b.draftFor(NEXT).text).toBe("");
    expect(stored().text).toBe("soep");
    expect(b.draftFor(DATE).text).toBe("soep"); // a fresh page that opened another day first
  });

  it("a text of only spaces is no input and pushes no waiting day away (F26.9)", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.updateDraft(NEXT, { text: "  " });
    expect(a.hasKeptInput(a.draftFor(NEXT))).toBe(false);
    expect(a.draftFor(DATE).text).toBe("soep");
    expect(stored()).toMatchObject({ date: DATE, text: "soep" });
  });

  it("the one record holds the day on show, else the day that waits (F26.9)", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.updateDraft(NEXT, { text: "brood" });
    expect(stored()).toMatchObject({ date: NEXT, text: "brood" });
    a.clearInput(NEXT);
    expect(stored()).toMatchObject({ date: DATE, text: "soep" });
    expect(a.draftFor(DATE).text).toBe("soep");
    a.clearInput(DATE);
    expect(stored()).toBeNull();
    expect(a.draftFor(NEXT).text).toBe("");
  });

  it("an add on a fresh page leaves the record of another date alone", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    const b = await reload();
    b.clearInput(NEXT);
    expect(stored()).toMatchObject({ date: DATE, text: "soep" });
  });

  it("what waits longer than 3 hours is gone", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.draftFor(NEXT);
    vi.setSystemTime(new Date(NOW.getTime() + 3 * 60 * 60 * 1000 + 1000));
    expect(a.draftFor(DATE).text).toBe("");
    expect(stored()).toBeNull();
  });

  it("logout ends what waits too", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.draftFor(NEXT);
    a.clearDraft();
    a.setDraftOwner("bram");
    expect(a.draftFor(DATE).text).toBe("");
    expect(stored()).toBeNull();
  });

  it("a successful add removes it", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.clearInput(DATE);
    expect(window.localStorage.getItem(KEY)).toBeNull();
  });

  it("emptying the field removes it", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.updateDraft(DATE, { text: "  " });
    expect(window.localStorage.getItem(KEY)).toBeNull();
  });

  it("logout removes it", async () => {
    const a = await reload();
    a.updateDraft(DATE, { text: "soep" });
    a.clearDraft();
    expect(window.localStorage.getItem(KEY)).toBeNull();
  });

  it("with no owner known nothing is read or written", async () => {
    window.localStorage.setItem(KEY, JSON.stringify({ v: 1, owner: "anna", date: DATE, at: NOW.getTime(), text: "soep" }));
    const get = vi.spyOn(Storage.prototype, "getItem");
    const set = vi.spyOn(Storage.prototype, "setItem");
    const m = await reload(null);
    expect(m.draftFor(DATE).text).toBe("");
    m.updateDraft(DATE, { text: "iets" });
    expect(get).not.toHaveBeenCalled();
    expect(set).not.toHaveBeenCalled();
    expect(m.draftFor(DATE).text).toBe("iets"); // memory still works
  });

  it("storage that throws leaves the in-memory draft working", async () => {
    for (const fn of ["getItem", "setItem", "removeItem"] as const)
      vi.spyOn(Storage.prototype, fn).mockImplementation(() => {
        throw new Error("blocked");
      });
    const m = await reload();
    m.updateDraft(DATE, { text: "soep" });
    expect(m.draftFor(DATE).text).toBe("soep");
    m.clearInput(DATE);
    expect(m.draftFor(DATE).text).toBe("");
  });

  it("the owner arriving late still lets the stored text be read", async () => {
    const a = await reload("anna");
    a.updateDraft(DATE, { text: "soep" });
    const b = await reload(null);
    expect(b.draftFor(DATE).text).toBe("");
    b.setDraftOwner("anna");
    expect(b.draftFor(DATE).text).toBe("soep");
  });
});
