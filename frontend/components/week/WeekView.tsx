"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { PageError } from "@/components/home/PageState";
import { sixTabs } from "@/components/ui/AppShell";
import { GlobalActions } from "@/components/ui/GlobalActions";
import { useFunctions } from "@/lib/functions";
import { Chevron } from "@/components/ui/Chevron";
import { Segmented } from "@/components/ui/Segmented";
import { CoachChat } from "@/components/chat/CoachChat";
import {
  acceptPlan,
  ApiError,
  DRAFT_EXISTS,
  PAST_WEEK,
  discardPlan,
  getCoachProfile,
  getIntegrations,
  NOT_A_DRAFT,
  postWeekDraft,
  retryMealieSync,
  type PlannedWorkout,
  type WeekDay,
  type WeekResponse,
} from "@/lib/api";
import { localToday } from "@/lib/dates";
import { nb } from "@/lib/food";
import { dayHead, kindWord, ledeOf, linksValue, rangeLabel, weekdayLabel, shownPlan, stripDomain, todayOf, workoutName } from "@/lib/planWeek";
import { DayBlock, type DayContext } from "./Day";
import { useDecisions } from "./ProposalCard";
import { useQuiet } from "./useQuiet";
import { useW } from "./useW";
import { useWeekPair } from "./useWeek";
import { useWidth } from "./useWidth";
import { useSidebar } from "@/components/ui/useSidebar";
import "@/components/status/status.css";
import "./week.css";

export const LEDGER_MIN = 860;
export const DOCK_MIN = 1560;

function WeekLoading() {
  const { w, t } = useW();
  return (
    <main className="wk-page" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {t.status.loading}
      </p>
      <p className="wk-eyebrow">{w("week.title")}</p>
      <div className="ui-skel wk-skel-lede" />
      <div className="ui-skel wk-skel-seg" />
      {Array.from({ length: 7 }, (_, i) => (
        <div key={i} className="ui-skel wk-skel-day" />
      ))}
    </main>
  );
}

function Spinner() {
  return <span className="wk-spin" aria-hidden="true" />;
}

export function WeekView() {
  const { w, x, t, lang } = useW();
  const six = sixTabs(useFunctions().flags);
  const router = useRouter();
  const wanted = useSearchParams().get("week");
  const { state, refreshFailed, reread, replace, retry } = useWeekPair();
  const [choice, setChoice] = useState<"this" | "next" | null>(null);
  const [now, setNow] = useState(() => new Date());
  const [openPast, setOpenPast] = useState<string | null>(null);
  const [justAccepted, setJustAccepted] = useState(false);
  const [confirmDiscard, setConfirmDiscard] = useState(false);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState(false);
  const [pastWeek, setPastWeek] = useState(false);
  const { decide, merge } = useDecisions();
  const integrations = useQuiet("integrations", getIntegrations);
  const profile = useQuiet("profile", getCoachProfile, "profile");
  const [rootRef, rootWidth] = useWidth();
  const [colRef, colWidth] = useWidth();
  const sidebar = useSidebar();

  if (state.kind === "loading") return <WeekLoading />;
  if (state.kind === "error") return <PageError title={w("week.title")} error={state.error} onRetry={retry} fallback={w("week.loadError")} actions />;

  const { current, next } = state;
  const selected: "this" | "next" = choice ?? (wanted && next && wanted === next.week ? "next" : "this");
  const week: WeekResponse = selected === "next" && next ? next : current;
  const plan = shownPlan(week);
  const planReady = plan !== null && (plan.status === "DRAFT" || plan.status === "ACCEPTED");
  const accepted = week.view === "ACCEPTED";
  const coachOn = week.coach.available && week.coach.enabled;
  const wide = sidebar && colWidth >= LEDGER_MIN;
  const dock = sidebar && rootWidth >= DOCK_MIN;
  const today = todayOf(current, localToday(now));
  const lede = ledeOf(w, week, { isNext: week !== current, coachOn });
  const calendar = integrations.state === "ready" ? integrations.data.calendar.feeds.length > 0 : true;
  // D49: no plan and no calendar = no day list (seven rows with only a date cannot say anything)
  // ADR 0025 A15: a NONE week can hold the fixed sessions and one-day extras: render the days whenever any day has items
  const hasItems = week.days.some((d) => d.workouts.length > 0);
  // D80 section 3: with neither, only the weigh days are drawn (date head + line)
  const fullList = calendar || planReady || hasItems;
  const days: WeekDay[] = fullList ? week.days : week.days.filter((d) => d.weighIn === "PLANNED" || d.weighIn === "DONE");
  const showDays = fullList || days.length > 0;
  const profileData = profile.state === "ready" ? profile.data : null;
  const domain = stripDomain(week.days, profileData);
  const nowMinutes = now.getHours() * 60 + now.getMinutes();
  const entries = merge(week.proposals);
  const generating = plan?.status === "GENERATING";
  const failed = plan?.status === "FAILED";
  const isDraft = week.view === "DRAFT" && plan?.status === "DRAFT";
  const nextReady = selected === "this" && next?.view === "DRAFT" && next.draft?.status === "DRAFT";

  const onWorkout = (updated: PlannedWorkout) => {
    // The PATCH answers the workout; the days carry it, so patch the response shown and re-read quietly.
    void updated;
    void reread();
  };
  const onWeek = (wk: WeekResponse | null) => {
    if (wk) replace(wk);
    else void reread();
  };

  async function makePlan() {
    setBusy(true);
    setActionError(false);
    setPastWeek(false);
    try {
      await postWeekDraft(week.week, lang);
    } catch (e) {
      if (e instanceof ApiError && e.code === PAST_WEEK) setPastWeek(true);
      else if (!(e instanceof ApiError && e.code === DRAFT_EXISTS)) setActionError(true);
    }
    await reread();
    setBusy(false);
  }

  async function accept() {
    if (!week.draft) return;
    setBusy(true);
    setActionError(false);
    try {
      replace(await acceptPlan(week.draft.id));
      setJustAccepted(true);
    } catch (e) {
      if (e instanceof ApiError && e.code === NOT_A_DRAFT) await reread();
      else setActionError(true);
    }
    setBusy(false);
  }

  async function discard() {
    if (!week.draft) return;
    setBusy(true);
    setActionError(false);
    try {
      await discardPlan(week.draft.id);
      setConfirmDiscard(false);
      await reread();
    } catch {
      setActionError(true);
    }
    setBusy(false);
  }

  async function retryMealie() {
    if (!week.accepted) return;
    setBusy(true);
    try {
      await retryMealieSync(week.accepted.id);
    } catch {
      setActionError(true);
    }
    await reread();
    setBusy(false);
  }

  function choose(value: string) {
    const to = value === "next" ? "next" : "this";
    setChoice(to);
    setJustAccepted(false);
    setConfirmDiscard(false);
    const id = to === "next" ? next?.week : current.week;
    if (id) router.replace(`/week?week=${id}`, { scroll: false });
  }

  const ctx: DayContext = {
    week,
    now,
    today,
    nowMinutes,
    domain,
    calendar,
    hasPlan: planReady,
    accepted,
    fallback: plan?.source === "FALLBACK",
    wide,
    proposals: accepted ? entries : [],
    coachOn,
    onWorkout,
    onDecide: decide,
    onWeek,
    onMoveOpen: () => setNow(new Date()),
  };

  // Phone: from Tuesday the past days of the shown week fold into "Eerder deze week" (one 44 pt row each).
  const showPast = !wide && today > week.from && today <= week.to;
  const past: WeekDay[] = showPast ? days.filter((d) => d.date < today) : [];
  const rest = showPast ? days.filter((d) => d.date >= today) : days;
  const statusWords = (d: WeekDay) => [...new Set(d.workouts.flatMap((i) => (i.status === "PLANNED" ? [] : [w(`status.inline.${i.status}`)])))].join(", ");

  const mealieLine =
    accepted && week.accepted
      ? week.accepted.mealieSync === "PENDING"
        ? w("week.mealie.PENDING")
        : week.accepted.mealieSync === "FAILED"
          ? w("week.mealie.FAILED")
          : null
      : null;

  // "4 trainingen per week · basketbal di 19:30": short enough for one line at 360
  const sessions = profileData?.sessionsPerWeek;
  const firstFixed = profileData?.fixedSessions[0];
  const coachPreview = nb(
    [
      sessions ? `${sessions} ${w("profile.sessionsPerWeek").toLowerCase()}` : null,
      firstFixed ? `${kindWord(w, firstFixed.kind).toLowerCase()} ${weekdayLabel(firstFixed.weekday).toLowerCase()} ${firstFixed.start}` : null,
    ]
      .filter(Boolean)
      .join(" · "),
  );

  const column = (
    <main className="wk-page" data-state="ready" data-wide={wide || undefined} data-view={week.view} ref={colRef}>
      {refreshFailed && (
        <p className="ui-sub" role="status">
          {t.status.refreshFailed}
        </p>
      )}
      <GlobalActions className="wk-set" />
      {/* ADR 0034 section 1.2: with six tabs Week is not in the phone bar; this is its way back (the bar and the sidebar have it from 700 px) */}
      {six && (
        <Link className="ui-back ui-back-phone" href="/">
          <span aria-hidden="true">‹&nbsp;</span>
          {t.common.nav.today}
        </Link>
      )}
      <div className="wk-eyebrowrow">
        <p className="wk-eyebrow">{nb(lede.eyebrow)}</p>
      </div>
      <h1 className="wk-lede">
        {generating && <Spinner />}
        {lede.head}
        {lede.tail && <span className="wk-tail"> {lede.tail}</span>}
      </h1>
      {justAccepted && (
        <p className="wk-live" role="status">
          {w("draft.accepted")}
        </p>
      )}
      {mealieLine && (
        <p className="wk-mealieline" role="status">
          {mealieLine}{" "}
          {week.accepted?.mealieSync === "FAILED" && (
            <>
              <button type="button" className="wk-textbtn wk-flush" disabled={busy} onClick={() => void retryMealie()}>
                {w("week.mealie.retry")}
              </button>{" "}
              <Link className="wk-link wk-link-inline" href="/settings/koppelingen">
                {w("settings.links")}
                <Chevron />
              </Link>
            </>
          )}
        </p>
      )}
      {(week.view === "NONE" || failed) && (
        <div className="wk-cta">
          <button type="button" className="wk-primary" disabled={busy} onClick={() => void makePlan()}>
            {failed ? w("week.retry") : w("week.make")}
          </button>
        </div>
      )}
      {actionError && (
        <p className="wk-fail" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      {pastWeek && (
        <p className="wk-fail" role="alert">
          {w("week.pastWeek")}
        </p>
      )}
      {next && (
        <Segmented
          className="wk-seg"
          legend={x.switchLabel}
          hideLegend
          name="wk-week"
          value={selected}
          onChange={choose}
          options={[
            { value: "this", label: w("week.this") },
            { value: "next", label: w("week.next") },
          ]}
        />
      )}
      {!calendar && (
        <p className="wk-nocal">
          {w("week.noCalendar")}{" "}
          <Link className="wk-link wk-link-inline" href="/settings/koppelingen">
            {w("settings.links")}
            <Chevron />
          </Link>
        </p>
      )}
      {nextReady && next && (
        <button type="button" className="wk-nextrow" onClick={() => choose("next")}>
          <span>{w("week.nextReady")}</span>
          <Chevron />
        </button>
      )}

      {showDays && past.length > 0 && (
        <section className="wk-past" aria-labelledby="wk-past-h">
          <h2 id="wk-past-h" className="wk-sec">
            {w("week.earlier")}
          </h2>
          <ul>
            {past.map((d) => {
              const head = dayHead(d.date);
              const energy = d.checkinEnergy !== null ? w("day.energy", { word: t.v2.energyWords[d.checkinEnergy - 1].toLowerCase() }) : "";
              // "Rust" claims a plan exists: without one the cell is the energy word or empty (D49)
              const names = d.workouts.map((i) => workoutName(w, i, plan?.source === "FALLBACK")).join(", ") || (planReady ? w("intensity.REST") : energy);
              const open = openPast === d.date;
              const status = statusWords(d);
              return (
                <li key={d.date}>
                  <button type="button" className="wk-pastrow" aria-expanded={open} onClick={() => setOpenPast(open ? null : d.date)}>
                    <span className="wk-pastd">
                      {head.weekday} {head.date}
                    </span>
                    <span className="wk-pastn">{names}</span>
                    <span className="wk-pasts">{status}</span>
                    <span className="wk-chevd" aria-hidden="true" data-open={open || undefined}>
                      <Chevron />
                    </span>
                  </button>
                  {open && (
                    <ol className="wk-days">
                      <DayBlock day={d} ctx={ctx} />
                    </ol>
                  )}
                </li>
              );
            })}
          </ul>
        </section>
      )}

      {showDays && calendar && week.days.length > 0 && (
        <div className="wk-axis" aria-hidden="true">
          {axisHours(domain).map((h, i, all) => (
            <span key={h} data-end={i === 0 ? "first" : i === all.length - 1 ? "last" : undefined} style={{ left: `${((h * 60 - domain.from) / (domain.to - domain.from)) * 100}%` }}>
              {String(h).padStart(2, "0")}
            </span>
          ))}
        </div>
      )}
      {showDays && (
        <ol className="wk-days">
          {rest.map((d) => (
            <DayBlock key={d.date} day={d} ctx={ctx} />
          ))}
        </ol>
      )}

      <div className="wk-foot">
        <div className="wk-foot-r">
        <nav className="v4-doors wk-doors" aria-label={w("settings.weekCoach")}>
          <Link className="v4-door" href="/settings/coach">
            <span>
              <b>{w("profile.title")}</b>
              {coachPreview && <small>{coachPreview}</small>}
            </span>
            <Chevron />
          </Link>
          <Link className="v4-door" href="/settings/koppelingen">
            <span>
              <b>{w("settings.links")}</b>
              {integrations.state === "ready" && (
                <small>
                  {nb(linksValue(w, integrations.data))}
                  {!integrations.data.mealie.configured && nb(` · ${w("week.noMealie")}`)}
                </small>
              )}
            </span>
            <Chevron />
          </Link>
        </nav>
        {accepted && (
          <button type="button" className="wk-textbtn wk-flush wk-remake" disabled={busy} onClick={() => void makePlan()}>
            {w("week.remake")}
          </button>
        )}
        </div>
      </div>

      {isDraft && week.draft && (
        <div className="wk-bar" role="group" aria-label={w("draft.banner", { range: rangeLabel(week.from, week.to) })}>
          {confirmDiscard ? (
            <div className="wk-confirm">
              <p>
                <b>{w("draft.discardConfirm")}</b> {week.accepted ? w("draft.discardNote.keep") : w("draft.discardNote.none")}
              </p>
              <div className="wk-barrow">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirmDiscard(false)}>
                  {x.cancel}
                </button>
                <button type="button" className="wk-outline" disabled={busy} onClick={() => void discard()}>
                  {w("draft.discard")}
                </button>
              </div>
            </div>
          ) : (
            <div className="wk-barrow">
              <button type="button" className="wk-textbtn wk-del wk-flush" disabled={busy} onClick={() => setConfirmDiscard(true)}>
                {w("draft.discard")}
              </button>
              <button type="button" className="wk-primary" disabled={busy} onClick={() => void accept()}>
                {w("draft.accept")}
              </button>
            </div>
          )}
        </div>
      )}
    </main>
  );

  return (
    <div className="wk-root" data-dock={dock || undefined} ref={rootRef}>
      {column}
      {dock && (
        <aside className="wk-dock" aria-label={w("chat.title")}>
          <CoachChat embedded planWeek={week} onWeekChanged={() => void reread()} onWeek={replace} />
        </aside>
      )}
    </div>
  );
}

/** Whole hours printed on the axis, every 3 hours from the first whole hour of the domain. */
function axisHours(domain: { from: number; to: number }): number[] {
  const out: number[] = [];
  for (let h = Math.ceil(domain.from / 60 / 3) * 3; h * 60 <= domain.to; h += 3) out.push(h);
  return out;
}

