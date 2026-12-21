"use client";

import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";

/**
 * §7 WatZieJe: under the first explained chart of a screen. Hair rule, bold 13 "Wat zie je?", at most three sentences
 * in ink2 (1 = what the marks are, 2 = what the band is, 3 = what to notice today), an optional key with real marks.
 */
export function WatZieJe({ sentences, keys }: { sentences: string[] | string; keys?: { mark: ReactNode; label: string }[] }) {
  const { v2 } = useT();
  const text = Array.isArray(sentences) ? sentences.slice(0, 3).join(" ") : sentences;
  return (
    <div className="ui-see">
      <b>{v2.watZieJe}</b>
      {text}
      {keys && keys.length > 0 && (
        <div className="ui-see-keys">
          {keys.map((k) => (
            <span key={k.label}>
              {k.mark}
              {k.label}
            </span>
          ))}
        </div>
      )}
    </div>
  );
}
