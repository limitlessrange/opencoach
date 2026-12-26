"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { StairGlyph } from "@/components/status/Glyphs";
import { Track } from "@/components/ui/Track";
import { Chevron } from "@/components/ui/Chevron";
import { useF } from "@/components/food/useF";
import { useNog } from "@/components/nogarmin/useNog";
import { WorkoutSheet } from "@/components/nogarmin/WorkoutSheet";
import { ApiError, getGarminMode, manualEntryOpen, readGarminMode, warmGarminMode, MOVE_NOT_VALID, moveItem, patchItemStatus, PROPOSAL_OPEN, type FixedWeekMeal, type PlannedMeal, type PlannedWorkout, type WeekDay } from "@/lib/api";
import {
  adjustedLine,
  callStep,
  dayHead,
  dayLong,
  intensityStep,
  intensityWord,
  minutesOf,
  moveRow,
  moveTargets,
  noBreak,
  workoutLine,
  workoutName,
} from "@/lib/planWeek";
import { callWord } from "@/lib/status";
import { nb } from "@/lib/food";
import { wholeRange } from "@/lib/rangeText";
import { STRENGTH_HREF } from "@/lib/strength";
import { MoveDialog } from "./MoveDialog";
import { ProposalCard, type Decision, type ProposalEntry } from "./ProposalCard";
import { useB } from "@/components/workouts/useB";
import { workoutHref } from "@/lib/builder";
import { useW } from "./useW";
import { useV } from "./useV";
import { fill } from "@/lib/planWords";
import type { CoachProposal, WeekResponse } from "@/lib/api";
import "./week.css";

// ------------------------------------------------------------------ the day strip (D36): no text in any block

export function DayStrip({ day, domain, nowMinutes }: { day: WeekDay; domain: { from: number; to: number }; nowMinutes: number | null }) {
  const span = domain.to - domain.from;
  const pos = (m: number) => `${(Math.min(Math.max(m - domain.from, 0), span) / span) * 100}%`;
  const block = (a: number, b: number) => ({ left: pos(a), width: `calc(${pos(b)} - ${pos(a)})` });
  return (
    <div className="wk-strip" aria-hidden="true">
      {day.allDayBusy ? (
        <i className="wk-busy" style={{ left: 0, width: "100%" }} />
      ) : (
        day.busy.map((b, i) => <i key={i} className="wk-busy" style={block(minutesOf(b.start), minutesOf(b.end))} />)
      )}
      {day.workouts.map((x) => (
        <i key={x.id} className="wk-work" style={block(minutesOf(x.start), minutesOf(x.start) + x.minutes)} />
      ))}
      {nowMinutes !== null && nowMinutes >= domain.from && nowMinutes <= domain.to && <i className="wk-now" style={{ left: pos(nowMinutes) }} />}
    </div>
  );
}

// ------------------------------------------------------------------ workout row (D37)

function StatusTrack({ item, date, noDone, onChanged }: { item: PlannedWorkout; date: string; /** A future occurrence: Gepland | Overgeslagen only. */ noDone: boolean; onChanged: (updated: PlannedWorkout) => void }) {
  const { w, x } = useW();
  const { n, o } = useNog();
  const [value, setValue] = useState<"PLANNED" | "DONE" | "SKIPPED">(item.status === "DONE" || item.status === "SKIPPED" ? item.status : "PLANNED");
  const [failed, setFailed] = useState<"PLANNED" | "DONE" | "SKIPPED" | null>(null);
  const [sheet, setSheet] = useState(false);
  const [noted, setNoted] = useState(false);
  // E30 (O3 fix B2): a 409 GARMIN_CONNECTED from the sheet says so under the track until the person leaves the page
  const [connected, setConnected] = useState(false);
  useEffect(() => {
    if (!noDone) warmGarminMode(); // once per page session, only when no read gave the hint yet
  }, [noDone]);

  async function save(next: "PLANNED" | "DONE" | "SKIPPED") {
    const before = value;
    setValue(next);
    setFailed(null);
    try {
      onChanged(await patchItemStatus(item, next));
    } catch {
      setValue(before);
      setFailed(next);
    }
  }

  // ADR 0033 5.5: without a connected Garmin "Gedaan" opens the manual sheet prefilled. O3 fix W10: the tap acts at once
  // on the mode this session already read (Vandaag's weight, /api/functions, the Week page's warm-up); only when nothing
  // was read yet does it wait for the read (any failure of the read is CONNECTED: the existing PATCH). O3 fix 2 W10: a
  // warm-up still in flight is joined, never a second GET.
  async function choose(next: "PLANNED" | "DONE" | "SKIPPED") {
    setNoted(false);
    const known = manualEntryOpen();
    const open = next === "DONE" && (known ?? (await readGarminMode()) !== "CONNECTED");
    if (open) {
      setFailed(null);
      setSheet(true);
      return;
    }
    void save(next);
  }

  return (
    <div className="wk-track">
      {sheet && (
        <WorkoutSheet
          prefill={{ date, kind: item.kind, title: item.title, minutes: item.minutes, intensity: item.intensity, planItem: item.id }}
          onSaved={() => {
            setSheet(false);
            setValue("DONE");
            setNoted(true);
            onChanged({ ...item, status: "DONE", statusManual: true });
          }}
          onJustDone={() => {
            setSheet(false);
            void save("DONE");
          }}
          onConnected={() => {
            setConnected(true);
            void getGarminMode(); // re-read: the next "Gedaan" is the existing PATCH
          }}
          onClose={() => setSheet(false)}
        />
      )}
      <Track
        label={x.statusTrack}
        value={value}
        onSelect={(v) => void choose(v)}
        options={[
          { value: "PLANNED", label: w("status.PLANNED") },
          ...(noDone && value !== "DONE" ? [] : [{ value: "DONE" as const, label: w("status.DONE") }]),
          { value: "SKIPPED", label: w("status.SKIPPED") },
        ]}
      />
      {noted && (
        <p className="ng-result" role="status">
          {n("nog.workout.planDone", { title: item.title })}
        </p>
      )}
      {connected && (
        <p className="ng-result ng-alert" role="alert">
          {o("fn.error.GARMIN_CONNECTED")}
        </p>
      )}
      {failed && (
        <p className="wk-fail" role="alert">
          {nb(`${w("action.notSaved")} · `)}
          <button type="button" className="wk-textbtn" onClick={() => void save(failed)}>
            {w("chat.retry")}
          </button>
        </p>
      )}
    </div>
  );
}

/**
 * ADR 0021 R44.7 / D85: the "Verplaats naar…" action of a movable row and its day list. A 200 closes the list and renders the
 * week (the "Verplaatsen?" card appears under the row); 422 keeps the list with the refusal; 409 PROPOSAL_OPEN closes it and
 * reads the week again; anything else says it was not saved.
 */
function MoveAction({
  item,
  name,
  dates,
  today,
  afterClose,
  onOpen,
  onWeek,
}: {
  item: PlannedWorkout;
  name: string;
  dates: string[];
  today: string;
  afterClose: () => HTMLElement | null;
  /** The list is about to open: the page re-reads the clock, so "today, start still ahead" is true now, not at page load. */
  onOpen?: () => void;
  onWeek: (week: WeekResponse | null) => void;
}) {
  const { w, x } = useW();
  const opener = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function pick(date: string) {
    setBusy(true);
    setError(null);
    try {
      const week = await moveItem(item.id, date);
      setOpen(false);
      onWeek(week);
    } catch (e) {
      if (e instanceof ApiError && e.code === MOVE_NOT_VALID) setError(w("error.MOVE_NOT_VALID"));
      else if (e instanceof ApiError && e.code === PROPOSAL_OPEN) {
        setOpen(false);
        onWeek(null);
      } else setError(w("action.notSaved"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <button type="button" ref={opener} className="wk-textbtn wk-move" aria-label={w("item.moveSpoken", { name })} aria-haspopup="dialog" onClick={() => { setError(null); onOpen?.(); setOpen(true); }}>
        {w("item.move")}
      </button>
      {open && (
        <MoveDialog
          title={w("move.title")}
          rows={dates.map((date) => moveRow(w, date, today))}
          error={error}
          busy={busy}
          cancelLabel={x.cancel}
          onPick={(date) => void pick(date)}
          onClose={() => setOpen(false)}
          openerRef={opener}
          afterClose={afterClose}
        />
      )}
    </>
  );
}

export function WorkoutRow({
  item,
  fallback,
  accepted,
  today,
  date,
  startOpen,
  moveDates = [],
  onWeek,
  onMoveOpen,
  onChanged,
  children,
}: {
  item: PlannedWorkout;
  /** The plan is a FALLBACK: the server's `why` is not shown (R5). */
  fallback: boolean;
  /** An ACCEPTED plan: the status track and the proposals belong to it, a draft has neither. */
  accepted: boolean;
  today: string;
  date: string;
  startOpen: boolean;
  /** R44.7: the days this row can move to (`moveTargets`); empty = no "Verplaats naar…". */
  moveDates?: string[];
  /** The week response a move answers, or null to read the week again (409). */
  onWeek?: (week: WeekResponse | null) => void;
  /** Re-read the clock when the move list opens. */
  onMoveOpen?: () => void;
  onChanged: (updated: PlannedWorkout) => void;
  /** The proposal cards under this workout. */
  children?: ReactNode;
}) {
  const { w } = useW();
  const { b } = useB();
  const headRef = useRef<HTMLButtonElement>(null);
  const rowRef = useRef<HTMLDivElement>(null);
  // after a move: the new "Verplaatsen?" card (the row may stop being expandable, so its button can be gone), else the row's button
  const afterMove = () => rowRef.current?.querySelector<HTMLElement>("[data-proposal]") ?? headRef.current;
  const [open, setOpen] = useState(startOpen);
  const line = nb(workoutLine(w, item));
  const word = intensityWord(w, item.intensity);
  const adjusted = adjustedLine(w, item.adjustedBy);
  const { f } = useF();
  // D76: the fuel block comes after the adjusted line; never on a skipped item or a past day
  const fuel = item.fuel && item.status !== "SKIPPED" && date >= today ? item.fuel : null;
  // ADR 0025 A15: an occurrence item (fixed session without a plan, one-day extra) has its status controls in any view
  // and on any day (skipping tomorrow's basketball is the point); a plan row keeps the accepted-and-not-future rule
  const track = item.occurrenceId !== null ? item.activityId === null : accepted && date <= today && item.activityId === null;
  // D50: a disclosure that opens nothing is a broken promise: no chevron, no button, no gap when the block would be empty
  // R44.7: a movable row always counts as "has more" (the action lives in the expanded block)
  const movable = moveDates.length > 0 && onWeek !== undefined;
  const hasMore = movable || (!fallback && !!item.why) || !!adjusted || fuel !== null || (item.workoutId ?? null) !== null || item.kind === "STRENGTH" || (item.status === "DONE" && item.activityId !== null) || track;
  const head = (
    <>
      <span className="wk-time num">{item.start}</span>
      <span className="wk-title">{workoutName(w, item, fallback)}</span>
      {hasMore && (
        <span className="wk-chevd" aria-hidden="true" data-open={open || undefined}>
          <Chevron />
        </span>
      )}
      <span className="wk-line">
        <StairGlyph step={intensityStep(item.intensity)} label="" size={0.62} decorative />
        {/* one inline run (not flex items) with a no-break space before each separator: a wrapped second line never starts with "·" */}
        <span>
          <b>{word}</b>
          {(line.startsWith(word) ? line.slice(word.length) : ` · ${line}`).replaceAll(" · ", " · ")}
        </span>
      </span>
    </>
  );
  return (
    <div ref={rowRef} className="wk-workout" data-workout={item.id}>
      {hasMore ? (
        <button type="button" ref={headRef} className="wk-wbtn" aria-expanded={open} onClick={() => setOpen((o) => !o)} title={open ? undefined : w("week.expand")}>
          {head}
        </button>
      ) : (
        <div className="wk-wbtn wk-wplain">{head}</div>
      )}
      {hasMore && open && (
        <div className="wk-more">
          {!fallback && item.why && <p className="wk-why">{item.why}</p>}
          {adjusted && <p className="wk-adjusted">{adjusted}</p>}
          {fuel && (
            <section className="wk-fuel" aria-label={f("fuel.title")} data-testid="fuel">
              <h4 className="wk-fuel-title">{f("fuel.title")}</h4>
              <p>{noBreak(f("fuel.before", { g: Math.round(fuel.beforeCarbsG) }))}</p>
              <p>{noBreak(f("fuel.during", { min: Math.round(fuel.duringMinGPerHour), max: Math.round(fuel.duringMaxGPerHour) }))}</p>
              {fuel.duringMaxGPerHour === 90 && <p>{f("fuel.during.gut")}</p>}
              <p>{noBreak(f("fuel.after", { carbs: Math.round(fuel.afterCarbsG), protein: Math.round(fuel.afterProteinG) }))}</p>
              <p className="wk-fuel-note">
                {f("fuel.note")} {f("carbs.medical")}
              </p>
            </section>
          )}
          {item.workoutId != null && (
            <Link className="wk-link" href={workoutHref(item.workoutId)}>
              {b("workout.title")}
              <Chevron />
            </Link>
          )}
          {item.kind === "STRENGTH" && (
            <Link className="wk-link" href={STRENGTH_HREF}>
              {w("workout.kracht")}
              <Chevron />
            </Link>
          )}
          {item.status === "DONE" && item.activityId !== null && (
            <Link className="wk-link" href={`/workouts/${item.activityId}`}>
              {w("workout.activity")}
              <Chevron />
            </Link>
          )}
          {track && <StatusTrack item={item} date={date} noDone={item.occurrenceId !== null && date > today} onChanged={onChanged} />}
          {movable && <MoveAction item={item} name={workoutName(w, item, fallback)} dates={moveDates} today={today} afterClose={afterMove} onOpen={onMoveOpen} onWeek={onWeek} />}
        </div>
      )}
      {children}
    </div>
  );
}

export function MealLine({ meal }: { meal: PlannedMeal | FixedWeekMeal }) {
  const { w } = useW();
  const { f } = useF();
  if (meal.fixed === true) {
    // ADR 0022 F15.5: a fixed meal in the same row style, no servings, with the small "vaste maaltijd" note
    const line = w("meal.line", { slot: w(`meal.${meal.slot}`), recipe: meal.recipeName, servings: "", kcal: meal.kcal === null ? "" : noBreak(w("meal.kcal", { n: Math.round(meal.kcal) })) });
    const cut = line.indexOf(" · ");
    return (
      <p className="wk-meal">
        <span className="wk-meal-l">{cut < 0 ? line : line.slice(0, cut)}</span>
        {cut >= 0 && nb(line.slice(cut))}
        <span className="wk-meal-fixed">{nb(` · ${f("food.entry.note.FIXED")}`)}</span>
      </p>
    );
  }
  const servings = noBreak(meal.servings === 1 ? w("meal.servings.one") : w("meal.servings.other", { n: meal.servings }));
  const line = w("meal.line", {
    slot: w(`meal.${meal.slot}`),
    recipe: meal.recipeName,
    servings,
    kcal: meal.kcalPerServing === null ? "" : noBreak(w("meal.kcal", { n: Math.round(meal.kcalPerServing) })),
  });
  const cut = line.indexOf(" · ");
  return (
    <p className="wk-meal">
      <span className="wk-meal-l">{cut < 0 ? line : line.slice(0, cut)}</span>
      {cut >= 0 && nb(line.slice(cut))}
      {meal.mealieStatus === "FAILED" && <span className="wk-meal-bad">{nb(` · ${w("mealie.FAILED")}`)}</span>}
    </p>
  );
}

/**
 * D80 section 3: the last line of the day's plan cell, in the meal-line grammar ("Wegen · 's ochtends" / "Wegen · ✓ gewogen").
 * No weight, not tappable, no miss state: a missed past day reads exactly like a planned one.
 */
export function WeighLine({ state }: { state: "PLANNED" | "DONE" }) {
  const { v } = useV();
  const line = v("week.weigh.line", { weigh: v("week.weigh"), state: v(state === "DONE" ? "week.weigh.done" : "week.weigh.planned") }).replace("✓ ", "✓ ");
  const cut = line.indexOf(" · ");
  return (
    <p className="wk-meal wk-weigh" data-weigh={state}>
      {state === "DONE" && <span className="ui-sr">{v("week.weigh.spokenDone")}</span>}
      <span aria-hidden={state === "DONE" ? true : undefined}>
        <span className="wk-meal-l">{cut < 0 ? line : line.slice(0, cut)}</span>
        {cut >= 0 && nb(line.slice(cut))}
      </span>
    </p>
  );
}

// ------------------------------------------------------------------ one day

export interface DayContext {
  /** R44.7: the shown week and the clock the page was opened at decide which rows can move and where to. */
  week: WeekResponse;
  now: Date;
  today: string;
  nowMinutes: number | null;
  domain: { from: number; to: number };
  calendar: boolean;
  hasPlan: boolean;
  accepted: boolean;
  fallback: boolean;
  wide: boolean;
  proposals: ProposalEntry[];
  coachOn: boolean;
  onWorkout: (updated: PlannedWorkout) => void;
  onDecide: (p: CoachProposal, r: Decision) => void;
  onWeek: (w: WeekResponse | null) => void;
  onMoveOpen?: () => void;
}

type WFn = ReturnType<typeof useW>["w"];
type CalendarWord = (key: "busy.sport.OTHER" | "busy.sportSpoken", vars?: Record<string, string>) => string;

/** ADR 0023 section 9: the sport word of a busy span (the `kind.*` word; OTHER reads `busy.sport.OTHER`), or null. */
function sportWord(w: WFn, cw: CalendarWord, sport: string | null | undefined): string | null {
  if (!sport) return null;
  if (sport === "OTHER") return cw("busy.sport.OTHER");
  return Object.hasOwn(SPORT_KEYS, sport) ? w(SPORT_KEYS[sport]) : null; // an unknown name stays a plain busy span
}

const SPORT_KEYS: Record<string, "kind.STRENGTH" | "kind.RUN" | "kind.BASKETBALL" | "kind.YOGA" | "kind.CYCLING" | "kind.WALK" | "kind.MOBILITY" | "kind.SWIM"> = {
  STRENGTH: "kind.STRENGTH",
  RUN: "kind.RUN",
  BASKETBALL: "kind.BASKETBALL",
  YOGA: "kind.YOGA",
  CYCLING: "kind.CYCLING",
  WALK: "kind.WALK",
  MOBILITY: "kind.MOBILITY",
  SWIM: "kind.SWIM",
};

function busySpoken(w: WFn, cw: CalendarWord, day: WeekDay, calendar: boolean): string | null {
  if (!calendar) return null;
  if (day.allDayBusy) return w("busy.allDay");
  if (day.busy.length === 0) return w("busy.none");
  return day.busy
    .map((b) => {
      const sport = sportWord(w, cw, b.sport);
      return sport ? cw("busy.sportSpoken", { sport, from: b.start, to: b.end }) : w("busy.spoken", { from: b.start, to: b.end });
    })
    .join(". ");
}

export function DayBlock({ day, ctx }: { day: WeekDay; ctx: DayContext }) {
  const { w, t, x } = useW();
  const isToday = day.date === ctx.today;
  const head = dayHead(day.date);
  const call = day.callLevel ? callWord(t.status, day.callLevel) : null;
  const energy = day.checkinEnergy !== null ? t.v2.energyWords[day.checkinEnergy - 1] : null;
  const cw: CalendarWord = (key, vars) => fill(t.calendar.words[key], vars);
  const sportSpans = ctx.calendar && !day.allDayBusy ? day.busy.flatMap((b) => { const word = sportWord(w, cw, b.sport); return word ? [{ b, word }] : []; }) : [];
  const spoken = [`${dayLong(day.date)}${isToday ? `, ${w("day.today").toLowerCase()}` : ""}`, call ? `${x.advice}: ${call}` : null, busySpoken(w, cw, day, ctx.calendar)].filter(Boolean).join(". ") + ".";
  // Phone: a linked calendar day with no busy block and no workout draws no strip (a bare baseline reads as a third
  // divider); its head says "Geen afspraken" instead. The wide ledger keeps the baseline so the strips form one column.
  const bare = ctx.calendar && !ctx.wide && !day.allDayBusy && day.busy.length === 0 && day.workouts.length === 0;
  const annotation = day.allDayBusy && ctx.calendar ? w("busy.allDay") : isToday ? (bare ? w("busy.none") : null) : bare ? w("busy.none") : energy ? w("day.energy", { word: energy.toLowerCase() }) : null;
  const isRest = ctx.hasPlan && day.workouts.length === 0;
  return (
    <li className="wk-day" data-date={day.date} data-today={isToday || undefined}>
      <div role="group" aria-label={spoken} className="wk-daygrid">
        <div className="wk-dayhead">
          <span className="wk-daydate">
            {isToday && <b className="wk-today">{w("day.today")}</b>}
            <b className="wk-dd">
              {head.weekday} {head.date.replace(/ /g, " ")}
            </b>
          </span>
          {isToday && day.callLevel && (
            <span className="wk-call">
              <StairGlyph step={callStep(day.callLevel)} label="" size={0.62} decorative />
              {call}
            </span>
          )}
          {annotation && <span className="wk-annot">{annotation}</span>}
        </div>
        {ctx.calendar && !bare && <DayStrip day={day} domain={ctx.domain} nowMinutes={isToday ? ctx.nowMinutes : null} />}
        {sportSpans.length > 0 && (
          <p className="wk-sportline" aria-hidden="true">
            {sportSpans.map(({ b, word }, i) => (
              <span key={i} data-sport={b.sport}>
                <b>{word}</b> {wholeRange(`${b.start}–${b.end}`)}
              </span>
            ))}
          </p>
        )}
        <div className="wk-plan">
          {day.workouts.map((item) => (
            <WorkoutRow
              key={item.id}
              item={item}
              fallback={ctx.fallback}
              accepted={ctx.accepted}
              today={ctx.today}
              date={day.date}
              startOpen={isToday || ctx.proposals.some((e) => e.proposal.workoutId === item.id)}
              moveDates={moveTargets(ctx.week, item, ctx.now, ctx.today)}
              onWeek={ctx.onWeek}
              onMoveOpen={ctx.onMoveOpen}
              onChanged={ctx.onWorkout}
            >
              {ctx.accepted &&
                ctx.proposals
                  .filter((e) => e.proposal.workoutId === item.id)
                  .map((e) => <ProposalCard key={e.proposal.id} entry={e} today={ctx.today} coachOn={ctx.coachOn} fallback={ctx.fallback} fixed={item.fixed} onDecide={ctx.onDecide} onWeek={ctx.onWeek} />)}
            </WorkoutRow>
          ))}
          {isRest && (
            <p className="wk-restday">
              <StairGlyph step={1} label="" size={0.62} decorative />
              <b>{intensityWord(w, "REST")}</b>
            </p>
          )}
          {day.meals.map((m) => (
            <MealLine key={m.fixed === true ? `fixed-${m.fixedMealId}` : m.id} meal={m} />
          ))}
          {(day.weighIn === "PLANNED" || day.weighIn === "DONE") && <WeighLine state={day.weighIn} />}
        </div>
      </div>
    </li>
  );
}

