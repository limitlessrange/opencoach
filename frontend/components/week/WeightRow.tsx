"use client";

import { Fragment, type ReactNode } from "react";
import { getWeight, type Weight } from "@/lib/api";
import { nb } from "@/lib/food";
import { DASH, formatNumber } from "@/lib/format";
import { shortDay, weightWords } from "@/lib/planWeek";
import { joinUnit } from "@/lib/planWords";
import { useQuiet } from "./useQuiet";
import { useW } from "./useW";
import { useWidth } from "./useWidth";
import "./week.css";

/** D46: the measured numbers of the sentence stand out (640 ink); the words around them stay at 400. */
function Nums({ text }: { text: string }) {
  const out: ReactNode[] = [];
  let at = 0;
  for (const hit of text.matchAll(/\d+(?:[.,]\d+)?/g)) {
    out.push(text.slice(at, hit.index), <b key={hit.index}>{hit[0]}</b>);
    at = hit.index + hit[0].length;
  }
  out.push(text.slice(at));
  return (
    <>
      {out.map((o, i) => (
        <Fragment key={i}>{o}</Fragment>
      ))}
    </>
  );
}

const MIN_DOT_GAP = 6;

/**
 * D46: avg7 as a 2 pt line (v5: the weight hue), weigh-ins as filled ink3 dots r 1.5 (ADR 0038 F7) (only where neighbours are >= 6 px apart, so 90 days never
 * make a rope), the now mark on the latest weigh-in (#296), the goal as a dashed rule. No hue; < 3 points = none. `wide` is the sentence-wide variant.
 */
export function WeightMini({ weight, wide = false }: { weight: Weight; wide?: boolean }) {
  const { w } = useW();
  const pts = weight.points;
  if (pts.length < 3) return null;
  const W = wide ? 360 : 120;
  const H = wide ? 72 : 36;
  const t0 = new Date(`${pts[0].date}T12:00:00Z`).getTime();
  const t1 = new Date(`${pts[pts.length - 1].date}T12:00:00Z`).getTime();
  const values = [...pts.map((p) => p.kg), ...pts.flatMap((p) => (p.avg7Kg === null ? [] : [p.avg7Kg])), ...(weight.goalKg === null ? [] : [weight.goalKg])];
  const lo = Math.min(...values);
  const hi = Math.max(...values);
  const pad = Math.max((hi - lo) * 0.12, 0.1);
  const y = (kg: number) => 4 + (1 - (kg - (lo - pad)) / (hi - lo + 2 * pad)) * (H - 8);
  const x = (date: string) => 5 + (t1 === t0 ? 0.5 : (new Date(`${date}T12:00:00Z`).getTime() - t0) / (t1 - t0)) * (W - 10);
  const line = pts.filter((p) => p.avg7Kg !== null).map((p, i) => `${i === 0 ? "M" : "L"}${x(p.date).toFixed(1)},${y(p.avg7Kg ?? 0).toFixed(1)}`).join(" ");
  const last = pts[pts.length - 1];
  const dots: typeof pts = [];
  let lastX = -Infinity;
  for (const p of pts) {
    if (x(p.date) - lastX >= MIN_DOT_GAP) {
      dots.push(p);
      lastX = x(p.date);
    }
  }
  return (
    <div className={`wk-mini${wide ? " wk-mini-wide" : ""}`} aria-hidden="true">
      <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H}>
        {weight.goalKg !== null && <line x1="0" x2={W} y1={y(weight.goalKg)} y2={y(weight.goalKg)} className="wk-goal" />}
        {dots.map((p) => (
          <circle key={p.date} cx={x(p.date)} cy={y(p.kg)} r="1.5" className="wk-dot" />
        ))}
        {line && <path d={line} className="wk-avg" />}
        {/* #296: the big dot is the latest weigh-in, the number the readout and the goal sentence use; the average line ends without a mark. */}
        <circle cx={x(last.date)} cy={y(last.kg)} r="5" className="wk-nowmark" />
      </svg>
      {weight.goalKg !== null && <span className="wk-goal-l">{w("weight.goalRef", { goal: formatNumber(weight.goalKg) })}</span>}
    </div>
  );
}

/** D46 weight row (Week foot, Presteren card): number, sentence, ink mini. Silent on a failed read, one line without weigh-ins. */
export function WeightRow({ card = false }: { card?: boolean }) {
  const { w, x } = useW();
  const q = useQuiet("weight", getWeight, "profile"); // the goal comes from the coach profile (ADR 0025 `profile` refresh)
  const [ref, width] = useWidth();
  if (q.state === "failed") return null;
  if (q.state === "loading") return <div className="ui-skel wk-weight-skel" data-state="loading" />;
  const weight = q.data;
  const words = weightWords(w, weight);
  const cls = `wk-weight${card ? " wk-weight-card" : ""}`;
  if (words === null || weight.latestKg === null) {
    return (
      <section className={cls} aria-labelledby="wk-weight-h" ref={ref}>
        <h2 id="wk-weight-h" className="wk-weight-h">
          {w("weight.title")}
        </h2>
        <p className="wk-weight-none">{w("weight.none")}</p>
      </section>
    );
  }
  // Wide (the row is >= 480 px): the mini goes under the sentence at column width; otherwise it sits beside the number.
  const wide = width >= 480;
  const foot = nb([weight.latestDate ? x.weighed.replace("{date}", shortDay(weight.latestDate)) : null, w("weight.window")].filter(Boolean).join(" · "));
  return (
    <section className={cls} aria-labelledby="wk-weight-h" ref={ref} data-wide={wide || undefined}>
      <h2 id="wk-weight-h" className="wk-weight-h">
        {w("weight.title")}
      </h2>
      <p className="ui-sr">{words.spoken}</p>
      <div className="wk-weight-top" aria-hidden="true">
        <p className="wk-weight-num num">{joinUnit(`${formatNumber(weight.latestKg, 1)} kg`)}</p>
        {!wide && <WeightMini weight={weight} />}
      </div>
      <p className="wk-weight-sent" aria-hidden="true">
        <Nums text={`${words.trend}${words.goal ? ` ${words.goal}` : ""}`} />
      </p>
      {wide && <WeightMini weight={weight} wide />}
      <p className="wk-weight-foot" aria-hidden="true">
        {foot || DASH}
      </p>
    </section>
  );
}
