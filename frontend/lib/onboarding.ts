// The onboarding flow's pure rules (ADR 0033 sections 2, 4; D94): where the browser goes after a login, and the first-sync
// week strip's state table. Words come from the dictionaries (`onboarding.words`), never from here.
import type { Backfill, GarminMode, SyncRun, SyncStatus } from "@/lib/api";
import { getOnboarding } from "@/lib/api";
import { startPath } from "@/lib/display";
import { fill } from "@/lib/planWords";
import type { Dict } from "@/lib/i18n";

export const WELKOM_PATH = "/welkom";

/**
 * After the login or the password page: the flow when the server says `show`, else where the person was heading (section
 * 2.5). The default `next` ("/") is the person's start screen (ADR 0034 section 1.3): Energie when they chose it.
 */
export async function afterAuthUrl(next: string): Promise<string> {
  const view = await getOnboarding();
  // GET /api/display on every login (also with a `next`, also into the flow): it writes `gc-display` on this device
  const start = await startPath();
  if (view.show) return WELKOM_PATH;
  return next === "/" ? start : next;
}

type Words = Dict["onboarding"]["words"];

export type StripKind = "noKey" | "failed" | "waiting" | "progress" | "rest" | "done";

/**
 * ADR 0048 R22 (#54): Vandaag of a CONNECTED person with `lastSyncedAt` null and the first sync not active says so: `failed` when the
 * last run FAILED (and none runs), `waiting` when nothing ran yet or the server's sync is off; null after a run that succeeded, while
 * the first sync is active (its own strip), and while the status is not known.
 */
export function neverFetched(i: { mode: GarminMode; lastSyncedAt: string | null | undefined; status: SyncStatus | null }): "waiting" | "failed" | null {
  const { status } = i;
  if (i.mode !== "CONNECTED" || i.lastSyncedAt !== null || !status || status.backfill?.active) return null;
  const run = status.lastRun;
  if (run?.status === "FAILED" && !status.running) return "failed";
  if (run && (run.status === "SUCCEEDED" || run.status === "PARTIAL")) return null;
  return "waiting";
}

export interface Strip {
  kind: StripKind;
  line: string;
  sub: string | null;
  /** Ticks drawn and how many are filled (from the right, newest first). 0 for the states without ticks. */
  ticks: number;
  filled: number;
  /** Announced politely (only `strip.sub.known` and `strip.done`, D94). */
  announce: boolean;
}

export interface StripInput {
  mode: GarminMode;
  backfill: Backfill | null | undefined;
  running: boolean;
  lastRun: SyncRun | null;
  /** Steps 2-3 of the flow, or Vandaag. */
  where: "flow" | "today";
  /** R22: `neverFetched` for Vandaag; absent in the flow. */
  never?: "waiting" | "failed" | null;
}

/** ceil(daysPlanned / 7), never a hard-coded count (D94). */
export const tickCount = (daysPlanned: number): number => Math.max(1, Math.ceil(daysPlanned / 7));

/**
 * ADR 0033 section 4, first match: PENDING -> noKey (flow only, E12); NONE -> nothing; failed run with days missing ->
 * failed; daysIn < daysPlanned -> progress (start / learning / known); all days in but not complete -> rest; complete ->
 * done (with the short-history sub line when fewer than `normalNeeds` days have data). Null = no strip.
 */
export function stripState(o: Words, i: StripInput): Strip | null {
  if (i.mode === "NONE") return null;
  if (i.mode === "PENDING") {
    return i.where === "flow" ? { kind: "noKey", line: o["strip.noKey"], sub: null, ticks: 0, filled: 0, announce: false } : null;
  }
  const b = i.backfill;
  if (i.where === "today" && i.never === "waiting") return { kind: "waiting", line: o["strip.waiting"], sub: null, ticks: 0, filled: 0, announce: false };
  if (i.where === "today" && i.never === "failed" && !b) return { kind: "failed", line: o["strip.failed"], sub: null, ticks: 0, filled: 0, announce: false };
  if (!b) return null;
  const ticks = tickCount(b.daysPlanned);
  const raw = Math.round((b.daysIn / Math.max(1, b.daysPlanned)) * ticks);
  const filled = Math.min(ticks, Math.max(b.daysIn > 0 ? 1 : 0, raw)); // V12: once anything is in, at least one tick shows
  if (i.lastRun?.status === "FAILED" && !i.running && (b.daysIn < b.daysPlanned || (i.where === "today" && i.never === "failed"))) {
    return { kind: "failed", line: o["strip.failed"], sub: null, ticks, filled, announce: false };
  }
  if (b.daysIn < b.daysPlanned) {
    const line = fill(o["strip.progress"], { in: b.daysIn, planned: b.daysPlanned });
    if (b.daysWithData === 0) return { kind: "progress", line, sub: o["strip.sub.start"], ticks, filled, announce: false };
    if (b.daysWithData < b.normalNeeds) {
      return { kind: "progress", line, sub: fill(o["strip.sub.learning"], { need: b.normalNeeds, n: b.daysWithData }), ticks, filled, announce: false };
    }
    return { kind: "progress", line, sub: o["strip.sub.known"], ticks, filled, announce: true };
  }
  if (!b.complete) return { kind: "rest", line: o["strip.rest"], sub: o["strip.sub.rest"], ticks, filled, announce: false };
  const line = b.daysWithData === 1 ? o["strip.doneOne"] : fill(o["strip.done"], { n: b.daysWithData });
  if (b.daysWithData >= b.normalNeeds) return { kind: "done", line, sub: null, ticks, filled: ticks, announce: true };
  const k = b.normalNeeds - b.daysWithData;
  return { kind: "done", line, sub: k === 1 ? o["strip.sub.shortOne"] : fill(o["strip.sub.short"], { k }), ticks, filled: ticks, announce: true };
}

/** Vandaag during the first sync (ADR 0033 section 4): CONNECTED, active, fewer days than the normal needs. */
export const firstSyncHeadline = (b: Backfill | null | undefined, mode: GarminMode): boolean => mode === "CONNECTED" && !!b && b.active && b.daysWithData < b.normalNeeds;
