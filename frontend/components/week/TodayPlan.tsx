"use client";

import Link from "next/link";
import { Chevron } from "@/components/ui/Chevron";
import { workoutHref } from "@/lib/builder";
import { addDays } from "@/lib/dates";
import { nb } from "@/lib/food";
import type { PlannedWorkout, WeekResponse } from "@/lib/api";
import { intensityStep, intensityWord, kindWord, rangeLabel, sessionPassed, timeOver, workoutLine, workoutName } from "@/lib/planWeek";
import type { W } from "@/lib/planWords";
import type { FitRow, PlanSession } from "@/lib/status";
import { ProposalCard, useDecisions } from "./ProposalCard";
import { useW } from "./useW";
import "./week.css";

/** D40: today's plan as the third label/value row (Past / Liever niet / Gepland). Absent without an accepted plan. */
export function plannedRow(w: W, week: WeekResponse | null, signOf?: (item: PlannedWorkout) => PlanSession["sign"], clock?: { now: Date; today: string }): FitRow | null {
  if (!week) return null;
  // R32 (#96): a session still planned whose start + minutes has passed ends in "tijd voorbij"; same link, same order
  const passed = (i: PlannedWorkout) => clock !== undefined && sessionPassed(i, clock);
  const items = week.acceptedToday;
  // ADR 0025 A15: without a plan, today's fixed session / extra still shows (planned, done or skipped)
  if (week.accepted === null && items.length === 0) return null;
  if (items.length === 0) return { term: w("today.planned"), rich: [w("today.plannedNone")], href: "/week" };
  const inline = (i: PlannedWorkout) => (passed(i) ? ` · ${w("status.inline.PASSED")}` : i.status === "PLANNED" ? "" : ` · ${w(`status.inline.${i.status}`)}`);
  const fallback = week.accepted?.source === "FALLBACK";
  const parts =
    items.length === 1
      ? [`${items[0].start} ${workoutName(w, items[0], fallback)} · ${intensityWord(w, items[0].intensity)}${inline(items[0])}`]
      : items.map((i) => `${i.start} ${kindWord(w, i.kind)}${inline(i)}`);
  // ADR 0026 section 4: a planned workout of the person's own opens its page (the first one still to do, else the first)
  const own = items.find((i) => i.workoutId != null && i.status === "PLANNED") ?? items.find((i) => i.workoutId != null);
  // V5-2 (the app's row), ADR 0014 S29: one ROW per session, each its own link: sport badge, "start title", and under it the stair,
  // the intensity word and "90 min · vaste training", then the sign when the session clashes with the advice
  const workouts: PlanSession[] = items.map((i) => {
    const word = intensityWord(w, i.intensity);
    const line = workoutLine(w, i, passed(i));
    return {
      kind: i.kind,
      start: i.start,
      title: workoutName(w, i, fallback),
      step: intensityStep(i.intensity),
      word,
      rest: nb(line.startsWith(word) ? line.slice(word.length) : ` · ${line}`),
      href: i.workoutId != null ? workoutHref(i.workoutId) : "/week",
      // R37 (#277): no advice for beforehand once the session's time is over
      sign: clock !== undefined && timeOver(i, clock) ? undefined : signOf?.(i),
    };
  });
  return { term: w("today.planned"), rich: [parts.join(", ")], href: own?.workoutId != null ? workoutHref(own.workoutId) : "/week", workouts };
}

/**
 * D39/D40: proposal cards for today and tomorrow under the check-in (max 2), then "Nog N voorstellen in je week". `wrap`:
 * the class of a wrapper drawn only with something in it (O3 fix 2 W2: no empty band on the page when there is nothing).
 */
export function TodayProposals({ week, today, onWeek, wrap }: { week: WeekResponse | null; today: string; onWeek: (w: WeekResponse | null) => void; wrap?: string }) {
  const { w } = useW();
  const { decide, merge } = useDecisions();
  if (!week) return null;
  const tomorrow = addDays(today, 1);
  const entries = merge(week.proposals);
  const near = entries.filter((e) => e.proposal.workout.date === today || e.proposal.workout.date === tomorrow);
  const shown = near.slice(0, 2);
  const open = entries.filter((e) => e.result === null);
  const more = open.length - shown.filter((e) => e.result === null).length;
  if (shown.length === 0 && more <= 0) return null;
  const cards = (
    <div className="wk-today-props">
      {shown.map((e) => (
        <ProposalCard
          key={e.proposal.id}
          entry={e}
          today={today}
          showDay
          coachOn={week.coach.available && week.coach.enabled}
          fallback={week.accepted?.source === "FALLBACK"}
          fixed={week.days.flatMap((d) => d.workouts).find((x) => x.id === e.proposal.workoutId)?.fixed}
          onDecide={decide}
          onWeek={onWeek}
        />
      ))}
      {more > 0 && (
        <Link className="wk-more-row" href="/week">
          <span>{more === 1 ? w("proposal.more.one") : w("proposal.more.other", { n: more })}</span>
          <Chevron />
        </Link>
      )}
    </div>
  );
  return wrap ? <div className={wrap}>{cards}</div> : cards;
}

/**
 * D40: while a DRAFT waits (this or next week) the door list gets a lead door "Je weekvoorstel staat klaar · 7 – 13 dec". ADR 0051 H21: a
 * draft of the Sunday message has no door, on no day (the message is the one place that speaks about it); the other week is looked at.
 */
export function DraftDoor({ week, next }: { week: WeekResponse | null; next: WeekResponse | null }) {
  const { w } = useW();
  const waiting = [week, next].find((x) => x?.view === "DRAFT" && x.draft?.status === "DRAFT" && x.draft.sunday !== true);
  if (!waiting) return null;
  const href = waiting === week ? "/week" : `/week?week=${waiting.week}`;
  return (
    <Link className="v4-door" href={href}>
      <span>
        <b>
          {nb(`${w("today.draftDoor")} · ${rangeLabel(waiting.from, waiting.to)}`)}
        </b>
      </span>
      <Chevron />
    </Link>
  );
}
