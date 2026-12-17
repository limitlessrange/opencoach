// ADR 0033 section 5.2 and D92: the verdict of a call whose basis is CHECKIN (no Garmin). Pure: the server decided the
// level, the reasons and the lead (ruling E26: no disagreement, never provisional, a BODY or FEEL lead or none); this file
// only picks the sentences. Never a score, never Gereedheid, never a sentence about recovery, sleep or "je horloge".
import type { Home, Status } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import type { N } from "@/lib/nogarmin";
import { becauseHref, bodyLead, callWord, feelLead, moversLine, moversSpoken, type Rich } from "@/lib/status";

type S = Dict["status"];

/** The call was decided from the check-in alone (mode NONE or PENDING). A missing basis is an older server: GARMIN. */
export const isCheckin = (s: Pick<Status, "verdict">): boolean => s.verdict.call.basis === "CHECKIN";

export interface CheckinVerdict {
  /** 0 = the outline stair ("Advies volgt"). */
  step: number;
  word: string;
  spoken: string;
  s1: string;
  s2: string;
  because: Rich;
  becauseHref: string | null;
  becauseSpoken: string;
  /** `nog.honest`, the foot line under the because line; null while the headline still asks (INSUFFICIENT_DATA). */
  honest: string | null;
  /** INSUFFICIENT_DATA: the headline asks the question the check-in answers. */
  asking: boolean;
  /** The one spoken sentence, ending in `nog.honest`. */
  sentence: string;
}

const period = (text: string): string => (/[.!?]$/.test(text) ? text : `${text}.`);

export function checkinVerdict(t: S, n: N, s: Status, home: Pick<Home, "body"> | null, hasPlan: boolean, heavier = false): CheckinVerdict {
  const { call, lead, checkin } = s.verdict;
  const level = call.status === "OK" ? call.level : null;
  const word = callWord(t, level);
  const step = s.verdict.step;
  const stair = word !== null && step !== null ? { step, word, spoken: t.stairA11y(word, step) } : { step: 0, word: t.adviceFollows, spoken: t.stairNone(t.adviceFollows) };

  if (level === null) {
    // §5.2: no check-in and no capping spot
    const s1 = n("nog.ask.s1");
    const s2 = n("nog.ask.s2");
    return { ...stair, s1, s2, because: [], becauseHref: null, becauseSpoken: "", honest: null, asking: true, sentence: `${period(stair.spoken)} ${s1} ${s2}` };
  }

  const e = checkin.energy;
  // energy 3-5 and nothing capping: the new words (E5: "oké" for 3); every other row keeps the existing level sentence
  const plainDay = level === "NORMAL" && call.reasons.length === 0;
  const s1 =
    lead.domain === "FEEL"
      ? feelLead(t, s)
      : lead.domain === "BODY"
        ? bodyLead(t, s, home)
        : plainDay && e !== null
          ? e >= 4
            ? n("nog.good.s1")
            : e === 3
              ? n("nog.ok.s1")
              : ""
          : "";
  // ADR 0014 S30: "Doe wat je van plan was." gives way to the no-plan sentence beside a session heavier than the call
  const s2 = plainDay ? (heavier ? t.act.normalNoPlan : n("nog.good.s2")) : level === "NORMAL" && !hasPlan ? t.act.normalNoPlan : t.act[level];
  const because = moversLine(t, s);
  const honest = n("nog.honest");
  const becauseSpoken = because.length > 0 ? moversSpoken(t, s) : "";
  const sentence = [period(stair.spoken), s1, s2, because.length > 0 ? becauseSpoken : "", honest].filter(Boolean).join(" ");
  return { ...stair, s1, s2, because, becauseHref: because.length > 0 ? becauseHref(s, true) : null, becauseSpoken, honest, asking: false, sentence };
}
