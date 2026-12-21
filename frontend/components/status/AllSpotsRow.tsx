"use client";

import { useId, type ReactNode } from "react";
import { Tick } from "./Tick";
import { Track } from "@/components/ui/Track";
import { useT } from "@/components/i18n/LangProvider";
import type { BodyAnswer } from "@/lib/api";
import { ANSWERS } from "@/lib/followUps";
import { fill } from "@/lib/planWords";
import { allReserve, bindNumber, type AllLine, type AllSpotsState } from "@/lib/allSpotsRow";

/**
 * v5 §13.5 "All sore spots in one tap" (BL-264): under the status line, between two hairlines, a title, one line that says how it went
 * and the four answers in an OUTLINED control (not the spots' filled track, so nobody takes it for the first spot). It holds no state of
 * its own: `state` is what the spots show, a tap is `onTap` (a tap on every spot through the day's queue).
 *
 * Spoken: one radio group "Alle plekken sinds gisteren" described by its line. The line is the only live region of a row tap (the card
 * silences the lines of the spots it answered). It keeps the room of the tallest of its four lines: they stand stacked in one grid cell,
 * the hidden ones only give the height, so the answers under it never move.
 */
export function AllSpotsRow({ state, count, onTap }: { state: AllSpotsState; /** how many spots are one of "all" (the room of the line is that of its tallest line for this number) */ count: number; onTap: (word: BodyAnswer) => void }) {
  const { status: t } = useT();
  const lineId = useId();
  const text = (l: AllLine): string => {
    const raw = l.kind === "once" ? fill(t.checkin.allOnce, { n: l.n }) : l.kind === "saved" ? fill(t.checkin.allSaved, { n: l.n }) : l.n === 1 ? t.checkin.allFailedOne : fill(t.checkin.allFailed, { n: l.n });
    return bindNumber(raw, l.n);
  };
  // the stored line has the drawn tick before it (the app draws it too); the room of the line keeps it, so the reserve is the tallest line
  const drawn = (l: AllLine): ReactNode =>
    l.kind === "saved" ? (
      <>
        <Tick />
        <span>{text(l)}</span>
      </>
    ) : (
      text(l)
    );
  const reserve = allReserve(count);
  return (
    <div className="v5-all" data-all="">
      <p className="v5-all-t" aria-hidden="true">
        {t.checkin.allSpots}
      </p>
      <p className="v5-all-line" id={lineId} aria-live="polite" data-line={state.line.kind}>
        <span className={`v5-all-now${state.line.kind === "saved" ? " v5-all-ticked" : ""}`}>{drawn(state.line)}</span>
        {reserve.map((l, i) => (
          <span key={i} className={`v5-all-room${l.kind === "saved" ? " v5-all-ticked" : ""}`} aria-hidden="true" data-room="">
            {drawn(l)}
          </span>
        ))}
      </p>
      <Track
        className="v5-all-track"
        label={t.checkin.allSpots}
        describedBy={lineId}
        options={ANSWERS.map((a) => ({ value: a, label: t.strip.answers[a] }))}
        value={state.selected}
        onSelect={onTap}
      />
    </div>
  );
}
