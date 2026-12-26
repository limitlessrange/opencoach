"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useDayChange } from "@/components/useDayChange";
import { ApiError, getDashboard, type DashboardDay } from "@/lib/api";
import { T } from "@/lib/i18n";
import { addDays, isIsoDate } from "@/lib/dates";
import { loadError } from "@/lib/errors";
import { formatDayHeading, formatDayHeadingShort, formatSynced } from "@/lib/format";
import { useT } from "@/components/i18n/LangProvider";
import { useKeyedRead } from "@/components/useKeyedRead";
import { AnswerLoading } from "./AnswerLoading";
import "./day.css";
import { List } from "@/components/ui/List";
import { Section } from "@/components/ui/Section";
import { DayBodyRows } from "./DayBody";
import { DayWorkoutRows } from "./DayWorkouts";
import { DatePicker } from "./DatePicker";
import { MetricGroups } from "./MetricGroups";
import { Trends } from "./Trends";
import { ReadinessCard } from "./ReadinessCard";
import { YourMorning } from "./YourMorning";
import { DayCharts, useDayHistory } from "@/components/v2/DayCharts";
import { OrderedCols } from "./OrderedCols";
import { useMorning } from "./useMorning";

type Loaded = { ok: true; day: DashboardDay };

function errorView(error: unknown): { message: string; invalidDate: boolean } {
  const status = error instanceof ApiError ? error.status : null;
  const { day } = T();
  if (status === 400) return { message: day.dateUnavailable, invalidDate: true };
  return { message: loadError(error, day.loadFailed), invalidDate: false };
}

export function DailyDashboard() {
  const t = useT();
  const { day: txt } = t;
  const router = useRouter();
  // "?date=" (empty) is no param. A malformed value still goes to the backend (it answers 400), but the
  // date is then unknown: the picker is disabled and addDays never sees it.
  const param = useSearchParams().get("date") || null;
  const [serverToday, setServerToday] = useState<string | null>(null);

  // A date change or a retry is a new key; a late response for an older one is dropped.
  const { key, outcome, retry, setSettled } = useKeyedRead<Loaded>(
    param ?? "",
    () => getDashboard(param ?? undefined).then((day) => ({ ok: true, day })),
    ({ day }) => {
      if (!param) setServerToday(day.date);
    },
  );
  const day = outcome?.ok ? outcome.day : null;
  // #73: what the blocks hold (the morning check-in with its draft and its save, the charts' history) lives here, above the one- or two-column
  // layout: crossing 1100 px remounts the blocks, and nothing typed, saved or read is lost with them.
  const morning = useMorning(day);
  const history = useDayHistory(day !== null);

  // ADR 0048 R27: a tab left open over midnight reads the server's today again, once per visible/focus event and once at local
  // midnight (only when the browser's day changed: no loop when the server's zone differs). On "today" the page itself is
  // replaced quietly (no loading flash, nothing open is closed); on a chosen date only `serverToday` is read again and the
  // date and its body stay. A late answer of an older key or an older read is dropped.
  // Typed text is never thrown away: while the morning check-in is being edited (an open edit, a draft, a save under way) the new day
  // waits in `waiting`, the page keeps its day, and it is taken the moment the edit is saved or closed (a newer read replaces it).
  const keyNow = useRef(key);
  const quiet = useRef(0);
  const busyNow = useRef(false);
  type Waiting = { key: string; param: string | null; day: DashboardDay };
  const waiting = useRef<Waiting | null>(null);
  useEffect(() => {
    keyNow.current = key;
    busyNow.current = morning.busy;
  });
  // (setServerToday and setSettled are state setters: stable, so these two may be used from the effect below and the read's answer)
  const take = (w: { key: string; param: string | null; day: DashboardDay }) => {
    setServerToday(w.day.date);
    if (w.param === null && keyNow.current === w.key) setSettled({ key: w.key, outcome: { ok: true, day: w.day } });
  };
  const takeNow = useRef(take);
  useEffect(() => {
    takeNow.current = take;
  });
  // One quiet read of today. A day it brings is taken at once, or kept waiting while the check-in is busy. `fallback` (the day that
  // waited, read before the edit) is taken only when this read fails.
  const readQuiet = (fallback: Waiting | null) => {
    const read = ++quiet.current;
    const at = key;
    const arrive = (w: Waiting) => {
      if (busyNow.current) waiting.current = w;
      else takeNow.current(w);
    };
    getDashboard().then(
      (d) => {
        if (read === quiet.current) arrive({ key: at, param, day: d });
      },
      () => {
        if (read === quiet.current && fallback !== null) arrive(fallback);
      },
    );
  };
  const readQuietNow = useRef(readQuiet);
  useEffect(() => {
    readQuietNow.current = readQuiet;
  });
  // The edit ended: what waited was read before it (and the save may have stored a check-in for that very day), so it is read anew.
  useEffect(() => {
    if (morning.busy || waiting.current === null) return;
    const w = waiting.current;
    waiting.current = null;
    readQuietNow.current(w);
  }, [morning.busy]);
  const localDay = useDayChange(() => readQuiet(null));
  const today = serverToday ?? localDay;
  const current = param === null ? (day?.date ?? serverToday) : isIsoDate(param) ? param : null;
  // >= on purpose: a future date (which the backend rejects with 400) must not offer "Today" or "Next" either;
  // the error card's "Go to today" is the way back.
  const isToday = current !== null && current >= today;

  const goTo = (date: string) => router.push(`/day?date=${date}`);
  const goToday = () => router.push("/day");

  // Unknown date: no param means today (heading "Today"); a malformed param has no day to name.
  const year = Number(today.slice(0, 4));
  const heading = current !== null ? formatDayHeading(current, year) : param === null ? t.common.nav.today : txt.unknownDate; // R8
  const headingShort = current !== null ? formatDayHeadingShort(current, year) : heading; // C1 at 360

  // Never synced (C-less copy from direction §1.7): the notice takes the answer position. Without a score the
  // answer would only say "no call today", so the notice replaces it; with a score both show.
  const neverSynced = day !== null && day.lastSyncedAt === null;
  const unscored = day !== null && !(day.readiness.status === "OK" && day.readiness.score != null);

  let body;
  if (outcome === null) {
    body = <AnswerLoading />;
  } else if (!outcome.ok) {
    const { message, invalidDate } = errorView(outcome.error);
    body = (
      <section className="ui-sec day-error" data-state="error">
        <p className="answerError" role="alert">
          {message}
        </p>
        <div className="day-actions">
          <button type="button" className="ui-btn2" onClick={retry}>
            {txt.retry}
          </button>
          {invalidDate && (
            <button type="button" className="ui-btn2" onClick={goToday}>
              {txt.goToToday}
            </button>
          )}
        </div>
      </section>
    );
  } else {
    const d = outcome.day;
    const hasWorkouts = (d.workouts?.length ?? 0) > 0;
    // v2 §3 Dagen: receipt → HRV explained chart → 14-night small multiples → Jouw ochtend → the night and the day in
    // detail → trends → that day. From 1100 px: left = readiness, Jouw ochtend, that day; right = the charts and detail.
    body = (
      // #73 (WCAG 2.4.3): the DOM is the drawn order. One column below 1100 px holds the blocks in phone order (n), two columns from
      // there; no CSS `order` reorders focusable blocks any more (`OrderedCols`).
      <OrderedCols
        blocks={[
          ...(neverSynced
            ? [
                {
                  key: "unsynced",
                  n: 1,
                  col: 0 as const,
                  node: (
                    <section className="ui-panel day-o1" data-state="unsynced" aria-label={txt.readiness}>
                      <p className="day-nocall">
                        {txt.noGarminData.before}
                        <Link href="/settings#garmin">{txt.noGarminData.link}</Link>
                        {txt.noGarminData.after}
                      </p>
                    </section>
                  ),
                },
              ]
            : []),
          ...(!(neverSynced && unscored)
            ? [
                {
                  key: "readiness",
                  n: 1,
                  col: 0 as const,
                  node: (
                    <div className="day-o1 ui-col-block">
                      <ReadinessCard readiness={d.readiness} isToday={d.date === today} />
                    </div>
                  ),
                },
              ]
            : []),
          { key: "charts", n: 2, col: 1 as const, node: <DayCharts focusDate={d.date} className="day-o2" multiplesClassName="day-o3" source={history} /> },
          {
            key: "morning",
            n: 4,
            col: 0 as const,
            node: (
              <div className="day-o4 ui-col-block">
                <YourMorning day={d} isToday={isToday} control={morning} />
              </div>
            ),
          },
          {
            key: "metrics",
            n: 5,
            col: 1 as const,
            node: (
              <div className="day-o5 ui-col-block">
                <MetricGroups day={d} soFarToday={d.date === today} />
              </div>
            ),
          },
          ...(d.trends
            ? [
                {
                  key: "trends",
                  n: 6,
                  col: 1 as const,
                  node: (
                    <div className="day-o6 ui-col-block">
                      <Trends trends={d.trends} />
                    </div>
                  ),
                },
              ]
            : []),
          {
            key: "thatday",
            n: 7,
            col: 0 as const,
            node: (
              <Section title={txt.thatDay} className="day-o7" flush>
                <List>
                  <DayWorkoutRows workouts={d.workouts} />
                  <DayBodyRows entries={d.body} />
                </List>
                {!hasWorkouts && <p className="ui-sub day-pad">{txt.noWorkouts}</p>}
              </Section>
            ),
          },
        ]}
      />
    );
  }

  return (
    <>
      <DatePicker
        heading={heading}
        headingShort={headingShort}
        date={current}
        isToday={isToday}
        onPrevious={() => current && goTo(addDays(current, -1))}
        onNext={() => current && goTo(addDays(current, 1))}
        onToday={goToday}
      >
        {day && day.lastSyncedAt !== null && <span className="syncLine">{formatSynced(day.lastSyncedAt, localDay)}</span>}
      </DatePicker>
      <main className="ui-main day-main">{body}</main>
    </>
  );
}
