import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { setActiveLang } from "@/lib/i18n";
import { ReadinessCard } from "@/components/dashboard/ReadinessCard";
import type { FactorRange, Readiness, ReadinessBand } from "@/lib/api";
import { dashboardInsufficient, dashboardNoData, dashboardOk } from "../fixtures/dashboard";
import { drawn } from "../drawnRange";

function scoringRow(key: string) {
  return within(document.querySelector(`.scoringList [data-factor="${key}"]`) as HTMLElement);
}
const RANGES: Record<string, FactorRange> = {
  SLEEP: { status: "IN_RANGE", low: 70, high: 90, source: "SD28", nightsNeeded: null },
  HRV: { status: "BELOW", low: 60, high: 75, source: "GARMIN_BALANCED", nightsNeeded: null },
  RESTING_HR: { status: "ABOVE", low: 44, high: 52, source: "SD28", nightsNeeded: null },
  BODY_BATTERY: { status: "IN_RANGE", low: 50, high: 80, source: "SD28", nightsNeeded: null },
  LOAD: { status: "IN_RANGE", low: 0.8, high: 1.3, source: "SAFE_RANGE", nightsNeeded: null },
};
/** The same readiness with the ADR 0011 range on each factor. */
const ranged = (r: Readiness, over: Record<string, FactorRange> = {}): Readiness => ({
  ...r,
  factors: r.factors.map((f) => ({ ...f, range: over[f.key] ?? RANGES[f.key] })),
});
const round1 = (n: number) => Math.round(n * 10) / 10;
type Factor = Readiness["factors"][number];
const gone = (f: Factor, reason: "NOT_ENOUGH_HISTORY" | "BASELINE_NOT_READY"): Factor => ({
  ...f, status: "MISSING", missingReason: reason, effectiveWeight: 0, value: null, reference: null,
  subScore: null, contribution: null,
});
/** A re-balanced day as the backend computes it (ADR 0004 §2/R2): contribution = round1(weight / coverage x subScore),
 *  effectiveWeight = round2(weight / coverage). `subScores` overrides the fixture's sub-scores. */
function rebalanced(coverage: number, missing: Partial<Record<Factor["key"], "NOT_ENOUGH_HISTORY" | "BASELINE_NOT_READY">>, subScores: Partial<Record<Factor["key"], number>> = {}): Readiness {
  return {
    ...dashboardOk.readiness,
    coverage,
    factors: dashboardOk.readiness.factors.map((f) => {
      const reason = missing[f.key];
      if (reason) return gone(f, reason);
      const subScore = subScores[f.key] ?? (f.subScore as number);
      return {
        ...f, subScore,
        effectiveWeight: Number((f.weight / coverage).toFixed(2)),
        contribution: round1((f.weight / coverage) * subScore),
      };
    }),
  };
}
const withBand = (band: ReadinessBand, score: number): Readiness => ({ ...dashboardOk.readiness, band, score });

describe("ReadinessCard OK: the answer", () => {
  it("shows the band word, the instruction and the score, in an .answer with band and state", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    const answer = container.querySelector(".day-answer") as HTMLElement;
    expect(answer).toHaveAttribute("data-band", "READY");
    expect(answer).toHaveAttribute("data-state", "ok");
    expect(screen.getByRole("heading", { level: 2, name: "Readiness" })).toBeInTheDocument();
    expect(container.querySelector(".day-bandword b")).toHaveTextContent("Ready");
    expect(screen.getByText("A day to go hard.")).toBeInTheDocument();
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
  });

  it.each([
    ["READY", "Ready", "A day to go hard.", 78],
    ["MODERATE", "Moderate", "A day to train, but controlled.", 55],
    ["TAKE_IT_EASY", "Take it easy", "A day for recovery, mobility or rest.", 31],
  ] as const)("%s: band word %s with the instruction %s (C3)", (band, word, instruction, score) => {
    const { container } = render(<ReadinessCard readiness={withBand(band, score)} isToday />);
    expect(container.querySelector(".day-answer")).toHaveAttribute("data-band", band);
    expect(container.querySelector(".day-bandword b")).toHaveTextContent(new RegExp(`^${word}$`));
    expect(container.querySelector(".day-instruction")).toHaveTextContent(new RegExp(`^${instruction}$`));
    // Only this band's instruction is shown.
    for (const other of ["A day to go hard.", "A day to train, but controlled.", "A day for recovery, mobility or rest."]) {
      if (other !== instruction) expect(screen.queryByText(other)).not.toBeInTheDocument();
    }
    expect(screen.getByTestId("readiness-score")).toHaveTextContent(String(score));
  });

  it("has no badge, no coloured factor class and no uppercase label class", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    expect(container.innerHTML).not.toMatch(/badge|factor-[A-Z]|tone-|contrib|swatch|uppercase/);
  });
});

describe("ReadinessCard OK: points of the possible (U2, C5)", () => {
  it("shows one band row per present factor, in contract order, with the value and where it sits", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness)} isToday />);
    const rows = [...container.querySelectorAll(".ui-bands li")] as HTMLElement[];
    expect(rows.map((r) => r.getAttribute("data-factor"))).toEqual(["SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD"]);
    expect(within(rows[0]).getByText("82")).toBeInTheDocument();
    expect(within(rows[0]).getByText("within your usual (28 d)")).toBeInTheDocument();
    expect(within(rows[1]).getByText("58 ms")).toBeInTheDocument();
    expect(within(rows[1]).getByText("lower than usual")).toBeInTheDocument();
    expect(rows[1].textContent).toContain("Garmin's balanced range: 60 to 75");
    expect(within(rows[2]).getByText("higher than usual (28 d)")).toBeInTheDocument();
    expect(rows[0].querySelector(".ui-band-dot")).not.toBeNull();
  });

  it("a factor whose baseline is still warming up says how many nights it needs, without a scale", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness, { HRV: { status: "WARMING_UP", low: null, high: null, source: null, nightsNeeded: 3 } })} isToday />);
    const row = container.querySelector('.ui-bands li[data-factor="HRV"]') as HTMLElement;
    expect(within(row).getByText("your usual needs 3 more days")).toBeInTheDocument();
    expect(row.querySelector(".ui-band-dot")).toBeNull();
  });

  it("load is judged against the fixed safe range, in its own words", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness)} isToday />);
    const row = container.querySelector('.ui-bands li[data-factor="LOAD"]') as HTMLElement;
    expect(within(row).getByText("within the safe range")).toBeInTheDocument();
    expect(row.textContent).toContain("Safe range: 0.8 to 1.3");
  });

  it("names the list and every factor in full for assistive tech", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness)} isToday />);
    const list = screen.getByRole("list", { name: "Contributions to the readiness score of 100" });
    const text = list.textContent ?? "";
    for (const part of ["Sleep score", "Resting HR", "Body Battery at wake", "Training load", "Your usual over 28 days"]) {
      expect(text).toContain(part);
    }
    // v2 §12 / V5-2 §15.4: the slot bar is the one image, named by one sentence per legend item in bar order.
    expect([...container.querySelectorAll("[role=img]")].map((e) => e.getAttribute("aria-label"))).toEqual([
      "Sleep: 24.6 of 30 points. HRV: 25 of 25 points. Resting HR: 8.8 of 20 points. Body Battery: 9.6 of 15 points. Load: 10 of 10 points.",
    ]);
  });

  it("MISSING factors have no row and are listed with their reason (C7)", () => {
    const { container } = render(<ReadinessCard readiness={ranged(rebalanced(0.9, { LOAD: "NOT_ENOUGH_HISTORY" }))} isToday />);
    expect(container.querySelectorAll(".ui-bands li")).toHaveLength(4);
    expect(container.querySelector('.ui-bands li[data-factor="LOAD"]')).toBeNull();
    expect(within(container.querySelector(".slotMissing") as HTMLElement).getByText("Training load: Needs 28 days of history")).toBeInTheDocument();
  });

  it("explains readiness in at most three sentences behind a 'What is this?' disclosure", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness)} isToday />);
    const explain = container.querySelector("details.ui-explain") as HTMLDetailsElement;
    expect(explain.open).toBe(false);
    expect(explain.querySelector("summary")).toHaveTextContent("What is this?");
    expect(explain.querySelectorAll("p").length).toBeLessThanOrEqual(3);
  });

  it.each([
    ["all present", rebalanced(1, {})],
    ["LOAD missing", rebalanced(0.9, { LOAD: "NOT_ENOUGH_HISTORY" })],
    ["BODY_BATTERY missing", rebalanced(0.85, { BODY_BATTERY: "BASELINE_NOT_READY" })],
    ["RESTING_HR missing", rebalanced(0.8, { RESTING_HR: "BASELINE_NOT_READY" })],
    ["LOAD and BODY_BATTERY missing", rebalanced(0.75, { LOAD: "NOT_ENOUGH_HISTORY", BODY_BATTERY: "BASELINE_NOT_READY" })],
  ])("the arithmetic's weights add up to 100 (±0.2) with %s", (_name, readiness) => {
    const { container } = render(<ReadinessCard readiness={readiness} isToday />);
    const weights = [...container.querySelectorAll(".scoringList [data-factor]")].map((li) => Number(/× weight ([\d.]+)%/.exec(li.textContent ?? "")?.[1]));
    expect(weights.every((w) => w > 0)).toBe(true);
    expect(Math.abs(weights.reduce((a, b) => a + b, 0) - 100)).toBeLessThanOrEqual(0.2);
  });
});

describe("ReadinessCard OK: How this is scored (U3)", () => {
  it("is a <details> closed by default that still contains the arithmetic", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    const details = container.querySelector("details.day-scoring") as HTMLDetailsElement;
    expect(details).not.toBeNull();
    expect(details.open).toBe(false);
    expect(details.querySelector("summary")).toHaveTextContent("How this is scored");
    expect(scoringRow("SLEEP").getByText("score 82 × weight 30% = 24.6")).toBeInTheDocument();
    expect(scoringRow("HRV").getByText("score 100 × weight 25% = 25.0")).toBeInTheDocument();
    expect(scoringRow("RESTING_HR").getByText("score 44 × weight 20% = 8.8")).toBeInTheDocument();
    expect(within(details).getByText("Coverage 100%.")).toBeInTheDocument();
  });

  it("keeps value and reference per factor in the disclosure", () => {
    render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    expect(scoringRow("HRV").getByText("58 ms")).toBeInTheDocument();
    expect(scoringRow("HRV").getByText(drawn("balanced 52–71 ms"))).toBeInTheDocument();
    expect(scoringRow("RESTING_HR").getByText("55 bpm")).toBeInTheDocument();
    expect(scoringRow("RESTING_HR").getByText("7-day average 49.4")).toBeInTheDocument();
    expect(scoringRow("LOAD").getByText("1.08")).toBeInTheDocument();
    expect(scoringRow("LOAD").getByText("safe up to 1.3")).toBeInTheDocument();
  });

  it("says when weights were re-balanced, and shows the re-balanced weight in the arithmetic", () => {
    render(<ReadinessCard readiness={rebalanced(0.9, { LOAD: "NOT_ENOUGH_HISTORY" })} isToday />);
    expect(screen.getByText("Weights re-balanced: Training load missing.")).toBeInTheDocument();
    expect(scoringRow("SLEEP").getByText(/^score 82 × weight 33\.3% \(30% before re-balancing\) = 27\.3$/)).toBeInTheDocument();
  });

  it("uses the unrounded re-balanced weight in the arithmetic, not the contract's 2-decimal effectiveWeight", () => {
    render(<ReadinessCard readiness={rebalanced(0.85, { BODY_BATTERY: "BASELINE_NOT_READY" })} isToday />);
    expect(scoringRow("HRV").getByText("score 100 × weight 29.4% (25% before re-balancing) = 29.4")).toBeInTheDocument();
  });
});

describe("ReadinessCard INSUFFICIENT_DATA heading (R10)", () => {
  it("today: 'No call today.'", () => {
    render(<ReadinessCard readiness={dashboardInsufficient.readiness} isToday />);
    expect(screen.getByText("No call today.")).toBeInTheDocument();
  });
  it("a past day: 'No call for this day.'", () => {
    render(<ReadinessCard readiness={dashboardInsufficient.readiness} isToday={false} />);
    expect(screen.getByText("No call for this day.")).toBeInTheDocument();
    expect(screen.queryByText("No call today.")).not.toBeInTheDocument();
  });
  it("isToday is a required prop, so a caller can't silently get the 'today' copy", () => {
    // @ts-expect-error isToday is required (checked by `npm run typecheck`)
    render(<ReadinessCard readiness={dashboardInsufficient.readiness} />);
    expect(screen.getByRole("heading", { level: 2, name: "Readiness" })).toBeInTheDocument();
  });
});

describe("ReadinessCard HRV missing reason (R12)", () => {
  it("HRV with BASELINE_NOT_READY says Garmin's range isn't set; RESTING_HR with the same reason keeps C7", () => {
    const readiness = rebalanced(0.8, { HRV: "BASELINE_NOT_READY", RESTING_HR: "BASELINE_NOT_READY" });
    render(<ReadinessCard readiness={readiness} isToday />);
    expect(screen.getByText("HRV: Garmin hasn't set your range yet.")).toBeInTheDocument();
    expect(screen.getByText("Resting HR: Learning your normal")).toBeInTheDocument();
  });
});

describe("ReadinessCard INSUFFICIENT_DATA", () => {
  it("says 'No call today.' (C4) with no score, no band, no bar and no disclosure", () => {
    const { container } = render(<ReadinessCard readiness={dashboardInsufficient.readiness} isToday />);
    const answer = container.querySelector(".day-answer") as HTMLElement;
    expect(answer).toHaveAttribute("data-state", "insufficient");
    expect(answer).not.toHaveAttribute("data-band");
    expect(screen.getByText("No call today.")).toBeInTheDocument();
    expect(screen.queryByText("Not enough data for a readiness score")).not.toBeInTheDocument();
    expect(screen.queryByTestId("readiness-score")).not.toBeInTheDocument();
    expect(container.querySelector(".slots, .slot")).toBeNull();
    expect(screen.getByText("Only 45% of the inputs are available (60% needed).")).toBeInTheDocument();
    // Sleep is present in this fixture, so that reason must not be claimed.
    expect(screen.queryByText("Sleep or HRV is needed for a score.")).not.toBeInTheDocument();
  });

  it("lists every factor with its value or its reason (C7), and nothing that suggests a score", () => {
    const { container } = render(<ReadinessCard readiness={dashboardInsufficient.readiness} isToday />);
    const row = (key: string) => within(container.querySelector(`.day-plainfactors li[data-factor="${key}"]`) as HTMLElement);
    expect(row("SLEEP").getByText("70")).toBeInTheDocument();
    expect(row("BODY_BATTERY").getByText("52")).toBeInTheDocument();
    expect(row("HRV").getByText("Not recorded")).toBeInTheDocument();
    expect(row("RESTING_HR").getByText("Learning your normal")).toBeInTheDocument();
    expect(row("LOAD").getByText("Needs 28 days of history")).toBeInTheDocument();
    expect(screen.queryByText(/effective|weight|sub-score|46\.7|17\.3| \/ /)).not.toBeInTheDocument();
  });

  it("R18: the LOAD value reads 'load ratio 0.63' with 2 decimals", () => {
    const readiness: Readiness = {
      ...dashboardInsufficient.readiness,
      factors: dashboardInsufficient.readiness.factors.map((f) =>
        f.key === "LOAD"
          ? { ...f, status: "OK", missingReason: null, value: 0.63, unit: "ratio", subScore: 100, contribution: 10,
              reference: { safeMax: 1.3 } }
          : f,
      ),
    };
    const { container } = render(<ReadinessCard readiness={readiness} isToday />);
    const row = container.querySelector('.day-plainfactors li[data-factor="LOAD"] b') as HTMLElement;
    expect(row.textContent).toBe("load ratio 0.63");
  });

  it("gives the present factors a closed 'How this is scored' with value, reference and sub-score, but no weights or points", () => {
    const readiness: Readiness = {
      ...dashboardInsufficient.readiness,
      factors: dashboardInsufficient.readiness.factors.map((f) =>
        f.key === "HRV"
          ? { ...f, status: "OK", missingReason: null, value: 58, unit: "ms", subScore: 100, contribution: 12.5,
              reference: { lowUpper: 45, balancedLow: 52, balancedUpper: 71 } }
          : f,
      ),
    };
    const { container } = render(<ReadinessCard readiness={readiness} isToday />);
    const details = container.querySelector("details.day-scoring") as HTMLDetailsElement;
    expect(details.open).toBe(false);
    expect(details.querySelector("summary")).toHaveTextContent("How this is scored");
    expect(scoringRow("SLEEP").getByText("70")).toBeInTheDocument();
    expect(scoringRow("SLEEP").getByText("score 70")).toBeInTheDocument();
    expect(scoringRow("HRV").getByText("58 ms")).toBeInTheDocument();
    expect(scoringRow("HRV").getByText(drawn("balanced 52–71 ms"))).toBeInTheDocument();
    expect(scoringRow("HRV").getByText("score 100")).toBeInTheDocument();
    // Absent factors are not in it, and nothing in the card suggests a score.
    expect(container.querySelector('.scoringList [data-factor="LOAD"]')).toBeNull();
    expect(container.querySelector(".slots, .slot, .slotPoints")).toBeNull();
    expect(screen.queryByText(/weight|re-balanc|Coverage| \/ |= /)).not.toBeInTheDocument();
    expect(screen.queryByText(/12\.5|46\.7|17\.3/)).not.toBeInTheDocument();
  });

  it("names both reasons when sleep and HRV are both missing", () => {
    render(<ReadinessCard readiness={dashboardNoData.readiness} isToday />);
    expect(screen.getByText("No readiness inputs are available yet.")).toBeInTheDocument();
    expect(screen.getByText("Sleep or HRV is needed for a score.")).toBeInTheDocument();
  });
});

describe("ReadinessCard insufficient reasons, each on its own", () => {
  const missing = (f: Readiness["factors"][number]) => ({
    ...f, status: "MISSING" as const, missingReason: "NO_DATA" as const, effectiveWeight: 0, value: null,
    reference: null, subScore: null, contribution: null,
  });
  // Synthetic: with the ADR weights this combination can't occur, but the rules are independent (ADR 0004 §2).
  it("coverage exactly 0.60 is sufficient (R10): only the sleep-or-HRV reason shows", () => {
    const readiness: Readiness = {
      ...dashboardInsufficient.readiness,
      coverage: 0.6,
      factors: dashboardInsufficient.readiness.factors.map((f) =>
        f.key === "SLEEP" || f.key === "HRV" ? missing(f) : f,
      ),
    };
    render(<ReadinessCard readiness={readiness} isToday />);
    expect(screen.getByText("Sleep or HRV is needed for a score.")).toBeInTheDocument();
    expect(screen.queryByText(/inputs are available/)).not.toBeInTheDocument();
  });

  it("coverage 0.59 shows the coverage reason", () => {
    render(<ReadinessCard readiness={{ ...dashboardInsufficient.readiness, coverage: 0.59 }} isToday />);
    expect(screen.getByText("Only 59% of the inputs are available (60% needed).")).toBeInTheDocument();
  });
});

describe("ReadinessCard OK: the v2 receipt (system.md §7 ReadinessReceipt)", () => {
  it("writes the sum out: score = every part's points (exact sum, rounded), and says it is our score", () => {
    render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    expect(screen.getByTestId("written-sum")).toHaveTextContent(
      /^78 = 24\.6 \+ 25 \+ 8\.8 \+ 9\.6 \+ 10 \(78(\.0)?, rounded\)$/, // V5-2 §15.4: numbers only; the names are in the legend
    );
    expect(screen.getByTestId("written-sum").textContent).not.toMatch(/[A-Za-z]{3,}\s*\d.*\+/); // no names before the numbers
    expect(screen.getByText("Our score, not Garmin's")).toBeInTheDocument();
  });

  it("draws five slots in contract order, width by the most points, filled by the points, in the metric colour", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    const slots = [...container.querySelectorAll<HTMLElement>(".day-slot")];
    expect(slots.map((s) => s.dataset.factor)).toEqual(["SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD"]);
    expect(slots.map((s) => s.style.flexGrow)).toEqual(["30", "25", "20", "15", "10"]);
    expect(slots.map((s) => s.querySelector("i")!.style.width)).toEqual(["82%", "100%", "44%", "64%", "100%"]);
    expect(slots[1]).toHaveClass("m-hrv");
    // V5-2 §15.4: one wrapping legend row under the bar, "shape + name + value" in bar order (colour is never alone, §4).
    expect([...container.querySelectorAll(".day-slotlab span")].map((s) => [s.querySelector(".mk")?.className, s.textContent])).toEqual([
      ["mk sq m-sleep", "Sleep 24.6"],
      ["mk ci m-hrv", "HRV 25"],
      ["mk di m-rhr", "Resting HR 8.8"],
      ["mk tr m-bb", "Body Battery 9.6"],
      ["mk ba m-load", "Load 10"],
    ]);
    expect([...container.querySelectorAll(".day-slotlab b")].every((b) => b.classList.contains("num"))).toBe(true);
    const legendCss = readFileSync(join(__dirname, "../../components/v2/v2.css"), "utf8");
    expect(/\.day-slotlab \{([^}]*)\}/.exec(legendCss)?.[1]).toMatch(/flex-wrap: wrap;[^}]*gap: 6px 16px/);
  });

  it("the legend and the formula line in Dutch: names with values, the formula without names; spoken: one sentence per item in bar order", () => {
    setActiveLang("nl");
    try {
      const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
      expect([...container.querySelectorAll(".day-slotlab span")].map((s) => s.textContent)).toEqual(["Slaap 24,6", "HRV 25", "Rusthartslag 8,8", "Body Battery 9,6", "Belasting 10"]);
      expect(screen.getByTestId("written-sum")).toHaveTextContent(/^78 = 24,6 \+ 25 \+ 8,8 \+ 9,6 \+ 10 \(78(,0)?, afgerond\)$/);
      expect(container.querySelector(".day-slots")?.getAttribute("aria-label")).toBe(
        "Slaap: 24,6 van 30 punten. HRV: 25 van 25 punten. Rusthartslag: 8,8 van 20 punten. Body Battery: 9,6 van 15 punten. Belasting: 10 van 10 punten.",
      );
    } finally {
      setActiveLang("en");
    }
  });

  it("gives every band row its points of the possible and the metric's shape, and ends with the sum row", () => {
    const { container } = render(<ReadinessCard readiness={ranged(dashboardOk.readiness)} isToday />);
    const sleep = container.querySelector('.ui-bands li[data-factor="SLEEP"]') as HTMLElement;
    expect(sleep.querySelector(".ui-band-pts")).toHaveTextContent("24.6 of 30 points");
    expect(sleep.querySelector(".ui-band-label .mk.sq")).not.toBeNull();
    expect(sleep.querySelector(".ui-band-dot.sq.m-sleep")).not.toBeNull();
    expect(container.querySelector(".day-sumrow")).toHaveTextContent("Together 78 of 100");
  });

  it("puts the score on the threshold scale (Take it easy < 50 · Moderate 50–74 · Ready ≥ 75)", () => {
    const { container } = render(<ReadinessCard readiness={dashboardOk.readiness} isToday />);
    expect(container.querySelector<HTMLElement>(".day-thresh-bar b")!.style.left).toBe("78%");
    expect(container.querySelector(".day-thresh-labels")).toHaveTextContent(drawn("Take it easy < 50Moderate 50–74Ready ≥ 75"));
  });
});
