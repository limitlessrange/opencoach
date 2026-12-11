// ADR 0020 "Fitter of voorzichtig" (design v4 D27-D32): pure helpers over `performing.week` and `weeks[].fitness`. The
// backend decides every verdict; this file only picks the effective evaluation (early wins, W8) and the words.
import type { PerformingWeek, VerloopWeek, WeekEvidence, WeekSignal, WeekVerdict } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { DASH, formatNumber } from "@/lib/format";
import type { Dict } from "@/lib/i18n";
import { shortDate } from "@/lib/status";

type W = Dict["status"]["week"];

const own = <V>(map: Record<string, V>, key: string | null | undefined): V | undefined =>
  key != null && Object.prototype.hasOwnProperty.call(map, key) ? map[key] : undefined;

/** The evaluation the client shows: the early one when `early` is non-null, else the settled one (D27, D28). */
export interface EffectiveWeek {
  verdict: WeekVerdict | null;
  early: boolean;
  signals: WeekSignal[];
  evidence: WeekEvidence[];
  /** Local dates of the range line: the judged week, or the 7 days up to `asOf`. */
  from: string;
  to: string;
}

export function effectiveWeek(w: PerformingWeek): EffectiveWeek {
  if (w.early) return { verdict: w.early.verdict, early: true, signals: w.early.signals, evidence: w.early.evidence, from: addDays(w.early.asOf, -6), to: w.early.asOf };
  return { verdict: w.verdict, early: false, signals: w.signals, evidence: w.evidence, from: w.from, to: w.to };
}

/** "16 – 22 nov" ("30 – 6 dec" keeps the month on both ends when they differ). */
export const weekRange = (from: string, to: string): string => `${shortDate(from, from.slice(5, 7) !== to.slice(5, 7))} – ${shortDate(to)}`;

/** The one sentence of the effective verdict: early, else settled, else the null line (LEARNING progress or NO_DATA). */
export function weekSentence(t: W, w: PerformingWeek): string {
  const e = effectiveWeek(w);
  if (e.early) return t.early;
  // W16: a verdict this client has no sentence for (the API may add codes) shows nothing, never a raw code or the null line.
  if (e.verdict !== null) return own(t.verdict, e.verdict) ?? "";
  const a = w.availability;
  if (a.status === "LEARNING" && a.have != null && a.need != null) return t.learning(String(a.have), String(a.need));
  return t.noData;
}

/** "a en b" of the signal phrases (D31): fitter phrases for FITTER, careful phrases for WATCH; unknown signals are skipped. */
export function signalPhrase(t: W, kind: "fitter" | "careful", signals: readonly string[]): string {
  const map: Record<string, string> = kind === "fitter" ? t.fitter : t.careful;
  const words = signals.map((s) => own(map, s)).filter((x): x is string => x !== undefined);
  return t.list(words);
}

/** The sentence under the verdict on the page: "Vooral door …" for FITTER/WATCH, else the state's own explanation. */
export function weekTail(t: W, w: PerformingWeek): string {
  const e = effectiveWeek(w);
  if (e.verdict !== null && own(t.verdict, e.verdict) === undefined) return "";
  if (e.verdict === "WATCH" || e.verdict === "FITTER") {
    const phrase = signalPhrase(t, e.verdict === "WATCH" ? "careful" : "fitter", e.signals);
    return phrase ? t.tailSignals(phrase) : "";
  }
  if (e.verdict === "STABLE") return t.tail.STABLE;
  if (w.availability.status === "LEARNING") return t.tail.LEARNING;
  if (w.availability.status === "NO_DATA") return t.tail.NO_DATA;
  return "";
}

// ------------------------------------------------------------------ evidence rows (D28)

export interface EvidenceRow {
  signal: WeekSignal;
  name: string;
  /** "+" / "−" by valence on judged rows (ink, never the only carrier); null otherwise. */
  mark: "+" | "−" | null;
  text: string;
  /** LOAD's third line (the two loads), null otherwise. */
  detail: string | null;
  /** The push word on judged rows; null on muted rows. */
  push: string | null;
  /** Judged and leaning (FITTER / CAREFUL / BLOCKS): the push word is 640 ink, else ink3. */
  leaning: boolean;
  muted: boolean;
  spoken: string;
}

/** At most `max` decimals, none for a whole number ("55", "47,2", "1,4"), through lib/format. */
const dec = (v: number, max: number): string => {
  const r = Number(v.toFixed(max));
  const digits = Math.min(max, (String(r).split(".")[1] ?? "").length);
  return formatNumber(r, digits);
};

function rowText(t: W, e: WeekEvidence): { text: string; detail: string | null } {
  const now = e.now;
  const then = e.then;
  const bare = (v: number) => dec(v, 1);
  const withUnit = (): string | null => {
    if (now == null) return null;
    switch (e.signal) {
      case "VO2_MAX":
        return bare(now);
      case "FITNESS_AGE":
        return t.row.value.FITNESS_AGE(bare(now));
      case "RESTING_HR":
        return t.row.value.RESTING_HR(bare(now));
      case "HRV":
        return t.row.value.HRV(bare(now));
      default:
        return null;
    }
  };
  if (!e.judged) {
    if (e.signal === "FITNESS_AGE" && now != null && then == null) return { text: t.row.fitnessAgeContext(bare(now)), detail: null };
    if (e.signal === "RECOVERY" && e.of != null && e.of >= 1 && e.of <= 3 && now != null) return { text: t.row.RECOVERY_few(dec(now, 0), dec(e.of, 0)), detail: null };
    const v = withUnit();
    return { text: v ? t.row.nowOnly(v) : t.row.missing, detail: null };
  }
  switch (e.signal) {
    case "VO2_MAX":
      return now != null && then != null ? { text: t.row.VO2_MAX(bare(then), bare(now)), detail: null } : { text: t.row.missing, detail: null };
    case "FITNESS_AGE":
      return now != null && then != null ? { text: t.row.FITNESS_AGE(bare(then), bare(now)), detail: null } : { text: t.row.missing, detail: null };
    case "RESTING_HR":
      return now != null && then != null ? { text: t.row.RESTING_HR(bare(now), bare(then)), detail: null } : { text: t.row.missing, detail: null };
    case "HRV":
      return now != null && then != null ? { text: t.row.HRV(bare(now), bare(then)), detail: null } : { text: t.row.missing, detail: null };
    case "LOAD": {
      if (now == null) return { text: t.row.missing, detail: null };
      // W15: one text for every LOAD row; `strong` no longer changes the words.
      const ratio = dec(now, 2);
      const detail = e.acute7d != null && e.chronic28dWeekly != null ? t.row.loadDetail(dec(e.acute7d, 0), dec(e.chronic28dWeekly, 0)) : null;
      return { text: t.row.LOAD(ratio), detail };
    }
    case "RECOVERY":
      return now != null && e.of != null ? { text: t.row.RECOVERY(dec(now, 0), dec(e.of, 0)), detail: null } : { text: t.row.missing, detail: null };
  }
}

/** The 6 rows in contract order. A signal this client has no name for is skipped, never shown raw. */
export function evidenceRows(t: W, evidence: readonly WeekEvidence[]): EvidenceRow[] {
  const rows: EvidenceRow[] = [];
  for (const e of evidence) {
    const name = own(t.signal, e.signal);
    if (name === undefined) continue;
    const { text, detail } = rowText(t, e);
    const muted = !e.judged;
    const blocks = e.push === "NONE" && e.valence === "WORSE";
    // W16: an unknown push renders as NONE (neutral, not emphasised).
    const known = e.push === "FITTER" || e.push === "CAREFUL";
    const push = muted ? null : blocks ? t.push.BLOCKS : known ? t.push[e.push] : t.push.NONE;
    const leaning = !muted && (known || blocks);
    const mark = muted ? null : e.valence === "BETTER" ? "+" : e.valence === "WORSE" ? "−" : null;
    const body = detail ? `${text}, ${detail}` : text;
    rows.push({ signal: e.signal, name, mark, text, detail, push, leaning, muted, spoken: `${name}: ${body}. ${muted ? cap(t.row.notCounted) : cap(push ?? "")}.` });
  }
  return rows;
}

const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));

// ------------------------------------------------------------------ Verloop word (D29)

export interface WeekWord {
  word: string;
  /** FITTER / WATCH: 640 ink; STABLE: 400 ink; null (current "loopt nog", past "—"): ink3. */
  tone: "strong" | "plain" | "muted";
  spoken: string;
  /** The bare word for a list row ("{label}, {range}: {word}", D28): the null states say it in words. */
  listSpoken: string;
}

/** The week's word for a Verloop row or the 8-week list: current week null "loopt nog", a past week null "—". */
export function weekWord(t: W, fitness: VerloopWeek["fitness"], current: boolean): WeekWord {
  if (fitness === "FITTER" || fitness === "STABLE" || fitness === "WATCH") {
    const word = t.verloop[fitness];
    return { word, tone: fitness === "STABLE" ? "plain" : "strong", spoken: t.verloop.wordA11y(word), listSpoken: word };
  }
  return current ? { word: t.verloop.current, tone: "muted", spoken: t.verloop.wordA11y(t.verloop.current), listSpoken: t.verloop.current } : { word: DASH, tone: "muted", spoken: t.verloop.none, listSpoken: t.verloop.none };
}
