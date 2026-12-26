"use client";

import { useT } from "@/components/i18n/LangProvider";
import { MetricMark } from "@/components/v2/Marks";
import { halfBand } from "@/components/v2/EffectStrip";
import type { Status } from "@/lib/api";
import { nb } from "@/lib/food";
import { countText, effectWord, findingText, formatEffectDelta, typeName } from "@/lib/insights";
import { effectMetricId, SHAPE } from "@/lib/v2";

type Effect = NonNullable<Status["effectOfTheDay"]>;

/** The group the headline speaks about (TIME_OF_DAY has two groups): the one whose mean is closest; the rest are "other". */
function split(e: Effect): { head: number[]; other: number[] } {
  const groups = new Map<string, number[]>();
  for (const p of e.points) groups.set(p.group, [...(groups.get(p.group) ?? []), p.delta]);
  const target = e.card.headline?.delta ?? 0;
  let best: string | null = null;
  let gap = Infinity;
  for (const [g, deltas] of groups) {
    const mean = deltas.reduce((a, b) => a + b, 0) / deltas.length;
    if (Math.abs(mean - target) < gap) {
      gap = Math.abs(mean - target);
      best = g;
    }
  }
  const head = best ? (groups.get(best) ?? []) : [];
  const other = [...groups].filter(([g]) => g !== best).flatMap(([, d]) => d);
  return { head, other };
}

/**
 * v4 §6 "Bij jou gezien", in its own `surface` card (V5-2 §13.1 row 10: never loose on the canvas): the one effect that fits today's call (ADR 0014
 * S12) as an effect strip on ONE baseline: `band-bg` "je normaal" labelled above, the headline group's sessions as the
 * metric's shape, the other group's sessions hollow `ink3` r 3, the mean as a 2 pt ink rule with its label on the same
 * top line. Labels are HTML. Absent when the backend serves null. The door to Wat werkt sits in the door list below.
 */
export function SeenCard({ effect }: { effect: Status["effectOfTheDay"] }) {
  const { status: t } = useT();
  if (!effect || !effect.card.headline) return null;
  const { card } = effect;
  const h = card.headline!;
  const metric = effectMetricId(h.metric);
  const { head, other } = split(effect);
  const half = halfBand(h.metric, h.delta, h.effectSd);
  const extent = Math.max(...head.map(Math.abs), ...other.map(Math.abs), Math.abs(h.delta), half) * 1.2 || 1;
  const x = (v: number) => ((v + extent) / (2 * extent)) * 100;
  const sign = h.delta > 0 ? "+" : h.delta < 0 ? "−" : "";
  const word = effectWord(card);
  const meanX = x(h.delta);
  return (
    <section className="v4-seen v5-card" aria-labelledby="v3-seen-h">
      <h2 id="v3-seen-h" className="v4-sec">
        {t.seen}
      </h2>
      <div className="v4-seen-body">
        <p className="v3-seen-kind">{t.seenKind(typeName(card).toLowerCase())}</p>
        <p className="v3-seen-h">
          <MetricMark metric={metric} /> {findingText(card)}
        </p>
        <div className={`v3-dots m-${metric}`} aria-hidden="true">
          <div className="v4-strip">
            <span className="v4-strip-band" style={{ left: `${x(-half)}%`, width: `${x(half) - x(-half)}%` }} />
            <span className="v4-strip-base" />
            {other.map((d, i) => (
              <i key={`o${i}`} className="v4-dot-other" style={{ left: `${x(d)}%` }} />
            ))}
            {head.map((d, i) => (
              <i key={i} className={`v3-dot ${SHAPE[metric]}`} style={{ left: `${x(d)}%` }} />
            ))}
            <span className="v4-strip-mean" style={{ left: `${meanX}%` }} />
            <span className="v4-strip-meanlab num" style={meanX > 70 ? { right: `${100 - meanX}%`, paddingRight: 5 } : { left: `${meanX}%`, paddingLeft: 5 }}>
              {t.seenMean(`${sign}${formatEffectDelta(h.metric, Math.abs(h.delta))}`)}
            </span>
          </div>
          {/* One caption per band (V5-2 F3 re-check S-C): the axis word "geen verschil" centred under the band names it, so
              there is no separate "je normaal" label; "gem. ..." stays above the mean line */}
          <div className="v3-dots-words">
            {t.seenAxis.map((w) => (
              <span key={w}>{w}</span>
            ))}
          </div>
        </div>
        <p className="v3-seen-meta">{nb([word, countText(card)].filter(Boolean).join(" · "))}</p>
      </div>
    </section>
  );
}
