// Sentences of the journal row and the moment question (ADR 0010 sections 5 and 8). Structured fields in, words from the dictionary.
import type { Journal, JournalDay, Moment } from "@/lib/api";
import { formatNumber } from "@/lib/format";
import { T } from "@/lib/i18n";
import { clockOf, itemName } from "@/lib/journal";

/** Names only: times and body parts are one tap deeper, on the sheet (system.md 1.3). */
const dayLine = (day: JournalDay) => day.entries.map((e) => itemName(e.item)).join(", ");

/** The one line on Today: "Today: Sauna · Yesterday: Sports massage, Alcohol". */
export function journalRow(journal: Journal): string {
  const t = T().journal.text;
  const today = dayLine(journal.today);
  const yesterday = dayLine(journal.yesterday);
  const first = today ? t.todayLine(today) : t.nothingToday;
  return yesterday ? `${first} · ${t.yesterdayLine(yesterday)}` : first;
}

/** Heart-rate clause only when there is a baseline and the gap is at least 3 bpm. */
export function heartRateClause(m: Moment): string | null {
  const hr = m.heartRate;
  if (hr === null || Math.abs(hr.delta) < 3) return null;
  return T().journal.text.heartRateClause(heartRateGap(m));
}

/** "12 bpm below" / "3.4 bpm above": the structured piece both the question and the row's sub line build from. */
function heartRateGap(m: Moment): string {
  const delta = m.heartRate?.delta ?? 0;
  const size = Math.abs(delta);
  return T().journal.text.heartRateGap(formatNumber(size, Number.isInteger(size) ? 0 : 1), delta < 0);
}

/**
 * The one-tap question of an open moment. With `today` given, a moment of an earlier day starts with "Yesterday: " (the first
 * word then lower-case), so a question asked the morning after is not taken for something that just happened.
 */
export function momentQuestion(m: Moment, today?: string): string {
  const [name, time] = momentTitleParts(m, today);
  return T().journal.text.question(name, time, impactText(m), m.kind === "STRESSFUL" ? null : heartRateClause(m));
}

/** "+12 Body Battery" / "−6 Body Battery" (a real minus sign, like every other signed number in the app). */
function impactText(m: Moment): string {
  const n = m.bodyBatteryImpact;
  return `${n > 0 ? "+" : n < 0 ? "−" : ""}${formatNumber(Math.abs(n))} Body Battery`;
}

/** The collapsed row's name in two parts, so the time never breaks at its dash: ["Very relaxed", "15:10–16:00"]. */
export function momentTitleParts(m: Moment, today?: string): [string, string] {
  const t = T().journal.text;
  const earlier = today !== undefined && m.date !== today;
  const name = m.kind === "STRESSFUL" ? t.stressful : t.relaxed;
  const time = m.kind === "STRESSFUL" ? clockOf(m.start) : `${clockOf(m.start)}–${clockOf(m.end)}`;
  return [earlier ? t.earlier(name) : `${name.charAt(0).toUpperCase()}${name.slice(1)}`, time];
}

/** The collapsed row's sub line: "+12 Body Battery, heart rate 12 bpm below your usual". */
export function momentDetail(m: Moment): string {
  const hr = m.kind === "RELAXED" && heartRateClause(m) !== null;
  return hr ? T().journal.text.detailWithHr(impactText(m), heartRateGap(m)) : impactText(m);
}
