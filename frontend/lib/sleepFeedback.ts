import { T } from "@/lib/i18n";

// Garmin's sleep score feedback and insight codes (ADR 0011 section 4): open sets, mapped to our own short sentences.
// A code we have no copy for shows nothing. `score` codes are POSITIVE|NEGATIVE _ [LONG_AND|LONG_BUT|SHORT_BUT|SHORT_AND _] quality.

const PREFIX = /^(POSITIVE|NEGATIVE)_(?:(LONG_AND|LONG_BUT|SHORT_BUT|SHORT_AND)_)?(.+)$/;

export function sleepScoreText(code: string | null | undefined): string | null {
  const m = code ? PREFIX.exec(code) : null;
  if (!m) return null;
  const f = T().day.sleepFeedback;
  const quality = Object.prototype.hasOwnProperty.call(f.quality, m[3]) ? f.quality[m[3]] : null;
  if (quality === null) return null;
  return f.sentence((m[2] as "LONG_AND" | "LONG_BUT" | "SHORT_BUT" | "SHORT_AND" | undefined) ?? null, quality);
}

export function sleepInsightText(code: string | null | undefined): string | null {
  const map = T().day.sleepFeedback.insight;
  return code && Object.prototype.hasOwnProperty.call(map, code) ? map[code] : null;
}

/** The one paragraph under "Last night": the score feedback, then the insight (either may be missing); null = no line. */
export function sleepFeedbackText(feedback: { score: string | null; insight: string | null } | null | undefined): string | null {
  if (!feedback) return null;
  const parts = [sleepScoreText(feedback.score), sleepInsightText(feedback.insight)].filter((p): p is string => p !== null);
  return parts.length === 0 ? null : parts.join(" ");
}
