import { useId } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { BandRow } from "@/components/ui/BandRow";
import { Disclosure } from "@/components/ui/Disclosure";
import { rangeWord } from "@/lib/range";
import { keepRanges } from "@/lib/rangeText";
import { FACTOR_METRIC } from "@/lib/v2";
import { MetricMark } from "@/components/v2/Marks";

/** On Day the 28-day band sits right above 7-day comparisons, so its word names the window (designer review, Level 8). */
const withWindow = (word: string | null, source: string | null | undefined): string | null =>
  word !== null && source === "SD28" ? word + T().day.bands.window : word;
import type { Readiness, ReadinessBand, ReadinessFactor } from "@/lib/api";
import { DASH, formatNumber, formatPercent } from "@/lib/format";
import { T } from "@/lib/i18n";

/** The band word in the active language (getters, so it follows a language switch). */
export const BAND_LABEL: Record<ReadinessBand, string> = {
  get READY() {
    return T().day.band.READY;
  },
  get MODERATE() {
    return T().day.band.MODERATE;
  },
  get TAKE_IT_EASY() {
    return T().day.band.TAKE_IT_EASY;
  },
};

function valueText(f: ReadinessFactor): string {
  if (f.value == null) return DASH;
  if (f.unit === "ratio") return formatNumber(f.value, 2);
  const n = formatNumber(f.value);
  return f.unit === "ms" || f.unit === "bpm" ? `${n} ${f.unit}` : n;
}

function referenceText(f: ReadinessFactor): string | null {
  const r = f.reference;
  if (!r) return null;
  const ref = T().day.factorRef;
  switch (f.key) {
    case "HRV":
      return keepRanges(ref.balanced(formatNumber(r.balancedLow), formatNumber(r.balancedUpper)));
    case "RESTING_HR":
      return ref.average7(formatNumber(r.baseline7d, 1));
    case "LOAD":
      return ref.safeUpTo(formatNumber(r.safeMax, 1));
    default:
      return null;
  }
}

/** ADR 0004 §2: below this coverage there is no score. Coverage has 2 decimals, so 0.6 itself is sufficient (R10). */
const MIN_COVERAGE = 0.6;

/** Only the reasons that actually apply (ADR 0004 §2: coverage < 0.60, or neither SLEEP nor HRV present). */
function insufficientReasons(readiness: Readiness): string[] {
  const text = T().day.insufficient;
  const reasons: string[] = [];
  if (readiness.coverage === 0) {
    reasons.push(text.noInputs);
  } else if (readiness.coverage < MIN_COVERAGE) {
    reasons.push(text.onlyPercent(formatPercent(readiness.coverage), formatPercent(MIN_COVERAGE)));
  }
  const hasCore = readiness.factors.some((f) => (f.key === "SLEEP" || f.key === "HRV") && f.status === "OK");
  if (!hasCore) reasons.push(text.needCore);
  return reasons;
}

/** R12: Garmin's own HRV range isn't set yet; every other factor keeps C7. */
const missingText = (f: ReadinessFactor) =>
  f.key === "HRV" && f.missingReason === "BASELINE_NOT_READY"
    ? T().day.missing.garminRange
    : T().day.missing[f.missingReason ?? "NO_DATA"];

/**
 * The most points a factor can contribute: weight / coverage x 100 with one decimal (ADR 0004 §2, R2). The contract's
 * `effectiveWeight` is rounded to 2 decimals (R10), so it must not be used here: the contribution is computed from the
 * unrounded weight and could exceed a maximum taken from the rounded one.
 */
const maxPoints = (f: ReadinessFactor, coverage: number) =>
  coverage > 0 ? Math.round((f.weight / coverage) * 1000) / 10 : 0;

/** One decimal, but a whole number when the decimal is .0 ("30", "29.4"). */
const pointsNumber = (n: number) => formatNumber(n, Number.isInteger(n) ? 0 : 1);

/** "19,2 van 30 punten" with the points in bold (v2 §7 BandRow). */
function PointsOf({ points, max }: { points: number; max: number }) {
  const { v2 } = useT();
  const [before, after] = v2.pointsOf("\u0000", pointsNumber(max)).split("\u0000");
  return (
    <>
      {before}
      <b>{pointsNumber(points)}</b>
      {after}
    </>
  );
}

/** "score 82 × weight 30% = 24.6" (C5). With re-balanced weights the re-balanced weight is the multiplier. */
function arithmeticText(f: ReadinessFactor, coverage: number): string {
  const max = maxPoints(f, coverage);
  const before = Math.abs(max - f.weight * 100) > 0.05 ? pointsNumber(f.weight * 100) : null;
  return T().day.scoring.arithmetic(formatNumber(f.subScore, 0), pointsNumber(max), before, formatNumber(f.contribution, 1));
}

function ScoringDetails({ readiness, present, rebalancedMissing, scored }: { readiness: Readiness; present: ReadinessFactor[]; rebalancedMissing: ReadinessFactor[]; scored: boolean }) {
  const { coverage } = readiness;
  const { day } = useT();
  return (
    <Disclosure summary={day.scoring.summary} className="day-scoring">
      {scored && <p className="ui-sub">{day.scoring.coverage(formatPercent(coverage))}</p>}
      {scored && rebalancedMissing.length > 0 && (
        <p className="ui-sub">{day.scoring.rebalanced(rebalancedMissing.map((f) => day.factorLabel[f.key]).join(", "), rebalancedMissing.length)}</p>
      )}
      <ul className="scoringList">
        {present.map((f) => {
          const reference = referenceText(f);
          return (
            <li key={f.key} data-factor={f.key}>
              <span className="factorName">{day.factorLabel[f.key]}</span>
              <span className="factorValue">{valueText(f)}</span>
              {reference && <span className="factorMeta">{reference}</span>}
              <span className="factorMeta">{scored ? arithmeticText(f, coverage) : day.scoring.score(formatNumber(f.subScore, 0))}</span>
            </li>
          );
        })}
      </ul>
    </Disclosure>
  );
}

/**
 * The first read of Day details: the readiness band as a word, the score, what to do, and the five factors as points
 * of the possible (bars). With INSUFFICIENT_DATA there is no call, no score and no bar, only the reasons and what each
 * input says. The arithmetic is one tap deeper.
 */
export function ReadinessCard({ readiness, isToday }: { readiness: Readiness; /** R10: the viewed day is today. */ isToday: boolean }) {
  const titleId = useId();
  const { day, common, v2 } = useT();
  const { status, score, band, factors } = readiness;
  const scored = status === "OK" && score != null && band != null;
  const present = factors.filter((f) => f.status === "OK" && f.contribution != null);
  const absent = factors.filter((f) => !present.includes(f));
  const rebalancedMissing = absent.filter((f) => f.status === "MISSING");

  if (!scored) {
    return (
      <section className="ui-read ui-s5 day-answer" data-state="insufficient" aria-labelledby={titleId}>
        <h2 id={titleId} className="ui-sub">
          {day.readiness}
        </h2>
        <p className="day-nocall">{isToday ? day.insufficient.noCallToday : day.insufficient.noCallDay}</p>
        {insufficientReasons(readiness).map((reason) => (
          <p key={reason} className="ui-sub">
            {reason}
          </p>
        ))}
        <ul className="ui-factors day-plainfactors">
          {factors.map((f) => (
            <li key={f.key} data-factor={f.key} data-status={f.status}>
              <span>{day.factorLabel[f.key]}</span>
              <b>{f.status === "MISSING" ? missingText(f) : f.key === "LOAD" && f.value != null ? day.insufficient.loadRatio(valueText(f)) : valueText(f)}</b>
            </li>
          ))}
        </ul>
        {present.length > 0 && <ScoringDetails readiness={readiness} present={present} rebalancedMissing={rebalancedMissing} scored={false} />}
      </section>
    );
  }

  // v2 §7 ReadinessReceipt: takeaway → score + band word/range → written sum → threshold scale → slot bar → band rows
  // with points → sum row "Samen 66 van 100" → the arithmetic one tap deeper.
  const exact = present.reduce((sum, f) => sum + (f.contribution ?? 0), 0);
  // V5-2 §15.4: the formula line carries numbers only; the names live in the legend under the bar.
  const writtenParts = present.map((f) => pointsNumber(f.contribution ?? 0)).join(" + ");
  const written = v2.writtenSum(formatNumber(score), writtenParts, formatNumber(exact, 1));
  const slots = factors.map((f) => ({ f, max: maxPoints(f, readiness.coverage), points: f.status === "OK" ? (f.contribution ?? 0) : 0 }));
  const legendName = (f: ReadinessFactor) => v2.sumPart[f.key].charAt(0).toUpperCase() + v2.sumPart[f.key].slice(1);
  // The spoken text: one sentence per legend item, in bar order.
  const spoken = slots.map(({ f, max, points }) => (f.status === "OK" ? `${legendName(f)}: ${v2.pointsOf(pointsNumber(points), pointsNumber(max))}.` : `${legendName(f)}: ${missingText(f)}.`)).join(" ");
  const dotPct = Math.max(0, Math.min(100, score));
  return (
    <section className="ui-sec ui-s5 day-answer" data-state="ok" data-band={band} aria-labelledby={titleId}>
      <div className="ui-sec-h">
        <h2 id={titleId}>{day.readiness}</h2>
        <span className="ui-foot">{v2.ourScore}</span>
      </div>
      <div className="ui-panel ui-flush day-receipt">
        <div className="day-receipt-top">
          <p className="ui-takeaway day-instruction">{day.bandInstruction[band]}</p>
          <p className="day-score">
            <b className="num" data-testid="readiness-score">
              {score}
            </b>
            <span className="day-score-of">/ 100</span>
            <span className="ui-sr">{day.scoring.srReadiness}</span>
            <span className="day-bandword">
              <b>{day.band[band]}</b>
              {keepRanges(v2.bandRange[band])}
            </span>
          </p>
          <p className="day-wsum" data-testid="written-sum">
            {written}
          </p>
          <div className="day-thresh" aria-hidden="true">
            <span className="day-thresh-bar">
              <i style={{ width: "50%" }} />
              <i style={{ width: "25%" }} />
              <i style={{ width: "25%" }} />
              <b style={{ left: `${dotPct}%` }} />
            </span>
            <span className="day-thresh-labels">
              <span style={{ width: "50%" }}>{v2.thresholds.TAKE_IT_EASY}</span>
              <span style={{ width: "25%" }}>{keepRanges(v2.thresholds.MODERATE)}</span>
              <span style={{ width: "25%" }}>{v2.thresholds.READY}</span>
            </span>
          </div>
          <div className="day-slots" role="img" aria-label={spoken}>
            <span className="day-slotbar">
              {slots.map(({ f, max, points }) => (
                <span key={f.key} className={`day-slot m-${FACTOR_METRIC[f.key]}`} style={{ flexGrow: max }} data-factor={f.key}>
                  <i style={{ width: `${max > 0 ? Math.min(100, (points / max) * 100) : 0}%` }} />
                </span>
              ))}
            </span>
            <span className="day-slotlab" aria-hidden="true">
              {slots.map(({ f, points }) => (
                <span key={f.key}>
                  <MetricMark metric={FACTOR_METRIC[f.key]} />
                  {legendName(f)} <b className="num">{f.status === "OK" ? pointsNumber(points) : "—"}</b>
                </span>
              ))}
            </span>
          </div>
          <Disclosure tone="explain" summary={common.explain} className="day-explain">
            {day.readinessExplain.map((line) => (
              <p key={line}>{line}</p>
            ))}
          </Disclosure>
        </div>
      <ul className="ui-bands ui-hairlist" aria-label={day.scoring.contributions}>
        {present.map((f) => {
          const range = f.range;
          const hasBand = range != null && range.low != null && range.high != null && range.status !== "WARMING_UP";
          const sr =
            hasBand && range.source === "GARMIN_BALANCED"
              ? common.band.srBalanced(formatNumber(range.low), formatNumber(range.high), valueText(f))
              : hasBand && range.source === "SAFE_RANGE"
                ? common.band.srSafe(formatNumber(range.low, 1), formatNumber(range.high, 1), valueText(f))
                : undefined;
          return (
            <BandRow
              key={f.key}
              as="li"
              data-factor={f.key}
              label={day.factorLabel[f.key]}
              valueText={valueText(f)}
              value={hasBand && f.value != null ? f.value : undefined}
              low={hasBand ? range.low ?? undefined : undefined}
              high={hasBand ? range.high ?? undefined : undefined}
              srText={sr}
              word={(range ? withWindow(rangeWord(f.key, range), range.source) : null) ?? referenceText(f) ?? ""}
              metric={FACTOR_METRIC[f.key]}
              points={<PointsOf points={f.contribution ?? 0} max={maxPoints(f, readiness.coverage)} />}
            />
          );
        })}
      </ul>
      {absent.length > 0 && (
        <ul className="slotMissing">
          {absent.map((f) => (
            <li key={f.key} data-factor={f.key} className="ui-sub">
              {day.factorLabel[f.key]}: {missingText(f)}
            </li>
          ))}
        </ul>
      )}
      <p className="day-sumrow">
        <span>{v2.together(formatNumber(score))}</span>
        <span className="num">{score}</span>
      </p>
      <div className="day-receipt-foot">
        <ScoringDetails readiness={readiness} present={present} rebalancedMissing={rebalancedMissing} scored />
      </div>
      </div>
    </section>
  );
}
