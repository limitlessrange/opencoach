"use client";

import { useT } from "@/components/i18n/LangProvider";
import type { FactorKey, History, HistoryDay } from "@/lib/api";
import { formatNumber } from "@/lib/format";
import { FACTOR_METRIC, place, runs, SHAPE, yScale } from "@/lib/v2";
import { MetricMark } from "./Marks";

const ROWS: { key: FactorKey; field: keyof Pick<HistoryDay, "sleepScore" | "restingHr" | "bodyBatteryAtWake">; unit: string }[] = [
  { key: "SLEEP", field: "sleepScore", unit: "" },
  { key: "RESTING_HR", field: "restingHr", unit: " bpm" },
  { key: "BODY_BATTERY", field: "bodyBatteryAtWake", unit: "" },
];

/**
 * §8.6 small multiples instead of a second axis: sleep, resting HR and Body Battery over the last 14 nights on a shared
 * X. Each row has its own band, its shape in the label and at the focus night, and that night's value + word on the
 * right. One takeaway above counts how many sit outside their band.
 */
export function SmallMultiples({ history, focusDate }: { history: History; focusDate: string | null }) {
  const { v2 } = useT();
  let end = focusDate ? history.days.findIndex((d) => d.date === focusDate) : -1;
  if (end < 0) end = history.days.length - 1;
  const days = history.days.slice(Math.max(0, end - 13), end + 1);
  const n = days.length;
  const x = (i: number) => 2 + (n <= 1 ? 0 : (i * 96) / (n - 1));
  const rows = ROWS.map((r) => {
    const values = days.map((d) => d[r.field]);
    const range = history.bands[r.key] ?? null;
    const last = values[n - 1] ?? null;
    return { ...r, values, range, last, where: place(last, range) };
  });
  const outside = rows.filter((r) => r.where && r.where.direction !== 0).length;
  return (
    <div className="v2-sm-wrap">
      <p className="ui-takeaway">{v2.multiples.takeaway(outside)}</p>
      <div className="v2-sm">
        {rows.map((r) => {
          const band = r.range && r.range.status !== "WARMING_UP" && r.range.low !== null && r.range.high !== null ? r.range : null;
          const s = yScale(r.values, band, 6, 34);
          const metric = FACTOR_METRIC[r.key];
          return (
            <div key={r.key} className={`v2-sm-row m-${metric}`}>
              <span className="v2-sm-lab">
                <MetricMark metric={metric} />
                {v2.readout[r.key]}
              </span>
              <span className="v2-sm-plot" aria-hidden="true">
                <svg className="ui-chart" viewBox="0 0 100 40" preserveAspectRatio="none" focusable="false">
                  {band && (
                    <>
                      <rect className="bandr" x="0" width="100" y={s.y(band.high!)} height={s.y(band.low!) - s.y(band.high!)} />
                      <line className="edge" x1="0" x2="100" y1={s.y(band.high!)} y2={s.y(band.high!)} />
                      <line className="edge" x1="0" x2="100" y1={s.y(band.low!)} y2={s.y(band.low!)} />
                    </>
                  )}
                  {runs(r.values, x, s.y).map((pts) => (
                    <polyline key={pts} className="thin" points={pts} />
                  ))}
                </svg>
                {r.last !== null && <i className={`mk ${SHAPE[metric]} v2-mini-today`} style={{ left: `${x(n - 1)}%`, top: `${(s.y(r.last) / 40) * 100}%` }} />}
              </span>
              <span className="v2-sm-val">
                <b>
                  {formatNumber(r.last)}
                  {r.last !== null && r.unit}
                </b>
                {r.where?.word ?? ""}
              </span>
            </div>
          );
        })}
      </div>
    </div>
  );
}
