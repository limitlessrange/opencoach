"use client";

import { useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { GlobalActions } from "@/components/ui/GlobalActions";
import { triggerSync, type Status } from "@/lib/api";
import { localToday } from "@/lib/dates";
import { localTime, longDate } from "@/lib/status";
import "@/components/nogarmin/nogarmin.css";

/** The ↻ glyph (ink3) and, while fetching, the 15 pt 8-spoke ink spinner in its place (v4 §7). Static under reduced motion. */
const Refresh = () => (
  <svg className="v4-sync-ic" viewBox="0 0 16 16" aria-hidden="true" focusable="false">
    <path d="M13.5 8a5.5 5.5 0 1 1-1.7-4" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
    <path d="M12.2 1.2v3.2H9" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
);
const Spinner = () => (
  <svg className="v4-spin" viewBox="0 0 16 16" aria-hidden="true" focusable="false">
    {Array.from({ length: 8 }, (_, i) => (
      <line key={i} x1="8" y1="1.5" x2="8" y2="4.5" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" opacity={1 - i * 0.1} transform={`rotate(${i * 45} 8 8)`} />
    ))}
  </svg>
);

/**
 * v4 D16 "Bijgewerkt 07:12 ↻": the ONE freshness readout and the refresh control (typographic: 15/400 `ink2`, ↻ `ink3`,
 * 44 pt box, pressed `surface2`). Tap = the existing POST /api/sync, then quiet re-reads while the sync runs (ADR 0004).
 * Web: no pull-to-refresh and no ⌘R override (the browser owns both); results inline, never a toast.
 */
export function SyncControl({ lastSyncedAt, date, onSynced }: { lastSyncedAt: string | null; date: string; onSynced: () => Promise<boolean> }) {
  const { status: t } = useT();
  const [phase, setPhase] = useState<"idle" | "busy" | "done" | "failed">("idle");
  // D16 (amended 2026-12-16): a failure keeps the age of the data beside it. It is cleared by the next start and by a newer sync time.
  const [failedAt, setFailedAt] = useState<string | null>(null);
  const time = localTime(lastSyncedAt);
  const syncDay = lastSyncedAt ? localToday(new Date(lastSyncedAt)) : null;
  const when = time === null ? t.sync.never : syncDay === date ? t.sync.updated(time) : t.sync.lastSync(t.top.yesterdayAt(time));
  const failed = phase === "failed" && failedAt === lastSyncedAt;
  const failedText = time === null ? t.sync.failed : `${t.sync.failed} · ${when}`;

  async function run() {
    if (phase === "busy") return;
    setPhase("busy");
    const fail = () => {
      setFailedAt(lastSyncedAt);
      setPhase("failed");
    };
    try {
      const r = await triggerSync();
      if (r.result === "DISABLED") {
        fail();
        return;
      }
      for (let i = 0; i < 3; i++) {
        await new Promise((res) => setTimeout(res, 3000));
        await onSynced();
      }
      setPhase("done");
    } catch {
      fail();
    }
  }

  const shown = phase === "busy" ? t.sync.busy : phase === "done" ? t.sync.done : failed ? failedText : when;
  const live = phase === "failed" && !failed ? "" : phase === "idle" ? "" : shown;
  return (
    <>
      <button type="button" className="v4-sync" onClick={() => void run()} aria-label={t.sync.a11y(failed ? failedText : when)} aria-busy={phase === "busy" || undefined} data-phase={failed ? "failed" : phase === "failed" ? "idle" : phase}>
        <span>{shown}</span>
        {phase === "busy" ? <Spinner /> : <Refresh />}
      </button>
      <span className="ui-sr" aria-live="polite">
        {live}
      </span>
    </>
  );
}

/** v4 §5 top line: "Zondag 22 november · Bijgewerkt 07:12 ↻" + the global actions `+` · Instellingen (tab roots; wide: `+` only). */
export function TopLine({
  s,
  onSynced,
  withDate = true,
  actions = true,
  noGarmin,
  dateOnly = false,
}: {
  s: Pick<Status, "date" | "lastSyncedAt">;
  /** O5 V7: only the date, while the first-sync strip is the page's one statement about fetching (no "Nog niet opgehaald", no refresh). */
  dateOnly?: boolean;
  onSynced: () => Promise<boolean>;
  withDate?: boolean;
  /** ADR 0033 5.1, mode NONE: the date ends in " · " + this (`nog.top`) and there is nothing to refresh, so no sync control. */
  noGarmin?: string;
  /** False where a header above already holds the global actions (the Verloop segment bar): one set per page. */
  actions?: boolean;
}) {
  return (
    <header className="v3-top">
      {/* V5-2: two units. The " · " is the FIRST thing inside the second unit, drawn in the gap before it; when the second unit
          wraps to its own line it sits left of the line's start and the clipped row hides it, so a separator never ends or
          starts a line (design-anti-patterns "list separator on a wrapped line"). textContent keeps "date · part". */}
      <p className="v3-date">
        {withDate && <span className="v4-date">{longDate(s.date)}</span>}
        {dateOnly ? null : (
          <span className="v3-date-b">
            {withDate && (
              <span className="v3-date-sep" aria-hidden="true">
                {" · "}
              </span>
            )}
            {noGarmin ? <span className="nog-top">{noGarmin}</span> : <SyncControl lastSyncedAt={s.lastSyncedAt} date={s.date} onSynced={onSynced} />}
          </span>
        )}
      </p>
      {actions && <GlobalActions />}
    </header>
  );
}
