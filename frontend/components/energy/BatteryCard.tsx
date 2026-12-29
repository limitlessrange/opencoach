"use client";

import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode, type RefObject } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Disclosure } from "@/components/ui/Disclosure";
import { BATTERY_PARTS, type Batteries, type BatteriesWrite, type BatteryExercise, type EnergyCheck } from "@/lib/api";
import { cardKind, firstOpen, tallyOf } from "@/lib/batteries";
import type { Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { BatteryFlow, Tally } from "./BatteryFlow";
import { BatterySmall, type Small, type SmallAct } from "./BatterySmall";
import "./day.css";
import "./batteries.css";

/** What the page hands the card for something small: the exercise as last applied, the visit's state, and the taps. */
export interface SmallBlock {
  exercise: BatteryExercise;
  state: Small;
  /** A sheet of the page is open: focus does not move. */
  quiet: boolean;
  onRow: () => void;
  onOther: () => void;
  onVerb: (a: SmallAct, again: boolean) => void;
  onFocused: () => void;
}

/**
 * Block 4 of the day (ADR 0035 sections 2.5, 3; design batteries.md section 3): "Lichaam, gevoel en hoofd". Not started: the intro and
 * "Beginnen"; partial: "n van 10 ingevuld", "Wat je al invulde, is bewaard." and "Verder" (the first screen without a stored
 * answer); complete: three rows (name, bar on a 0-100 track, number) and "Aanpassen"; a date that is not editable (or after a 400 on
 * `date`): `battery.error.date` where relevant, the rows, no verb. An old day (`batteries` null, `check` set) shows "Moeheid: ..." and
 * its note and no verb; a day with both shows the rows first. Nothing at all when the day has neither (an older server).
 */
export function BatteryCard({
  batteries,
  check,
  yesterday,
  onSave,
  focusNext: focusNextRef,
  reminder = null,
  autoOpen = false,
  onAutoOpened,
  small = null,
}: {
  batteries: Batteries | null;
  check: EnergyCheck | null;
  yesterday: boolean;
  onSave: (patch: BatteriesWrite) => Promise<void>;
  /** Held by the page, which stays while the date's card is replaced: set by a card that unmounts with its flow open, the next one takes focus on its heading. */
  focusNext: RefObject<boolean>;
  /** The question about the evening reminder (ADR 0035 section 11.12), drawn as the last block of every kind of card that has `batteries`. The page owns its state. */
  reminder?: ReactNode;
  /** `?check=1` (section 11.13): the page's verdict that the check opens at its first statement. It acts only while the flow is closed; the card says when it took it. */
  autoOpen?: boolean;
  onAutoOpened?: () => void;
  /** Something small at a very low score (ADR 0035 section 12.12): the page's state and handlers; drawn only in the complete card of an editable day. null = none. */
  small?: SmallBlock | null;
}) {
  const t = useT();
  const w = t.batteries.words as Words;
  const e = t.energy.words as Words;
  const id = useId();
  const [flow, setFlow] = useState<{ start: number } | null>(null);
  const [dateError, setDateError] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const refocus = useRef(false);
  // after the flow closes the button he came from may be another one (or gone): focus goes to the card's heading
  useEffect(() => {
    if (flow === null && refocus.current) {
      refocus.current = false;
      heading.current?.focus();
    }
  }, [flow]);
  // the card is keyed by the date: when the date passes with the flow open, this card goes and the next date's card comes. The
  // flow's dialog went with it, so focus would fall to <body>: the old card says so and the new one takes it on its heading.
  const flowOpen = useRef(false);
  useEffect(() => {
    flowOpen.current = flow !== null;
  }, [flow]);
  useEffect(() => {
    if (focusNextRef.current) {
      focusNextRef.current = false;
      heading.current?.focus();
    }
    const open = flowOpen;
    return () => {
      if (open.current) focusNextRef.current = true;
    };
  }, [focusNextRef]);

  // the question went and focus went with it (its element is gone, so focus is on <body>): the heading takes it. The card is gone with the page, so this only runs while it is on show
  // something small (ADR 0035 section 12.12): drawn in the complete card of an editable day only; a date error shows the rows and no verb
  const smallDrawn = small !== null && !yesterday && batteries !== null && batteries.editable && batteries.complete && !dateError;
  const hadSmall = useRef(smallDrawn);
  const hasReminder = reminder !== null;
  const hadReminder = useRef(hasReminder);
  useLayoutEffect(() => {
    // the block came and the question went to wait: that is no focus of its own (a block that appears moves nothing)
    const waited = smallDrawn && !hadSmall.current;
    if (hadReminder.current && !hasReminder && !waited && (document.activeElement === document.body || document.activeElement === null)) heading.current?.focus({ preventScroll: true });
    hadReminder.current = hasReminder;
  }, [hasReminder, smallDrawn]);
  // the block went (corrected, switched off, another device) and focus went with it: the heading takes it, while the check is closed and the page is on show
  useLayoutEffect(() => {
    if (hadSmall.current && !smallDrawn && flow === null && document.visibilityState !== "hidden" && (document.activeElement === document.body || document.activeElement === null)) heading.current?.focus({ preventScroll: true });
    hadSmall.current = smallDrawn;
    // eslint-disable-next-line react-hooks/exhaustive-deps -- the block's going is the event; the flow is read as it stands
  }, [smallDrawn]);
  // `?check=1` (11.13): the page's verdict opens the check at the first statement, only while it is closed (already open: it stays as it is)
  if (autoOpen && flow === null) setFlow({ start: 0 });
  useEffect(() => {
    if (autoOpen) onAutoOpened?.();
  }, [autoOpen, onAutoOpened]);

  // a date error keeps the card on screen: the re-read of that date may hold nothing (batteries null, no old check) and the words must show
  if (!batteries && !check && !dateError) return null;

  const overLine = (over: boolean | null) => (over === null ? null : <p className="en-p">{e[over ? "energy.check.answer.overYes" : "energy.check.answer.overNo"]}</p>);
  // "Moeheid: Erg moe": the old answer, the word in bold; its own over-limit line only when the day's batteries have none (one line a day)
  const oldLines = (labelId?: string) => {
    if (!check) return null;
    const [before, after] = w["battery.old.answer"].split("{feeling}");
    return (
      <div className="bt-old">
        <p id={labelId} className="en-p">
          {before}
          <b>{e[`energy.check.${check.level}`]}</b>
          {after}
        </p>
        {(batteries === null || batteries.overLimit === null) && overLine(check.overLimit)}
        <p className="en-p2">{w["battery.old.note"]}</p>
      </div>
    );
  };

  if (!batteries) {
    if (dateError) {
      // same element order as the card below (heading first), so the heading keeps focus when the re-read replaces the card
      return (
        <section className="ed-panel bt-card" aria-labelledby={id}>
          <h2 ref={heading} id={id} className="ed-h2" tabIndex={-1}>
            {w["battery.title"]}
          </h2>
          <p className="en-p en-rule bt-alert" role="alert">
            {w["battery.error.date"]}
          </p>
          {oldLines()}
        </section>
      );
    }
    return (
      <section className="ed-panel bt-card" aria-labelledby={`${id}-old`}>
        {oldLines(`${id}-old`)}
      </section>
    );
  }

  const open = (start: number) => {
    setDateError(false);
    setFlow({ start });
  };
  const close = () => {
    refocus.current = true;
    setFlow(null);
  };
  /** A 400 on `date`: midnight passed with the flow open. The flow closes, the day is read again (the failed write sent that read), the card says so. */
  const dateClosed = () => {
    refocus.current = true;
    setDateError(true);
    setFlow(null);
  };
  const kind = cardKind(batteries);
  const editable = batteries.editable && !dateError;
  const heading2 = (
    <h2 ref={heading} id={id} className="ed-h2" tabIndex={-1}>
      {w["battery.title"]}
    </h2>
  );
  const explain = (
    <Disclosure tone="explain" className="ed-explain" summary={e["energy.explain"]} summaryDescribedBy={id}>
      <p>{w["battery.explain.1"]}</p>
      <p>{w["battery.explain.2"]}</p>
      <p>{w["battery.explain.3"]}</p>
      {/* its last sentence only while the block is there, and not beside the `NEVER` line, which says the opposite (section 12.12) */}
      {smallDrawn && small?.exercise.state !== "NEVER" && <p>{w["battery.small.explain"]}</p>}
    </Disclosure>
  );
  const verb = (label: string, start: number, cls: string): ReactNode => (
    <button type="button" className={cls} aria-haspopup="dialog" onClick={() => open(start)}>
      {label}
    </button>
  );
  const rows = (
    <ul className="bt-rows">
      {BATTERY_PARTS.map((part) => {
        const n = batteries.scores[part];
        const name = w[`battery.name.${part}`];
        return (
          <li key={part} className="bt-row">
            <span className="ed-sr">{fill(w[n === null ? "battery.score.noneAlt" : "battery.score.alt"], { part: name, n: n ?? "" })}</span>
            <span className="bt-name" aria-hidden="true">
              {name}
            </span>
            {n === null ? (
              <span className="bt-none" aria-hidden="true">
                {w["battery.score.none"]}
              </span>
            ) : (
              <>
                <span className="bt-track" aria-hidden="true">
                  <i style={{ width: `${n}%` }} />
                </span>
                <span className="bt-n" aria-hidden="true">
                  {n}
                </span>
              </>
            )}
          </li>
        );
      })}
    </ul>
  );

  let body: ReactNode;
  if (!editable || kind === "complete") {
    // rows (a past or closed day: no verb), the day's over-limit line, then the old answer when the day has one
    const over = overLine(batteries.overLimit);
    body = (
      <>
        {dateError && (
          <p className="en-p en-rule bt-alert" role="alert">
            {w["battery.error.date"]}
          </p>
        )}
        {rows}
        {over && <div className="bt-lines">{over}</div>}
        {oldLines()}
        {smallDrawn && small && (
          <BatterySmall exercise={small.exercise} small={small.state} quiet={small.quiet || flow !== null} onRow={small.onRow} onOther={small.onOther} onVerb={small.onVerb} onFocused={small.onFocused} />
        )}
        <div className="bt-verbs">
          {editable && verb(w["battery.card.change"], 0, "en-textbtn")}
          {explain}
        </div>
      </>
    );
  } else if (kind === "new") {
    body = (
      <>
        <p className="en-p">{w[yesterday ? "battery.card.introYesterday" : "battery.card.intro"]}</p>
        {verb(w["battery.card.start"], 0, "en-secondary en-heavy")}
        {oldLines()}
        {explain}
      </>
    );
  } else {
    body = (
      <>
        <div className="bt-count">
          <p className="en-p">{fill(w["battery.card.progress"], { n: batteries.answered, total: batteries.total })}</p>
          <Tally stored={tallyOf(batteries)} />
        </div>
        <p className="en-p">{w["battery.card.kept"]}</p>
        {verb(w["battery.card.resume"], firstOpen(batteries), "en-secondary en-heavy")}
        {oldLines()}
        {explain}
      </>
    );
  }

  return (
    <section className="ed-panel bt-card" aria-labelledby={id}>
      {heading2}
      {body}
      {reminder}
      {flow && <BatteryFlow batteries={batteries} yesterday={yesterday} start={flow.start} onSave={onSave} onClose={close} onDateError={dateClosed} />}
    </section>
  );
}
