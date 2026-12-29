"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { SWAP_REST_MS } from "@/components/status/NoteFeel";
import type { WeekLanding, WeekToday } from "@/components/week/useWeek";
import { acceptPlan, ApiError, DRAFT_EXISTS, lookedPlan, NOT_A_DRAFT, PLAN_IN_USE, reopenPlan, skipPlan, UNDO_OVER } from "@/lib/api";
import { localToday } from "@/lib/dates";
import { lastFunctionsView, savePlanningFromMessage } from "@/lib/functions";
import { announceRefresh } from "@/lib/refresh";
import { atTop, servedMessage, type MessageFace, type ServedMessage } from "@/lib/weekMessage";

/** `stopped` = after "Nooit meer sturen", `resumed` = after "Weer sturen": lines of this visit only, the server has no such state. */
export type StandFace = MessageFace | "stopped" | "resumed";
/** The calls of the table in section 8.3: the two answers, their undo, and the three taps that change the help itself. */
export type MessageAsk = "accept" | "skip" | "undo" | "stop" | "back" | "resume";

/** What stands on Vandaag now. */
export interface MessageStand extends Omit<ServedMessage, "face"> {
  face: StandFace;
  /** The person's own undo just brought this card back: a read without a message does not take it away in this visit. */
  ownUndo: boolean;
  /** The server refused the undo for good (UNDO_OVER, PLAN_IN_USE, DRAFT_EXISTS): the line stays, its undo link goes. */
  undoOver: boolean;
  /** `resumed`: the next proposal comes this evening, not next Sunday. */
  tonight: boolean;
}
interface Model {
  stand: MessageStand | null;
  /** `demo`: it failed because the demo server refuses it; asking again is of no use. */
  call: { ask: MessageAsk; state: "running" | "failed"; demo?: boolean } | null;
  /** The answer tapped last: an undo gives the focus back to that button, null = unknown (another device, a new visit). */
  first: "accept" | "skip" | null;
  /** Where the focus goes once this is drawn; each number is used once. */
  focus: { n: number; to: "line" | "tapped" } | null;
}
const NOTHING: Model = { stand: null, call: null, first: null, focus: null };
const NO_UNDO: readonly string[] = [PLAN_IN_USE, UNDO_OVER, DRAFT_EXISTS];

const standOf = (s: ServedMessage): MessageStand => ({ ...s, ownUndo: false, undoOver: false, tonight: false });
const same = (a: MessageStand, b: ServedMessage): boolean => a.face === b.face && a.message.kind === b.message.kind && a.message.planId === b.message.planId;
/** The read holds the week this message is about: on a Sunday that is next week, which can fail by itself. */
const readsWeekOf = (l: WeekLanding, stand: MessageStand): boolean => l.nextRead || l.week.week === stand.week.week;

/**
 * ADR 0051 sections 3 (H16, H19-H28) and 8.3: the one message about the week on Vandaag. One state per visit and per local day, decided when a
 * read of the weeks lands (never while drawing), so an answer, a scroll position and a running call are always the ones of that moment:
 *
 * - it is put in only by a read of opening, coming back or refreshing, and only at the top of the page (H22); a different state from
 *   elsewhere changes the card there too, else at the next such read; while a call runs a read waits for its answer;
 * - the person's own tap decides for this visit, also when the week it answers with has no message;
 * - the first read of a later local day starts a new visit wherever the page is scrolled, after a call that still runs; a tap made on that
 *   day keeps its result;
 * - while a Sunday message stands the server has no evening note (H21): when it goes to nothing on that day, the note is asked for once
 *   (on a new day the note reads itself, `useCoachNote`).
 */
export function useWeekMessage(plan: WeekToday) {
  const { onLand, mark, setWeek, reread } = plan;
  const [model, setModel] = useState<Model>(NOTHING);
  const now = useRef<Model>(NOTHING);
  const visitDay = useRef<string | null>(null);
  const tapDay = useRef<string | null>(null);
  const waiting = useRef<WeekLanding | null>(null); // a read that landed while a call ran
  const swapped = useRef(Number.NEGATIVE_INFINITY);
  const focusCount = useRef(0);
  const focusTaken = useRef(0);

  const put = useCallback((change: Partial<Model>) => {
    const before = now.current.stand;
    now.current = { ...now.current, ...change };
    const after = now.current.stand;
    // other controls came in place of the old ones: they rest for 400 ms (look M9), links and buttons that come back too, and "Je week" that
    // takes the place of a refused undo
    if (after && (!before || after.face !== before.face || after.undoOver !== before.undoOver || after.message.planId !== before.message.planId || after.message.kind !== before.message.kind)) swapped.current = performance.now();
    setModel(now.current);
  }, []);
  const focusOn = useCallback((to: "line" | "tapped") => ({ n: ++focusCount.current, to }), []);

  /** `forced`: the person's own tap asked what is true (409 NOT_A_DRAFT, 404), so the answer is shown at once. */
  const land = useCallback(
    (l: WeekLanding, forced = false) => {
      const { stand, call } = now.current;
      if (call?.state === "running") {
        waiting.current = l;
        return;
      }
      const newDay = visitDay.current !== null && visitDay.current !== l.day;
      visitDay.current = l.day;
      // `next` that did not answer is the one of before (still OPEN after a skip): it says nothing about the message
      const found = servedMessage(l.week, l.nextRead ? l.next : null);
      // Monday's place is the next-step place, where a change proposal ranks higher (H10, H22)
      const served = found?.place === "monday" && l.week.proposals.length > 0 ? null : found;
      if (newDay && tapDay.current !== l.day) {
        put({ ...NOTHING, stand: served && standOf(served) });
        return;
      }
      if (!stand) {
        if (served && l.front && atTop()) put({ ...NOTHING, stand: standOf(served) });
        return;
      }
      if (!readsWeekOf(l, stand)) return;
      if (found && same(stand, found)) {
        put({ stand: { ...stand, week: found.week, message: found.message } });
        return;
      }
      // scrolled down it waits; only another state after a failed call shows at once
      if (!forced && !atTop() && !(found && call?.state === "failed")) return;
      if (found) {
        put({ stand: { ...standOf(found), place: stand.place }, call: null, first: null, focus: forced ? focusOn("line") : null });
        return;
      }
      if (!forced && (stand.face !== "open" || stand.ownUndo)) return;
      put(NOTHING);
      // coming back to the tab and a new day read the note by themselves: not a second time
      if (stand.place === "sunday" && !l.back && !newDay) announceRefresh(["note"]);
    },
    [put, focusOn],
  );
  useEffect(() => onLand((l) => land(l)), [onLand, land]);

  const run = useCallback(
    async (ask: MessageAsk) => {
      const { stand, call } = now.current;
      if (!stand || call?.state === "running") return;
      const { message } = stand;
      const id = message.planId ?? 0;
      tapDay.current = localToday();
      mark();
      put({ call: { ask, state: "running" }, ...(ask === "accept" || ask === "skip" ? { first: ask } : {}) });
      /** The call is over, with a result: a read that landed meanwhile is older than it, so it is asked again. */
      const end = (next: Partial<MessageStand>, to: "line" | "tapped") => {
        const late = waiting.current;
        waiting.current = null;
        put({ call: null, stand: { ...stand, ...next }, focus: focusOn(to) });
        if (late || ask === "skip") void reread(late?.front ?? false);
      };
      let demo = false;
      try {
        if (ask === "accept") {
          const week = await acceptPlan(id);
          setWeek(week);
          end({ face: "taken", week, message: { ...message, state: "TAKEN" }, ownUndo: false }, "line");
        } else if (ask === "skip") {
          await skipPlan(id);
          mark();
          end({ face: "skipped", message: { ...message, state: "SKIPPED" }, ownUndo: false }, "line");
        } else if (ask === "undo") {
          const week = await reopenPlan(id, stand.face === "taken" ? "TAKEN" : "SKIPPED");
          setWeek(week);
          end({ face: "open", week, message: { ...message, state: "OPEN" }, ownUndo: true }, "tapped");
        } else {
          const how = await savePlanningFromMessage(ask !== "stop");
          mark();
          demo = how === "demo";
          if (how !== "done") throw new Error("not saved");
          end({ face: ask === "stop" ? "stopped" : ask === "back" ? "skipped" : "resumed", tonight: lastFunctionsView()?.planning?.nextOn === localToday() }, "line");
        }
      } catch (e) {
        const code = e instanceof ApiError ? e.code : null;
        if (ask === "undo" && code !== null && NO_UNDO.includes(code)) {
          end({ undoOver: true }, "line");
          return;
        }
        let landed: WeekLanding | null = null;
        const elsewhere = e instanceof ApiError && (code === NOT_A_DRAFT || e.status === 404);
        if (elsewhere) {
          // what was read during the call, or was sent then and lands from here on, may be older than the refusal: only the read after it counts
          waiting.current = null;
          mark();
          landed = await reread();
        }
        landed = waiting.current ?? landed;
        waiting.current = null;
        // refused and the message's week (on a Sunday next week) could not be read: nobody knows what is true, so the tap says that it failed
        // ("Opnieuw" asks again)
        const known = landed !== null && readsWeekOf(landed, stand);
        put({ call: elsewhere && known ? null : { ask, state: "failed", demo } });
        if (landed) land(landed, elsewhere);
      }
    },
    [mark, setWeek, reread, put, land, focusOn],
  );

  /** "Bekijk in Week": the link opens Week by itself; the open proposal is told that it was looked at (H24). */
  const looked = useCallback(() => {
    const { stand, call } = now.current;
    if (stand?.face === "open" && stand.message.planId !== null && call === null) void lookedPlan(stand.message.planId).catch(() => undefined);
  }, []);
  const resting = useCallback(() => performance.now() - swapped.current < SWAP_REST_MS, []);
  const takeFocus = useCallback((n: number) => {
    if (n <= focusTaken.current) return false;
    focusTaken.current = n;
    return true;
  }, []);

  return { ...model, run, looked, resting, takeFocus };
}
export type WeekMessageControl = ReturnType<typeof useWeekMessage>;
