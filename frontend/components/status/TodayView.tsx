"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useContext, useEffect, type ReactNode } from "react";
import { intensityWord, kindWord } from "@/lib/planWeek";
import { useT } from "@/components/i18n/LangProvider";
import { useW } from "@/components/week/useW";
import { useDayChange } from "@/components/useDayChange";
import { useNog } from "@/components/nogarmin/useNog";
import { foodFitRow } from "@/components/food/foodRow";
import { useF } from "@/components/food/useF";
import { useFoodDay } from "@/components/food/useFoodDay";
import { PageError } from "@/components/home/PageState";
import { Chevron } from "@/components/ui/Chevron";
import type { Status } from "@/lib/api";
import { getWeight } from "@/lib/api";
import { firstSyncHeadline, neverFetched } from "@/lib/onboarding";
import { PreviewSyncContext, useFirstSync, WeekStrip } from "@/components/onboarding/WeekStrip";
import { useQuiet } from "@/components/week/useQuiet";
import { lastFunctionsView, useFunctions } from "@/lib/functions";
import { weightFitRow } from "@/components/weight/weightRow";
import { isIsoDate, localToday } from "@/lib/dates";
import { weekdayOf } from "@/lib/planning";
import { formatNumber } from "@/lib/format";
import { nb } from "@/lib/food";
import { cardAnchor } from "@/lib/insights";
import { sixTabs } from "@/components/ui/AppShell";
import { readinessScore, type FitRow } from "@/lib/status";
import { advicePreview, STRENGTH_HREF } from "@/lib/strength";
import { useStrengthRead } from "@/components/strength/useStrengthOverview";
import { goalLine, isGoalOrder } from "@/lib/todayGoal";
import { Answers, SpotRows } from "./Answers";
import { SportIcon, WorkoutsIcon } from "@/components/ui/Icons";
import { RichText, StairGlyph } from "./Glyphs";
import { SeverityMark } from "@/components/v2/Marks";
import { MoreBody, MoreRow, useMore } from "./MoreDisclosure";
import { useMeasured, useWide } from "./useWide";
import { useGoalDirection } from "./useGoalDirection";
import { CheckInPanel } from "./CheckInPanel";
import { CoachNoteCard, NOTE_REPLY_HREF } from "./CoachNoteCard";
import { useLargeText } from "@/lib/display";
import { useCoachNote } from "./useCoachNote";
import { SeenCard } from "./SeenCard";
import { TopLine } from "./SyncControl";
import { useToday } from "./useToday";
import { usePlanningOnce } from "@/components/planning/OnceQuestion";
import { useWeekMessage } from "@/components/planning/useWeekMessage";
import { WeekMessageCard } from "@/components/planning/WeekMessageCard";
import { DraftDoor, plannedRow, TodayProposals } from "@/components/week/TodayPlan";
import { useWeekToday } from "@/components/week/useWeek";
import { heavierThanCall, planFitsAdvice, planSignRow } from "@/lib/todayLine";
import { isCheckin } from "@/lib/checkinVerdict";
import { fetchNowStands, Fits, VerdictHeader, WhyCard } from "./VerdictHeader";
import "./status.css";

export { TopLine } from "./SyncControl";

/**
 * v4 D9/§5 the one door list, flat on `bg` between hairlines: "Wat werkt ›" and "Alle cijfers en de methode ›" (a
 * preview of what is behind each). Domain pages pass `inVerloop` for their own door group (D23).
 */
export function Doors({
  s,
  works = true,
  method = true,
  inVerloop = false,
  boxed = false,
  card = false,
  lead,
  tail,
  label,
}: {
  /** A distinct landmark name when a second door list is on the page (Vandaag: behind the disclosure). */
  label?: string;
  s: Status;
  works?: boolean;
  method?: boolean;
  inVerloop?: boolean;
  boxed?: boolean;
  /** V5-2 §13.2: the list as a card (surface, radius, hairlines between rows), with Vandaag's own door words. */
  card?: boolean;
  /** A door that goes first in the same list (Vandaag: the Kracht line), so there is still one door list (D9). */
  lead?: ReactNode;
  /** The row that goes last in the same list (Vandaag: the disclosure row). */
  tail?: ReactNode;
}) {
  const { status: t } = useT();
  const score = readinessScore(s);
  const anchor = s.effectOfTheDay ? `#${cardAnchor(s.effectOfTheDay.card.id)}` : "";
  return (
    <nav className={`v4-doors${boxed || card ? " v4-doors-box" : ""}`} aria-label={label ?? t.detail.doors}>
      {lead}
      {works && (
        <Link className="v4-door" href={`/insights${anchor}`}>
          <span>
            <b>{t.ledger.doorWorks}</b>
            <small>{t.ledger.doorWorksSub}</small>
          </span>
          <Chevron />
        </Link>
      )}
      {method && (
        <Link className="v4-door" href="/cijfers">
          <span>
            <b>{t.door}</b>
            <small>{boxed ? t.detail.methodSub : t.doorPreview(score === null ? null : formatNumber(score))}</small>
          </span>
          <Chevron />
        </Link>
      )}
      {inVerloop && (
        <Link className="v4-door" href="/verloop">
          <span>
            <b>{t.detail.inVerloop}</b>
            <small>{t.detail.inVerloopSub}</small>
          </span>
          <Chevron />
        </Link>
      )}
      {tail}
    </nav>
  );
}

/** Kept for the pages that still link to Alle cijfers with one row. */
export function Door({ s }: { s: Status }) {
  return <Doors s={s} works={false} inVerloop boxed />;
}

/** Whether the last finished /api/strength read in this session had open advice (module state; the Kracht row's height hint). */
let lastStrengthOpen = false;
/** Test hook: forget the hint (a new session). */
export const forgetStrengthHint = () => {
  lastStrengthOpen = false;
  lastStrengthH = 0;
};
/** The real Kracht row's last rendered height, so the hold reserves exactly that (0 = never measured: CSS min-height). */
let lastStrengthH = 0;
const measureStrengthRow = (el: HTMLAnchorElement | null) => {
  if (el && el.offsetHeight > 0) lastStrengthH = el.offsetHeight;
};

/**
 * ADR 0015 section 6: ONE door on Vandaag when strength advice is open, in the door list (D9: one list; second, after "Vraag je
 * coach" and the draft door), with the app's words: "Kracht: 2 voorstellen" over "Dumbbell bench press 18 → 20 kg en 1 ander voorstel". It reads
 * /api/strength on its own and stays silent while loading, on any failure and when nothing is open.
 */
export function StrengthLine() {
  const { strength: t } = useT();
  const read = useStrengthRead();
  const open = read.state === "ready" ? read.data.advice : [];
  useEffect(() => {
    if (read.state !== "loading") lastStrengthOpen = open.length > 0;
  }, [read.state, open.length]);
  // Late-answer shift (V5-2): the row comes right after "Vraag je coach" (and the draft door, when there is one), so landing late
  // would push every row below it. Nothing renders while loading unless this visit already knew a Kracht row exists (an earlier read in this session), then
  // its height is held by an inert placeholder that the real row replaces in place. No Kracht row (or a failed read) never
  // leaves a gap: the placeholder goes with the answer, and with no hint nothing is rendered at all. A cold first load
  // with open advice cannot know and inserts the row (documented in the hand-back).
  if (read.state === "loading")
    return lastStrengthOpen ? (
      // the same two-line structure as the real door (b + small), invisible, held at the real row's last measured height
      // (its preview can wrap to two small lines on a phone)
      <div className="v4-door v4-door-hold" data-testid="strength-hold" aria-hidden="true" style={lastStrengthH > 0 ? { height: lastStrengthH } : undefined}>
        <span>
          <b>x</b>
          <small>x</small>
        </span>
      </div>
    ) : null;
  if (open.length === 0) return null;
  return (
    <Link className="v4-door" href={STRENGTH_HREF} ref={measureStrengthRow}>
      <span>
        <b>{t.today.line(open.length)}</b>
        <small>{t.today.preview(advicePreview(t, open[0]), open.length - 1)}</small>
      </span>
      <Chevron />
    </Link>
  );
}

/** The held shape of the page. After 1.5 s it says in words what it waits for, on the date's place so nothing moves (#223); a quick load never shows them. */
export function TodayLoading() {
  const { status: t } = useT();
  return (
    <main className="v3-today" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {t.loading}
      </p>
      <div className="v3-top">
        <p className="v3-loading" aria-hidden="true">
          {t.loading}
        </p>
      </div>
      <div className="ui-skel v3-skel-verdict" />
      <div className="ui-skel v3-skel-answers" />
    </main>
  );
}

/** The plan card's one row (its term is the section header above the card): the value as one link when it navigates; start times are `num` 640. */
function PlanRow({ row }: { row: FitRow }) {
  if (row.workouts && row.workouts.length > 0) {
    // V5-2 (the app's row), ADR 0014 S29: ONE row per session, each its own link: a 36 x 36 sport badge in the load hue, "19:30 Basketbal"
    // over the stair, the intensity word and "90 min · vaste training", then the sign (ink, no hue; its mark is decorative, so the sign is
    // the last part of the row's one spoken label), a chevron
    return (
      <>
        {row.workouts.map((wo, i) => (
          <Link key={i} className="v3-fit-link v5-plan-one" href={wo.href}>
            <span className="v5-plan-badge" aria-hidden="true">
              {wo.kind === "BASKETBALL" ? <SportIcon /> : <WorkoutsIcon />}
            </span>
            <span className="v5-plan-text">
              <span className="v5-plan-title">
                <b className="num v5-plan-time">{wo.start}</b> {wo.title}
              </span>{" "}
              <span className="v5-plan-sub">
                <StairGlyph step={wo.step} label="" size={0.62} decorative />
                <span>
                  <b>{wo.word}</b>
                  {wo.rest}
                </span>
              </span>
              {wo.sign && " "}
              {wo.sign && (
                <span className="v5-plan-sign" data-sign={wo.sign.mark && "stair" in wo.sign.mark ? "harder" : "better-not"}>
                  {wo.sign.mark && ("stair" in wo.sign.mark ? <StairGlyph step={wo.sign.mark.stair} label="" size={0.62} decorative /> : <SeverityMark severity={wo.sign.mark.sev} />)}
                  <span>{wo.sign.text}</span>
                </span>
              )}
            </span>
            <Chevron />
          </Link>
        ))}
      </>
    );
  }
  const parts = row.rich.every((p) => typeof p === "string")
    ? (row.rich as string[]).flatMap((p, i) =>
        p.split(/(\d{1,2}:\d{2})/).map((seg, j) =>
          /^\d{1,2}:\d{2}$/.test(seg) ? (
            <b key={`${i}-${j}`} className="num v5-plan-time">
              {seg}
            </b>
          ) : (
            seg
          ),
        ),
      )
    : null;
  const value = <span>{parts ?? <RichText rich={row.rich} />}</span>;
  return (
    <>
      {row.href ? (
        <Link className="v3-fit-link" href={row.href} aria-label={row.spoken}>
          {value}
          <Chevron />
        </Link>
      ) : (
        value
      )}
      {row.caption && <small className="v3-fit-cap">{row.caption}</small>}
    </>
  );
}

/**
 * Vandaag in design v5 V5-2 (docs/design/v5/system.md §13, §14; ADR 0024 §4.5 "Amendment V5-2"): ONE fixed order, the verdict
 * first for everyone. Phone: date line · hero · [Eten │ Gewicht with a LOSE/GAIN goal] · plan · [Eten │ Gewicht otherwise] ·
 * Even checken (its last row "Er doet iets pijn"; at large text directly under the hero) · coach note · why card · Je lijf (only with an
 * open spot) · doors ("Vraag je coach" first, the disclosure row last) · the disclosure content (one answers card, Bij jou gezien, Alle
 * cijfers). Wide (≥ 1176): left hero, why, plan, Even checken; right coach note, tiles, Je lijf, doors; the disclosure content below both. The DOM is the visual order in both layouts
 * (§13.3). Only the weight direction moves anything (the tiles); every block is a card by its job, never a card in a card.
 */
export function TodayView() {
  const { status: t, home: h, onboarding } = useT();
  const wide = useWide();
  const large = useLargeText(); // BL-210: "Grote letters en veel contrast" (the switch only: a browser's own zoom is not read)
  // the server renders the phone stack; until the client has measured, a wide window hides it (status.css) instead of showing a jump
  const measured = useMeasured();
  const more = useMore();
  const router = useRouter();
  // Old links "/?date=YYYY-MM-DD" are day details (next.config redirects well-formed ones on the server).
  const legacyDate = useSearchParams().get("date");
  const { state, refreshFailed, reread, retry, announced } = useToday();
  const plan = useWeekToday();
  const inPreview = useContext(PreviewSyncContext) !== null; // the flow's step-2 picture (E63)
  const { w } = useW();
  const { n } = useNog();
  const { f } = useF();
  const food = useFoodDay(null);
  const weight = useQuiet("today-weight", getWeight, "profile"); // the Gewicht readout (ADR 0028 item 8) -> /gewicht
  const note = useCoachNote(); // ADR 0028 section 3: READY only; silent otherwise
  const { flags } = useFunctions(); // ADR 0033: the shared read of /api/functions (the shell refreshes it)
  const direction = useGoalDirection(); // ADR 0024 4.5: the weight direction orders the page; null = day order

  // ADR 0033 section 4: the first sync's progress (the strip, the first-sync headline, the note's wait); read once while the
  // person is CONNECTED and polled only while `backfill.active`.
  const connected = state.kind === "ready" && state.mode === "CONNECTED";
  const sync = useFirstSync(connected, reread); // E61: status/home re-read when daysWithData changes or the sync ends
  // ADR 0048 R27: left open over midnight, Vandaag reads its day again, quietly (the page never goes back to loading, so an open
  // sheet and a typed field stay; the check-in card remounts only when the served date itself is a new one, its key has `s.date`)
  useDayChange(() => {
    void reread();
    void food.reread();
    void plan.reread(true);
  });
  const weekMessage = useWeekMessage(plan); // ADR 0051 step 2: the one message about the week (Sunday evening and Monday)

  // ADR 0051 H10: the one question about help with planning ranks below a change proposal, above the draft door; a proposal "exists" while
  // Weekplan is on and the week holds one (also while the check-in is open)
  const once = usePlanningOnce(state.kind === "ready" && !inPreview ? state.status.date : null, flags.week && !!plan.week && plan.week.proposals.length > 0, !flags.week || plan.ready);

  useEffect(() => {
    if (legacyDate) router.replace(`/day?date=${isIsoDate(legacyDate) ? legacyDate : encodeURIComponent(legacyDate)}`);
  }, [legacyDate, router]);

  if (state.kind === "loading" || legacyDate) return <TodayLoading />;
  if (state.kind === "error") return <PageError title={h.today.title} error={state.error} onRetry={retry} fallback={t.loadError} actions />;

  const { status: s, home, mode, readAt } = state;
  const backfill = sync.status?.backfill;
  const firstSync = firstSyncHeadline(backfill, mode) && s.verdict.call.status === "INSUFFICIENT_DATA";
  const syncFailed = sync.status?.lastRun?.status === "FAILED" && !sync.status.running; // R36: nothing runs, so the coach is not "still catching up"
  const coachReading = mode === "CONNECTED" && !!backfill?.active && !syncFailed && !!lastFunctionsView()?.coach.on;
  const none = mode === "NONE"; // ADR 0033 5.1: no Garmin answers, no doors to them, no banner, no Wat werkt door
  const noKey = mode === "PENDING" && !inPreview; // R3: the flow's picture points nowhere (its sidebar has no Instellingen) // O5 V2: "Koppel Garmin" is for a missing key only, never for a connected person's first sync
  // R22 (#54): nothing ever fetched and no first sync running: the strip says it (the one statement about fetching), so the top line is the date only here too
  const stripOn = mode === "CONNECTED" && (!!backfill?.active || (!inPreview && neverFetched({ mode, lastSyncedAt: s.lastSyncedAt, status: sync.status }) !== null)); // O5 V7: while the first sync runs the top line is the date only (the strip, or the flow's own, says the rest)
  // ADR 0033 section 3.3: an off function leaves no row, no door and no gap (the reads stay as they are); with Weekplan off
  // there is no plan, so no Gepland row, no proposals, no draft door and the verdict speaks as without a plan.
  const planWeek = flags.week ? plan.week : null;
  const nextWeek = flags.week ? plan.next : null;
  // E63 / D94: in the flow's preview the Gepland row has no honest empty state, so it shows one example with its caption
  const example: FitRow | null = inPreview && flags.week ? { term: w("today.planned"), rich: [nb(`${kindWord(w, "WALK")} · ${intensityWord(w, "EASY")}`)], caption: onboarding.words["fn.example"] } : null;
  // ADR 0034 section 1.2: with six tabs Week is not in the phone's bar; the Gepland row is its door, so it is always there and always opens Week
  const six = sixTabs(flags);
  // ADR 0014 S29: each planned session says when it clashes with the advice (Vandaag only; not in the flow's preview)
  const plannedBase = plannedRow(w, planWeek, inPreview ? undefined : (item) => planSignRow(t, s, item), { now: plan.now, today: s.date }) ?? example;
  // ADR 0014 S30: "planned today" for the headline means a planned session and none of the items heavier than the call
  const heavier = !!planWeek && heavierThanCall(s, planWeek.acceptedToday);
  const hasPlan = planFitsAdvice(s, planWeek);
  const planned: FitRow | null =
    six && !inPreview
      ? { ...(plannedBase ?? { term: w("today.planned"), rich: [w("today.plannedNone")] }), href: "/week", workouts: plannedBase?.workouts?.map((x) => ({ ...x, href: "/week" })) }
      : plannedBase;
  // v5 §5: Eten and Gewicht are domain rows (their tint, shape and header word); the others stay plain rows
  const foodRow: FitRow | null = flags.food ? { ...foodFitRow(f, food.state), domain: "food" } : null;
  const goalOrder = isGoalOrder(direction);
  const weightBase = flags.weight ? weightFitRow(w, weight, goalOrder && weight.state === "ready" ? goalLine(t.todayGoal, weight.data, direction) : null) : null;
  const weightRow: FitRow | null = weightBase ? { ...weightBase, domain: "weight" } : null;
  const readouts = [...(foodRow ? [foodRow] : []), ...(weightRow ? [weightRow] : [])];
  // the sync control and the check-in re-read Vandaag; the Eten row follows (D54: on appear, ↻, and when returning from Eten), and both
  // weeks do on ↻ (ADR 0051 H22)
  const rereadAll = async () => {
    void food.reread();
    void plan.reread(true);
    return reread();
  };
  // ADR 0051 H21/H22: the message stands under the verdict on a Sunday (the coach note's place on a wide window, and no note beside it) and in
  // the next-step place on a Monday, below a change proposal; one that arrives while it stands waits for the next visit (8.3)
  const stand = flags.week && !inPreview ? weekMessage.stand : null;
  const messageCard = stand && <WeekMessageCard ctl={weekMessage} stand={stand} quiet={fetchNowStands(s, firstSync, stripOn)} clock={{ now: plan.now, today: s.date }} />;
  const sundayCard = stand?.place === "sunday" ? messageCard : null;
  const mondayCard = stand?.place === "monday" ? messageCard : null;
  // by the local day, not by the card's place: after a tap on Monday the card keeps Sunday's place, and Monday's note stands beside it
  const noteHeld = messageCard !== null && weekdayOf(localToday(plan.now)) === 0;
  // ADR 0033 5.1 / D92 / E40: a call from the check-in alone (NONE, PENDING) has the check-in as its first read, directly
  // under the hero (then the tiles and the plan); a Garmin call has it after them (V5-2 §13.1 rows 3-5).
  const checkinFirst = isCheckin(s);
  // BL-210: with "Grote letters en veel contrast" on, the check-in card stands directly under the hero. Its own flag, not `checkinFirst`
  // (that one also keeps the next-step cards with the card): only the card moves, the next-step cards stay after food, weight and plan.
  const checkInCard = (
    <CheckInPanel
      key={`${s.date}:${announced}`}
      readAt={readAt}
      s={s}
      home={home}
      canAskCoach={!plan.week || (plan.week.coach.enabled && plan.week.coach.available)}
      onSaved={() => {
        plan.rereadAfterCheckIn();
        return reread();
      }}
    />
  );
  // a change proposal that arrives while the question stands waits for the next visit (8.1), so the page holds it back
  const proposals = (
    <>
      <TodayProposals week={once.drawn || mondayCard ? null : planWeek} today={s.date} onWeek={(wk) => (wk ? plan.setWeek(wk) : void plan.reread())} />
      {mondayCard}
      {once.node}
    </>
  );
  // the prompt slot: the Even checken card (its rows end with "Er doet iets pijn"), then the next-step cards (proposal, draft).
  // The wrapper that holds the card has ONE key wherever it stands (a sibling of the same parent, so React moves it instead of
  // mounting a new one): turning large text on or off while the card is open keeps its open spots and its pending answers.
  // The next-step cards (`proposals`) are not so lucky: at large text they leave this wrapper for "next-slot" (and back), so they move
  // between wrappers and remount, losing their local state once. The lead accepts this (review 2026-12-18); only the check-in card is kept.
  const checkIn = (
    <div key="card-slot" className="v3-la">
      {checkInCard}
      {proposals}
    </div>
  );
  // directly under the hero: the whole slot of a check-in call, the card alone at large text; after the plan: the whole slot, or at
  // large text only the next-step cards (their wrapper is empty and gone without one: `.v3-la:empty`)
  const upSlot = checkinFirst ? checkIn : large ? <div key="card-slot" className="v3-la">{checkInCard}</div> : null;
  const lateSlot = checkinFirst ? null : large ? <div key="next-slot" className="v3-la">{proposals}</div> : checkIn;
  // row 3/4: Eten │ Gewicht tiles, placed by the weight direction (only they move); the plan is its own card
  const tiles = readouts.length > 0 ? <Fits rows={readouts} className="v5-tiles" tile /> : null;
  // the plan: a section header (Gepland, Je week ›) above its one-row card; the start times are figures (num, 640)
  const planCard = planned ? (
    <section className="v5-plan-sec" aria-labelledby="v5-plan-h">
      <div className="v5-sec-h">
        <h2 id="v5-plan-h">{w("today.planned")}</h2>
        <Link className="v5-sec-link" href="/week">
          {w("week.title")}
          <Chevron />
        </Link>
      </div>
      <div className="v5-card v5-plan">
        <PlanRow row={planned} />
      </div>
    </section>
  ) : null;
  // the coach note (ADR 0027 §6 amendment N7); while the first sync runs the app (not the coach) says so, plainly, in its place
  const noteBlock = coachReading ? <p className="v3-reading">{onboarding.words["today.coachReading"]}</p> : note && !noteHeld ? <CoachNoteCard {...note} /> : null;
  const why = <WhyCard s={s} home={home} hasPlan={hasPlan} heavier={heavier} firstSync={firstSync} />;
  // Je lijf: one row per open spot; without one no card and no gap ("Er doet iets pijn" is in the check-in card, BL-265)
  const body =
    s.recovery.spots.length > 0 ? (
      <div className="v5-card v5-body v4-spots-out">
        <SpotRows spots={s.recovery.spots} />
      </div>
    ) : null;
  // E37 (O3 fix B5): no Garmin disclosure on any CHECKIN call, PENDING included; its key banner is the door to Garmin
  const doors = (
    <Doors
      s={s}
      card
      works={false}
      method={false}
      lead={
        <>
          {/* BL-265: always the first row (Kracht and the draft door arrive late and push only what is under them), also with the coach off */}
          <Link className="v4-door" href={NOTE_REPLY_HREF}>
            <span>
              <b>{w("chat.placeholderShort")}</b>
            </span>
            <Chevron />
          </Link>
          <DraftDoor week={planWeek} next={nextWeek} />
          <StrengthLine />
        </>
      }
      tail={checkinFirst ? undefined : <MoreRow more={more} />}
    />
  );
  const disclosure = checkinFirst ? null : (
    <MoreBody more={more}>
      <Answers s={s} />
      <div className="v5-more-foot">
        <SeenCard effect={s.effectOfTheDay} />
        <Doors s={s} card label={t.todayGoal.more} />
      </div>
    </MoreBody>
  );
  const hero = <VerdictHeader s={s} home={home} onSynced={rereadAll} hasPlan={hasPlan} heavier={heavier} firstSync={firstSync} stripOn={stripOn} />;
  return (
    <main className="v3-today v5-today" data-layout={measured ? (wide ? "wide" : "phone") : undefined} data-state="ready" data-phase={s.phase} data-night={s.night.status}>
      <TopLine s={s} onSynced={rereadAll} noGarmin={none ? n("nog.top") : undefined} dateOnly={stripOn || inPreview} />
      {((s.lastSyncedAt === null && noKey) || refreshFailed) && (
        <div className="v3-notes">
          {s.lastSyncedAt === null && noKey && (
            <p className="ui-banner">
              <span>
                {t.noSync}
                <Link href="/settings#garmin">{t.noSyncLink}</Link>.
              </span>
            </p>
          )}
          {refreshFailed && (
            <p className="ui-banner" role="status">
              {t.refreshFailed}
            </p>
          )}
        </div>
      )}
      {/* ADR 0033 section 4 / D94: the strip under the top line while the first sync is active (the existing banner stays the
          door for a missing key, E12) */}
      {!inPreview && <WeekStrip mode={mode} where="today" status={sync.status} sawDone={sync.sawDone} lastSyncedAt={s.lastSyncedAt} onRetried={() => void sync.reread()} />}
      {wide ? (
        // §14: each column is its own stack; the reading order is left column, then right column (the note first on the right)
        <div className="v5-cols" data-order={goalOrder ? "goal" : "day"}>
          <div className="v5-col v5-col-l">
            {hero}
            {upSlot}
            {why}
            {planCard}
            {lateSlot}
          </div>
          <div className="v5-col v5-col-r">
            {sundayCard}
            {noteBlock}
            {tiles}
            {body}
            {doors}
          </div>
        </div>
      ) : (
        // §13.1: one flat stack, the visual order; the weight direction moves only the tiles (rows 3 and 4)
        <div className="v5-stack" data-order={goalOrder ? "goal" : "day"}>
          {hero}
          {upSlot}
          {sundayCard}
          {goalOrder && tiles}
          {planCard}
          {!goalOrder && tiles}
          {lateSlot}
          {noteBlock}
          {why}
          {body}
          {doors}
        </div>
      )}
      {disclosure}
    </main>
  );
}
