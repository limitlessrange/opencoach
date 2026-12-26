// Design v3 (docs/design/v3/system.md §9) templates over ADR 0014 codes. Pure: the backend derives every word (lead,
// domain states, disagreement, fits); this file only picks the template and fills in names and numbers. Rich text is a
// list of parts so components can render bold words and marks and tests can read the plain sentence.
import type {
  BodyKind,
  BodySeverity,
  CallLevel,
  CallReason,
  FactorRange,
  Home,
  PlannedKind,
  RecoveryMetric,
  RecoveryMetricRow,
  Spot,
  Status,
  VerloopWeek,
  Weight,
} from "@/lib/api";
import { partLabel, partPhrase } from "@/lib/bodyParts";
import { addDays } from "@/lib/dates";
import { nb } from "@/lib/food";
import { DASH, formatNumber } from "@/lib/format";
import { activeLocale, type Dict } from "@/lib/i18n";
import { openBeforeToday } from "@/lib/spotAsk";
import type { MetricId } from "@/lib/v2";
import { formatTypeKey } from "@/lib/workouts";

type S = Dict["status"];

/** A run of text: plain, bold, a metric mark, a severity mark. */
export type Part = string | { b: string } | { mark: MetricId } | { sev: BodySeverity | null } | { ib: string };
export type Rich = Part[];

/** `ib` = an inline-block part (D76: the Eten row value breaks between its parts, never inside one). */
export const plain = (rich: Rich): string => rich.map((p) => (typeof p === "string" ? p : "b" in p ? p.b : "ib" in p ? p.ib : "")).join("");

const own = <V>(map: Record<string, V>, key: string | null | undefined): V | undefined =>
  key != null && Object.prototype.hasOwnProperty.call(map, key) ? map[key] : undefined;

// ------------------------------------------------------------------ small formatters

/** Minutes as "6 u 12" / "6 h 12" (no-break spaces); null -> DASH. */
export function hm(t: S, minutes: number | null | undefined): string {
  if (minutes == null || !Number.isFinite(minutes)) return DASH;
  const total = Math.round(Math.abs(minutes));
  return t.hm(Math.floor(total / 60), total % 60);
}

/** Minutes as "0:45" (a session's duration, as in the mock). */
export function clock(minutes: number): string {
  const m = Math.max(0, Math.round(minutes));
  return `${Math.floor(m / 60)}:${String(m % 60).padStart(2, "0")}`;
}

/** Local "HH:mm" of an ISO instant in the viewer's zone. */
export function localTime(iso: string | null | undefined): string | null {
  if (!iso) return null;
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return null;
  return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}

/** "2026-11-21" -> "zaterdag" / "Saturday" (the language's own case). */
export function weekdayLong(date: string): string {
  const d = new Date(`${date}T12:00:00Z`);
  if (Number.isNaN(d.getTime())) return date;
  return new Intl.DateTimeFormat(activeLocale(), { weekday: "long", timeZone: "UTC" }).format(d);
}

/** "2026-11-22" -> "Zondag 22 november" / "Sunday 22 November"; with a short month "Zondag 22 nov" / "Sunday 22 Nov". */
export function longDate(date: string, month: "long" | "short" = "long"): string {
  const d = new Date(`${date}T12:00:00Z`);
  if (Number.isNaN(d.getTime())) return date;
  const s = new Intl.DateTimeFormat(activeLocale(), { weekday: "long", day: "numeric", month, timeZone: "UTC" }).format(d);
  return s.charAt(0).toUpperCase() + s.slice(1).replace(/[,.]/g, "");
}

/** "2026-11-16" -> "16 nov". */
export function shortDate(date: string, withMonth = true): string {
  const d = new Date(`${date}T12:00:00Z`);
  if (Number.isNaN(d.getTime())) return date;
  return new Intl.DateTimeFormat(activeLocale(), withMonth ? { day: "numeric", month: "short", timeZone: "UTC" } : { day: "numeric", timeZone: "UTC" })
    .format(d)
    .replace(".", "");
}

/** "ma" / "Mon". */
export function weekdayShort(date: string): string {
  const d = new Date(`${date}T12:00:00Z`);
  return new Intl.DateTimeFormat(activeLocale(), { weekday: "short", timeZone: "UTC" }).format(d).replace(".", "");
}

/** ISO 8601 week number of a calendar date. */
export function isoWeek(date: string): number {
  const d = new Date(`${date}T00:00:00Z`);
  const day = (d.getUTCDay() + 6) % 7;
  d.setUTCDate(d.getUTCDate() - day + 3);
  const firstThursday = new Date(Date.UTC(d.getUTCFullYear(), 0, 4));
  return 1 + Math.round(((d.getTime() - firstThursday.getTime()) / 86400000 - 3 + ((firstThursday.getUTCDay() + 6) % 7)) / 7);
}

/** The sport of a type key, lower-case inside a sentence ("basketbal"), capitalised at the start. */
export const sport = (typeKey: string | null | undefined): string => formatTypeKey(typeKey ?? null).toLowerCase();

const RECOVERY_METRIC_ID: Record<RecoveryMetric, MetricId> = { HRV: "hrv", RESTING_HR: "rhr", BODY_BATTERY_AT_WAKE: "bb" };
export const recoveryMetricId = (m: RecoveryMetric): MetricId => RECOVERY_METRIC_ID[m];

// ------------------------------------------------------------------ words (§9.1)

export const callWord = (t: S, level: CallLevel | null | undefined): string | null => own(t.call, level) ?? null;

/** What the stair shows: its step (0 = outline) and the word beside it. */
export function stair(t: S, s: Status): { step: number; word: string; spoken: string } {
  if (s.night.status === "PENDING") return { step: 0, word: t.adviceFollows, spoken: t.stairNone(t.adviceFollows) };
  const word = callWord(t, s.verdict.call.status === "OK" ? s.verdict.call.level : null);
  const step = s.verdict.step;
  if (word === null || step === null) {
    const w = s.learning.active || s.verdict.lead.domain === "LEARNING" ? t.learningWord : t.adviceFollows;
    return { step: 0, word: w, spoken: t.stairNone(w) };
  }
  return { step, word, spoken: t.stairA11y(word, step) };
}

export type AnswerMode = "word" | "pending" | "missing" | "learning";

export interface DomainWord {
  word: string;
  mode: AnswerMode;
}

function recoveryKey(s: Status): RecoveryMetricRow | undefined {
  const key = s.recovery.keyMetric ?? "HRV";
  return s.recovery.metrics.find((m) => m.metric === key) ?? s.recovery.metrics[0];
}

/** The raw value as the word while learning ("HRV 49 ms"). */
function rawMetric(t: S, row: RecoveryMetricRow | undefined): string {
  if (!row || row.value == null) return DASH;
  const unit = row.metric === "HRV" ? " ms" : row.metric === "RESTING_HR" ? " bpm" : "";
  return `${t.rec.metricLead[row.metric]} ${formatNumber(row.value)}${unit}`;
}

export function performingWord(t: S, s: Status): DomainWord {
  const p = s.performing;
  const w = own(t.performing, p.state);
  if (w) return { word: w, mode: "word" };
  return { word: t.perf.sessions(p.sessions7d), mode: "learning" };
}

export function recoveryWord(t: S, s: Status): DomainWord {
  const r = s.recovery;
  if (firstNight(s, r.availability)) return { word: t.firstNight, mode: "pending" };
  if (r.availability.status === "NOT_IN_YET") return { word: t.notInYet, mode: "pending" };
  if (r.availability.status === "NO_DATA") return { word: t.noNight, mode: "missing" };
  const w = own(t.recovery, r.state);
  if (w) return { word: w, mode: "word" };
  return { word: rawMetric(t, recoveryKey(s)), mode: "learning" };
}

export function sleepWord(t: S, s: Status): DomainWord {
  const sl = s.sleepStress;
  if (firstNight(s, sl.availability)) return { word: t.firstNight, mode: "pending" };
  if (sl.availability.status === "NOT_IN_YET") return { word: t.notInYet, mode: "pending" };
  if (sl.availability.status === "NO_DATA") return { word: t.noNight, mode: "missing" };
  const w = own(t.sleep, sl.state);
  if (w) return { word: w, mode: "word" };
  const mins = sl.night?.sleepMinutes ?? null;
  return { word: mins == null ? DASH : hm(t, mins), mode: "learning" };
}

export const healingWord = (t: S, spot: Pick<Spot, "healingState">): string => own(t.healing, spot.healingState) ?? DASH;
export const kindWord = (t: S, kind: BodyKind | null | undefined): string => own(t.kind, kind) ?? "";

// ------------------------------------------------------------------ verdict (§9.2)

/** The hard session behind "nog bezig met {zaterdag}" / "Begin rustig: {zaterdag} was zwaar". */
function hardDay(s: Status): string | null {
  if (s.verdict.lead.session) return weekdayLong(s.verdict.lead.session.date);
  const hard = s.verdict.call.reasons.find((r) => r.code === "HARD_YESTERDAY");
  return hard ? weekdayLong(addDays(s.date, -1)) : null;
}

const allLight = (s: Status) => s.performing.todaySessions.every((x) => x.intensity === "LIGHT");
const easyLevel = (s: Status) => s.verdict.call.level === "EASY" || s.verdict.call.level === "REST";

/** ADR 0014 S8c.1: a BEHIND recovery lead under a call that allows training (OK, NORMAL or GO). EASY and REST keep their own sentence. */
export function behindUnderTraining(s: Status): boolean {
  const { lead, call } = s.verdict;
  return lead.domain === "RECOVERY" && lead.state === "BEHIND" && call.status === "OK" && (call.level === "NORMAL" || call.level === "GO");
}

/** The BODY lead sentence ("Je rechterkuit stijf, dag 4, op schema."); `lead.none` without a part. */
export function bodyLead(t: S, s: Status, home?: Pick<Home, "body"> | null): string {
  const lead = s.verdict.lead;
  const spot = s.recovery.spots.find((x) => x.part === lead.part);
  const kind = spot?.kind ?? home?.body.open.find((o) => o.part === lead.part)?.kind ?? null;
  if (!lead.part) return t.lead.none;
  // E38 (O3 fix B6): the verb forms ("doet pijn", "heeft spierpijn", "is stijf") on every basis, as the app
  return t.lead.body(t.lead.bodyIs(partPhrase(lead.part), kind), spot?.day ?? 1, own(t.healing, lead.state) ?? (spot ? healingWord(t, spot) : ""));
}

/** The FEEL lead sentence ("Je voelt je matig."); needs no numbers. */
export function feelLead(t: S, s: Status): string {
  const e = s.verdict.checkin.energy;
  return e != null && e >= 1 && e <= 5 ? t.lead.feel(t.energyFeel[e - 1]) : t.lead.none;
}

/**
 * ADR 0048 R36 (#276): nothing was ever fetched and no night is in. Then no sentence may say that the sleep is still on the
 * watch, comes from it or was not sent: it comes with the first fetch.
 */
export const nothingFetched = (s: Pick<Status, "lastSyncedAt" | "night">): boolean => s.lastSyncedAt === null && s.night.status !== "IN";

/**
 * R36: the hero says that the first advice is coming. Not when the server has a call already (a complaint, a low energy or one sign is enough
 * for it once the night is no longer awaited): then the advice stands there (ADR 0033 E61).
 */
export const awaitsFirstFetch = (s: Status): boolean => nothingFetched(s) && (s.night.status === "PENDING" || s.verdict.call.status !== "OK");

/** The two empty states of a night (not in yet, or not in at all) while nothing was ever fetched: "Nog niet binnen" (R36). */
export const firstNight = (s: Status, a: { status: string }): boolean => nothingFetched(s) && (a.status === "NOT_IN_YET" || a.status === "NO_DATA");

/** Sentence 1 (`verdict`, the body + time anchor) from the served lead; "" when the call sentence stands alone. */
export function sentence1(t: S, s: Status, home?: Pick<Home, "body"> | null): string {
  if (awaitsFirstFetch(s)) return t.lead.firstFetch;
  const lead = s.verdict.lead;
  if (s.phase === "EVENING" && s.night.status === "IN") {
    if (easyLevel(s) && allLight(s)) return t.lead.heldLight;
    if (s.performing.todaySessions.length > 0) return t.lead.trainedToday;
  }
  // A domain lead without a state (the backend's stub output for T3: RECOVERY + SIGN_WORSE while that domain is still
  // LEARNING) has no word to reuse: say what we know (learning) or let the verb sentence stand alone. Never "within
  // your normal" next to a reason that limits the call.
  if ((lead.domain === "RECOVERY" || lead.domain === "SLEEP_STRESS" || lead.domain === "PERFORMING") && lead.state === null) {
    const availability = lead.domain === "RECOVERY" ? s.recovery.availability : lead.domain === "SLEEP_STRESS" ? s.sleepStress.availability : s.performing.availability;
    return availability.status === "LEARNING" || s.learning.active ? t.lead.learning : "";
  }
  switch (lead.domain) {
    case "NIGHT_PENDING":
      return t.lead.nightPending;
    case "LEARNING":
      return t.lead.learning;
    case "RECOVERY":
      if (lead.state === "IN_PROGRESS") {
        const day = lead.session ? weekdayLong(lead.session.date) : null;
        return day ? t.lead.recoveryFrom(day) : t.lead.recovering;
      }
      if (lead.state === "BEHIND") {
        if (!behindUnderTraining(s)) return t.lead.behind;
        // S8c.2: the first far-off metric in the served order, else all three; a served BEHIND with neither keeps `behind`.
        const far = s.recovery.metrics.find((m) => m.farOff);
        if (far) return t.lead.behindFar[far.metric];
        return s.recovery.metrics.filter((m) => m.off).length === 3 ? t.lead.behindAll : t.lead.behind;
      }
      if (lead.state === "RECOVERED") return t.lead.recovered;
      return t.lead.none;
    case "SLEEP_STRESS":
      if (lead.state === "SHORT") return t.lead.short;
      if (lead.state === "RESTLESS") return t.lead.restless;
      if (lead.state === "NEARLY_ENOUGH") return t.lead.nearlyEnough;
      if (lead.state === "BUSY") return t.lead.busy;
      return t.lead.none;
    case "PERFORMING":
      if (lead.state === "MUCH_MORE") return t.lead.muchMore;
      if (lead.state === "BUILDING") return t.lead.building;
      return t.lead.none;
    case "BODY":
      return bodyLead(t, s, home);
    case "FEEL":
      return feelLead(t, s);
    case "NONE":
    default:
      return s.verdict.call.level === "REST" ? "" : t.lead.none;
  }
}

/** Sentence 2 (`verdict-act`, the verb). */
export function sentence2(t: S, s: Status, hasPlan = true): string {
  if (awaitsFirstFetch(s)) return t.act.firstFetch;
  const level = s.verdict.call.status === "OK" ? s.verdict.call.level : null;
  if (s.night.status === "PENDING") {
    const day = hardDay(s);
    return day ? t.act.startEasy(day) : t.act.feelGood;
  }
  if (s.phase === "EVENING" && s.night.status === "IN") {
    const bed = s.sleepStress.bedtimeAround;
    return bed ? t.act.bedtime(bed) : t.act.sleepWell;
  }
  if (level === null || s.verdict.lead.domain === "LEARNING") return t.act.feelGood;
  if (s.phase === "AFTER_SESSION" && s.performing.todaySessions.length > 0 && easyLevel(s)) {
    return allLight(s) ? t.act.movedLight : t.act.enough;
  }
  // S8c.3: under a BEHIND lead the advice carries the caution; it replaces only GO / NORMAL / normalNoPlan (A19: "as planned" only with a plan)
  if (behindUnderTraining(s)) return hasPlan ? t.act.behindPlanned : t.act.behindNoPlan;
  // ADR 0025 A19: "as planned" only when today has a planned session
  if (level === "NORMAL" && !hasPlan) return t.act.normalNoPlan;
  return t.act[level];
}

/** One "because" mover from a verbatim ADR 0009 reason; null for a reason the because line does not name. */
export function mover(t: S, r: CallReason, today: string): Rich | null {
  switch (r.code) {
    case "SIGN_WORSE":
      switch (r.metric) {
        case "HRV":
          return [{ mark: "hrv" }, { b: t.because.hrv }];
        case "RESTING_HR":
          return [{ mark: "rhr" }, { b: t.because.rhr }];
        case "BODY_BATTERY_AT_WAKE":
          return [{ mark: "bb" }, { b: t.because.bb }];
        case "SLEEP_DURATION":
          return [{ mark: "sleep" }, { b: t.because.sleepShort }];
        case "SLEEP_SCORE":
          return [{ mark: "sleep" }, { b: t.because.sleepScore }];
        default:
          return null;
      }
    case "HARD_YESTERDAY":
      return [{ mark: "load" }, { b: t.because.hard(sport(r.typeKey)) }, ` ${weekdayLong(addDays(today, -1))}`];
    case "COMPLAINT":
      return r.part ? [{ sev: r.severity ?? null }, { b: t.because.body(partPhrase(r.part), kindWord(t, r.kind)) }] : null;
    case "LOAD_HIGH":
      return [{ mark: "load" }, { b: t.because.load }];
    case "ENERGY_LOW":
      return [{ b: t.because.energy }];
    case "WEEK_CAREFUL":
      // D30: the mover names the window, not the signals (the page does that); WEEK_FITTER SUPPORTS, so never a mover.
      return [{ mark: "load" }, { b: r.early ? t.week.because.WEEK_CAREFUL_early : t.week.because.WEEK_CAREFUL }];
    default:
      return null;
  }
}

/** The line under the verdict: movers, or the state's own sentence (pending, missing, learning, evening, feel lower). */
export function becauseLine(t: S, s: Status): Rich {
  if (awaitsFirstFetch(s)) return []; // R36: the headline has said it
  if (s.night.status === "PENDING") {
    const at = s.night.expectedAround;
    if (!at) return [t.because.pendingNoTime];
    const [pre] = t.because.pendingBasis("\u0000").split("\u0000");
    return [pre, { b: at }, "."];
  }
  if (s.night.status === "MISSING" && !nothingFetched(s)) return [t.because.missing];
  if (s.verdict.lead.domain === "LEARNING") return [t.because.learning];
  if (s.verdict.disagreement === "FEEL_LOWER") return [t.because.feelLower];
  if (s.phase === "EVENING") {
    const bb = s.sleepStress.bodyBattery?.latest;
    if (bb != null) return [{ mark: "bb" }, { b: t.because.eveningBold(formatNumber(bb)) }, bb < 40 ? t.because.eveningTailLow : t.because.eveningTail];
  }
  if (afterSessionSentence(s)) return [t.because.today, ...todaySessionsRich(t, s), "."];
  return moversLine(t, s);
}

/** R33 (#76): after a session the because line says the session, unless WEEK_CAREFUL is among the served movers: then it names the movers. */
function afterSessionSentence(s: Status): boolean {
  return s.phase === "AFTER_SESSION" && s.performing.todaySessions.length > 0 && !s.verdict.because.some((r) => r.code === "WEEK_CAREFUL");
}

/** The because line of the served movers alone (no night, learning or evening sentence): also the whole line of a CHECKIN call. */
export function moversLine(t: S, s: Status): Rich {
  const movers = s.verdict.because.map((r) => mover(t, r, s.date)).filter((m): m is Rich => m !== null).slice(0, 2);
  if (movers.length === 0) return [];
  return [t.because.lead, ...movers[0], ...(movers[1] ? [t.because.and, ...movers[1]] : []), t.because.end];
}

/** The because slot holds one of the state sentences (night pending, missing, learning, FEEL_LOWER, evening, after-session): never a link (S9a). Mirrors the order in `becauseLine`. */
function becauseIsState(s: Status): boolean {
  if (awaitsFirstFetch(s) || s.night.status === "PENDING" || (s.night.status === "MISSING" && !nothingFetched(s))) return true;
  if (s.verdict.lead.domain === "LEARNING" || s.verdict.disagreement === "FEEL_LOWER") return true;
  if (s.phase === "EVENING" && s.sleepStress.bodyBattery?.latest != null) return true;
  return afterSessionSentence(s);
}

export type BecauseTarget = { href: string; page: (t: S) => string } | null;

/** The page of ONE mover; `undefined` = the reason is no mover (the line skips it), `null` = a mover without a page (ENERGY_LOW). */
export function moverTarget(r: CallReason): BecauseTarget | undefined {
  const recovery = (anchor: string): BecauseTarget => ({ href: `/herstel#herstel-${anchor}`, page: (t) => t.domainSpoken.RECOVERY });
  const presteren: BecauseTarget = { href: "/presteren", page: (t) => t.domainSpoken.PERFORMING };
  switch (r.code) {
    case "SIGN_WORSE":
      switch (r.metric) {
        case "HRV":
          return recovery("hrv");
        case "RESTING_HR":
          return recovery("rhr");
        case "BODY_BATTERY_AT_WAKE":
          return recovery("bb");
        case "SLEEP_DURATION":
        case "SLEEP_SCORE":
          return { href: "/slaap", page: (t) => t.domainSpoken.SLEEP_STRESS };
        default:
          return undefined;
      }
    case "HARD_YESTERDAY":
    case "LOAD_HIGH":
    case "WEEK_CAREFUL":
      return presteren;
    case "COMPLAINT": {
      const part = r.part;
      return part ? { href: `/body/${encodeURIComponent(part)}`, page: () => partLabel(part) } : undefined;
    }
    case "ENERGY_LOW":
      return null;
    default:
      return undefined;
  }
}

/** ADR 0014 S9a: the target decided by the FIRST mover of `verdict.because`; null for ENERGY_LOW, no mover or a state sentence. */
function becauseTarget(s: Status, checkin = false): BecauseTarget {
  if (!checkin && becauseIsState(s)) return null;
  for (const r of s.verdict.because) {
    const target = moverTarget(r);
    if (target !== undefined) return target;
  }
  return null;
}

/** Where the because line leads (web href), or null when it is plain text. `checkin`: a CHECKIN call has no night or learning state sentence. */
export const becauseHref = (s: Status, checkin = false): string | null => becauseTarget(s, checkin)?.href ?? null;

/** The spoken form of a CHECKIN call's because line (`becauseSpoken` for the movers alone). */
export function moversSpoken(t: S, s: Status): string {
  const line = plain(moversLine(t, s));
  const target = becauseTarget(s, true);
  return target ? `${line} ${t.because.opens(target.page(t))}` : line;
}

/** The because line as ONE spoken link: the plain line, then "Opent {page title}." (S9a). Without a link just the plain line. */
export function becauseSpoken(t: S, s: Status): string {
  const line = plain(becauseLine(t, s));
  const target = becauseTarget(s);
  return target ? `${line} ${t.because.opens(target.page(t))}` : line;
}

/** D84 / S16c: at most this many sport lines per Verloop week, then "+{n} andere". */
export const MAX_SPORT_LINES = 3;

/**
 * The sport lines of a Verloop week ("Hardlopen 3 keer · 21,4 km · belasting 312", then "+1 andere"), in the served order.
 * km one decimal, load whole; a part the server did not report is left out. An absent `sports` is no line.
 */
export function sportLines(t: S, week: Pick<VerloopWeek, "sports">): string[] {
  const sports = week.sports ?? [];
  const lines = sports
    .slice(0, MAX_SPORT_LINES)
    .map((x) => t.verloop.sport(formatTypeKey(x.typeKey), x.sessions, x.distanceMeters == null ? null : formatNumber(x.distanceMeters / 1000, 1), x.load == null ? null : formatNumber(x.load)));
  if (sports.length > MAX_SPORT_LINES) lines.push(t.verloop.moreSports(sports.length - MAX_SPORT_LINES));
  return lines;
}

/** "▮ yoga 0:45, licht" for today's sessions (the after-session / evening line). */
export function todaySessionsRich(t: S, s: Status): Rich {
  const out: Rich = [];
  s.performing.todaySessions.forEach((x, i) => {
    if (i > 0) out.push(", ");
    out.push({ mark: "load" }, { b: `${sport(x.typeKey)} ${clock(x.durationMinutes)}` });
    const word = t.intensity[x.intensity];
    if (word) out.push(`, ${word}`);
  });
  return out;
}

export interface Note {
  lead?: string;
  text: string;
}

/** The Note under the verdict (2 pt ink rule): disagreement (feeling higher) or the rest-day note. */
export function verdictNote(t: S, s: Status): Note | null {
  if (s.verdict.disagreement === "FEEL_HIGHER" && s.verdict.checkin.energy != null) {
    const word = t.energyFeel[Math.min(5, Math.max(1, s.verdict.checkin.energy)) - 1];
    return { lead: t.notes.feelHigher(word), text: t.notes.feelHigherTail };
  }
  if (s.verdict.call.level === "REST" && s.night.status === "IN" && s.phase !== "EVENING") return { text: t.notes.rest };
  return null;
}

export interface FitRow {
  term: string;
  rich: Rich;
  /** v4 D40: a navigating row (Gepland -> Week), the chevron in the fixed column. */
  href?: string;
  /** ADR 0022 D54 (Eten row): the value is still loading (a static band block), or could not be read (an em dash, `spoken` for assistive tech). */
  pending?: "loading" | { unavailable: string };
  /** D76: the spoken form when it differs from the visible text (parts joined with ", " instead of " · "). */
  spoken?: string;
  /** D94: a muted caption after the value (the flow preview's example row says `fn.example`). */
  caption?: string;
  /** v5 §5: a domain row (Eten, Gewicht) is drawn as its tinted tile with the domain's shape; none for the plain rows. */
  domain?: "food" | "weight";
  /**
   * V5-2 (the app's tile): the small chart under a domain tile's lines. Eten = the kcal meter (`fill`/`tick` as `meter()` in
   * lib/food.ts: scale 0..max(target, eaten)); Gewicht = the weight sparkline over the data the tile already read.
   */
  chart?: { kind: "meter"; fill: number; tick: number } | { kind: "weight"; weight: Weight };
  /**
   * V5-2 (the app's Gepland row), ADR 0014 S29: ONE row per planned session of today, each its own link: sport badge + "start title"
   * over stair, intensity word and the rest of the line, then (Vandaag only) the sign.
   */
  workouts?: PlanSession[];
}

/** One planned session of today as a row of the Gepland card. */
export interface PlanSession {
  kind: PlannedKind;
  start: string;
  title: string;
  step: number;
  word: string;
  rest: string;
  href: string;
  /** S29: the sign, the last part of the row's one spoken label. `mark`: the stair filled to today's step, a severity mark, or none. */
  sign?: { text: string; mark: { stair: number } | { sev: BodySeverity } | null };
}

/** Past / Liever niet (§9.2 Fits); evening: Slaap / Morgen; pending: Al bekend. */
export function fitRows(t: S, s: Status): FitRow[] {
  // ADR 0033 section 5.2: a CHECKIN call has no night to wait for and no evening sleep need ("Al bekend" would speak of a night)
  const checkin = s.verdict.call.basis === "CHECKIN";
  if (!checkin && s.night.status === "PENDING") {
    const known: Rich = [];
    const hard = s.verdict.call.reasons.find((r) => r.code === "HARD_YESTERDAY");
    if (hard) known.push({ mark: "load" }, ` ${t.because.hard(sport(hard.typeKey))} ${weekdayLong(addDays(s.date, -1))}`);
    const spot = s.recovery.spots[0];
    if (spot) {
      if (known.length) known.push(nb(" · "));
      known.push({ sev: spot.severity }, ` ${partPhrase(spot.part)}${t.spot.line(spot.day).replace(/ · $/, "").replace(/^ · /, " ")}`);
    }
    return known.length ? [{ term: t.fits.known, rich: known }] : [];
  }
  if (!checkin && s.phase === "EVENING" && s.night.status === "IN") {
    const rows: FitRow[] = [];
    if (s.sleepStress.needTonightMinutes != null) {
      const [pre, post] = t.fits.tonightNeed("\u0000").split("\u0000");
      rows.push({ term: t.fits.tonight, rich: [pre, { b: hm(t, s.sleepStress.needTonightMinutes) }, post] });
    }
    rows.push({ term: t.fits.tomorrow, rich: [s.night.expectedAround ? t.fits.tomorrowAt(s.night.expectedAround) : t.fits.tomorrowNoTime] });
    return rows;
  }
  const rows: FitRow[] = [];
  const { ok, avoid } = s.verdict.fits;
  if (ok.length > 0) {
    const names = ok.map((f) => sport(f.typeKey));
    if (names.length < 2 && !ok.some((f) => f.typeKey === "walking")) names.push(t.fits.walk);
    rows.push({ term: t.fits.ok, rich: [t.cap(t.list(names))] });
  }
  const patternParts = () =>
    avoid.filter((a) => a.because === "PATTERN" && a.part).map((a) => t.fits.pattern(sport(a.typeKey), partPhrase(a.part ?? ""), kindWord(t, a.kind)));
  if (s.verdict.call.level === "REST") {
    // E36 (O3 fix 2 W7): under a CHECKIN call the spot's PATTERN rows stay next to the rest line, first, as the app does;
    // a Garmin call keeps its one rest line
    const parts = checkin ? [...patternParts(), t.fits.restAvoid] : [t.fits.restAvoid];
    rows.push({ term: t.fits.avoid, rich: [t.cap(parts.join("; "))] });
  } else if (avoid.length > 0) {
    const level = avoid.filter((a) => a.because === "LEVEL");
    const parts: string[] = patternParts();
    if (level.length) parts.push(t.fits.level(t.list(level.map((a) => sport(a.typeKey)))));
    rows.push({ term: t.fits.avoid, rich: [t.cap(parts.join("; "))] });
  }
  return rows;
}

// ------------------------------------------------------------------ answers (§9.3)

const RANGE_PLACE = (t: S, range: FactorRange | null | undefined): string | null =>
  range && (range.status === "BELOW" || range.status === "ABOVE" || range.status === "IN_RANGE") ? t.rec.place[range.status] : null;

function metricValue(row: RecoveryMetricRow): string {
  const unit = row.metric === "HRV" ? " ms" : "";
  return `${formatNumber(row.value)}${unit}`;
}

export function performingLine(t: S, s: Status, jargon: boolean, vo2Tail = true): Rich {
  const p = s.performing;
  if (p.state === "NO_TRAINING") return [t.perf.noWorkouts];
  if ((s.phase === "AFTER_SESSION" || s.phase === "EVENING") && p.todaySessions.length > 0) {
    const tail = p.state && p.state !== "HOLDING" ? t.perf[p.state].replace(/^, /, " ").replace(/^ /, "") : null;
    return [t.perf.today, ...todaySessionsRich(t, s), ".", t.perf.weekCount(p.sessions7d).replace(/\.$/, tail ? `, ${tail}` : ".")];
  }
  const sessions: Rich = [{ b: t.perf.sessions(p.sessions7d) }];
  if (p.state === null) {
    const days = p.availability.have != null && p.availability.need != null ? Math.max(0, p.availability.need - p.availability.have) : null;
    // The word is already "2 trainingen" (the raw value): the line names the sports instead (mock `today-new`).
    const sports = [...new Set(p.days.slice(-7).flatMap((d) => d.typeKeys))].map(sport);
    const out: Rich = sports.length > 0 ? [`${t.cap(t.list(sports))}.`] : [...sessions, t.perf.plain];
    if (days !== null) {
      out.push(" ", { b: t.perf.loadWord });
      if (jargon) out.push(` ${t.perf.loadJargon}`);
      out.push(t.perf.learning(days));
    }
    return out;
  }
  const out: Rich = [...sessions, t.perf[p.state]];
  // D27: Today drops the VO2 tail (the week sentence below says it better); the Presteren page keeps it.
  const dir = p.fitness.vo2max?.direction;
  if (dir && vo2Tail) out.push(t.perf.vo2[dir]);
  return out;
}

export function recoveryLine(t: S, s: Status, jargon: boolean): Rich {
  const r = s.recovery;
  if (firstNight(s, r.availability)) return [t.rec.firstFetch];
  if (r.availability.status === "NOT_IN_YET") return [t.rec.pending];
  if (r.availability.status === "NO_DATA") return [t.because.missing];
  const key = recoveryKey(s);
  if (!key) return [DASH];
  if (r.state === null) {
    const n = r.availability.have != null && r.availability.need != null ? Math.max(0, r.availability.need - r.availability.have) : null;
    const out: Rich = [];
    if (jargon && key.metric === "HRV") out.push(`${t.cap(t.rec.hrvJargon.replace(/[()]/g, ""))}. `);
    if (n !== null) {
      const [a, b, c] = t.rec.learning(n);
      out.push(a, { b }, c);
    }
    return out;
  }
  const off = r.metrics.filter((m) => m.off);
  if (r.state === "BEHIND" && off.length === 3) {
    const [a, b, c] = off;
    return [{ b: `${t.rec.metricInline[a.metric]} ${metricValue(a)}` }, `, ${t.rec.metricInline[b.metric]} ${metricValue(b)}${t.because.and}${t.rec.metricInline[c.metric]} ${metricValue(c)}`, t.rec.allThree];
  }
  const out: Rich = [{ b: `${t.rec.metricLead[key.metric]} ${metricValue(key)}` }];
  if (jargon && key.metric === "HRV") out.push(` ${t.rec.hrvJargon}`);
  if (jargon && key.metric === "BODY_BATTERY_AT_WAKE") out.push(` ${t.rec.bbJargon}`);
  const place = RANGE_PLACE(t, key.range);
  out.push(place ? `: ${place}.` : ".");
  return out;
}

export function sleepLine(t: S, s: Status): Rich {
  const sl = s.sleepStress;
  if (s.phase === "EVENING" && s.night.status === "IN") {
    const bb = sl.bodyBattery;
    const from = bb && bb.today.length > 0 ? formatNumber(bb.today[0].level) : null;
    const to = bb ? formatNumber(bb.latest) : null;
    const stress = sl.stress ? t.stressLevel[sl.stress.level] : null;
    const text = t.sl.evening(stress, from, to, sl.bedtimeAround);
    return text ? [text] : [DASH];
  }
  if (firstNight(s, sl.availability)) return [t.sl.firstFetch];
  if (sl.availability.status === "NOT_IN_YET") return [t.sl.pending];
  if (sl.availability.status === "NO_DATA") return [t.sl.missing];
  const night = sl.night;
  const out: Rich = [];
  if (night && night.sleepMinutes != null) {
    out.push({ b: hm(t, night.sleepMinutes) });
    if (night.needMinutes != null) {
      const diff = night.needMinutes - night.sleepMinutes;
      out.push(diff > 0 ? t.sl.shorter(hm(t, diff)) : t.sl.enough(hm(t, night.needMinutes)));
    } else out.push(t.sl.noNeed);
    if (sl.state === "RESTLESS" && night.score != null) out.push(t.sl.score(formatNumber(night.score)));
  }
  if (sl.stress) out.push(t.sl.stress(t.stressLevel[sl.stress.level]));
  return out.length ? out : [DASH];
}

/** The wide-only extra lines (§3.1: Presteren sessions + rest days; Slaap 7-night debt + need tonight). */
export function performingWide(t: S, s: Status): Rich | null {
  const last7 = s.performing.days.slice(-7);
  if (last7.length === 0 || s.performing.state === "NO_TRAINING") return null;
  const rest = last7.filter((d) => d.sessions === 0).length;
  const [a, b, c] = t.perf.wide(t.perf.sessions(s.performing.sessions7d), rest);
  return [a, { b }, c];
}

export function sleepWide(t: S, s: Status): Rich | null {
  if (s.sleepStress.availability.status !== "OK") return null;
  const debt = s.sleepStress.debt7dMinutes;
  const need = s.sleepStress.needTonightMinutes;
  if (debt == null && need == null) return null;
  const debtText = debt != null && debt > 0 ? hm(t, debt) : null;
  const text = t.sl.wide(debtText ? "\u0000" : null, need != null ? hm(t, need) : null);
  if (!debtText) return text ? [text] : null;
  const [pre, post] = text.split("\u0000");
  return [pre, { b: debtText }, post];
}

// ------------------------------------------------------------------ healing line

export const SPOTS_ON_TODAY = 2;

/** The wide sentence of a spot: the latest answer, then the usual duration or "de Ne keer". */
export function spotSentence(t: S, spot: Spot): string {
  const last = spot.trend ? t.spot.last[spot.trend] : "";
  const tail = spot.usual ? t.spot.usual(spot.usual.low, spot.usual.high) : t.spot.nth(spot.earlierEpisodes + 1);
  return `${last}${tail}`.trim();
}

export function spokenSpot(t: S, spot: Spot): string {
  return t.spot.spoken(t.cap(partPhrase(spot.part)), kindWord(t, spot.kind), spot.day, healingWord(t, spot));
}

// ------------------------------------------------------------------ the strip

export interface StripQuestion {
  part: string;
  severity: BodySeverity;
  kind: BodyKind;
}

/** Open follow-ups not answered today, in the status's spot order (the strip's questions). */
export function stripQuestions(s: Status, home: Pick<Home, "body"> | null): StripQuestion[] {
  if (!home) return [];
  const answered = new Set(home.body.today.filter((e) => e.answer !== null).map((e) => e.part));
  const order = new Map(s.recovery.spots.map((x, i) => [x.part, i]));
  // the server's follow-ups are already "open before today" (BodyEpisodes.openBeforeToday); the shared rule is checked here as well, so an
  // older /api/home that still lists a day-1 spot never asks it (BL-295)
  return home.body.followUps
    .filter((f) => !answered.has(f.part) && openBeforeToday(f.since, s.date))
    .sort((a, b) => (order.get(a.part) ?? 99) - (order.get(b.part) ?? 99))
    .map((f) => ({ part: f.part, severity: f.last.severity, kind: f.last.kind }));
}

/** "Meegenomen: je voelt je oké, rechterkuit zelfde." from the served check-in facts. */
export function doneSummary(t: S, s: Status): string {
  const bits: string[] = [];
  const e = s.verdict.checkin.energy;
  if (e != null && e >= 1 && e <= 5) bits.push(t.strip.doneFeel(t.energyFeel[e - 1]));
  for (const a of s.verdict.checkin.spotAnswers) bits.push(t.strip.doneSpot(partPhrase(a.part), t.strip.answers[a.answer]));
  const word = callWord(t, s.verdict.call.level);
  return `${t.list(bits)}.${word ? t.strip.doneAdvice(word) : ""}`;
}

// ------------------------------------------------------------------ spoken sentence (§11)

export function spokenVerdict(t: S, s: Status, home?: Pick<Home, "body"> | null, hasPlan = true): string {
  const st = stair(t, s);
  return t.spoken(st.word, st.step > 0 ? st.step : null, sentence1(t, s, home), sentence2(t, s, hasPlan), performingWord(t, s).word, recoveryWord(t, s).word, sleepWord(t, s).word);
}

/** "Gereedheid 66" (null when there is no score). */
export const readinessScore = (s: Status): number | null => (s.verdict.readiness.status === "OK" ? s.verdict.readiness.score : null);
