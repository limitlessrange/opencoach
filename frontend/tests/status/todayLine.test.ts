// ADR 0014 amendment 2026-12-16 (S29-S32): the client rules of Vandaag run against the shared case file
// docs/adr/0014-today-line-cases.json, every case of the four groups, in Dutch and in English as far as the file gives both.
// The file is the contract of both clients (the app runs the same one): a failing case is a finding for the lead, never a
// value to adjust here. The test FAILS (never skips) when the file is missing or a group is empty.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeEach, describe, expect, it } from "vitest";
import type { CallLevel, CallReason, PlanIntensity, PlannedKind, PlannedStatus, RecoveryMetric, RecoveryMetricRow, Spot, Status } from "@/lib/api";
import { checkinVerdict } from "@/lib/checkinVerdict";
import { dictionaries, setActiveLang, type Lang } from "@/lib/i18n";
import { makeN } from "@/lib/nogarmin";
import { becauseHref, becauseLine, plain, sentence2 } from "@/lib/status";
import { cardBecause, heavierThanCall, heroReason, lastSevenDaysClause, planFitsAdvice, planSign, planSignText } from "@/lib/todayLine";
import * as f from "../fixtures/status";

const FILE = resolve(__dirname, "../../../docs/adr/0014-today-line-cases.json");

interface Cases<C> {
  defaults?: Record<string, unknown>;
  cases: C[];
}
interface CaseFile {
  kindTypeKeys: Record<string, string[]>;
  planSign: Cases<PlanSignCase>;
  plannedHeadline: Cases<HeadlineCase>;
  heroReason: Cases<HeroCase>;
  lastSevenDays: Cases<SevenCase>;
}
interface PlanSignCase {
  why: string;
  level: CallLevel | null;
  kind: PlannedKind;
  intensity: PlanIntensity | null;
  callStatus?: "OK" | "INSUFFICIENT_DATA";
  basis?: "GARMIN" | "CHECKIN";
  night?: "IN" | "PENDING" | "MISSING";
  status?: PlannedStatus;
  avoid?: { typeKey: string; because: "LEVEL" | "PATTERN"; part: string | null }[];
  sign: "HARDER" | "BETTER_NOT" | null;
  nl?: string;
  en?: string;
  stairStep?: number;
  part?: string;
}
interface HeadlineCase {
  why: string;
  level?: CallLevel;
  lead?: "RECOVERED" | "BEHIND";
  checkinPlain?: boolean;
  items: { intensity: PlanIntensity | null; status: PlannedStatus }[];
  nl: string;
  en: string;
}
type MetricState = "IN_ORDER" | "OFF" | "FAR" | "NOT_JUDGED";
interface HeroCase {
  why: string;
  date?: string;
  level: CallLevel;
  basis?: "GARMIN" | "CHECKIN";
  night?: "IN" | "PENDING" | "MISSING";
  phase?: Status["phase"];
  disagreement?: Status["verdict"]["disagreement"];
  todaySessions?: number;
  lead: { domain: string; state?: string; part?: string; sessionDate?: string | null };
  because?: { code: CallReason["code"]; metric?: CallReason["metric"]; part?: string; kind?: CallReason["kind"]; typeKey?: string; early?: boolean }[];
  recoveryState?: Status["recovery"]["state"];
  metrics?: Record<RecoveryMetric, MetricState>;
  nl: string | null;
  en: string | null;
  web?: string | null;
  app?: string | null;
  card: "NONE" | "MOVERS" | "OWN";
  cardNl?: string;
  cardEn?: string;
  cardLinked?: boolean;
  bodyBattery?: number | null;
}
interface SevenCase {
  why: string;
  metric: RecoveryMetric;
  range: "IN_RANGE" | "BELOW" | "WARMING_UP";
  sign: "WORSE" | "IN_LINE";
  nl?: string;
  en?: string;
  clause?: null;
}

const file = (): CaseFile => JSON.parse(readFileSync(FILE, "utf8")) as CaseFile; // throws (the test fails) when the file is missing
const LANGS: Lang[] = ["nl", "en"];
const merged = <C extends object>(group: Cases<C>, c: C): C => ({ ...(group.defaults ?? {}), ...c }) as C;

// ------------------------------------------------------------------ building a Status from a case

const base = f.morning;
const call = (level: CallLevel | null, over: Partial<Status["verdict"]["call"]> = {}): Status["verdict"]["call"] => ({ ...base.verdict.call, level, reasons: [], ...over }) as Status["verdict"]["call"];
const STEP: Record<CallLevel, number> = { REST: 1, EASY: 2, NORMAL: 3, GO: 4 };

function status(over: { date?: string; level: CallLevel | null; callStatus?: string; basis?: string; night?: string; phase?: Status["phase"]; avoid?: PlanSignCase["avoid"]; spots?: Spot[] }): Status {
  return {
    ...base,
    date: over.date ?? "2026-12-16",
    phase: over.phase ?? "MORNING",
    night: { ...base.night, status: (over.night ?? "IN") as Status["night"]["status"] },
    verdict: {
      ...base.verdict,
      call: call(over.level, { status: (over.callStatus ?? "OK") as "OK", basis: (over.basis ?? "GARMIN") as "GARMIN" }),
      step: over.level ? STEP[over.level] : null,
      fits: { ok: [], avoid: (over.avoid ?? []).map((a) => ({ ...a, intensity: "HARD" as const, kind: null })) },
    },
    ...(over.spots ? { recovery: { ...base.recovery, spots: over.spots } } : {}),
  };
}

const METRICS: RecoveryMetric[] = ["HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE"];
function metricRow(metric: RecoveryMetric, state: MetricState): RecoveryMetricRow {
  const row = base.recovery.metrics.find((m) => m.metric === metric) as RecoveryMetricRow;
  const bad = metric === "RESTING_HR" ? "ABOVE" : "BELOW";
  const range = { status: state === "IN_ORDER" ? "IN_RANGE" : state === "NOT_JUDGED" ? "WARMING_UP" : bad, low: 50, high: 70, source: "SD28", nightsNeeded: null } as const;
  return { ...row, range: { ...range }, sign: state === "IN_ORDER" || state === "NOT_JUDGED" ? "IN_LINE" : "WORSE", off: state === "OFF" || state === "FAR", farOff: state === "FAR" };
}

function heroStatus(c: HeroCase): Status {
  const s = status({ date: c.date ?? "2026-12-16", level: c.level, basis: c.basis, night: c.night, phase: c.phase });
  const metrics = c.metrics ?? { HRV: "IN_ORDER", RESTING_HR: "IN_ORDER", BODY_BATTERY_AT_WAKE: "IN_ORDER" };
  const session = { activityId: 1, typeKey: "basketball", start: "2026-12-16T17:00:00Z", end: "2026-12-16T18:00:00Z", durationMinutes: 60, load: 100, intensity: "HARD" as const, label: null };
  return {
    ...s,
    verdict: {
      ...s.verdict,
      disagreement: c.disagreement ?? null,
      lead: {
        domain: c.lead.domain as Status["verdict"]["lead"]["domain"],
        state: c.lead.state ?? null,
        part: c.lead.part ?? null,
        session: c.lead.sessionDate ? { activityId: 1, typeKey: "basketball", date: c.lead.sessionDate } : null,
      },
      because: (c.because ?? []).map((b) => ({ effect: "LIMITS", cap: null, ...b }) as CallReason),
    },
    recovery: { ...base.recovery, state: (c.recoveryState === undefined ? "RECOVERED" : c.recoveryState) as Status["recovery"]["state"], metrics: METRICS.map((m) => metricRow(m, metrics[m])), spots: [] },
    performing: { ...base.performing, todaySessions: Array.from({ length: c.todaySessions ?? 0 }, () => session) },
    sleepStress: { ...base.sleepStress, bodyBattery: c.bodyBattery == null ? null : ({ ...base.sleepStress.bodyBattery, latest: c.bodyBattery } as Status["sleepStress"]["bodyBattery"]) },
  };
}

// ------------------------------------------------------------------ the groups

describe("ADR 0014 today-line cases (web)", () => {
  const cases = file();

  it("holds the four groups, every one filled", () => {
    expect(cases.planSign.cases.length).toBe(21);
    expect(cases.plannedHeadline.cases.length).toBe(11);
    expect(cases.heroReason.cases.length).toBe(40);
    expect(cases.lastSevenDays.cases.length).toBe(6);
  });

  it("copies the kind to type-key table of the backend (PlanModels.kt) the sign reads", () => {
    // the sign reads its own copy; the case file carries the same table, so a drift is caught here
    for (const [kind, keys] of Object.entries(cases.kindTypeKeys)) {
      if (kind === "why") continue;
      for (const typeKey of keys) {
        const one = status({ level: "GO", avoid: [{ typeKey, because: "PATTERN", part: "lower-back" }] });
        expect(planSign(one, { kind: kind as PlannedKind, intensity: "EASY", status: "PLANNED" })?.kind, `${kind} ${typeKey}`).toBe("BETTER_NOT");
      }
      if (keys.length === 0) {
        const other = status({ level: "GO", avoid: [{ typeKey: "tennis", because: "PATTERN", part: "lower-back" }] });
        expect(planSign(other, { kind: kind as PlannedKind, intensity: "EASY", status: "PLANNED" }), `${kind} has no type keys`).toBeNull();
      }
    }
  });

  for (const lang of LANGS) {
    describe(lang, () => {
      beforeEach(() => setActiveLang(lang));
      const t = dictionaries[lang].status;

      describe("planSign (S29)", () => {
        for (const raw of cases.planSign.cases) {
          const c = merged(cases.planSign, raw);
          it(c.why, () => {
            const s = status({ level: c.level, callStatus: c.callStatus, basis: c.basis, night: c.night, avoid: c.avoid });
            const sign = planSign(s, { kind: c.kind, intensity: c.intensity, status: c.status ?? "PLANNED" });
            expect(sign?.kind ?? null).toBe(c.sign);
            if (!sign) return;
            expect(planSignText(t, sign)).toBe(c[lang]);
            if (sign.kind === "HARDER") expect(sign.step).toBe(c.stairStep);
            else expect(sign.part).toBe(c.part);
          });
        }
      });

      describe("plannedHeadline (S30)", () => {
        for (const raw of cases.plannedHeadline.cases) {
          const c = merged(cases.plannedHeadline, raw);
          it(c.why, () => {
            const s = { ...status({ level: c.level ?? "NORMAL" }), verdict: { ...status({ level: c.level ?? "NORMAL" }).verdict, lead: { domain: "RECOVERY" as const, state: c.lead ?? "RECOVERED", part: null, session: null } } } as Status;
            const week = { acceptedToday: c.items };
            const hasPlan = planFitsAdvice(s, week);
            if (c.checkinPlain) {
              const checkin = { ...s, verdict: { ...s.verdict, call: { ...s.verdict.call, basis: "CHECKIN" as const } } } as Status;
              expect(checkinVerdict(t, makeN(dictionaries[lang]), checkin, null, hasPlan, heavierThanCall(checkin, c.items)).s2).toBe(c[lang]);
            } else {
              expect(sentence2(t, s, hasPlan)).toBe(c[lang]);
            }
          });
        }
      });

      describe("heroReason (S31) and the why card's slot", () => {
        for (const raw of cases.heroReason.cases) {
          const c = merged(cases.heroReason, raw);
          it(c.why, () => {
            const s = heroStatus(c);
            const hero = heroReason(t, s);
            const expected = c[lang];
            if (expected === null) {
              expect(hero, "no line").toBeNull();
            } else {
              expect(hero, "a line").not.toBeNull();
              expect(plain(hero?.rich ?? [])).toBe(expected);
              expect(hero?.href ?? null).toBe(c.web ?? null);
              if (c.web) expect(hero?.spoken).toMatch(new RegExp(`^${expected.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}\\. `));
              else expect(hero?.spoken).toBe(expected);
              // no metric or severity mark enters the day panel
              expect((hero?.rich ?? []).every((p) => typeof p === "string" || "b" in p)).toBe(true);
            }
            const card = cardBecause(t, s, hero);
            expect(card.kind).toBe(c.card);
            if (c.card === "NONE") expect(card.rich).toEqual([]);
            const cardText = lang === "nl" ? c.cardNl : c.cardEn;
            if (c.card === "MOVERS") {
              if (cardText) expect(plain(card.rich)).toBe(cardText);
              expect(becauseHref(s), "the card's line is a link").not.toBeNull();
            }
            if (c.card === "OWN") {
              expect(card.rich).toEqual(becauseLine(t, s));
              if (cardText) {
                expect(plain(card.rich)).toBe(cardText);
                expect(becauseHref(s) !== null, "a state sentence is never a link").toBe(c.cardLinked ?? false);
              }
            }
          });
        }
      });

      describe("lastSevenDays (S32)", () => {
        for (const raw of cases.lastSevenDays.cases) {
          const c = merged(cases.lastSevenDays, raw);
          it(c.why, () => {
            const clause = lastSevenDaysClause(t, { metric: c.metric, sign: c.sign, range: { status: c.range, low: 50, high: 70, source: "SD28", nightsNeeded: null } });
            expect(clause).toBe(c.clause === null ? null : (c[lang] ?? null));
          });
        }
      });
    });
  }
});
