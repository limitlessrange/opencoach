// ADR 0014 amendment 2026-12-16 (S29-S32), the client rules of Vandaag: the sign on a planned session, "as planned" only
// beside a session that fits the advice, the one reason line in the hero, and the 7-day clause on a Herstel card.
// Pure: components only draw what this file returns. The cases are docs/adr/0014-today-line-cases.json
// (tests/status/todayLine.test.ts runs every one of them in both languages).
import type { BodySeverity, CallReason, PlanIntensity, PlannedKind, PlannedStatus, RecoveryMetric, RecoveryMetricRow, Status } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { addDays } from "@/lib/dates";
import type { Dict } from "@/lib/i18n";
import { callStep } from "@/lib/planWeek";
import { behindUnderTraining, becauseLine, mover, moverTarget, plain, type PlanSession, type Rich } from "@/lib/status";

type S = Dict["status"];

// ------------------------------------------------------------------ S29: the sign on a planned session

/** Garmin type keys of a planned kind: a copy of the backend's PlanModels.kt (kind -> type keys). OTHER has none. */
const KIND_TYPE_KEYS: Record<PlannedKind, readonly string[]> = {
  STRENGTH: ["strength_training"],
  RUN: ["running", "treadmill_running", "trail_running"],
  BASKETBALL: ["basketball"],
  YOGA: ["yoga"],
  CYCLING: ["cycling", "indoor_cycling", "road_biking", "mountain_biking"],
  WALK: ["walking", "hiking"],
  MOBILITY: ["yoga", "pilates", "breathwork"],
  SWIM: ["lap_swimming", "open_water_swimming"],
  OTHER: [],
};

const SESSION_STEP: Record<PlanIntensity, number> = { REST: 1, EASY: 2, NORMAL: 3, HARD: 4 };

/** The step of a session's intensity (REST 1 ... HARD 4); null = a step the client does not know. */
const sessionStep = (i: PlanIntensity | null | undefined): number | null => (i != null && Object.prototype.hasOwnProperty.call(SESSION_STEP, i) ? SESSION_STEP[i] : null);

/** What the rules read of one item of today's plan. */
export interface PlanItem {
  kind: PlannedKind;
  intensity: PlanIntensity | null;
  status: PlannedStatus;
}

export type PlanSign =
  | { kind: "HARDER"; /** today's step on the stair */ step: number }
  | { kind: "BETTER_NOT"; part: string; /** the spot's severity mark; null = the part is not in `recovery.spots` (no mark) */ severity: BodySeverity | null };

/** The call's step, or null when there is no advice to compare with: no OK call, no level, or a GARMIN night that is still pending (S29.1). */
function adviceStep(s: Status): number | null {
  const call = s.verdict.call;
  if (call.status !== "OK" || call.level == null) return null;
  if (s.night.status === "PENDING" && call.basis !== "CHECKIN") return null;
  return callStep(call.level);
}

/** S29: HARDER, else BETTER_NOT, else null. One sign per session; it follows the served data alone. */
export function planSign(s: Status, item: PlanItem): PlanSign | null {
  if (item.status !== "PLANNED" && item.status !== "MOVED") return null;
  const advice = adviceStep(s);
  if (advice === null) return null;
  const step = sessionStep(item.intensity);
  if (step !== null && step > 1 && step > advice) return { kind: "HARDER", step: advice };
  const keys = Object.prototype.hasOwnProperty.call(KIND_TYPE_KEYS, item.kind) ? KIND_TYPE_KEYS[item.kind] : [];
  const row = s.verdict.fits.avoid.find((a) => a.because === "PATTERN" && a.part != null && keys.includes(a.typeKey));
  if (!row?.part) return null;
  return { kind: "BETTER_NOT", part: row.part, severity: s.recovery.spots.find((x) => x.part === row.part)?.severity ?? null };
}

/** The words of a sign ("Zwaarder dan je advies", "Liever niet: je onderrug"). */
export const planSignText = (t: S, sign: PlanSign): string => (sign.kind === "HARDER" ? t.plan.sign.harder : t.plan.sign.betterNot(partPhrase(sign.part)));

/** The sign of a row as the Gepland card draws it: its words and its mark (the stair filled to today's step, the spot's severity, or none). */
export function planSignRow(t: S, s: Status, item: PlanItem): PlanSession["sign"] | undefined {
  const sign = planSign(s, item);
  if (!sign) return undefined;
  return { text: planSignText(t, sign), mark: sign.kind === "HARDER" ? { stair: sign.step } : sign.severity ? { sev: sign.severity } : null };
}

// ------------------------------------------------------------------ S30: "as planned" beside a heavier session

/**
 * An item that is not SKIPPED and is heavier than the call (the step test of S29; DONE counts, so the headline does not turn back after
 * training). A step the client does not know counts as fitting. No OK call = nothing is heavier.
 */
export function heavierThanCall(s: Status, items: readonly Pick<PlanItem, "intensity" | "status">[]): boolean {
  const call = s.verdict.call;
  if (call.status !== "OK" || call.level == null) return false;
  const advice = callStep(call.level);
  return items.some((i) => {
    const step = sessionStep(i.intensity);
    return i.status !== "SKIPPED" && step !== null && step > advice;
  });
}

/** "Planned today" for sentence 2: an item that is not SKIPPED, and none of them heavier than the call (S30). */
export const planFitsAdvice = (s: Status, week: { acceptedToday: readonly (Pick<PlanItem, "intensity" | "status">)[] } | null): boolean =>
  week !== null && week.acceptedToday.some((i) => i.status !== "SKIPPED") && !heavierThanCall(s, week.acceptedToday);

// ------------------------------------------------------------------ S31: the reason line in the hero

export interface HeroReason {
  /** The line without its " ›": plain runs and bold facts only (no metric or severity marks, so no data hue enters the day panel). */
  rich: Rich;
  /** Where the whole line leads (web), or null for plain text. */
  href: string | null;
  /** The plain line, a full stop, then "Opent {page}." (S9a). Without a link just the plain line. */
  spoken: string;
}

/** S31.1 (the states the why card keeps as it is today): no hero line. The first-sync headline is the caller's. */
export function ownReasonCard(s: Status): boolean {
  const { call, lead, disagreement } = s.verdict;
  if (call.status !== "OK" || call.level == null) return true;
  if (call.basis === "CHECKIN") return true;
  if (s.night.status === "PENDING" || s.night.status === "MISSING") return true;
  if (lead.domain === "LEARNING" || disagreement === "FEEL_LOWER") return true;
  if (s.phase === "EVENING") return true;
  return s.phase === "AFTER_SESSION" && s.performing.todaySessions.length > 0;
}

/** The value rows the headline names, when it names values: the first far-off one, else all three (S8c.2). */
function headlineMetrics(s: Status): RecoveryMetric[] {
  if (s.verdict.lead.domain !== "RECOVERY" || s.verdict.lead.state !== "BEHIND" || !behindUnderTraining(s)) return [];
  const far = s.recovery.metrics.find((m) => m.farOff);
  if (far) return [far.metric];
  return s.recovery.metrics.filter((m) => m.off).length === 3 ? s.recovery.metrics.map((m) => m.metric) : [];
}

/** Whether the headline (sentence 1) already names this reason (S31.2's table). */
function headlineNames(s: Status): (r: CallReason) => boolean {
  const { lead } = s.verdict;
  const metrics = headlineMetrics(s);
  return (r) => {
    switch (lead.domain) {
      case "BODY":
        return r.code === "COMPLAINT" && !!lead.part && r.part === lead.part;
      case "RECOVERY":
        if (lead.state === "IN_PROGRESS") return r.code === "HARD_YESTERDAY" && !!lead.session && lead.session.date === addDays(s.date, -1);
        return r.code === "SIGN_WORSE" && r.metric != null && (metrics as string[]).includes(r.metric);
      case "SLEEP_STRESS":
        if (lead.state === "SHORT" || lead.state === "NEARLY_ENOUGH") return r.code === "SIGN_WORSE" && r.metric === "SLEEP_DURATION";
        if (lead.state === "RESTLESS") return r.code === "SIGN_WORSE" && r.metric === "SLEEP_SCORE";
        return false;
      case "PERFORMING":
        return (lead.state === "BUILDING" || lead.state === "MUCH_MORE") && r.code === "LOAD_HIGH";
      case "FEEL":
        return r.code === "ENERGY_LOW";
      default:
        return false;
    }
  };
}

/** A mover without its marks: bold facts and plain runs only. */
const unmarked = (rich: Rich): Rich => rich.filter((p) => typeof p === "string" || "b" in p);

const BECAUSE_KEY = { HRV: "hrv", RESTING_HR: "rhr", BODY_BATTERY_AT_WAKE: "bb" } as const;
const DIRECTION: Record<RecoveryMetric, "lower" | "higher"> = { HRV: "lower", RESTING_HR: "higher", BODY_BATTERY_AT_WAKE: "lower" };
const isJudged = (m: RecoveryMetricRow): boolean => m.range.status === "IN_RANGE" || m.range.status === "BELOW" || m.range.status === "ABOVE";

const withLink = (t: S, rich: Rich, target: { href: string; page: (t: S) => string } | null): HeroReason => {
  const line = plain(rich);
  return { rich, href: target?.href ?? null, spoken: target ? `${line}. ${t.because.opens(target.page(t))}` : line };
};

/** S31.3: no movers served, on NORMAL and GO, from the three values (judged ones, in served order). */
function valuesLine(t: S, s: Status): HeroReason | null {
  const level = s.verdict.call.level;
  if ((level !== "NORMAL" && level !== "GO") || s.recovery.state === null) return null;
  const r = t.reason;
  const judged = s.recovery.metrics.filter(isJudged);
  const off = judged.filter((m) => m.off);
  const named = headlineMetrics(s);
  const herstel = { href: "/herstel", page: (x: S) => x.domainSpoken.RECOVERY };
  let rich: Rich;
  if (named.length > 0) {
    const left = off.filter((m) => !named.includes(m.metric));
    if (left.length === 0) return null;
    rich = [r.alsoValue, ...left.flatMap((m, i) => [...(i > 0 ? [r.and] : []), { b: t.because[BECAUSE_KEY[m.metric]] }])];
  } else if (off.length === 0) {
    if (judged.length < 2) return null;
    rich = [{ b: t.rec.metricLead[judged[0].metric] }, r.and, { b: t.rec.metricInline[judged[1].metric] }, r.inOrder];
  } else if (off.length === 1 && judged.length === 2) {
    // S31.3 (lead, 2026-12-16): "de rest" would speak for a value nobody measured, so the other judged value is named
    const other = judged.find((m) => !m.off) as RecoveryMetricRow;
    rich = [{ b: t.rec.metricLead[off[0].metric] }, r[DIRECTION[off[0].metric]], r.comma, { b: t.rec.metricInline[other.metric] }, r.inOrderOne];
  } else if (off.length === 1) {
    rich = [{ b: t.rec.metricLead[off[0].metric] }, r[DIRECTION[off[0].metric]], r.restOk];
  } else if (off.length === 2) {
    rich = [{ b: t.rec.metricLead[off[0].metric] }, r[DIRECTION[off[0].metric]], r.comma, { b: t.rec.metricInline[off[1].metric] }, r[DIRECTION[off[1].metric]]];
  } else return null;
  return withLink(t, rich, herstel);
}

/**
 * S31: the one reason line under sentence 2 of the hero, or null. With movers (served `because`, at most two, without the ones the
 * headline names) "Door / Ook door / Niet voluit door ..."; without any mover the values line. The whole line is one link to the
 * page of the first mover it shows.
 */
export function heroReason(t: S, s: Status): HeroReason | null {
  if (ownReasonCard(s)) return null;
  const named = headlineNames(s);
  const candidates = s.verdict.because.map((reason) => ({ reason, rich: mover(t, reason, s.date) })).filter((m): m is { reason: CallReason; rich: Rich } => m.rich !== null);
  if (candidates.length === 0) return valuesLine(t, s);
  const shown = candidates.filter((m) => !named(m.reason)).slice(0, 2);
  if (shown.length === 0) return null;
  const r = t.reason;
  const opening = shown.length < candidates.length ? r.also : s.verdict.call.level === "NORMAL" ? r.notAll : r.because;
  const rich: Rich = [opening, ...unmarked(shown[0].rich), ...(shown[1] ? [r.and, ...unmarked(shown[1].rich)] : [])];
  return withLink(t, rich, moverTarget(shown[0].reason) ?? null);
}

export interface CardBecause {
  /** NONE = the slot is empty; MOVERS = the movers line ("Vooral door ..."); OWN = the state sentence the card keeps today. */
  kind: "NONE" | "MOVERS" | "OWN";
  rich: Rich;
}

/** S31.5: what the because slot of the why card holds. With a hero line it is empty (one place per page). */
export function cardBecause(t: S, s: Status, hero: HeroReason | null): CardBecause {
  if (hero) return { kind: "NONE", rich: [] };
  const rich = becauseLine(t, s);
  if (rich.length === 0) return { kind: "NONE", rich };
  return { kind: ownReasonCard(s) ? "OWN" : "MOVERS", rich };
}

// ------------------------------------------------------------------ S32: the 7-day clause on a Herstel card

/** ", maar hoger dan de laatste 7 dagen" for a value IN_RANGE whose sign is WORSE; null otherwise. */
export function lastSevenDaysClause(t: S, m: Pick<RecoveryMetricRow, "metric" | "sign" | "range">): string | null {
  if (m.range.status !== "IN_RANGE" || m.sign !== "WORSE") return null;
  return t.rec.sevenDays[DIRECTION[m.metric]];
}
