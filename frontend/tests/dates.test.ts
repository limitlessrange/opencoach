import { describe, expect, it } from "vitest";
import { addDays, isIsoDate, localToday } from "@/lib/dates";

describe("addDays", () => {
  it("moves within a month", () => {
    expect(addDays("2026-11-19", -1)).toBe("2026-11-18");
    expect(addDays("2026-11-19", 1)).toBe("2026-11-20");
    expect(addDays("2026-11-19", 0)).toBe("2026-11-19");
  });

  it("crosses month boundaries", () => {
    expect(addDays("2026-11-01", -1)).toBe("2026-10-31");
    expect(addDays("2026-10-31", 1)).toBe("2026-11-01");
    expect(addDays("2026-03-01", -1)).toBe("2026-02-28");
  });

  it("crosses year boundaries", () => {
    expect(addDays("2026-01-01", -1)).toBe("2025-12-31");
    expect(addDays("2025-12-31", 1)).toBe("2026-01-01");
  });

  it("handles leap days", () => {
    expect(addDays("2024-02-28", 1)).toBe("2024-02-29");
    expect(addDays("2024-02-29", 1)).toBe("2024-03-01");
    expect(addDays("2024-03-01", -1)).toBe("2024-02-29");
    expect(addDays("2023-02-28", 1)).toBe("2023-03-01");
    expect(addDays("2100-02-28", 1)).toBe("2100-03-01");
  });

  it("handles larger steps", () => {
    expect(addDays("2026-11-19", 42)).toBe("2026-12-31");
    expect(addDays("2024-01-01", 366)).toBe("2025-01-01");
  });

  it("throws on a malformed date", () => {
    expect(() => addDays("19-11-2026", 1)).toThrow();
  });
});

describe("isIsoDate", () => {
  it("accepts real calendar dates only", () => {
    expect(isIsoDate("2024-02-29")).toBe(true);
    expect(isIsoDate("2023-02-29")).toBe(false);
    expect(isIsoDate("2026-13-01")).toBe(false);
    expect(isIsoDate("2026-1-1")).toBe(false);
  });
});

describe("localToday", () => {
  it("uses the local calendar date", () => {
    expect(localToday(new Date(2026, 10, 19, 23, 59))).toBe("2026-11-19");
    expect(localToday(new Date(2026, 0, 5, 0, 1))).toBe("2026-01-05");
  });
  it("pads a short year to four digits, like addDays (pinned)", () => {
    expect(localToday(new Date(999, 0, 5, 12, 0))).toBe("0999-01-05");
    expect(addDays("0999-12-31", 1)).toBe("1000-01-01");
    expect(addDays("1000-01-01", -1)).toBe("0999-12-31");
  });
});
