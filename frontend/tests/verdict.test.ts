import { describe, expect, it } from "vitest";
import { RECOVERY_MARGINS, isWithinMargin, recoveryMargin } from "@/lib/verdict";

describe("recoveryMargin (P1, fallback R16)", () => {
  it("uses the personal 28-day SD when it is positive", () => {
    expect(recoveryMargin("restingHr", 1.8)).toBe(1.8);
  });
  it.each([null, undefined, 0, -1, Number.NaN])("falls back to the fixed margin for sd %s", (sd) => {
    expect(recoveryMargin("restingHr", sd)).toBe(RECOVERY_MARGINS.restingHr);
  });
  it("sd 0.0 (a rounded tiny SD) does not judge a 0.1 bpm delta", () => {
    expect(isWithinMargin(0.1, "restingHr", 0)).toBe(true);
  });
});
