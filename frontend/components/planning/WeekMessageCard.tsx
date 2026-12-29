"use client";

import Link from "next/link";
import { useId, useLayoutEffect, useRef, type MouseEvent, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { StairGlyph } from "@/components/status/Glyphs";
import { Tick } from "@/components/status/Tick";
import { CoachIcon, WeekIcon } from "@/components/ui/Icons";
import { useW } from "@/components/week/useW";
import { localToday } from "@/lib/dates";
import { nb } from "@/lib/food";
import { fallbackWhy, dayHead, intensityStep, intensityWord, workoutLine, workoutName } from "@/lib/planWeek";
import { glueTime } from "@/lib/planning";
import { fill, type Vars } from "@/lib/planWords";
import { localTime, weekdayLong } from "@/lib/status";
import { capital, dayWord, easedForSpot, firstAhead, glueClock, longRange, messagePlan, messageRows, planMeals, spokenDate, type MessageClock, type MessageRow } from "@/lib/weekMessage";
import type { MessageAsk, MessageStand, WeekMessageControl } from "./useWeekMessage";
import "@/components/status/coach-note.css";
import "@/components/week/week.css";
import "./planning.css";

/** Where "Kies dagen" goes: Instellingen › Coach with the form open at "Vaste trainingen" (`CoachSettings`). */
export const FIXED_DAYS_HREF = "/settings/coach?edit=fixed";

/**
 * ADR 0051 section 3 and the look (c): the message about the week. Open it is a card with the coach's words, the week in rows (a list, no
 * buttons: the week opens with its link) and the two answers; after an answer one line with its links takes its place. `quiet` = the
 * verdict shows "Nu ophalen", then "Neem dit plan" is the lighter button (look M6). What stands here is `useWeekMessage`'s; this card
 * only draws it and moves the focus.
 */
export function WeekMessageCard({ ctl, stand, quiet, clock }: { ctl: WeekMessageControl; stand: MessageStand; quiet: boolean; clock: MessageClock }) {
  const { weekmessage, onboarding, planning, auth } = useT();
  const { w } = useW();
  const m = weekmessage.words;
  const o = onboarding.words;
  const say = (key: keyof typeof m, vars: Vars = {}) => fill(m[key], vars);
  const { call, first, focus, run, looked, resting, takeFocus } = ctl;
  const { message, week, face } = stand;
  const headId = useId();
  const card = useRef<HTMLElement>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const controls = useRef<Partial<Record<MessageAsk, HTMLButtonElement | null>>>({});

  // after a tap the focus goes to the line, after an undo to the button of that answer; an answer that lands while the person works
  // elsewhere (typing in the check-in) takes no focus and scrolls nothing
  useLayoutEffect(() => {
    if (!focus || !takeFocus(focus.n)) return;
    const at = document.activeElement;
    if (at && at !== document.body && !card.current?.contains(at)) return;
    const to = focus.to === "line" ? line.current : (controls.current[first ?? "accept"] ?? null);
    to?.focus({ preventScroll: true });
    to?.scrollIntoView?.({ block: "nearest" });
  }, [focus, first, takeFocus]);

  const busy = call?.state === "running";
  const tap = (ask: MessageAsk) => {
    if (!resting()) void run(ask);
  };
  const guard = (e: MouseEvent) => {
    if (resting()) e.preventDefault(); // a double tap never reaches the link that came in its place (look M9)
  };
  const button = (ask: MessageAsk, label: string, className: string) => (
    <button
      type="button"
      ref={(el) => {
        controls.current[ask] = el;
      }}
      className={className}
      aria-disabled={busy || undefined}
      aria-busy={(busy && call?.ask === ask) || undefined}
      onClick={() => tap(ask)}
    >
      {label}
    </button>
  );
  const failLine = call?.state === "failed" && (
    <p className="pl-fail" role="alert">
      {call.demo ? (
        auth.demo.readOnly
      ) : (
        <>
          {o["fn.saveFailed"]}{" "}
          <button
            type="button"
            className="wk-textbtn pl-retry"
            onClick={() => {
              controls.current[call.ask]?.focus({ preventScroll: true }); // "Opnieuw" goes as the call starts: the focus goes to the control it repeats
              void run(call.ask);
            }}
          >
            {o["fn.retry"]}
          </button>
        </>
      )}
    </p>
  );
  const weekHref = stand.place === "sunday" ? `/week?week=${week.week}` : "/week";
  const door = (label: string, href: string, onOpen?: () => void) => (
    <Link
      className="cn-reply"
      href={href}
      onClick={(e) => {
        guard(e);
        if (!e.defaultPrevented) onOpen?.();
      }}
    >
      {label}
      <span aria-hidden="true">{" ›"}</span>
    </Link>
  );
  const shell = (body: ReactNode, labelled = false) => (
    <section ref={card} className="cn-card pl-card wm-card" data-testid="week-message" data-kind={message.kind} data-face={face} aria-labelledby={labelled ? headId : undefined}>
      {body}
    </section>
  );

  // ---- the line after an answer
  if (face !== "open") {
    const ahead = face === "taken" ? firstAhead(week, clock) : null;
    const text =
      face === "taken"
        ? ahead
          ? say("week.msg.taken.first", { day: dayWord(ahead.date, clock, { today: w("day.today"), tomorrow: w("day.tomorrow") }), time: ahead.item.start, name: workoutName(w, ahead.item, messagePlan(week, message)?.source === "FALLBACK") })
          : say("week.msg.taken")
        : face === "skipped"
          ? say("week.msg.skipped")
          : face === "stopped"
            ? say("week.msg.stopped")
            : stand.tonight
              ? planning.words["planning.done.on.tonight"]
              : say("planning.resumed");
    return shell(
      <>
        <p className="pl-done" ref={line} tabIndex={-1} role="status">
          <Tick />
          <span>{face === "taken" ? glueClock(text) : glueTime(text)}</span>
        </p>
        {/* not beside "Zet terug" (stopped), which does work; it is back with the skipped line, where the undo link stays away */}
        {stand.undoOver && (face === "taken" || face === "skipped") && (
          <p className="wm-over" role="alert">
            {say("week.msg.undo.over")}
          </p>
        )}
        {failLine}
        {face !== "resumed" && (
          <div className="pl-links">
            {face === "taken" && door(say("week.msg.week"), weekHref)}
            {face === "taken" && !stand.undoOver && button("undo", say("week.msg.taken.undo"), "wk-textbtn pl-undo")}
            {face === "skipped" && !stand.undoOver && button("undo", say("week.msg.skipped.undo"), "wk-textbtn pl-undo")}
            {/* the line above says that changing can be done in Week: the way there takes the place of the undo link */}
            {face === "skipped" && stand.undoOver && door(say("week.msg.week"), weekHref)}
            {face === "skipped" && button("stop", say("week.msg.stop"), "wk-textbtn wk-del pl-undo")}
            {face === "stopped" && button("back", say("week.msg.stopped.undo"), "wk-textbtn pl-undo")}
          </div>
        )}
      </>,
    );
  }

  // ---- the message itself
  const plan = messagePlan(week, message);
  const fallback = plan?.source === "FALLBACK";
  const coach = message.kind === "PROPOSAL" ? !fallback : week.coach.enabled && week.coach.available;
  const time = localTime(message.madeAt);
  const madeOn = time === null ? null : localToday(new Date(message.madeAt));
  const weekday = madeOn === null ? "" : weekdayLong(madeOn);
  const eyebrow = time !== null && (
    <p className="cn-eyebrow">
      {coach ? <CoachIcon className="cn-ic" /> : <WeekIcon className="cn-ic" />}
      <span>{glueClock(!coach ? say("week.msg.from.rules", { day: capital(weekday), time }) : madeOn === clock.today ? say("week.msg.from.coach", { time }) : say("week.msg.from.coach.day", { day: weekday, time }))}</span>
    </p>
  );
  if (message.kind === "PAUSE") {
    return shell(
      <>
        {eyebrow}
        <p className="cn-text wm-text">{say(coach ? "week.msg.pause.coach" : "week.msg.pause.rules")}</p>
        {failLine}
        <div className="pl-links">{button("resume", say("planning.resume"), "wk-textbtn pl-undo")}</div>
      </>,
    );
  }
  const title = (
    <h2 className="pl-h wm-h" id={headId}>
      {say("week.msg.title", { range: longRange(week.from, week.to) })}
    </h2>
  );
  if (message.kind !== "PROPOSAL") {
    const n = message.fixedCount ?? 0;
    const when = stand.place === "sunday" ? "next" : "this";
    const text =
      message.kind === "EMPTY"
        ? say(coach ? "week.msg.empty.coach" : "week.msg.empty.rules")
        : `${n === 1 ? say(`week.msg.fixed.${when}.one`) : say(`week.msg.fixed.${when}`, { n })} ${say(coach ? "week.msg.fixed.nothing.coach" : "week.msg.fixed.nothing.rules")}`;
    return shell(
      <>
        {eyebrow}
        {title}
        <p className="cn-text wm-text">{text}</p>
        {message.kind === "EMPTY" ? door(say("week.msg.empty.link"), FIXED_DAYS_HREF) : door(say("week.msg.week"), weekHref)}
      </>,
      true,
    );
  }

  const rows = messageRows(week, clock);
  const meals = planMeals(week);
  const foot = fallback ? fallbackWhy(w, plan.fallbackReason) : null;
  return shell(
    <>
      {eyebrow}
      {title}
      {!fallback && plan?.focus && <p className="cn-text wm-text">{plan.focus}</p>}
      {easedForSpot(week) && <p className="wm-note">{say("week.msg.eased")}</p>}
      {rows.length > 0 && (
        <ul className="wm-rows">
          {rows.map((r) => (
            <Row key={`${r.date}-${r.item.occurrenceId ?? r.item.id}`} row={r} fallback={fallback} spoken={say} />
          ))}
        </ul>
      )}
      {meals > 0 && <p className="wm-note">{meals === 1 ? say("week.msg.meals.one") : say("week.msg.meals", { n: meals })}</p>}
      <div className="wm-btns">
        {button("accept", w("draft.accept"), `${quiet ? "ui-btn2" : "wk-primary"} wm-btn`)}
        {button("skip", say("week.msg.skip"), "ui-btn2 wm-btn")}
      </div>
      {failLine}
      {door(say("week.msg.look"), weekHref, looked)}
      {foot && <p className="wm-foot">{foot}</p>}
    </>,
    true,
  );
}

/** One session: day, time and name, and under the name the stair and "Rustig · 35 min". Read out as one sentence. */
function Row({ row, fallback, spoken }: { row: MessageRow; fallback: boolean; spoken: (key: "week.msg.row.spoken", vars: Vars) => string }) {
  const { w } = useW();
  const { item, date } = row;
  const word = intensityWord(w, item.intensity);
  const name = workoutName(w, item, fallback);
  const rest = workoutLine(w, item);
  const sentence = spoken("week.msg.row.spoken", { date: spokenDate(date), time: item.start, name, intensity: word.toLowerCase(), n: item.minutes });
  return (
    <li>
      <span className="ui-sr">{item.fixed ? `${sentence}, ${w("workout.fixed")}` : sentence}</span>
      <span className="wm-row" aria-hidden="true">
        <b className="wm-day">{dayHead(date).weekday}</b>
        <span className="wm-time num">{item.start}</span>
        <span className="wm-name">{name}</span>
        <span className="wk-line">
          <StairGlyph step={intensityStep(item.intensity)} label="" size={0.62} decorative />
          <span>
            <b>{word}</b>
            {nb(rest.startsWith(word) ? rest.slice(word.length) : ` · ${rest}`)}
          </span>
        </span>
      </span>
    </li>
  );
}
