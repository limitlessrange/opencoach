"use client";

import { useT } from "@/components/i18n/LangProvider";

/**
 * v4 D24 range control: under the lede, left, ≤ 248 × 32, drives every chart on the page. A radio group. The labels
 * ("3 m") and the spoken words ("3 maanden") come from `status.detail`, keyed by the number of days.
 */
export function RangeControl({ options, value, onChange }: { options: readonly number[]; value: number; onChange: (v: number) => void }) {
  const { status: t } = useT();
  return (
    <div className="ui-switch4 ui-range v4-range" role="radiogroup" aria-label={t.detail.range}>
      {options.map((o) => (
        <button key={o} type="button" role="radio" aria-checked={o === value} aria-label={t.detail.rangeSpoken[o]} onClick={() => onChange(o)}>
          {t.detail.ranges[o]}
        </button>
      ))}
    </div>
  );
}
