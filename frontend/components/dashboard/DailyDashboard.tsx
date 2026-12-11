"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { ApiError, getDashboard, type DashboardDay } from "@/lib/api";
import { T } from "@/lib/i18n";
import { addDays, isIsoDate, localToday } from "@/lib/dates";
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
import { DayCharts } from "@/components/v2/DayCharts";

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
  const { outcome, retry } = useKeyedRead<Loaded>(
    param ?? "",
    () => getDashboard(param ?? undefined).then((day) => ({ ok: true, day })),
    ({ day }) => {
      if (!param) setServerToday(day.date);
    },
  );
  const day = outcome?.ok ? outcome.day : null;

  // Known limitation: serverToday is learned from a no-param load in this mount. A tab left open past midnight keeps
  // the old date as "today" (so-far labels, Next/Today) until Today is clicked or the page reloads. Not using
  // max(serverToday, localToday()) on purpose: browser and server zones may differ.
  const today = serverToday ?? localToday();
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
      <div className="ui-cols">
        <div className="ui-col">
          {neverSynced && (
            <section className="ui-panel day-o1" data-state="unsynced" aria-label={txt.readiness}>
              <p className="day-nocall">
                {txt.noGarminData.before}
                <Link href="/settings#garmin">{txt.noGarminData.link}</Link>
                {txt.noGarminData.after}
              </p>
            </section>
          )}
          {!(neverSynced && unscored) && (
            <div className="day-o1 ui-col-block">
              <ReadinessCard readiness={d.readiness} isToday={d.date === today} />
            </div>
          )}
          <div className="day-o4 ui-col-block">
            <YourMorning key={d.date} day={d} isToday={isToday} />
          </div>
          <Section title={txt.thatDay} className="day-o7" flush>
            <List>
              <DayWorkoutRows workouts={d.workouts} />
              <DayBodyRows entries={d.body} />
            </List>
            {!hasWorkouts && <p className="ui-sub day-pad">{txt.noWorkouts}</p>}
          </Section>
        </div>
        <div className="ui-col">
          <DayCharts focusDate={d.date} className="day-o2" multiplesClassName="day-o3" />
          <div className="day-o5 ui-col-block">
            <MetricGroups day={d} soFarToday={d.date === today} />
          </div>
          {d.trends && (
            <div className="day-o6 ui-col-block">
              <Trends trends={d.trends} />
            </div>
          )}
        </div>
      </div>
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
        {day && day.lastSyncedAt !== null && <span className="syncLine">{formatSynced(day.lastSyncedAt, localToday())}</span>}
      </DatePicker>
      <main className="ui-main day-main">{body}</main>
    </>
  );
}
