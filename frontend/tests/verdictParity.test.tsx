// ADR 0009 §5.2: the frontend and the backend core both run every case of docs/adr/0009-verdict-cases.json.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { MetricRow } from "@/components/dashboard/Metric";
import type { MetricUnit } from "@/lib/api";
import { metric } from "./fixtures/dashboard";
import { RECOVERY_MARGINS, recoveryVerdict, type RecoveryMetricKey, type RecoveryVerdict } from "@/lib/verdict";

interface Case {
  metric: string;
  value: number | null;
  deltaVs7d: number | null;
  baseline7dValid: boolean;
  sd: number | null;
  hrvBand: { balancedLow: number; balancedUpper: number } | null;
  expected: RecoveryVerdict;
  why: string;
}
const spec = JSON.parse(readFileSync(resolve(__dirname, "../../docs/adr/0009-verdict-cases.json"), "utf8")) as {
  fixedMargins: Record<string, number>;
  cases: Case[];
};

const KEY: Record<string, RecoveryMetricKey> = {
  SLEEP_SCORE: "sleepScore",
  SLEEP_DURATION: "sleepDuration",
  HRV: "hrv",
  RESTING_HR: "restingHr",
  BODY_BATTERY_AT_WAKE: "bodyBatteryAtWake",
};

describe("recovery verdict parity (ADR 0009 section 5.2)", () => {
  it("uses the fixed margins of the shared cases file", () => {
    for (const [metric, margin] of Object.entries(spec.fixedMargins)) {
      expect(RECOVERY_MARGINS[KEY[metric]]).toBe(margin);
    }
  });

  it("has at least one case per verdict", () => {
    expect(new Set(spec.cases.map((c) => c.expected))).toEqual(new Set(["BETTER", "IN_LINE", "WORSE", "NO_DATA"]));
  });

  it.each(spec.cases.map((c, i) => [`#${i + 1} ${c.metric} ${c.value}/${c.deltaVs7d}: ${c.why}`, c] as const))(
    "%s",
    (_name, c) => {
      expect(
        recoveryVerdict({
          key: KEY[c.metric],
          value: c.value,
          deltaVs7d: c.deltaVs7d,
          baseline7dValid: c.baseline7dValid,
          sd: c.sd,
          hrvBand: c.hrvBand,
        }),
      ).toBe(c.expected);
    },
  );

  // Day details judges through the same rule: its row says "a strain sign" exactly when the verdict is WORSE.
  const UNIT: Record<string, MetricUnit> = { SLEEP_SCORE: "score", SLEEP_DURATION: "seconds", HRV: "ms", RESTING_HR: "bpm", BODY_BATTERY_AT_WAKE: "score" };
  it.each(spec.cases.map((c, i) => [`#${i + 1} ${c.metric} ${c.value}/${c.deltaVs7d}: ${c.why}`, c] as const))(
    "Day details row agrees: %s",
    (_name, c) => {
      const b7 = c.baseline7dValid ? { mean: 50, sampleDays: 7, valid: true } : { mean: null, sampleDays: 2, valid: false };
      const b28 = { mean: 50, sampleDays: 28, valid: true, sd: c.sd };
      const m = metric(UNIT[c.metric], c.value, b7, b28, c.deltaVs7d, [1, 2, 3, 4, 5, 6, c.value]);
      const higherIsBetter = c.metric !== "RESTING_HR";
      const band = c.hrvBand ? { low: c.hrvBand.balancedLow, high: c.hrvBand.balancedUpper } : null;
      const { container, unmount } = render(<MetricRow label="x" metric={m} higherIsBetter={higherIsBetter} recoveryKey={KEY[c.metric]} band={band} />);
      const text = container.querySelector(".mrow-note")?.textContent ?? "";
      expect(/a strain sign$/.test(text), text).toBe(c.expected === "WORSE");
      expect(/a good sign$/.test(text), text).toBe(c.expected === "BETTER");
      unmount();
    },
  );

  it("an integer metric with 0 < sd < delta < 0.5 is WORSE on Day details too (resting heart rate sd 0.3, delta +0.4)", () => {
    const m = metric("bpm", 52, { mean: 51.6, sampleDays: 7, valid: true }, { mean: 51.6, sampleDays: 28, valid: true, sd: 0.3 }, 0.4, [51, 52, 51, 52, 51, 52, 52]);
    const { container } = render(<MetricRow label="Resting heart rate" metric={m} higherIsBetter={false} recoveryKey="restingHr" />);
    expect(recoveryVerdict({ key: "restingHr", value: 52, deltaVs7d: 0.4, baseline7dValid: true, sd: 0.3 })).toBe("WORSE");
    expect(container.querySelector(".mrow-note")?.textContent).toMatch(/a strain sign$/);
    expect(container.querySelector(".mrow-note")).toHaveAttribute("data-tone", "worse");
  });
});
