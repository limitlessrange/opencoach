import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ReadinessCard } from "@/components/dashboard/ReadinessCard";
import { SmallMultiples } from "@/components/v2/SmallMultiples";
import { FACTOR_METRIC } from "@/lib/v2";
import type { FactorKey } from "@/lib/api";
import { dashboardOk } from "./fixtures/dashboard";
import { history } from "./fixtures/history";

// V5-3 §2.4: three tones serve eight metrics, so two neighbours in one row must never share a tone. Read the order from
// the DOM and the tone of each metric from each of the 12 palette blocks of globals.css.
const globals = readFileSync(join(__dirname, "../app/globals.css"), "utf8");
const blocks = [...globals.matchAll(/\{([^{}]*--sleep:[^{}]*)\}/g)].map((m) => m[1]);
const tone = (body: string, metric: string) => new RegExp(`(?<![\\w-])--${metric}:\\s*(#[0-9A-Fa-f]{6})`).exec(body)?.[1];

function expectNeighboursDiffer(metrics: string[]) {
  expect(blocks).toHaveLength(12);
  expect(metrics.length).toBeGreaterThan(1);
  for (const body of blocks) {
    for (let i = 1; i < metrics.length; i++) {
      const [a, b] = [tone(body, metrics[i - 1]), tone(body, metrics[i])];
      expect(a, metrics[i - 1]).toBeDefined();
      expect(b, `${metrics[i - 1]} next to ${metrics[i]}`).toBeDefined();
      expect(a, `${metrics[i - 1]} next to ${metrics[i]}`).not.toBe(b);
    }
  }
}

describe("same-tone metrics are never adjacent", () => {
  it("the five readiness slots, in DOM order", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    const keys = [...container.querySelectorAll<HTMLElement>(".day-slot[data-factor]")].map((s) => s.dataset.factor as FactorKey);
    expect(keys).toHaveLength(5);
    expectNeighboursDiffer(keys.map((k) => FACTOR_METRIC[k]));
  });

  it("the Verloop small multiples rows, in DOM order", () => {
    const { container } = render(<SmallMultiples history={history(28)} focusDate="2026-11-20" />);
    const metrics = [...container.querySelectorAll(".v2-sm-row")].map((r) => /\bm-([a-z]+)\b/.exec(r.className)?.[1] as string);
    expect(metrics).toHaveLength(3);
    expectNeighboursDiffer(metrics);
  });
});
