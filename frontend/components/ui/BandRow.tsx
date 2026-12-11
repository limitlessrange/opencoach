import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { formatNumber } from "@/lib/format";
import { Disclosure } from "./Disclosure";
import { MetricMark } from "@/components/v2/Marks";
import { SHAPE, type MetricId } from "@/lib/v2";

/** How far the scale reaches past each band edge, in band widths: band = mean ± 1 SD, so the scale is mean ± 2.5 SD. */
export const BAND_PAD = 0.75;

export interface BandPosition {
  /** Left edge of the band, % of the scale. */
  lowPct: number;
  /** Right edge of the band, % of the scale. */
  highPct: number;
  /** Today's dot, % of the scale, clamped to 0..100. */
  dotPct: number;
  /** Set when today lies past the scale's end: the dot sits on that end as an edge marker. */
  out?: "low" | "high";
}

const round = (n: number) => Math.round(n * 10) / 10;

/**
 * Where the band and today's dot sit on a scale that is the band plus BAND_PAD band widths on each side. Every row
 * gets the same relative scale, so bands line up down a list and the dot's distance means the same thing in each row.
 * A zero-width band (no spread yet) gets a nominal width of 10 % of its value (at least 1) so the dot still has room.
 */
export function bandPosition(value: number, low: number, high: number): BandPosition {
  const lo = Math.min(low, high);
  const hi = Math.max(low, high);
  const width = hi - lo > 0 ? hi - lo : Math.max(Math.abs(lo) * 0.1, 1);
  const mid = (lo + hi) / 2;
  const min = mid - width / 2 - BAND_PAD * width;
  const span = width * (1 + 2 * BAND_PAD);
  const pct = (n: number) => ((n - min) / span) * 100;
  const raw = pct(value);
  const out = raw < 0 ? "low" : raw > 100 ? "high" : undefined;
  return {
    lowPct: round(pct(mid - width / 2)),
    highPct: round(pct(mid + width / 2)),
    dotPct: round(Math.min(100, Math.max(0, raw))),
    ...(out ? { out } : {}),
  };
}

/**
 * One contributor against "your usual" (system.md 4.10): label and value, a hairline scale with the usual band and a
 * dot for today, one plain word for where it sits. Neutral ink only: the position carries the meaning, never colour.
 * The scale is decoration for sighted readers (aria-hidden); the word and an sr-only sentence say the same in text.
 * With `children` (the arithmetic) the whole row is the summary of a disclosure: one tap deeper, no extra line.
 */
export function BandRow({
  label,
  valueText,
  value,
  low,
  high,
  word,
  lowText,
  highText,
  srText,
  summary,
  children,
  as: Tag = "div",
  className = "",
  metric,
  points,
  "data-factor": dataFactor,
}: {
  /** v2 §7 BandRow: the metric's mark before the label and its shape as today's marker (colour + shape = identity). */
  metric?: MetricId;
  /** v2: "19,2 van 30 punten" under the row (the receipt's points column). */
  points?: ReactNode;
  label: ReactNode;
  /** The value as shown, with its unit ("48 ms"). */
  valueText: string;
  /** Today's number for the dot; with no band (warming up, no personal baseline) the row shows no scale. */
  value?: number;
  /** The usual band (28-day mean - 1 SD .. + 1 SD). */
  low?: number;
  high?: number;
  /** One localised word or phrase: "binnen je normaal", "lager dan normaal". */
  word: string;
  /** Band edges as text for the screen-reader sentence; default: rounded numbers in the active locale. */
  lowText?: string;
  highText?: string;
  /** Replaces the default screen-reader sentence (e.g. for a window other than 28 days). */
  srText?: string;
  /** Screen-reader cue that the row opens the arithmetic; default "How is this worked out?". */
  summary?: string;
  children?: ReactNode;
  as?: "div" | "li";
  className?: string;
  "data-factor"?: string;
}) {
  const { common } = useT();
  const pos = value != null && low != null && high != null ? bandPosition(value, low, high) : null;
  const sr =
    srText ??
    (low == null || high == null
      ? ""
      : common.band.sr(
      lowText ?? formatNumber(Math.min(low ?? 0, high ?? 0)),
      highText ?? formatNumber(Math.max(low ?? 0, high ?? 0)),
      valueText,
    ));
  const row = (
    <span className="ui-band-in">
      <span className="ui-band-label">
        {metric && <MetricMark metric={metric} />}
        {label}
      </span>
      <b className="ui-band-val">{valueText}</b>
      <span className="ui-band-scale" aria-hidden="true">
        {pos && (
          <span className="ui-band-track">
            <i className="ui-band-usual" style={{ left: `${pos.lowPct}%`, width: `${round(pos.highPct - pos.lowPct)}%` }} />
            <i className={`ui-band-dot${metric ? ` ${SHAPE[metric]} m-${metric}` : ""}`} data-out={pos.out} style={{ left: `${pos.dotPct}%` }} />
          </span>
        )}
      </span>
      <span className="ui-band-word">
        {word}
        <span className="ui-sr">
          {sr && `. ${sr}`}
          {children != null && ` ${summary ?? common.band.how}`}
        </span>
      </span>
      {points != null && <span className="ui-band-pts">{points}</span>}
    </span>
  );
  return (
    <Tag className={`ui-band ${className}`.trim()} data-factor={dataFactor}>
      {children != null ? (
        <Disclosure tone="row" summary={row} className="ui-band-d">
          <div className="ui-band-how">{children}</div>
        </Disclosure>
      ) : (
        row
      )}
    </Tag>
  );
}
