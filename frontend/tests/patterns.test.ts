import { describe, expect, it } from "vitest";
import type { InsightCard, PainPattern } from "@/lib/api";
import { groupPatterns, progressText, type PatternAccess } from "@/lib/patterns";

const item = (label: string, status: string, n?: number, min?: number) => ({ label, status, n, min });

describe("groupPatterns", () => {
  it("separates ready items, counts the waiting ones and names the closest", () => {
    const g = groupPatterns([
      item("calf", "OK", 6, 5),
      item("hip", "NOT_ENOUGH_DATA", 1, 5),
      item("knee", "NOT_ENOUGH_DATA", 4, 5),
      item("back", "NOT_ENOUGH_DATA", 0, 5),
    ]);
    expect(g.ready.map((i) => i.label)).toEqual(["calf"]);
    expect(g.waiting).toBe(3);
    expect(g.closest?.label).toBe("knee");
  });

  it("has no closest when nothing waits or no waiting item has n and min", () => {
    expect(groupPatterns([item("a", "OK", 5, 5)]).closest).toBeNull();
    expect(groupPatterns([item("a", "NOT_ENOUGH_DATA")]).closest).toBeNull();
    expect(groupPatterns([]).waiting).toBe(0);
  });

  it("treats any status other than OK as waiting", () => {
    expect(groupPatterns([item("a", "INSUFFICIENT", 1, 3)]).waiting).toBe(1);
  });

  it("works over the real body-log and insight types through accessors", () => {
    const pain = [{ status: "NOT_ENOUGH_DATA", n: 2 }, { status: "OK", n: 5 }] as PainPattern[];
    const access: PatternAccess<PainPattern> = { status: (p) => p.status, n: (p) => p.n, min: () => 5, label: () => "left calf after running" };
    const g = groupPatterns(pain, access);
    expect(g.ready).toHaveLength(1);
    expect(progressText(g, access)).toBe("1 more needs data. Closest: left calf after running, 2 of 5.");

    const cards = [{ id: "TYPE:running", status: "NOT_ENOUGH_DATA", sampleSize: 1 }] as InsightCard[];
    const cardAccess: PatternAccess<InsightCard> = { status: (c) => c.status, n: (c) => c.sampleSize, min: () => 3, label: (c) => c.typeKey };
    expect(groupPatterns(cards, cardAccess).closest?.id).toBe("TYPE:running");
  });
});

describe("progressText", () => {
  it("reads 'N more need data. Closest: label, x of y.'", () => {
    const g = groupPatterns([item("left calf after running", "NOT_ENOUGH_DATA", 2, 5), item("hip", "NOT_ENOUGH_DATA", 0, 5), item("x", "NOT_ENOUGH_DATA", 1, 5), item("y", "NOT_ENOUGH_DATA", 1, 5)]);
    expect(progressText(g)).toBe("4 more need data. Closest: left calf after running, 2 of 5.");
  });

  it("drops the closest clause when none is known, and is empty when nothing waits", () => {
    expect(progressText(groupPatterns([item("a", "NOT_ENOUGH_DATA"), item("b", "NOT_ENOUGH_DATA")]))).toBe("2 more need data.");
    expect(progressText(groupPatterns([item("a", "OK")]))).toBe("");
  });
});
