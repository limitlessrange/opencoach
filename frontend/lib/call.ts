import type { CallLevel, CallReason, TodaysCall } from "@/lib/api";
import { T } from "@/lib/i18n";
import { formatDayShort, formatHoursMinutes, formatNumber, formatWeekdayShort } from "@/lib/format";
import { partPhrase } from "@/lib/bodyParts";
import { signalPhrase } from "@/lib/week";
import { formatTypeKey, formatZoneTime } from "@/lib/workouts";

// The call's wording (ADR 0009 sections 5.4 and 5.5): pure helpers. The page renders them with components/ui/Call.

/** ADR 0009 section 5.5 one-line templates, in the active language. Getters, so the text follows a language switch. */
export const CALL_LINE: Record<CallLevel, string> = {
  get GO() {
    return T().day.call.line.GO;
  },
  get NORMAL() {
    return T().day.call.line.NORMAL;
  },
  get EASY() {
    return T().day.call.line.EASY;
  },
  get REST() {
    return T().day.call.line.REST;
  },
};

/** The call as one line: the template of its level, or the "not enough data" line. */
export function callLine(call: Pick<TodaysCall, "status" | "level">): string {
  return call.status === "OK" && call.level !== null ? CALL_LINE[call.level] : T().day.call.line.insufficient;
}

/** A few words for a compact place (a header, a tab): "Easy day". */
export function callShort(call: Pick<TodaysCall, "status" | "level">): string {
  const short = T().day.call.short;
  return call.status === "OK" && call.level !== null ? short[call.level] : short.none;
}

/** A reason as the bold fact and the quieter rest; `lead + rest` is the whole sentence (no full stop). */
export interface ReasonLine {
  lead: string;
  rest: string;
}

export interface ReasonContext {
  /** The call's level: the readiness reason reads differently under an easy day. */
  level: CallLevel | null;
  /** The page's date (YYYY-MM-DD): lets a complaint say "today" and a date instead of a weekday after a week. */
  today?: string | null;
}

const dayDiff = (a: string, b: string) => Math.round((Date.UTC(+a.slice(0, 4), +a.slice(5, 7) - 1, +a.slice(8, 10)) - Date.UTC(+b.slice(0, 4), +b.slice(5, 7) - 1, +b.slice(8, 10))) / 86_400_000);

function sinceText(since: string, today: string | null | undefined): string {
  if (today && /^\d{4}-\d{2}-\d{2}$/.test(today) && /^\d{4}-\d{2}-\d{2}$/.test(since) && dayDiff(today, since) > 6) return formatDayShort(since);
  return formatWeekdayShort(since);
}

function signLine(r: CallReason): ReasonLine {
  const c = T().day.call;
  const { value, usual, delta } = r;
  const known = value != null && usual != null && delta != null;
  const size = (unit: string) => (delta == null ? null : `${formatNumber(Math.abs(delta))}${unit}`);
  const below = (delta ?? 0) < 0;
  const against = known ? c.against(formatNumber(value), formatNumber(usual)) : "";
  switch (r.metric) {
    case "SLEEP_DURATION":
      return {
        lead: c.sleepDuration(delta != null ? formatZoneTime(Math.abs(delta)) : null, below),
        rest: known ? c.sleepAgainst(formatHoursMinutes(value), formatHoursMinutes(usual)) : "",
      };
    case "HRV":
      return { lead: c.hrv(size(" ms"), below), rest: against };
    case "RESTING_HR":
      return { lead: c.restingHr(size(" bpm"), below), rest: against };
    case "SLEEP_SCORE":
      return { lead: c.sleepScore(size(""), below), rest: against };
    case "BODY_BATTERY_AT_WAKE":
      return { lead: c.bodyBatteryAtWake(size(""), below), rest: against };
    default:
      return { lead: c.recoverySign, rest: "" };
  }
}

function complaintLine(r: CallReason, today: string | null | undefined): ReasonLine {
  const c = T().day.call;
  const part = r.part ? partPhrase(r.part) : c.part;
  const severity = r.severity === "BAD" ? "BAD" : r.severity === "MILD" ? "MILD" : "OTHER";
  const isToday = r.since != null && today != null && r.since === today;
  const kind = r.kind === "PAIN" ? "PAIN" : r.kind === "STIFF" ? "STIFF" : "SORE";
  const state = c.complaintState(kind, severity, !isToday);
  const when = r.since ? ` (${c.since(isToday ? c.sinceToday : sinceText(r.since, today))})` : "";
  return { lead: c.complaintLead(part, state, r.trend === "WORSE"), rest: when };
}

function hardLine(r: CallReason): ReasonLine {
  const c = T().day.call;
  const what = r.typeKey ? formatTypeKey(r.typeKey).toLowerCase() : c.session;
  const parts: string[] = [];
  if (r.aerobicTrainingEffect != null && r.aerobicTrainingEffect >= 4.0) parts.push(c.aerobic(formatNumber(r.aerobicTrainingEffect, 1)));
  if (r.anaerobicTrainingEffect != null && r.anaerobicTrainingEffect >= 3.0) parts.push(c.anaerobic(formatNumber(r.anaerobicTrainingEffect, 1)));
  return { lead: c.hardLead(what), rest: parts.length ? ` (${parts.join(", ")})` : "" };
}

/** ADR 0020 section 7: "Pas deze week op jezelf (hogere rusthartslag en veel belasting)"; lead + (signals), no full stop. */
function weekLine(r: CallReason, kind: "careful" | "fitter"): ReasonLine {
  const w = T().status.week;
  const phrase = signalPhrase(w, kind, r.signals ?? []);
  const lead = kind === "fitter" ? w.reason.WEEK_FITTER : r.early ? w.reason.WEEK_CAREFUL_early : w.reason.WEEK_CAREFUL;
  return { lead, rest: phrase ? w.reason.signals(phrase) : "" };
}

/** ADR 0009 section 5.5 wording for one reason code. Says "readiness", never "Garmin readiness". */
export function reasonLine(r: CallReason, ctx: ReasonContext): ReasonLine {
  const c = T().day.call;
  switch (r.code) {
    case "SIGN_WORSE":
      return signLine(r);
    case "COMPLAINT":
      return complaintLine(r, ctx.today);
    case "LOAD_HIGH":
      return {
        lead: c.loadHigh,
        rest: r.ratio != null ? c.loadHighRest(formatNumber(r.ratio, 2), formatNumber(1.3, 1)) : "",
      };
    case "ENERGY_LOW":
      return { lead: c.energyLow, rest: r.energy != null ? c.energyLowRest(formatNumber(r.energy)) : "" };
    case "HARD_YESTERDAY":
      return hardLine(r);
    case "READINESS": {
      const word = r.band ? c.bandWord[r.band] : null;
      const lead = c.readiness(word, r.score != null ? formatNumber(r.score) : null);
      const easing = r.effect === "SUPPORTS" && r.band === "READY" && (ctx.level === "EASY" || ctx.level === "NORMAL");
      return { lead, rest: easing ? c.readinessEasing : "" };
    }
    case "ALL_IN_LINE":
      return { lead: c.allInLine, rest: "" };
    case "REST_PAID_OFF":
      return { lead: c.restPaidOff, rest: r.score != null ? c.restPaidOffRest(formatNumber(r.score)) : "" };
    case "WEEK_CAREFUL":
      return weekLine(r, "careful");
    case "WEEK_FITTER":
      return weekLine(r, "fitter");
  }
}

const KNOWN_REASONS: ReadonlySet<string> = new Set(["SIGN_WORSE", "COMPLAINT", "LOAD_HIGH", "ENERGY_LOW", "HARD_YESTERDAY", "READINESS", "ALL_IN_LINE", "REST_PAID_OFF", "WEEK_CAREFUL", "WEEK_FITTER"]);

/** A reason code this client has copy for; the API may add codes later (ADR 0011), which are skipped, never shown raw. */
export const isKnownReason = (r: CallReason): boolean => KNOWN_REASONS.has(r.code);

export const reasonText = (r: CallReason, ctx: ReasonContext): string => {
  const l = reasonLine(r, ctx);
  return l.lead + l.rest;
};
