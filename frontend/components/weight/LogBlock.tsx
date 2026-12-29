"use client";

import { useF } from "@/components/food/useF";
import { sendsOf, type LogKind } from "@/lib/burned";
import { kcalN, nb } from "@/lib/food";
import { DASH } from "@/lib/format";
import type { DayLog } from "./useDayLog";
import "./burned.css";

/**
 * Design 8: the reason a day gives and its one button, in "Gegeten en verbrand" and on that day's Eten page (ADR 0022 F40). The line is a
 * polite live region; the button is the same element through confirm, busy, "Opnieuw" and missing, so focus never moves (busy =
 * aria-disabled + aria-busy, never `disabled`).
 */
export function LogBlock({
  date,
  kind,
  intakeKcal,
  log,
  onFocus,
  onBlur,
}: {
  date: string;
  kind: LogKind;
  intakeKcal: number | null;
  log: DayLog;
  onFocus: () => void;
  onBlur: (e: React.FocusEvent<HTMLButtonElement>) => void;
}) {
  const { f } = useF();
  const mine = log.saving !== null && log.saving.date === date ? log.saving : null;
  const saveFailed = mine?.phase === "SAVE_FAILED";
  const readFailed = mine?.phase === "READ_FAILED";
  const reason =
    kind === "low" ? nb(f("burned.log.low", { kcal: intakeKcal === null ? DASH : kcalN(intakeKcal) })) : f(kind === "marked" ? "burned.log.marked" : "burned.log.confirmed");
  const words = saveFailed || readFailed ? f("food.saveRetry") : f(kind === "confirmed" ? "burned.log.missing" : "burned.log.confirm");
  return (
    <div className="be-log">
      <div className="be-logstatus" role="status">
        {readFailed ? (
          <p className="be-logline">{f("burned.log.readFailed")}</p>
        ) : (
          <>
            <p className="be-logline">{reason}</p>
            {saveFailed && <p className="be-logline be-logfail">{f("burned.log.saveFailed")}</p>}
          </>
        )}
      </div>
      <button
        type="button"
        className="wk-textbtn fa-verb be-logbtn"
        data-log={date}
        aria-disabled={log.busy || undefined}
        aria-busy={log.busy || undefined}
        onFocus={onFocus}
        onBlur={onBlur}
        onClick={() => {
          if (!log.busy) log.press(date, mine !== null ? mine.sends : sendsOf(kind));
        }}
      >
        {words}
      </button>
    </div>
  );
}
