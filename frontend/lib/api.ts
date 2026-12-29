// Types mirror the REST contracts: sync, days and activities in docs/adr/0001-architecture.md (section 6),
// Garmin connection in docs/adr/0002 (section 5), daily dashboard in docs/adr/0004 (section 4 and rulings 4a).
import { redirectOnPasswordChangeRequired, redirectOnUnauthenticated } from "@/lib/authRedirect";
import { getLang, T } from "@/lib/i18n";
import { rememberStatus } from "@/lib/lastStatus";
import type { PhotoBody } from "@/lib/photo";

/** ADR 0029 section 5: 400 (not JPEG/PNG, undecodable, too large) and 422 (the model cannot read images). */
export const PHOTO_INVALID = "PHOTO_INVALID";
export const PHOTO_UNSUPPORTED = "PHOTO_UNSUPPORTED";

export interface SyncRun {
  id: number | string;
  trigger: string;
  status: string;
  startedAt: string;
  finishedAt: string | null;
  error: string | null;
}

export interface StreamStatus {
  stream: string;
  oldestSyncedDate: string | null;
  newestSyncedDate: string | null;
  backfillComplete: boolean;
  lastAttemptAt: string | null;
  lastSuccessAt: string | null;
  lastError: string | null;
}

/** ADR 0033 section 4 / 9: the first sync's progress; null (or absent on an older server) when the mode is not CONNECTED. */
export interface Backfill {
  daysPlanned: number;
  daysIn: number;
  daysWithData: number;
  normalNeeds: number;
  complete: boolean;
  /** E18: the first sync is running for this person; the strip and the first-sync words read this, never `complete`. */
  active: boolean;
}

export interface SyncStatus {
  enabled: boolean;
  disabledReason: string | null;
  running: boolean;
  lastRun: SyncRun | null;
  streams: StreamStatus[];
  backfill?: Backfill | null;
}

export type TriggerResult =
  | { result: "STARTED" }
  | { result: "ALREADY_RUNNING" }
  | { result: "DISABLED"; reason: string };

export interface DaySummary {
  date: string;
  restingHeartRate: number | null;
  steps: number | null;
  stressAvg: number | null;
  bodyBatteryMax: number | null;
  bodyBatteryMin: number | null;
  sleepScore: number | null;
  sleepSeconds: number | null;
  hrvLastNightAvg: number | null;
  hrvStatus: string | null;
}

export interface ActivitySummary {
  activityId: number | string;
  name: string | null;
  typeKey: string | null;
  startTimeLocal: string;
  durationSeconds: number | null;
  averageHeartRate: number | null;
  maxHeartRate: number | null;
  trainingLoad: number | null;
  fileStatus: string | null;
  heartRateSampleCount: number | null;
}

/** Backend unreachable, or it answered with something unusable. */
export class ApiError extends Error {
  readonly status: number | null;
  /** The ProblemDetail `code` of an error response (e.g. WORKOUT_NOT_FOUND), when the body had one. */
  readonly code: string | null;
  /** The `Retry-After` header of a throttled answer (429), in seconds, when it had a usable one. */
  readonly retryAfterSeconds: number | null;
  /** ADR 0022 F1.3: the offending field of a 400 INVALID_NUTRITION (kcal, protein, carbs, fat, macros, amount, name). */
  readonly field: string | null;
  /** ADR 0025 A2: the FAILED card a 422 ACTION_INVALID carries in its `action` property. */
  readonly action: ActionCard | null;

  constructor(message: string, status: number | null, code: string | null = null, retryAfterSeconds: number | null = null, field: string | null = null, action: ActionCard | null = null) {
    super(message);
    this.action = action;
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.retryAfterSeconds = retryAfterSeconds;
    this.field = field;
  }
}

/** ADR 0044 D4/D12: the public demo refuses this write (403). Every refused flow shows `T().auth.demo.readOnly` in its own error slot. */
export const DEMO_READ_ONLY = "DEMO_READ_ONLY";
export const isDemoRefusal = (e: unknown): boolean => e instanceof ApiError && e.code === DEMO_READ_ONLY;

/**
 * `fetch` for every /api call: a 401 with code UNAUTHENTICATED (ADR 0018 section 7) sends the browser to /login and
 * still hands the response back, so the caller fails normally while the page leaves. Any other 401 (Garmin's
 * INVALID_CREDENTIALS, a wrong current password) is left alone.
 */
export async function apiFetch(path: string, init?: RequestInit): Promise<Response> {
  const res = await fetch(path, init);
  if (res.status === 403) {
    try {
      const body = (await res.clone().json()) as { code?: unknown };
      if (body.code === "PASSWORD_CHANGE_REQUIRED") redirectOnPasswordChangeRequired();
    } catch {
      // no usable body: not the PASSWORD_CHANGE_REQUIRED problem
    }
  }
  if (res.status === 401) {
    try {
      const body = (await res.clone().json()) as { code?: unknown };
      if (body.code === "UNAUTHENTICATED") redirectOnUnauthenticated();
    } catch {
      // no usable body: not the UNAUTHENTICATED problem
    }
  }
  return res;
}

/**
 * One call to the backend: no answer is a "Network error" without a status, an error answer carries its status and
 * the ProblemDetail `code` when the body has one, and an unreadable success body is "Invalid response".
 */
async function request<T>(path: string, init: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await apiFetch(path, init);
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (!res.ok) {
    let code: string | null = null;
    try {
      const body = (await res.json()) as { code?: unknown };
      if (typeof body.code === "string") code = body.code;
    } catch {
      // no usable body
    }
    throw new ApiError(T().day.api.requestFailed(res.status), res.status, code);
  }
  try {
    return (await res.json()) as T;
  } catch {
    throw new ApiError(T().day.api.invalidResponse, res.status);
  }
}

const getJson = <T>(path: string) => request<T>(path, { cache: "no-store" });

export const getSyncStatus = () => getJson<SyncStatus>("/api/sync/status");
export const getDays = (limit = 14) => getJson<DaySummary[]>(`/api/days?limit=${limit}`);
export const getActivities = (limit = 20) =>
  getJson<ActivitySummary[]>(`/api/activities?limit=${limit}`);

/** POST /api/sync. 202, 409 and 503 are expected outcomes, not errors. */
export async function triggerSync(): Promise<TriggerResult> {
  let res: Response;
  try {
    res = await apiFetch("/api/sync", { method: "POST" });
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (res.status === 202) return { result: "STARTED" };
  if (res.status === 409) return { result: "ALREADY_RUNNING" };
  if (res.status === 503) {
    let reason = T().day.api.syncDisabled;
    try {
      const body = (await res.json()) as { reason?: string };
      if (body.reason) reason = body.reason;
    } catch {
      // keep the default reason
    }
    return { result: "DISABLED", reason };
  }
  throw new ApiError(T().day.api.unexpected(res.status), res.status);
}

// --- Garmin connection (ADR 0002 section 5) ---

export type ConnectionState = "NOT_CONNECTED" | "CONNECTED" | "INVALID" | "EXPIRED";

export interface GarminConnection {
  state: ConnectionState;
  source: "ENVIRONMENT" | "KEY_FILE" | null;
  managedByEnvironment: boolean;
  keySetAt: string | null;
  expiresOn: string | null;
  /** Negative once the key has expired; a key that expires today is still valid (0). */
  daysUntilExpiry: number | null;
  rejectedAt: string | null;
  rejectedReason: string | null;
}

export type ProblemCode =
  | "INVALID_FORMAT"
  | "MANAGED_BY_ENVIRONMENT"
  | "KEY_REJECTED"
  | "GARMIN_UNREACHABLE"
  | "ORIGIN_NOT_ALLOWED"
  | "UNSUPPORTED_MEDIA_TYPE";

/** The English text of the "blocked" problem, for tests; the UI reads `T().day.api.blocked`. */
export const GENERIC_KEY_ERROR = "The request was blocked. Reload the page and try again.";

/** The user-facing text of each problem, in the active language (getters, so it follows a language switch). */
export const PROBLEM_MESSAGES: Record<ProblemCode, string> = {
  get INVALID_FORMAT() {
    return T().day.api.invalidFormat;
  },
  get MANAGED_BY_ENVIRONMENT() {
    return T().day.api.managedByEnvironment;
  },
  get KEY_REJECTED() {
    return T().day.api.keyRejected;
  },
  get GARMIN_UNREACHABLE() {
    return T().day.api.garminUnreachable;
  },
  get ORIGIN_NOT_ALLOWED() {
    return T().day.api.blocked;
  },
  get UNSUPPORTED_MEDIA_TYPE() {
    return T().day.api.blocked;
  },
};

const STATUS_CODES: Record<number, ProblemCode> = {
  400: "INVALID_FORMAT",
  403: "ORIGIN_NOT_ALLOWED",
  409: "MANAGED_BY_ENVIRONMENT",
  415: "UNSUPPORTED_MEDIA_TYPE",
  422: "KEY_REJECTED",
};

/** Builds an error from a ProblemDetail response. Fixed messages only: never echoes the response or the key. */
async function keyError(res: Response): Promise<ApiError> {
  let code: string | undefined;
  try {
    code = ((await res.json()) as { code?: string }).code;
  } catch {
    // no usable body
  }
  if (code === DEMO_READ_ONLY) return new ApiError(T().auth.demo.readOnly, res.status, code);
  if (code && code in PROBLEM_MESSAGES) {
    return new ApiError(PROBLEM_MESSAGES[code as ProblemCode], res.status);
  }
  // A 502 without a code comes from the Next proxy: the backend itself is down.
  if (res.status === 502) return new ApiError(T().day.api.unreachableRunning, 502);
  const fallback = STATUS_CODES[res.status];
  if (fallback) return new ApiError(PROBLEM_MESSAGES[fallback], res.status);
  return new ApiError(T().day.api.requestFailed(res.status), res.status);
}

export const getConnection = () => getJson<GarminConnection>("/api/garmin/connection");

/** A write that changes the Garmin mode (the key): the shared function store (lib/functions.ts) re-reads (ADR 0033 section 10). */
const modeWriteListeners = new Set<() => void>();
export function onModeWrite(listener: () => void): () => void {
  modeWriteListeners.add(listener);
  return () => void modeWriteListeners.delete(listener);
}

export async function saveKey(apiKey: string, expiresOn?: string): Promise<GarminConnection> {
  let res: Response;
  try {
    res = await apiFetch("/api/garmin/key", {
      method: "PUT",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(expiresOn ? { apiKey, expiresOn } : { apiKey }),
    });
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (!res.ok) throw await keyError(res);
  modeWriteListeners.forEach((l) => l());
  try {
    return (await res.json()) as GarminConnection;
  } catch {
    throw new ApiError(T().day.api.invalidResponse, res.status);
  }
}

export async function removeKey(): Promise<void> {
  let res: Response;
  try {
    res = await apiFetch("/api/garmin/key", { method: "DELETE" });
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (!res.ok) throw await keyError(res);
  modeWriteListeners.forEach((l) => l());
}

// --- Daily dashboard (ADR 0004 section 4) ---
// Unknown fields are ignored. Closed enums are exact unions; the two Garmin pass-through sets (sleep.qualifier,
// hrv.status) keep a `string` fallback, so an unknown value renders as text.

export interface Baseline {
  /** 1 decimal; null when the baseline is not valid yet. */
  mean: number | null;
  sampleDays: number;
  valid: boolean;
}

export interface Baseline28d extends Baseline {
  /** Sample SD (n-1) over the same 28-day window, 1 decimal; null when fewer than 14 days (baseline not valid). */
  sd: number | null;
}

export interface DayValue {
  date: string;
  value: number | null;
}

export interface Metric {
  value: number | null;
  unit: MetricUnit;
  baseline7d: Baseline;
  baseline28d: Baseline28d;
  /** value - baseline7d.mean, 1 decimal. */
  deltaVs7d: number | null;
  /** Exactly 7 entries, oldest first; the last one is the dashboard date. */
  last7Days: DayValue[];
}

export type MetricUnit = "score" | "ms" | "bpm" | "level" | "ratio" | "seconds" | "steps" | "minutes";
export type FactorKey = "SLEEP" | "HRV" | "RESTING_HR" | "BODY_BATTERY" | "LOAD";
export type MissingReason = "NO_DATA" | "BASELINE_NOT_READY" | "NOT_ENOUGH_HISTORY";
export type ReadinessBand = "READY" | "MODERATE" | "TAKE_IT_EASY";

export interface HrvBand {
  lowUpper: number | null;
  balancedLow: number | null;
  balancedUpper: number | null;
}

/** ADR 0011 section 1: where a contributor sits against "your usual". Optional in the type only to tolerate old fixtures. */
export type RangeStatus = "IN_RANGE" | "BELOW" | "ABOVE" | "WARMING_UP" | "NO_DATA";
export interface FactorRange {
  status: RangeStatus;
  /** null when WARMING_UP. */
  low: number | null;
  high: number | null;
  source: "SD28" | "GARMIN_BALANCED" | "SAFE_RANGE" | null;
  /** >= 1 when WARMING_UP, else null. */
  nightsNeeded: number | null;
}

export interface ReadinessFactor {
  range?: FactorRange;
  key: FactorKey;
  status: "OK" | "MISSING";
  missingReason: MissingReason | null;
  weight: number;
  effectiveWeight: number;
  value: number | null;
  unit: MetricUnit;
  /** null when MISSING, and always for SLEEP/BODY_BATTERY. When OK: all members non-null. HRV: band. RESTING_HR: {baseline7d}. LOAD: {acute7d, chronic28dWeekly, safeMax}. */
  reference: Record<string, number> | null;
  subScore: number | null;
  contribution: number | null;
}

export interface Readiness {
  status: "OK" | "INSUFFICIENT_DATA";
  score: number | null;
  band: ReadinessBand | null;
  coverage: number;
  /** Always 5, in the order SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD. */
  factors: ReadinessFactor[];
}

/** ADR 0011 section 2: a long-window trend of one recovery metric. Direction is not a verdict. */
export type TrendMetric = "RESTING_HR" | "HRV" | "SLEEP_SCORE" | "SLEEP_DURATION" | "BODY_BATTERY_AT_WAKE";
export interface Trend {
  metric: TrendMetric;
  status: "OK" | "NOT_ENOUGH_DATA";
  recent: { mean: number | null; n: number };
  longTerm: { mean: number | null; n: number };
  delta: number | null;
  direction: "UP" | "DOWN" | "STABLE" | null;
  threshold: number | null;
}

export interface DashboardDay {
  /** ADR 0011 section 2: always 5 once the backend serves it. */
  trends?: Trend[];
  date: string;
  lastSyncedAt: string | null;
  readiness: Readiness;
  sleep: {
    /** ADR 0011 section 4: Garmin's feedback codes (open sets); null is the normal case. */
    feedback?: { score: string | null; insight: string | null } | null;
    score: Metric;
    duration: Metric;
    qualifier: "EXCELLENT" | "GOOD" | "FAIR" | "POOR" | (string & {}) | null;
    stages: {
      deepSeconds: number | null;
      lightSeconds: number | null;
      remSeconds: number | null;
      awakeSeconds: number | null;
    };
    needMinutes: { actual: number | null; baseline: number | null };
  };
  hrv: {
    lastNight: Metric;
    weeklyAvg: number | null;
    status: "POOR" | "LOW" | "UNBALANCED" | "BALANCED" | "NONE" | (string & {}) | null;
    band: HrvBand;
  };
  bodyBattery: {
    atWake: Metric;
    charged: number | null;
    drained: number | null;
    highest: number | null;
    lowest: number | null;
  };
  restingHeartRate: Metric;
  stress: {
    average: Metric;
    max: number | null;
    durations: {
      restSeconds: number | null;
      lowSeconds: number | null;
      mediumSeconds: number | null;
      highSeconds: number | null;
    };
  };
  activity: {
    steps: Metric;
    stepGoal: number | null;
    intensityMinutes: Metric;
    intensityMinutesBreakdown: { moderate: number | null; vigorous: number | null; goal: number | null };
  };
  /** acute7d/chronic28dWeekly are always numbers (0.0 without activities); only ratio is nullable (ADR 0004 R6, R7). */
  load: { acute7d: number; chronic28dWeekly: number; ratio: number | null };
  /** ADR 0007 §3 (day link): the workouts that started on `date` (local), oldest first; [] when none. */
  workouts: DayWorkout[];
  /** ADR 0008 §4: top 3 OK + CLEAR cards; null when date != today, [] when none. */
  insights: InsightCard[] | null;
  /** The check-in OF `date`; null when none. */
  checkin: CheckIn | null;
  /** ADR 0009 §7: the body entries of `date` (catalogue order); [] when none. Read-only here. */
  body: TodayEntry[];
  /** Exactly 14, oldest first; the last one is the dashboard date. */
  youVsGarmin: YouVsGarminDay[];
}

export interface DayWorkout {
  id: number;
  typeKey: string | null;
  name: string | null;
  startTimeLocal: string | null;
  durationSeconds: number | null;
}

/** GET /api/dashboard[?date=YYYY-MM-DD]. Without a date the backend uses today in its sync zone. */
export const getDashboard = (date?: string) =>
  getJson<DashboardDay>(date ? `/api/dashboard?date=${encodeURIComponent(date)}` : "/api/dashboard");

// --- Workout response view (ADR 0007 section 3) ---
// Unknown fields are ignored. typeKey and trainingEffectLabel are open Garmin strings: render them with formatCode.

export interface WorkoutSummary {
  id: number;
  name: string | null;
  /** null renders as "Other". */
  typeKey: string | null;
  /** ISO instant. */
  startTime: string;
  /** Local date-time without offset. */
  startTimeLocal: string | null;
  durationSeconds: number | null;
  distanceMeters: number | null;
  averageHeartRate: number | null;
  maxHeartRate: number | null;
  aerobicTrainingEffect: number | null;
  anaerobicTrainingEffect: number | null;
  trainingEffectLabel: string | null;
  trainingLoad: number | null;
  hasHeartRate: boolean;
  hasRoute: boolean;
}

export interface WorkoutTypeCount {
  typeKey: string;
  count: number;
}

export interface WorkoutList {
  /** Newest first. */
  workouts: WorkoutSummary[];
  /** Opaque cursor (ADR 0007 W3) when more exist, else null: pass it back verbatim as `before`; never parse it. */
  nextBefore: string | null;
  /** All time, count descending. */
  types: WorkoutTypeCount[];
}

export interface HeartRatePoint {
  /** Seconds from the workout's startTime. */
  t: number;
  bpm: number;
}

export interface WorkoutHeartRate {
  /** At most 300; [] when there is no series. */
  points: HeartRatePoint[];
  sampleCount: number;
  /** null when there is no zone row. */
  zones: { sport: string; floors: (number | null)[] } | null;
  /** Zones 1..5; the whole array is null when absent. */
  timeInZoneSeconds: (number | null)[] | null;
}

export interface WorkoutRecovery {
  garminRecoveryHeartRate: number | null;
  drop60s: number | null;
  drop120s: number | null;
}

export interface WorkoutOverlap {
  id: number;
  typeKey: string | null;
  name: string | null;
  startTime: string;
  startTimeLocal: string | null;
}

export interface MorningResponse {
  /** 1 or 2. */
  index: number;
  date: string;
  /** NOT_YET: the date is after today; readiness, the metrics and hrvBand are null, overlaps are still filled. */
  status: "OK" | "NOT_YET";
  readiness: { status: "OK" | "INSUFFICIENT_DATA"; score: number | null; band: ReadinessBand | null } | null;
  sleepScore: Metric | null;
  sleepDuration: Metric | null;
  hrv: Metric | null;
  hrvBand: HrvBand | null;
  restingHeartRate: Metric | null;
  bodyBatteryAtWake: Metric | null;
  overlaps: WorkoutOverlap[];
}

export interface ComparisonSession {
  id: number;
  startTimeLocal: string | null;
  current: boolean;
  durationSeconds: number | null;
  averageHeartRate: number | null;
  maxHeartRate: number | null;
  timeInZoneSeconds: (number | null)[] | null;
  aerobicTrainingEffect: number | null;
  anaerobicTrainingEffect: number | null;
  trainingLoad: number | null;
  nextMorning: {
    date: string;
    status: "OK" | "NOT_YET";
    readinessScore: number | null;
    readinessBand: ReadinessBand | null;
  } | null;
}

export interface WorkoutDetail {
  workout: WorkoutSummary & {
    endTime: string | null;
    calories: number | null;
    bodyBatteryDifference: number | null;
  };
  heartRate: WorkoutHeartRate;
  route: Route | null;
  /** ADR 0031 section 6: the stored "how did it go" answer, null when none (D79 section 3). */
  feel: Feel | null;
  recovery: WorkoutRecovery;
  response: {
    window: { start: string; end: string };
    /** The morning before morning 1 (M1 - 1), the starting point for the two mornings after (ADR 0007 W7). */
    before: { date: string; readiness: { status: "OK" | "INSUFFICIENT_DATA"; score: number | null; band: ReadinessBand | null } | null };
    /** Always 2: index 0 = morning 1, index 1 = morning 2. */
    mornings: MorningResponse[];
  };
  comparison: {
    typeKey: string | null;
    /** At most 10, oldest first; the current one has current: true. */
    sessions: ComparisonSession[];
    /** Means over the other sessions, 1 decimal; each null with fewer than 3 values. The whole object is null when typeKey is null (W10). */
    typical: {
      durationSeconds: number | null;
      averageHeartRate: number | null;
      maxHeartRate: number | null;
      aerobicTrainingEffect: number | null;
      anaerobicTrainingEffect: number | null;
      trainingLoad: number | null;
      nextMorningReadinessScore: number | null;
    } | null;
  };
}

export const WORKOUT_NOT_FOUND = "WORKOUT_NOT_FOUND";

/** GET /api/workouts?type=&before=&limit=. */
export function getWorkouts(options: { type?: string; before?: string; limit?: number } = {}) {
  const params = new URLSearchParams();
  if (options.type) params.set("type", options.type);
  if (options.before) params.set("before", options.before);
  if (options.limit !== undefined) params.set("limit", String(options.limit));
  const query = params.toString();
  return getJson<WorkoutList>(query ? `/api/workouts?${query}` : "/api/workouts");
}

/** GET /api/workouts/{id}. 404 WORKOUT_NOT_FOUND arrives as an ApiError with that code. */
export const getWorkout = (id: number | string) =>
  getJson<WorkoutDetail>(`/api/workouts/${encodeURIComponent(String(id))}`);

// --- What works for you + morning check-in (ADR 0008 section 4) ---
// Unknown fields are ignored. typeKey is an open Garmin string: render it with formatCode.

export type EffectMetric = "HRV" | "RESTING_HR" | "SLEEP_SCORE" | "SLEEP_DURATION" | "BODY_BATTERY_AT_WAKE";
export type InsightKind = "TYPE" | "RECOVERY" | "TIME_OF_DAY" | "BACK_TO_BACK";
export type InsightStatus = "OK" | "NOT_ENOUGH_DATA";
export type InsightStrength = "CLEAR" | "SMALL";
export type Valence = "BETTER" | "WORSE";
export type RecoveredBy = "MORNING_1" | "MORNING_2" | "NOT_WITHIN_2";
export type InsightGroupKey =
  | "ALL"
  | "MORNING_1"
  | "MORNING_2"
  | "MORNING"
  | "EVENING"
  | "BACK_TO_BACK"
  | "SINGLE";

export interface MetricEffect {
  metric: EffectMetric;
  sampleSize: number;
  /** 1 decimal, metric unit (sleep duration: seconds); null with fewer than minSessions values. */
  delta: number | null;
  /** 1 decimal; null with fewer than minSessions values. */
  effectSd: number | null;
  sameDirection: number | null;
}

export interface InsightHeadline {
  metric: EffectMetric;
  delta: number;
  effectSd: number;
  /** null for a SMALL effect. */
  valence: Valence | null;
}

export interface InsightGroup {
  key: InsightGroupKey;
  sessionCount: number;
  /** Always 5, in EffectMetric order. */
  effects: MetricEffect[];
}

export interface InsightSession {
  id: number;
  startTimeLocal: string;
  /** The group key for TIME_OF_DAY and BACK_TO_BACK cards, else null. */
  group: InsightGroupKey | null;
}

export interface InsightCard {
  /** "<kind>:<typeKey>", stable. */
  id: string;
  kind: InsightKind;
  typeKey: string;
  status: InsightStatus;
  /** null when NOT_ENOUGH_DATA. */
  strength: InsightStrength | null;
  sampleSize: number;
  excludedOverlap: number;
  /** null when NOT_ENOUGH_DATA. */
  headline: InsightHeadline | null;
  /** RECOVERY + OK only, else null. */
  recoveredBy: RecoveredBy | null;
  /** ADR 0008 amendment 2026-12-28 point 5: true only for the headline of a CLEAR card that falls on fixed days of the week. A missing field reads false. */
  fixedDays?: boolean;
  groups: InsightGroup[];
  /** Newest first. */
  sessions: InsightSession[];
}

export interface InsightsResponse {
  asOf: string;
  minSessions: number;
  /** Ranked; [] when no activity has a type. */
  cards: InsightCard[];
  /** ADR 0010 section 7: always present. */
  journal: JournalInsights;
}

/** ADR 0009 §7 `CheckIn`: energy only (soreness and areas moved to the body log). */
export interface CheckIn {
  date: string;
  /** 1..5 (1 = very low). */
  energy: number;
  updatedAt: string;
}

export interface CheckInToday {
  date: string;
  checkin: CheckIn | null;
}

export interface CheckInInput {
  energy: number;
}

export type Agreement = "SAME" | "YOU_HIGHER" | "YOU_LOWER";

export interface YouVsGarminDay {
  date: string;
  /** null when there is no check-in. */
  energy: number | null;
  /** null when readiness is INSUFFICIENT_DATA. */
  readinessScore: number | null;
  readinessBand: ReadinessBand | null;
  agreement: Agreement | null;
}

export const INVALID_CHECKIN = "INVALID_CHECKIN";

export const getInsights = () => getJson<InsightsResponse>("/api/insights");
export const getCheckinToday = () => getJson<CheckInToday>("/api/checkin/today");

/** PUT /api/checkin/today. 400 INVALID_CHECKIN arrives as an ApiError with that code (also 403/415 from the filter). */
export async function putCheckin(input: CheckInInput): Promise<CheckIn> {
  return call<CheckIn>("PUT", "/api/checkin/today", input, SAVE_TIMEOUT_MS);
}

/**
 * The check-in card sends one request per track at a time (v5 §13.5), so a request that never answers must end as a failed save
 * (`call`'s abort timer, the way the functions and the chat do it) or it would block its track for good.
 */
export const SAVE_TIMEOUT_MS = 10_000;

// ---------------------------------------------------------------------------------------------------------------
// Level 5 (ADR 0009 §7): the experience home, the body log, routes. Unknown fields are ignored; enums are UPPER_CASE;
// part ids are the §1 catalogue ids. Absent reason fields are omitted (optional here), not null.

export type BodyKind = "STIFF" | "SORE" | "PAIN";
export type BodySeverity = "MILD" | "MODERATE" | "BAD";
export type BodyTrend = "BETTER" | "SAME" | "WORSE";
export type BodyAnswer = "BETTER" | "SAME" | "WORSE" | "GONE";
export type BodyFlag = "BAD_PAIN" | "PERSISTENT" | "WORSENING";
export type CallLevel = "GO" | "NORMAL" | "EASY" | "REST";

export interface OnsetActivity {
  activityId: number;
  typeKey: string | null;
  name: string | null;
  startTimeLocal: string;
  source: "AUTO" | "TAGGED";
}

export interface OpenPart {
  part: string;
  kind: BodyKind;
  severity: BodySeverity;
  /** Onset date. */
  since: string;
  lastEntryDate: string;
  /** null = no answer yet. */
  trend: BodyTrend | null;
  source: "USER" | "CHECKIN";
  flags: BodyFlag[];
  onsetAfter: OnsetActivity[];
}

export interface TodayEntry {
  part: string;
  /** Both null when today's row only holds an answer. */
  kind: BodyKind | null;
  severity: BodySeverity | null;
  answer: BodyAnswer | null;
  ratingTagActivityId: number | null;
  answerTagActivityId: number | null;
  updatedAt: string;
}

export interface FollowUp {
  part: string;
  last: { date: string; kind: BodyKind; severity: BodySeverity };
  onsetAfter: OnsetActivity[];
  since: string;
}

export interface TagOption {
  activityId: number;
  typeKey: string | null;
  name: string | null;
  startTimeLocal: string;
}

export interface Body {
  /** Catalogue order (all four lists). */
  open: OpenPart[];
  today: TodayEntry[];
  followUps: FollowUp[];
  /** Newest first, at most 6. */
  tagOptions: TagOption[];
}

export interface RoutePoint {
  /** Metres east of the route's bounding box origin. */
  x: number;
  /** Metres north of it (y points north: flip for drawing). */
  y: number;
  /** Seconds from the start. */
  t: number;
  bpm: number | null;
  /** 0 = below zone 1, 1..5; null = no bpm or no zone row. */
  zone: number | null;
  speedMps: number | null;
}

export interface Route {
  pointCount: number;
  widthMeters: number;
  heightMeters: number;
  points: RoutePoint[];
}

export type CallReasonCode =
  | "SIGN_WORSE"
  | "COMPLAINT"
  | "LOAD_HIGH"
  | "ENERGY_LOW"
  | "HARD_YESTERDAY"
  | "READINESS"
  | "ALL_IN_LINE"
  | "REST_PAID_OFF"
  | "WEEK_CAREFUL"
  | "WEEK_FITTER";

export interface CallReason {
  code: CallReasonCode;
  effect: "LIMITS" | "SUPPORTS";
  cap: CallLevel | null;
  // SIGN_WORSE
  metric?: EffectMetric;
  value?: number;
  usual?: number;
  delta?: number;
  // COMPLAINT
  part?: string;
  kind?: BodyKind;
  severity?: BodySeverity;
  since?: string;
  trend?: BodyTrend | null;
  // LOAD_HIGH
  ratio?: number;
  // ENERGY_LOW
  energy?: number;
  // HARD_YESTERDAY
  activityId?: number;
  typeKey?: string | null;
  aerobicTrainingEffect?: number | null;
  anaerobicTrainingEffect?: number | null;
  // READINESS, REST_PAID_OFF
  score?: number;
  band?: ReadinessBand;
  // REST_PAID_OFF (ADR 0011 section 3)
  yesterdayBand?: ReadinessBand;
  // WEEK_CAREFUL, WEEK_FITTER (ADR 0020 section 4): the evidence rows that push the week's way, at most 2
  signals?: WeekSignal[];
  // WEEK_CAREFUL: true when the early warning (rolling 7 days) raised it, not the settled week
  early?: boolean;
}

export interface CallSign {
  metric: EffectMetric;
  verdict: "BETTER" | "WORSE" | "IN_LINE" | "NO_DATA";
  /** null when NO_DATA. */
  value: number | null;
  usual: number | null;
  delta: number | null;
}

export interface TodaysCall {
  status: "OK" | "INSUFFICIENT_DATA";
  /** null when INSUFFICIENT_DATA. */
  level: CallLevel | null;
  reasons: CallReason[];
  /** Always 5, EffectMetric order. */
  signs: CallSign[];
  /** ADR 0033 section 5.2: CHECKIN = decided from the check-in alone (no Garmin). Absent on an older server = GARMIN. */
  basis?: CallBasis;
}

export type CallBasis = "GARMIN" | "CHECKIN";

export interface PainObservation {
  date: string;
  outcome: BodyTrend;
  source: "AUTO" | "TAGGED";
  /** TAGGED only. */
  activityId: number | null;
}

export interface PainPattern {
  /** null = a day without a workout. */
  typeKey: string | null;
  status: "OK" | "NOT_ENOUGH_DATA";
  /** null when NOT_ENOUGH_DATA. */
  direction: "WORSE" | "BETTER" | "NO_PATTERN" | null;
  n: number;
  worse: number;
  same: number;
  better: number;
  tagged: number;
  auto: number;
  otherDays: { n: number; worse: number; same: number; better: number };
  /** ADR 0010 section 6: set (and typeKey null) when the pattern is "after <journal item>"; null for workout patterns. */
  journalItem: JournalItem | null;
  /** Newest 10, oldest first. */
  observations: PainObservation[];
}

export interface PainPartPatterns {
  part: string;
  open: boolean;
  observations: number;
  /** A typeKey, "NO_WORKOUT" for the null-type pattern, "JOURNAL:<ITEM>" for a journal pattern (ADR 0010 section 7), or null = no headline (B10). */
  headline: { worse: string | null; better: string | null };
  patterns: PainPattern[];
}

export interface Home {
  date: string;
  lastSyncedAt: string | null;
  checkin: CheckIn | null;
  body: Body;
  call: TodaysCall;
  painPatterns: { minObservations: number; parts: PainPartPatterns[] };
  /** ADR 0011 section 1: always 5 (SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD) once the backend serves it. */
  ranges?: (FactorRange & { key: FactorKey })[];
  /** ADR 0010 section 7: always present. */
  journal: Journal;
}

export const NO_BODY_ENTRY = "NO_BODY_ENTRY";
export const NO_FOLLOW_UP = "NO_FOLLOW_UP";

export const getHome = () => getJson<Home>("/api/home");

async function sendJson<T>(method: "PUT" | "DELETE", path: string, body?: unknown): Promise<T> {
  return request<T>(path, {
    method,
    ...(body === undefined ? {} : { headers: { "content-type": "application/json" }, body: JSON.stringify(body) }),
  });
}

const bodyPath = (part: string) => `/api/body/today/${encodeURIComponent(part)}`;

/** PUT /api/body/today/{part}: today's rating. Returns today's Body; re-read /api/home for the call and patterns. */
export const putBodyRating = (part: string, kind: BodyKind, severity: BodySeverity, tagActivityId: number | null = null) =>
  sendJson<Body>("PUT", bodyPath(part), { kind, severity, tagActivityId });

/** DELETE /api/body/today/{part}: 404 NO_BODY_ENTRY when today has no rating for it. */
export const deleteBodyRating = (part: string) => sendJson<Body>("DELETE", bodyPath(part));

/** PUT /api/body/today/{part}/follow-up: 409 NO_FOLLOW_UP when the part was not open before today. */
export const putFollowUp = (part: string, answer: BodyAnswer, tagActivityId: number | null = null) =>
  call<Body>("PUT", `${bodyPath(part)}/follow-up`, { answer, tagActivityId }, SAVE_TIMEOUT_MS);

// ---- Journal (ADR 0010 section 7) ----

export type JournalItem =
  | "SPORTS_MASSAGE"
  | "SAUNA"
  | "STRETCHING"
  | "PHYSIO"
  | "FOAM_ROLLING"
  | "COLD_EXPOSURE"
  | "ALCOHOL"
  | "LATE_CAFFEINE"
  | "LATE_MEAL"
  | "SCREEN_IN_BED"
  | "STRESSFUL_DAY"
  | "TRAVEL"
  | "ILL";
export type JournalGroup = "RECOVERY_CARE" | "LIFESTYLE" | "STRESS_MOOD";
export type JournalDayKey = "today" | "yesterday";
export type JournalMetric = EffectMetric | "DAY_STRESS" | "DAY_RECHARGE";
export type MomentKind = "RELAXED" | "STRESSFUL";

export interface JournalEntry {
  date: string;
  item: JournalItem;
  /** "HH:mm" local, or null. */
  time: string | null;
  /** Catalogue order; [] when none (always [] for items without body parts). */
  parts: string[];
  source: "USER" | "AUTO_CONFIRMED";
  momentId: string | null;
  updatedAt: string;
}

export interface JournalDay {
  date: string;
  /** Catalogue order. */
  entries: JournalEntry[];
}

export interface Moment {
  id: string;
  date: string;
  kind: MomentKind;
  eventType: "RECOVERY" | "NAP" | "STRESS";
  /** Local, no offset: "2026-11-21T15:10:00". */
  start: string;
  end: string;
  durationMinutes: number;
  /** Signed. */
  bodyBatteryImpact: number;
  heartRate: { mean: number; usual: number; delta: number } | null;
  labelOptions: JournalItem[];
}

export interface Journal {
  today: JournalDay;
  yesterday: JournalDay;
  /** Open moments, newest first. */
  moments: Moment[];
}

export interface JournalMetricEffect {
  metric: JournalMetric;
  sampleSize: number;
  delta: number | null;
  effectSd: number | null;
  sameDirection: number | null;
}

export interface JournalCard {
  /** "JOURNAL:<ITEM>". */
  id: string;
  item: JournalItem;
  status: InsightStatus;
  /** null when NOT_ENOUGH_DATA. */
  strength: InsightStrength | null;
  sampleSize: number;
  alsoWorkoutDays: number;
  /** null when NOT_ENOUGH_DATA; valence null when SMALL. */
  headline: { metric: JournalMetric; delta: number; effectSd: number; valence: Valence | null } | null;
  /** As on `InsightCard` (ADR 0008 amendment 2026-12-28 point 5); a missing field reads false. */
  fixedDays?: boolean;
  /** Always [WITH, WITHOUT]; effects always 7 in JournalMetric order. */
  groups: { key: "WITH" | "WITHOUT"; dayCount: number; effects: JournalMetricEffect[] }[];
  /** WITH dates, newest first. */
  days: string[];
}

export interface JournalInsights {
  minDays: number;
  /** Earliest entry date, null when nothing is logged (cards []). */
  startedOn: string | null;
  cards: JournalCard[];
}

export const NO_JOURNAL_ENTRY = "NO_JOURNAL_ENTRY";
export const NO_MOMENT = "NO_MOMENT";
export const INVALID_JOURNAL_ENTRY = "INVALID_JOURNAL_ENTRY";

/** PUT /api/journal/{day}/{item}: upsert; time and parts are replaced. Returns the full Journal. */
export const putJournalEntry = (day: JournalDayKey, item: JournalItem, input: { time?: string | null; parts?: string[] } = {}) =>
  sendJson<Journal>("PUT", `/api/journal/${day}/${item}`, { time: input.time ?? null, parts: input.parts ?? [] });

/** DELETE /api/journal/{day}/{item}: 404 NO_JOURNAL_ENTRY when absent. */
export const deleteJournalEntry = (day: JournalDayKey, item: JournalItem) => sendJson<Journal>("DELETE", `/api/journal/${day}/${item}`);

/** 404 NO_MOMENT when the moment is no longer open. */
export const labelMoment = (id: string, item: JournalItem, parts: string[] = []) =>
  sendJson<Journal>("PUT", `/api/journal/moments/${encodeURIComponent(id)}/label`, { item, parts });

export const dismissMoment = (id: string, reason: "NAP" | "OTHER" | null = null) =>
  sendJson<Journal>("PUT", `/api/journal/moments/${encodeURIComponent(id)}/dismiss`, { reason });

// --- History series (ADR 0013): fixed ranges for the explained charts and the small multiples ---

export type HistoryDays = 7 | 28 | 90 | 365;
export const HISTORY_DAYS: readonly HistoryDays[] = [7, 28, 90, 365];

export interface HistoryDay {
  date: string;
  /** null when readiness is not OK (then readinessStatus is the ADR 0004 status code). */
  readinessScore: number | null;
  readinessBand: ReadinessBand | null;
  readinessStatus: "OK" | "INSUFFICIENT_DATA" | (string & {});
  sleepScore: number | null;
  sleepSeconds: number | null;
  hrv: number | null;
  restingHr: number | null;
  bodyBatteryAtWake: number | null;
  /** 2 decimals. */
  loadRatio: number | null;
}

export interface History {
  from: string;
  to: string;
  /** One entry per calendar date from `from` to `to`, oldest first. */
  days: HistoryDay[];
  /** TODAY's ranges keyed by factor, identical to `/api/home` `ranges` (ADR 0011 §1); not a per-day band. */
  bands: Partial<Record<FactorKey, FactorRange>>;
}

/** GET /api/history?days=N, N in {7, 28, 90, 365}; ends at the server's today (ADR 0013). */
export const getHistory = (days: HistoryDays = 28) => getJson<History>(`/api/history?days=${days}`);

// --- How am I doing (ADR 0014): GET /api/status and GET /api/healing/{part} ---
// Codes and numbers only; every rule (lead, words, disagreement, fits) is the backend's. Unknown fields are ignored;
// an unknown code renders as the fallback (never crashes). Enums are exactly the ADR's closed sets.

export type Phase = "MORNING" | "AFTER_SESSION" | "EVENING";
export type NightStatus = "IN" | "PENDING" | "MISSING";
export type StressLevel = "REST" | "LOW" | "MEDIUM" | "HIGH";
export type AvailabilityStatus = "OK" | "NOT_IN_YET" | "LEARNING" | "NO_DATA";
export type Intensity = "LIGHT" | "MODERATE" | "HARD" | "UNKNOWN";
export type PerformingState = "BUILDING" | "HOLDING" | "LOWER" | "MUCH_MORE" | "NO_TRAINING";
export type RecoveryState = "RECOVERED" | "IN_PROGRESS" | "BEHIND";
export type SleepStressState = "GOOD" | "NEARLY_ENOUGH" | "SHORT" | "RESTLESS" | "BUSY";
export type HealingState = "NEW" | "IMPROVING" | "ON_TRACK" | "UNCHANGED" | "WORSE" | "SLOWER_THAN_USUAL" | "NEARLY_GONE";
export type LeadDomain = "RECOVERY" | "SLEEP_STRESS" | "PERFORMING" | "BODY" | "FEEL" | "NIGHT_PENDING" | "LEARNING" | "NONE";
export type Disagreement = "NONE" | "FEEL_HIGHER" | "FEEL_LOWER";
export type RecoveryMetric = "HRV" | "RESTING_HR" | "BODY_BATTERY_AT_WAKE";
export type ThenVsNowMetric = "RESTING_HR" | "HRV" | "VO2_MAX" | "SLEEP_DURATION" | "PAIN_DAYS";
export type Direction = "UP" | "DOWN" | "STABLE";

export interface Availability {
  status: AvailabilityStatus;
  /** LEARNING only, else null. */
  have: number | null;
  need: number | null;
  unit: "NIGHTS" | "DAYS" | null;
}

export interface SpotDay {
  date: string;
  severity: BodySeverity | null;
  answer: BodyAnswer | null;
}

export interface UsualDuration {
  low: number;
  median: number;
  high: number;
  episodes: number;
}

export interface Spot {
  part: string;
  kind: BodyKind;
  severity: BodySeverity;
  onsetSeverity: BodySeverity;
  since: string;
  /** Onset day = 1. */
  day: number;
  lastEntryDate: string;
  trend: BodyTrend | null;
  healingState: HealingState;
  /** null below 3 GONE episodes. */
  usual: UsualDuration | null;
  /** Closed episodes (GONE + LAPSED) of this part + onset kind. */
  earlierEpisodes: number;
  answeredToday: boolean;
  /** Onset..today, one per date; null entries on dates without a row. */
  days: SpotDay[];
  flags: BodyFlag[];
}

export interface FitItem {
  typeKey: string;
  intensity: Intensity;
  sessions56d: number;
}

export interface AvoidItem {
  typeKey: string;
  intensity: Intensity;
  because: "LEVEL" | "PATTERN";
  /** PATTERN only, else null. */
  part: string | null;
  kind: BodyKind | null;
}

export interface StatusVerdict {
  /** ADR 0009 §7 call, verbatim. */
  call: TodaysCall;
  baseLevel: "GO" | "NORMAL" | "EASY" | null;
  /** REST 1 · EASY 2 · NORMAL 3 · GO 4; null when level is null. */
  step: number | null;
  readiness: { status: "OK" | "INSUFFICIENT_DATA"; score: number | null; band: ReadinessBand | null };
  /** true when night.status != IN. */
  provisional: boolean;
  lead: {
    domain: LeadDomain;
    /** That domain's own code (FEEL: "LOW") | null. */
    state: string | null;
    /** BODY only. */
    part: string | null;
    /** RECOVERY only: the hard session ≤ 2 days back. */
    session: { activityId: number; typeKey: string | null; date: string } | null;
  };
  /** 0..2 ADR 0009 reasons from call.reasons, READINESS excluded, verbatim. */
  because: CallReason[];
  checkin: { done: boolean; energy: number | null; spotAnswers: { part: string; answer: BodyAnswer }[] };
  /** null = no energy today. */
  disagreement: Disagreement | null;
  fits: { ok: FitItem[]; avoid: AvoidItem[] };
}

export interface TodaySession {
  activityId: number;
  typeKey: string;
  start: string;
  end: string;
  durationMinutes: number;
  load: number | null;
  intensity: Intensity;
  label: string | null;
}

export interface PerformingDay {
  date: string;
  load: number;
  sessions: number;
  /** By load desc. */
  typeKeys: string[];
  acute7d: number | null;
  chronic28dWeekly: number | null;
}

export type WeekVerdict = "FITTER" | "STABLE" | "WATCH";
export type WeekSignal = "VO2_MAX" | "FITNESS_AGE" | "RESTING_HR" | "HRV" | "LOAD" | "RECOVERY";

/** One of the 6 evidence rows (ADR 0020 section 2), always in order VO2_MAX, FITNESS_AGE, RESTING_HR, HRV, LOAD, RECOVERY. */
export interface WeekEvidence {
  signal: WeekSignal;
  unit: string;
  now: number | null;
  /** The comparison value; null for LOAD and RECOVERY, and for a side without enough readings. */
  then: number | null;
  /** RECOVERY only: judged mornings; else null. */
  of: number | null;
  direction: Direction | null;
  valence: Valence | null;
  push: "FITTER" | "CAREFUL" | "NONE";
  judged: boolean;
  strong: boolean;
  /** LOAD only (null when the ratio is null). */
  acute7d: number | null;
  chronic28dWeekly: number | null;
}

/** ADR 0020 section 6: `performing.week`, always present. `early` is the rolling-7-days WATCH, only when settled is not WATCH. */
export interface PerformingWeek {
  /** The settled (last full ISO) week; null with availability LEARNING or NO_DATA. */
  verdict: WeekVerdict | null;
  availability: Availability;
  from: string;
  to: string;
  /** At most 2, empty for STABLE and null. */
  signals: WeekSignal[];
  /** Always 6. */
  evidence: WeekEvidence[];
  early: { verdict: "WATCH"; asOf: string; signals: WeekSignal[]; evidence: WeekEvidence[] } | null;
}

export interface Performing {
  state: PerformingState | null;
  availability: Availability;
  week: PerformingWeek;
  load7d: number;
  sessions7d: number;
  sessionsWithoutLoad7d: number;
  loadWeekAvg28d: number | null;
  /** null unless availability OK. */
  normalWeek: { low: number; median: number; high: number; weeks: number } | null;
  /** 9: eight past rolling weeks + the current, oldest first. */
  weeks: { end: string; load: number; sessions: number }[];
  /** Today's ended sessions, oldest first. */
  todaySessions: TodaySession[];
  /** 56, oldest first. */
  days: PerformingDay[];
  intensityMinutes7d: { total: number | null; goal: number | null };
  fitness: {
    /** null when no row. */
    vo2max: {
      value: number;
      sport: string;
      asOf: string;
      change12w: number | null;
      direction: Direction | null;
      /** 13 weekly points. */
      series: { date: string; value: number | null }[];
    } | null;
    fitnessAge: {
      value: number | null;
      chronologicalAge: number | null;
      achievable: number | null;
      asOf: string;
      change12w: number | null;
    } | null;
  };
  /** Garmin's open label set. */
  mix28d: { labels: { label: string; sessions: number }[]; unlabeled: number };
}

export interface RecoveryMetricRow {
  metric: RecoveryMetric;
  value: number | null;
  unit: string;
  /** ADR 0011 range, verbatim. */
  range: FactorRange;
  /** The ADR 0009 sign verdict of this metric. */
  sign: CallSign["verdict"];
  off: boolean;
  farOff: boolean;
  /** 7, oldest first. */
  last7: DayValue[];
}

export interface Recovery {
  state: RecoveryState | null;
  availability: Availability;
  keyMetric: RecoveryMetric | null;
  /** Always 3: HRV, RESTING_HR, BODY_BATTERY_AT_WAKE. */
  metrics: RecoveryMetricRow[];
  /** All open spots, served order (lastEntryDate desc, severity, catalogue). */
  spots: Spot[];
}

export interface SleepStress {
  state: SleepStressState | null;
  availability: Availability;
  /** null when night.status != IN. */
  night: {
    sleepMinutes: number | null;
    needMinutes: number | null;
    percentOfNeed: number | null;
    awakeMinutes: number | null;
    score: number | null;
    scoreRange: FactorRange | null;
  } | null;
  /** 7, oldest first. */
  last7: { date: string; sleepMinutes: number | null; needMinutes: number | null }[];
  debt7dMinutes: number | null;
  needTonightMinutes: number | null;
  /** Local "HH:mm". */
  usualWake: string | null;
  /** Local "HH:mm"; EVENING only. */
  bedtimeAround: string | null;
  /** null when no snapshot today. */
  stress: {
    avgSoFar: number;
    level: StressLevel;
    observedAt: string;
    usual: "ABOVE" | "IN_LINE" | "BELOW" | "NOT_ENOUGH_DATA";
    n: number;
  } | null;
  /** null when no sample today. */
  bodyBattery: { latest: number; at: string; today: { ts: string; level: number }[] } | null;
}

export interface EffectPoint {
  activityId: number;
  startTimeLocal: string;
  morning: string;
  group: InsightGroupKey;
  /** Headline metric unit, 1 decimal. */
  delta: number;
  z: number;
}

export interface ThenVsNow {
  metric: ThenVsNowMetric;
  unit: string;
  then: number | null;
  now: number | null;
  nThen: number;
  nNow: number;
  direction: Direction | null;
  valence: Valence | null;
}

/** ADR 0014 S16c: one sport of a Verloop week (`typeKey` verbatim, null = Overig); ordered sessions desc, distance desc, key. */
export interface VerloopSport {
  typeKey: string | null;
  sessions: number;
  /** Sum of the positive distances in whole metres; null when no session of that type has one. */
  distanceMeters: number | null;
  /** Sum of the non-null training loads, one decimal; null when none has one. */
  load: number | null;
}

export interface VerloopWeek {
  from: string;
  to: string;
  performingState: PerformingState | null;
  recoveredMornings: number;
  judgedMornings: number;
  shortNights: number;
  nights: number;
  /** S16c: always present, `[]` for a week without a session (an older server omits it: read as `[]`). */
  sports: VerloopSport[];
  /** ADR 0020: the week's verdict (past: at its Sunday; the current partial week: WATCH when `early`, else null). */
  fitness: WeekVerdict | null;
}

export interface Status {
  date: string;
  now: string;
  lastSyncedAt: string | null;
  phase: Phase;
  night: { status: NightStatus; expectedAround: string | null; expectedBasis: number };
  /** null when no row for D−1. */
  yesterday: {
    stressAvg: number | null;
    stressLevel: StressLevel | null;
    bodyBatteryEnd: number | null;
    bodyBatteryEndAt: string | null;
  } | null;
  learning: { active: boolean; day: number; fullAt: number };
  verdict: StatusVerdict;
  performing: Performing;
  recovery: Recovery;
  sleepStress: SleepStress;
  /** null when none qualifies. */
  effectOfTheDay: { card: InsightCard; points: EffectPoint[] } | null;
  /** Always 5: RESTING_HR, HRV, VO2_MAX, SLEEP_DURATION, PAIN_DAYS. */
  thenVsNow: ThenVsNow[];
  /** 8 ISO weeks, oldest first, last = current partial. */
  weeks: VerloopWeek[];
}

export interface HealingReport {
  date: string;
  kind: BodyKind | null;
  severity: BodySeverity | null;
  answer: BodyAnswer | null;
  sessionsThatDay: { activityId: number; typeKey: string | null; name: string | null }[];
}

export interface Healing {
  part: string;
  /** null when no open episode today. */
  open: Spot | null;
  /** The open episode's rows, oldest first; [] when open is null. */
  reports: HealingReport[];
  /** Newest first, max 20. */
  past: { since: string; until: string; days: number; kind: BodyKind; closedBy: "GONE" | "LAPSED" }[];
  usual: UsualDuration | null;
  /** The ADR 0009 painPatterns part entry; null when no observations. */
  patterns: PainPartPatterns | null;
}

export const INVALID_PART = "INVALID_PART";

export const getStatus = () =>
  getJson<Status>("/api/status").then((s) => {
    rememberStatus(s); // ADR 0048 R28: the spot page takes `provisional` from the last status any page read
    return s;
  });
/** 400 INVALID_PART for an unknown id; a part without rows is 200 with open null. */
export const getHealing = (part: string) => getJson<Healing>(`/api/healing/${encodeURIComponent(part)}`);

// --- Strength progression coach (ADR 0015 section 5): GET /api/strength and the exercise pages ---
// Codes and numbers only; the rules (when to add weight, which workout to update) are the backend's.

export type StrengthAdviceKind = "UPDATE_WORKOUT" | "ADD_WEIGHT" | "HOLD";
export type StrengthAdviceReason = "TARGET_REACHED" | "LIFTED_HEAVIER" | "PART_PAIN" | "PART_SORE" | "WEEK_CAREFUL";
export type StrengthTrend = "UP" | "FLAT" | "DOWN" | "NOT_ENOUGH";
export type StrengthSettingsSource = "SAVED" | "WORKOUT" | "DEFAULT";
export type StrengthRangeDays = 90 | 182 | 365;
export const STRENGTH_RANGE_DAYS: readonly StrengthRangeDays[] = [90, 182, 365];

export interface StrengthAdvice {
  /** KIND:exerciseKey:activityId. */
  id: string;
  kind: StrengthAdviceKind;
  reason: StrengthAdviceReason;
  exerciseKey: string;
  category: string;
  exerciseName: string | null;
  /** The Garmin workout the session ran; null for a free session. */
  workoutName: string | null;
  sessionDate: string;
  activityId: number;
  fromKg: number;
  toKg: number;
  evidence: { sets: number; repsPerSet: number[]; weightKg: number; repHigh: number };
  /** ADR 0016 section 6: the ADR 0009 part a HOLD is about; null for every other kind. */
  part: string | null;
}

export interface StrengthExerciseSummary {
  exerciseKey: string;
  category: string;
  exerciseName: string | null;
  sessions: number;
  lastDate: string;
  topKg: number | null;
  plannedKg: number | null;
  nextKg: number | null;
  trend: StrengthTrend;
  openAdvice: boolean;
  /** ADR 0015 K15/K16 (B19): pinned lifts come first in the served order; an older server omits the three fields. */
  pinned: boolean;
  /** K14: the latest session's estimated max in kg (Epley, half a kilo); null for bodyweight or sets above 12 reps. */
  e1rmKg: number | null;
  /** K16: the best set of each of the last 5 sessions, oldest first; filled only for pinned exercises, `[]` otherwise. */
  recent: StrengthRecentSet[];
}

/** One entry of `recent`: the best set of a session (`kg` null = bodyweight). */
export interface StrengthRecentSet {
  date: string;
  activityId: number;
  kg: number | null;
  reps: number;
  e1rmKg: number | null;
}

/** ADR 0015 (2026-12-26): a suggestion that is still a candidate and that the person marked done or dismissed. */
export interface StrengthDecidedAdvice {
  decision: "DONE" | "DISMISSED";
  advice: StrengthAdvice;
}

export interface Strength {
  advice: StrengthAdvice[];
  exercises: StrengthExerciseSummary[];
  /** In candidate order, at most 10; absent from an older server. */
  decided?: StrengthDecidedAdvice[];
}

export interface StrengthSettings {
  repLow: number;
  repHigh: number;
  sets: number;
  stepKg: number;
}

export interface StrengthSession {
  date: string;
  activityId: number;
  workoutName: string | null;
  topKg: number | null;
  plannedKg: number | null;
  volumeKg: number;
  sets: number;
  reps: number;
  repsPerSet: number[];
  targetReached: boolean;
  /** K14: the session's estimated max (its best set), null when no set qualifies. */
  e1rmKg: number | null;
}

export interface StrengthExercise {
  exerciseKey: string;
  category: string;
  exerciseName: string | null;
  from: string;
  to: string;
  settings: StrengthSettings & { source: StrengthSettingsSource };
  /** Ascending by date. */
  sessions: StrengthSession[];
  advice: StrengthAdvice[];
  /** K16 (B19): this exercise is pinned to the top of Kracht. */
  pinned: boolean;
}

export const UNKNOWN_EXERCISE = "UNKNOWN_EXERCISE";
/** K15: the sixth pin is refused (409). */
export const PIN_LIMIT = "PIN_LIMIT";
export const INVALID_SETTINGS = "INVALID_SETTINGS";
export const NO_ADVICE = "NO_ADVICE";

export const getStrength = () => getJson<Strength>("/api/strength");

const exercisePath = (key: string) => `/api/strength/exercises/${encodeURIComponent(key)}`;

/** 404 UNKNOWN_EXERCISE for a key without sessions; 400 for a `days` outside 90 / 182 / 365. */
export const getStrengthExercise = (key: string, days: StrengthRangeDays = 182) =>
  getJson<StrengthExercise>(`${exercisePath(key)}?days=${days}`);

/** 400 INVALID_SETTINGS outside the ADR bounds; 404 UNKNOWN_EXERCISE. Answers with the exercise (default range). */
export const putStrengthSettings = (key: string, settings: StrengthSettings) =>
  sendJson<StrengthExercise>("PUT", `${exercisePath(key)}/settings`, settings);

/** Back to the workout / default settings. Answers with the exercise (default range). */
export const deleteStrengthSettings = (key: string) => sendJson<StrengthExercise>("DELETE", `${exercisePath(key)}/settings`);

/** ADR 0015 K16: idempotent; 200 the exercise | 404 UNKNOWN_EXERCISE | 409 PIN_LIMIT (five are pinned already). No body. */
export const pinExercise = (key: string) => sendJson<StrengthExercise>("PUT", `${exercisePath(key)}/pin`);
/** Idempotent (also when not pinned); 200 the exercise | 404 UNKNOWN_EXERCISE. */
export const unpinExercise = (key: string) => sendJson<StrengthExercise>("DELETE", `${exercisePath(key)}/pin`);

const advicePath = (id: string) => `/api/strength/advice/${encodeURIComponent(id)}`;

/** Idempotent, the latest call wins: decided advice stays decidable. 404 NO_ADVICE only for an id that is not candidate advice at all (ADR 0015 K7). Answers with GET /api/strength. */
export const markAdviceDone = (id: string) => sendJson<Strength>("PUT", `${advicePath(id)}/done`);
export const dismissAdvice = (id: string) => sendJson<Strength>("PUT", `${advicePath(id)}/dismiss`);
/** Undo: forgets the decision; still 200 when there was none. */
export const undoAdvice = (id: string) => sendJson<Strength>("DELETE", advicePath(id));

// --- Pain-aware coach (ADR 0016 section 5): what helps the spots you log, the exercise library, Gedaan ---
// Codes and ids only; the rules (modes, which exercises, hold back) are the backend's, every sentence is the client's.

export type CoachMode = "STRETCH" | "GENTLE" | "REST";
export type ExerciseRole = "STRETCH" | "MOBILITY" | "STRENGTH";

export interface SuggestedExercise {
  id: string;
  role: ExerciseRole;
  /** English, as curated; never translated. */
  name: string;
  level: string;
  equipment: string | null;
  primaryMuscles: string[];
  /** The matching Garmin FIT exercise `CATEGORY.NAME`; null when there is no exact match. */
  garmin: string | null;
  /** Used as given (same origin, `/api/exercises/{id}/photos/0`). */
  photo: string;
  doneToday: boolean;
}

export interface SpotSuggestion {
  part: string;
  kind: BodyKind;
  severity: BodySeverity;
  since: string;
  mode: CoachMode;
  physio: boolean;
  recurring: boolean;
  /** Empty in REST mode. STRETCH / MOBILITY first, STRENGTH (recurring parts only) after. */
  exercises: SuggestedExercise[];
}

/** Strength advice held back because of a spot (also a HOLD advice row on Kracht). */
export interface HeldAdvice {
  adviceId: string;
  exerciseKey: string;
  part: string;
  kind: BodyKind;
  severity: BodySeverity;
  stayKg: number;
}

export interface BodySuggestions {
  date: string;
  spots: SpotSuggestion[];
  held: HeldAdvice[];
}

/** `open: false` and `spot: null` for a part with no open spot. */
export interface PartSuggestions {
  part: string;
  open: boolean;
  spot: SpotSuggestion | null;
  held: HeldAdvice[];
}

export interface Exercise {
  id: string;
  name: string;
  role: ExerciseRole;
  gentle: boolean;
  level: string;
  equipment: string | null;
  force: string | null;
  mechanic: string | null;
  primaryMuscles: string[];
  secondaryMuscles: string[];
  instructions: { en: string[]; nl: string[] };
  photos: string[];
  garmin: string | null;
  source: { library: string; commit: string };
}

export const getBodySuggestions = () => getJson<BodySuggestions>("/api/body/suggestions");

/** 400 INVALID_PART for an unknown id; a part with no open spot is 200 with `open: false`. */
export const getPartSuggestions = (part: string) => getJson<PartSuggestions>(`/api/body/suggestions/${encodeURIComponent(part)}`);

/** 404 UNKNOWN_EXERCISE. */
export const getExercise = (id: string) => getJson<Exercise>(`/api/exercises/${encodeURIComponent(id)}`);

const donePath = (id: string) => `/api/exercises/${encodeURIComponent(id)}/done`;

/** Idempotent. 400 INVALID_PART, 404 UNKNOWN_EXERCISE. Answers with GET /api/body/suggestions/{part}. */
export const markExerciseDone = (id: string, part: string) => sendJson<PartSuggestions>("PUT", donePath(id), { part });

/** Not used by the web UI (no undo control, ADR 0015 K9); here so the client covers the contract. */
export const undoExerciseDone = (id: string, part: string) => sendJson<PartSuggestions>("DELETE", `${donePath(id)}?part=${encodeURIComponent(part)}`);

// ---- Week planner, coach, integrations, weight (ADR 0021 section 9 + Rulings R3-R9) ----
// Times are local wall-clock "HH:mm" in the sync zone; instants are ISO UTC. Nullability exactly as the ADR examples.

export type PlanIntensity = "REST" | "EASY" | "NORMAL" | "HARD";
export type PlannedKind = "STRENGTH" | "RUN" | "BASKETBALL" | "YOGA" | "CYCLING" | "WALK" | "MOBILITY" | "SWIM" | "OTHER";
export type PlannedStatus = "PLANNED" | "DONE" | "SKIPPED" | "MOVED";
export type MealSlot = "BREAKFAST" | "LUNCH" | "DINNER" | "SNACK";
export type MealieSync = "NONE" | "PENDING" | "DONE" | "FAILED";
export type MealieItemStatus = "NONE" | "PENDING" | "DONE" | "FAILED";
export type PlanStatus = "GENERATING" | "DRAFT" | "FAILED" | "ACCEPTED";
export type PlanSource = "MODEL" | "FALLBACK";
/** R5: why a FALLBACK plan was made without the model. */
export type FallbackReason = "OFF" | "NOT_CONFIGURED" | "FAILED";
export type WeekView = "NONE" | "DRAFT" | "ACCEPTED";
/** `USER` (ADR 0021 R44, 2026-12-03): the person's own "Verplaats naar…"; its `change` holds only a `date`. */
export type ProposalTrigger = "T1" | "T2" | "T3" | "T4" | "CHAT" | "USER";
export type ProposalStatus = "OPEN" | "ACCEPTED" | "DISMISSED" | "EXPIRED";

export interface BusyInterval {
  start: string;
  end: string;
  /** ADR 0023 section 9: a PlannedKind name when the appointment names a sport; null/absent = plain busy. */
  sport?: string | null;
}

export interface PlannedWorkout {
  /** The plan row id; a stable NEGATIVE number for an occurrence item (`occurrenceId` set; ADR 0025 A17). */
  id: number;
  /** ADR 0025 A15: `fx:<date>:<HH:mm>` (fixed session derived without a plan) or `ov:<id>` (a one-day extra); null for a plan row. */
  occurrenceId: string | null;
  kind: PlannedKind;
  title: string;
  intensity: PlanIntensity;
  start: string;
  minutes: number;
  /** R18: null in a FALLBACK plan (the backend sends no server text there; the clients hide it). */
  why: string | null;
  status: PlannedStatus;
  /** Guardrail ids (G1..G9) that changed this item. */
  adjustedBy: string[];
  activityId: number | string | null;
  fixed: boolean;
  /** R9: set by a manual PATCH; auto-matching never changes a manual status. */
  statusManual: boolean;
  /** ADR 0026 section 4: the person's own workout this item plans (from a fixed session); absent/null = none. */
  workoutId: number | null;
  /** ADR 0022 F22: food around a long session; null (or absent on an older server) = none. */
  fuel?: WorkoutFuel | null;
}

export interface WorkoutFuel {
  beforeCarbsG: number;
  duringMinGPerHour: number;
  duringMaxGPerHour: number;
  afterCarbsG: number;
  afterProteinG: number;
}

export interface PlannedMeal {
  id: number;
  slot: MealSlot;
  recipeId: string;
  recipeName: string;
  servings: number;
  kcalPerServing: number | null;
  mealieStatus: MealieItemStatus;
  /** ADR 0022 F15.5: absent or false on a plan meal. */
  fixed?: false;
}

/** ADR 0022 F15.5: a fixed meal in a week day's `meals` (`recipeId` null; the server hides plan meals of that slot). */
export interface FixedWeekMeal {
  id: null;
  fixed: true;
  fixedMealId: string;
  slot: MealSlot;
  recipeId: null;
  recipeName: string;
  kcal: number;
}

export interface WeekDay {
  date: string;
  busy: BusyInterval[];
  allDayBusy: boolean;
  workouts: PlannedWorkout[];
  meals: (PlannedMeal | FixedWeekMeal)[];
  /** The check-in energy 1..5 of that day, null without a check-in. */
  checkinEnergy: number | null;
  /** Only on today. */
  callLevel: CallLevel | null;
  /** ADR 0022 F25.2: PLANNED on a weigh day (also a missed past one), DONE when a weigh-in of that date exists, null = not a weigh day; absent on an older server (= null). Never a weight. */
  weighIn?: "PLANNED" | "DONE" | null;
}

export interface WeekPlanInfo {
  id: number;
  status: PlanStatus;
  source: PlanSource;
  focus: string;
  createdAt: string;
  mealieSync: MealieSync;
  fallbackReason: FallbackReason | null;
  /** ADR 0051 section 6.3: a Sunday message points at this plan, so its door is not drawn (H21). Absent on an older server = false. */
  sunday?: boolean;
}

/**
 * ADR 0051 section 6.3: the one message about the week, on Vandaag. An unknown `kind` or `state` is drawn as nothing, so both are open
 * strings here (`lib/weekMessage.ts` reads them). `planId` only with PROPOSAL, `fixedCount` only with FIXED.
 */
export interface WeekMessage {
  kind: "PROPOSAL" | "EMPTY" | "FIXED" | "PAUSE" | (string & {});
  state: "OPEN" | "TAKEN" | "SKIPPED" | (string & {});
  planId: number | null;
  fixedCount: number | null;
  madeAt: string;
}

export interface ProposalChange {
  intensity: PlanIntensity | null;
  kind: PlannedKind | null;
  start: string | null;
  minutes: number | null;
  rest: boolean;
  /** R44: the new day (ISO date), only on a USER proposal; null/absent = the day stays. */
  date?: string | null;
}

/** R6: the accepted item as it is now. */
export interface ProposalWorkout {
  date: string;
  start: string;
  kind: PlannedKind;
  title: string;
  intensity: PlanIntensity;
  minutes: number;
}

export interface CoachProposal {
  id: number;
  workoutId: number;
  trigger: ProposalTrigger;
  status: ProposalStatus;
  source: PlanSource;
  change: ProposalChange;
  why: string;
  createdAt: string;
  workout: ProposalWorkout;
}

/** R4: `providerName` is the display name (null -> the clients say provider.unknown); the adapter id is never shown. */
export interface CoachAvailability {
  available: boolean;
  enabled: boolean;
  providerName: string | null;
}

export interface WeekResponse {
  week: string;
  from: string;
  to: string;
  view: WeekView;
  accepted: WeekPlanInfo | null;
  draft: WeekPlanInfo | null;
  days: WeekDay[];
  proposals: CoachProposal[];
  /** R6: the accepted plan's workouts for today, also while view=DRAFT. */
  acceptedToday: PlannedWorkout[];
  coach: CoachAvailability;
  /** ADR 0051 section 6.3: next week on a Sunday, this week on a Monday, with help on; null otherwise. Absent on an older server = null. */
  message?: WeekMessage | null;
}

/** ADR 0051 section 6.3, `reopen`: something happened to the plan already / the answer was not today. */
export const PLAN_IN_USE = "PLAN_IN_USE";
export const UNDO_OVER = "UNDO_OVER";
export const DRAFT_EXISTS = "DRAFT_EXISTS";
export const PAST_WEEK = "PAST_WEEK";
export const NOT_A_DRAFT = "NOT_A_DRAFT";
export const NOT_ACCEPTED = "NOT_ACCEPTED";
export const PROPOSAL_CLOSED = "PROPOSAL_CLOSED";
/** R44 move: 409 when the item already has an OPEN proposal, 422 when the day breaks a guardrail or the plan week. */
export const PROPOSAL_OPEN = "PROPOSAL_OPEN";
export const MOVE_NOT_VALID = "MOVE_NOT_VALID";

export interface WeightPoint {
  date: string;
  kg: number;
  avg7Kg: number | null;
  /** ADR 0033 section 5.3: the day's winning reading. Absent on an older server = GARMIN. */
  source?: "GARMIN" | "MANUAL";
}

export interface Weight {
  latestKg: number | null;
  latestDate: string | null;
  avg7Kg: number | null;
  changePerWeekKg: number | null;
  /** ADR 0022 F24.10: why there is no change per week; null when there is one. Absent on an older server = not known. */
  noTrend?: "FEW" | "SHORT" | "NOISY" | null;
  goalKg: number | null;
  goalSource: "GARMIN" | "PROFILE" | null;
  /** ADR 0040 R1: Garmin's own goal whatever the profile holds; null when Garmin has none. Absent on an older server = null. */
  garminGoalKg?: number | null;
  /** ADR 0048 R35: the distance between `latestKg` and `goalKg` as the screens round them (one decimal, never negative); null without one of the two. Absent on an older server = null. */
  toGoalKg?: number | null;
  /** ADR 0048 R35: the goal is reached or passed, by the profile's direction, judged on the same rounded numbers; null exactly when `toGoalKg` is. Absent on an older server = null. */
  goalReached?: boolean | null;
  points: WeightPoint[];
  /** ADR 0033 section 9: true while the Garmin mode is not CONNECTED. Absent on an older server = false. */
  canEnter?: boolean;
  /** ADR 0036 section 5: null with no composition day in the last 90 days. Absent on an older server = null. */
  composition?: WeightComposition | null;
}

/** ADR 0036 section 5. Unknown verdict/course strings: the page draws no block. */
export interface WeightComposition {
  latestDate: string;
  fatKg: number;
  fatPct: number;
  muscleKg: number;
  /** null when verdict = UNCLEAR */
  fatChangePerWeekKg: number | null;
  muscleChangePerWeekKg: number | null;
  verdict:
    | "GAIN_MOSTLY_LEAN"
    | "GAIN_MIXED"
    | "GAIN_MOSTLY_FAT"
    | "LOSS_MOSTLY_FAT"
    | "LOSS_MIXED"
    | "LOSS_MOSTLY_LEAN"
    | "STEADY"
    | "STEADY_FAT_DOWN"
    | "STEADY_FAT_UP"
    | "UNCLEAR";
  course: "FITS" | "PARTLY" | "DIFFERS" | null;
  /** ADR 0037 section 3: the latest composition day's body water %, null when that reading had none. Absent on an older server = null. */
  waterPct?: number | null;
  /** Every composition day of the last 90 days, oldest first. Absent on an older server = no charts. */
  points?: WeightCompositionPoint[];
}

export interface WeightCompositionPoint {
  date: string;
  fatKg: number;
  muscleKg: number;
  waterPct: number | null;
}

export type IntegrationStatus = "OK" | "PENDING" | "FAILED";

export interface CalendarFeed {
  id: number;
  label: string;
  status: IntegrationStatus;
  /** UNREACHABLE | NOT_ICS | TOO_LARGE | HTTP_<status>, null when fine. */
  errorCode: string | null;
  lastFetchedAt: string | null;
  /** ADR 0023: ICS link, or a device source pushed by the iPhone/iPad app (no URL, no secret). */
  kind: "ICS" | "DEVICE";
  /** DEVICE: last push older than 72 h (decided by the server); ICS: always false. */
  stale: boolean;
  /** DEVICE: the app install's id; ICS: null. */
  installId: string | null;
}

export interface MealieStatus {
  configured: boolean;
  baseUrl: string | null;
  status: IntegrationStatus | null;
  errorCode: string | null;
  recipeCount: number | null;
  lastFetchedAt: string | null;
}

export interface Integrations {
  secretsReady: boolean;
  /** R15.1/R21/R22: only when secretsReady=false: key dir unwritable, key file damaged, or a malformed env key. */
  secretsReason?: "UNWRITABLE" | "INVALID_KEY_FILE" | "INVALID_ENV_KEY" | null;
  calendar: { feeds: CalendarFeed[] };
  mealie: MealieStatus;
  coach: { provider: string; available: boolean; enabled: boolean; providerName: string | null };
}

export const INVALID_URL = "INVALID_URL";
export const TOO_MANY_FEEDS = "TOO_MANY_FEEDS";
export const SECRETS_KEY_MISSING = "SECRETS_KEY_MISSING";
export const MEALIE_TOKEN_REJECTED = "MEALIE_TOKEN_REJECTED";
export const MEALIE_UNREACHABLE = "MEALIE_UNREACHABLE";
export const INVALID_PROFILE = "INVALID_PROFILE";

/** ADR 0021 section 5 `fixed_sessions[].weekday`: java.time.DayOfWeek names (R17). */
export type Weekday = "MONDAY" | "TUESDAY" | "WEDNESDAY" | "THURSDAY" | "FRIDAY" | "SATURDAY" | "SUNDAY";
export const WEEKDAYS: readonly Weekday[] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];

export interface FixedSession {
  weekday: Weekday;
  start: string;
  minutes: number;
  kind: PlannedKind;
  intensity: PlanIntensity;
  title: string;
  /** ADR 0026 section 4 and B9: the workout this session plans; a new session is sent with null, `null` removes the link. */
  workoutId: number | null;
}

/** ADR 0022 F15.1: one item of a fixed meal (each S1-valid). */
export interface FixedMealItem {
  name: string;
  amount: number;
  unit: FoodUnit;
  kcal: number;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  /** ADR 0022 F27: grams of alcohol for exactly this amount; absent = null = none. */
  alcoholG?: number | null;
  /** ADR 0041 V15: the known fibre, vitamins and minerals for exactly this amount (wire ids); absent or null = none known. */
  micros?: Record<string, number> | null;
  /** ADR 0042 section 6: the NOVA group of this item; absent or null = unknown. */
  nova?: Nova | null;
}

/** ADR 0042 section 6: where a NOVA group came from (USER only on stored entries and fixed meals; a client reads an unknown source as no chip). */
export type NovaSource = "OFF" | "ESTIMATE" | "USER";

/** ADR 0042 section 6: `group` 1..4; null = unknown (absent on an older server reads the same). */
export interface Nova {
  group: number;
  source: NovaSource;
}

/** ADR 0042 section 7: the day's share of ultra-processed food, counted by the server (clients never sum). `percent` is null while `knownKcal` is 0. */
export interface NovaDay {
  state: "NONE" | "PARTIAL" | "FULL";
  counted: number;
  kcal: number;
  knownKcal: number;
  upfKcal: number;
  percent: number | null;
  knownPercent: number;
}

/** ADR 0022 F15.1: a meal eaten the same way on set weekdays. `id` is assigned by the server to a meal sent without one. */
export interface FixedMeal {
  id?: string;
  slot: MealSlot;
  name: string;
  weekdays: Weekday[];
  items: FixedMealItem[];
  /** F15.9, read-only (server-set, never sent): the date from which the meal applies; null on a meal not saved yet. */
  since: string | null;
  /** F15.9, read-only (never sent): the day it was made from, null when not made from a logged day. */
  madeFrom: string | null;
}

/** A fixed meal as the PUT carries it: without the read-only fields. */
export type FixedMealOut = Omit<FixedMeal, "since" | "madeFrom">;

/** PUT body: `fixedMeals` is optional (F15.9: the general profile form leaves it out, absent keeps the stored list). */
export type CoachProfileWrite = Omit<CoachProfile, "fixedMeals"> & { fixedMeals?: FixedMealOut[] };

export interface CoachProfile {
  enabled: boolean;
  intakeDone: boolean;
  goalText: string;
  weightGoalKg: number | null;
  weightGoalDate: string | null;
  sessionsPerWeek: number | null;
  fixedSessions: FixedSession[];
  earliest: string;
  latestEnd: string;
  bufferMinutes: number;
  mealSlots: MealSlot[];
  dislikes: string;
  notes: string;
  /** R5: stored from the `language` of /draft and /messages; round-tripped untouched on PUT. */
  language: "nl" | "en";
  /** R15.4 (read-only): when the user dismissed the first-time setup; round-tripped untouched on PUT. */
  setupDismissedAt: string | null;
  /** ADR 0022 section 5: kg per week, 0 = hold weight; GET always sends it, PUT may omit it (= keep). */
  weightPaceKgPerWeek: WeightPace;
  /** ADR 0022 F23: null = not chosen yet (computed as HOLD); absent on an older server (pace 0 = HOLD, else LOSE). PUT absent keeps it. */
  weightDirection?: WeightDirection | null;
  /** ADR 0022 F22: the carb guide switch; GET sends it, PUT absent keeps it (absent on an older server). */
  carbGuide?: boolean;
  /** ADR 0022 F25 / D80: the planned weigh days, ISO weekdays 1-7 (distinct, sorted), [] = no plan; absent on an older server (= no plan, no editor). */
  weighDays?: number[];
  /** ADR 0022 F15: GET always sends it. The general profile form leaves it out of its PUT (absent keeps the stored list); only the fixed-meal actions send it (F15.9). */
  fixedMeals: FixedMeal[];
}

export type ChatRole = "USER" | "COACH";
/** R5: TOOL_LIMIT replies are rendered as chat.toolLimit, the text ignored. */
export type ChatKind = "TEXT" | "TOOL_LIMIT";

export interface CoachMessage {
  id: number;
  role: ChatRole;
  text: string;
  createdAt: string;
  proposalIds: number[];
  /** R20.3: on every message, GET included; TOOL_LIMIT is rendered as chat.toolLimit. */
  kind: ChatKind;
  /** ADR 0025 section 5: the cards the coach prepared for this reply (empty when none). */
  actions: ActionCard[];
  /** ADR 0025 section 3/5: navigation links with server-rendered labels (empty when none). */
  links: CoachLink[];
  /** ADR 0029 section 5: the person sent a photo with this message (a small marker; the photo is never stored or shown). */
  photo?: boolean;
}

export type ActionStatus = "OPEN" | "DONE" | "DISMISSED" | "FAILED";
/** ADR 0025 section 5: texts are rendered by the server; `doneText` is null while OPEN; `refresh` names what to re-read after DONE. */
export interface ActionCard {
  id: number;
  kind: string;
  status: ActionStatus;
  title: string;
  lines: string[];
  confirmLabel: string;
  dismissLabel: string;
  doneText: string | null;
  refresh: string[];
}
export interface CoachLink {
  route: string;
  label: string;
}
export const ACTION_NOT_FOUND = "ACTION_NOT_FOUND";
export const ACTION_CLOSED = "ACTION_CLOSED";
export const ACTION_INVALID = "ACTION_INVALID";
/** 200 {action} (DONE) | 404 ACTION_NOT_FOUND | 409 ACTION_CLOSED | 422 ACTION_INVALID (the card is FAILED; the ProblemDetail carries it in `action`, see {@link ApiError.action}). */
export const acceptAction = (id: number) => call<{ action: ActionCard }>("POST", `/api/coach/actions/${id}/accept`);
/** 200 {action} (DISMISSED) | 404 ACTION_NOT_FOUND | 409 ACTION_CLOSED. */
export const dismissAction = (id: number) => call<{ action: ActionCard }>("POST", `/api/coach/actions/${id}/dismiss`);

export interface CoachMessages {
  messages: CoachMessage[];
  hasMore: boolean;
}

export interface CoachReply {
  reply: CoachMessage;
  proposals: CoachProposal[];
}

export const COACH_KEY_REJECTED = "COACH_KEY_REJECTED";
export const COACH_UNREACHABLE = "COACH_UNREACHABLE";
export const ENV_MANAGED = "ENV_MANAGED";
export const COACH_DISABLED = "COACH_DISABLED";
export const COACH_UNAVAILABLE = "COACH_UNAVAILABLE";
export const COACH_DAILY_LIMIT = "COACH_DAILY_LIMIT";
export const COACH_FAILED = "COACH_FAILED";
/** POST /api/coach/messages waits for the model (up to its 90 s timeout): 120 s here (ADR 0021 section 9). */
export const CHAT_TIMEOUT_MS = 120_000;

/**
 * Like {@link request} for the plan endpoints: an empty answer (202, 204) is `undefined` instead of an unreadable body,
 * and `timeoutMs` aborts a request that waits too long (the chat turn); a timeout is a network error without a status.
 */
async function call<T>(method: "GET" | "POST" | "PUT" | "PATCH" | "DELETE", path: string, body?: unknown, timeoutMs?: number): Promise<T> {
  const controller = timeoutMs ? new AbortController() : null;
  const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;
  try {
    // the timer covers the body read too: a body that stalls after the headers ends as a failed request
    return await callOnce<T>(method, path, body, controller);
  } finally {
    if (timer) clearTimeout(timer);
  }
}

async function callOnce<T>(method: "GET" | "POST" | "PUT" | "PATCH" | "DELETE", path: string, body: unknown, controller: AbortController | null): Promise<T> {
  let res: Response;
  try {
    res = await apiFetch(path, {
      method,
      cache: "no-store",
      ...(body === undefined ? {} : { headers: { "content-type": "application/json" }, body: JSON.stringify(body) }),
      ...(controller ? { signal: controller.signal } : {}),
    });
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (!res.ok) {
    let code: string | null = null;
    let field: string | null = null;
    let action: ActionCard | null = null;
    try {
      const problem = (await res.json()) as { code?: unknown; field?: unknown; action?: unknown };
      if (typeof problem.code === "string") code = problem.code;
      if (typeof problem.field === "string") field = problem.field;
      if (typeof problem.action === "object" && problem.action !== null && typeof (problem.action as ActionCard).id === "number") action = problem.action as ActionCard;
    } catch {
      // no usable body
    }
    throw new ApiError(T().day.api.requestFailed(res.status), res.status, code, null, field, action);
  }
  if (res.status === 204 || res.status === 202) {
    try {
      return (await res.json()) as T;
    } catch {
      return undefined as T;
    }
  }
  try {
    return (await res.json()) as T;
  } catch {
    throw new ApiError(T().day.api.invalidResponse, res.status);
  }
}

export const getWeek = (week?: string) => call<WeekResponse>("GET", week ? `/api/week?week=${encodeURIComponent(week)}` : "/api/week");
/** 202 {planId} | 409 DRAFT_EXISTS | 400 PAST_WEEK. `language` is the current UI language (R5). */
export const postWeekDraft = (week: string, language: "nl" | "en") => call<{ planId: number }>("POST", "/api/week/draft", { week, language });
/** 200 week response | 409 NOT_A_DRAFT. */
export const acceptPlan = (id: number) => call<WeekResponse>("POST", `/api/week/plans/${id}/accept`);
export const discardPlan = (id: number) => call<void>("POST", `/api/week/plans/${id}/discard`);
/** ADR 0051 H24, "Niet deze week": 204 (also when it was discarded already) | 404 PLAN_NOT_FOUND | 409 NOT_A_DRAFT (taken elsewhere). */
export const skipPlan = (id: number) => call<void>("POST", `/api/week/plans/${id}/skip`);
/** ADR 0051 H25, the undo of one answer: 200 week response | 404 PLAN_NOT_FOUND | 409 NOT_A_DRAFT, UNDO_OVER, DRAFT_EXISTS, PLAN_IN_USE. */
export const reopenPlan = (id: number, answer: "TAKEN" | "SKIPPED") => call<WeekResponse>("POST", `/api/week/plans/${id}/reopen`, { answer });
/** ADR 0051 H24, "Bekijk in Week": 204; a lost one costs nothing but one possible "ignored". */
export const lookedPlan = (id: number) => call<void>("PUT", `/api/week/plans/${id}/looked`);
/** R7: 202 | 409 NOT_ACCEPTED; re-sends only the meals not yet DONE. */
export const retryMealieSync = (id: number) => call<void>("POST", `/api/week/plans/${id}/mealie-sync`);
export type WorkoutStatusChoice = "DONE" | "SKIPPED" | "PLANNED";
export const patchWorkoutStatus = (id: number, status: WorkoutStatusChoice) => call<PlannedWorkout>("PATCH", `/api/week/workouts/${id}`, { status });
/** ADR 0025 A15: 200 workout | 404 unknown id | 400 bad status. The id contains ':' so it is URL-encoded. */
export const patchOccurrenceStatus = (occurrenceId: string, status: WorkoutStatusChoice) =>
  call<PlannedWorkout>("PATCH", `/api/week/occurrences/${encodeURIComponent(occurrenceId)}`, { status });
/** Sets the status of a day item: the occurrences route when `occurrenceId` is set (ADR 0025 A17), else the plan row route. */
export const patchItemStatus = (item: Pick<PlannedWorkout, "id" | "occurrenceId">, status: WorkoutStatusChoice) =>
  item.occurrenceId !== null ? patchOccurrenceStatus(item.occurrenceId, status) : patchWorkoutStatus(item.id, status);
/**
 * ADR 0021 R44: the person picks a day for a planned session. 200 = the week response with an OPEN `USER` proposal (nothing
 * is applied yet) | 409 PROPOSAL_OPEN | 409 NOT_ACCEPTED | 404 PLANNED_WORKOUT_NOT_FOUND | 422 MOVE_NOT_VALID.
 */
export const moveItem = (id: number, date: string) => call<WeekResponse>("POST", `/api/week/workouts/${id}/move`, { date });
/** 200 week response | 409 PROPOSAL_CLOSED. */
export const acceptProposal = (id: number) => call<WeekResponse>("POST", `/api/coach/proposals/${id}/accept`);
export const dismissProposal = (id: number) => call<void>("POST", `/api/coach/proposals/${id}/dismiss`);

// ---- Workout builder and focus (ADR 0026 section 5) ----

export type TemplateKind = "STRENGTH" | "MOBILITY" | "PLYOMETRIC" | "RUN" | "MIXED";

/** One step of a workout. Exactly one of reps / holdSeconds / durationSeconds is set. `photos` (a count) and `instructions` only for library steps (exerciseId set), on GET one. */
export interface WorkoutStep {
  exerciseId: string | null;
  name: string;
  garmin: string | null;
  sets: number;
  reps: number | null;
  holdSeconds: number | null;
  durationSeconds: number | null;
  perSide: boolean;
  weightKg: number | null;
  restSeconds: number;
  /** The coach's own instructions when the step is not from the library. */
  how: string | null;
  /** What it gains, in the person's language. */
  why: string;
  photos?: number;
  instructions?: string[];
  /** ADR 0026 B13 (GET one): the body part word of an open spot this step loads, else null. */
  loadsSpot?: string | null;
}

export interface WorkoutTemplate {
  id: number;
  name: string;
  kind: TemplateKind;
  minutes: number;
  focusId: number | null;
  /** ADR 0026 B1: the focus it serves (id and topic), null without one. */
  focus: { id: number; topic: string } | null;
  /** ADR 0026 B1: the fixed sessions that point to it. */
  schedule: { weekday: Weekday; start: string }[];
  steps: WorkoutStep[];
  createdAt: string;
  updatedAt: string;
}

/** PATCH body: `steps` is the whole array when given. */
export interface WorkoutTemplatePatch {
  name?: string;
  minutes?: number;
  steps?: WorkoutStep[];
}

export interface CoachFocus {
  id: number;
  topic: string;
  conclusion: string;
  status: "ACTIVE" | "CLOSED";
  /** YYYY-MM-DD */
  reviewOn: string;
  createdAt: string;
  outcome: string | null;
  closedAt: string | null;
}

export const INVALID_WORKOUT = "INVALID_WORKOUT";
const templatePath = (id: number) => `/api/workouts/templates/${encodeURIComponent(String(id))}`;

/** `lang` picks the instruction language (B1; the server default is the profile's). */
export const getWorkoutTemplates = () => call<{ workouts: WorkoutTemplate[] }>("GET", `/api/workouts/templates?lang=${getLang()}`);
/** 404 WORKOUT_NOT_FOUND when it does not exist (any more). */
export const getWorkoutTemplate = (id: number) => call<WorkoutTemplate>("GET", `${templatePath(id)}?lang=${getLang()}`);
/** 200 | 400 INVALID_WORKOUT (+ `field` on the ApiError) | 404. */
export const patchWorkoutTemplate = (id: number, patch: WorkoutTemplatePatch) => call<WorkoutTemplate>("PATCH", templatePath(id), patch);
/** 204; fixed sessions pointing to it lose their `workoutId`. */
export const deleteWorkoutTemplate = (id: number) => call<void>("DELETE", templatePath(id));
export const getFocus = () => call<{ focus: CoachFocus[] }>("GET", "/api/coach/focus");
export const closeFocus = (id: number, outcome?: string) => call<CoachFocus>("POST", `/api/coach/focus/${encodeURIComponent(String(id))}/close`, outcome ? { outcome } : {});

export async function getWeight(): Promise<Weight> {
  const w = await call<Weight>("GET", "/api/weight");
  if (typeof w.canEnter === "boolean") entryOpen = w.canEnter; // section 9: canEnter is true exactly when the mode is not CONNECTED
  return w;
}

// ---- Without a Garmin (ADR 0033 sections 1, 5, 9) ----

/** Derived per request, never stored (section 1). */
export type GarminMode = "CONNECTED" | "PENDING" | "NONE";

/** The four switches (ADR 0033 section 3.1, ADR 0034 section 1.1: Energie is the fourth); the coach is not one (its consent is the only way). */
export type FunctionName = "week" | "food" | "weight" | "energy";
/** `why.code` of a row (section 3.6); `n` is null for the codes without a count. */
export type FunctionWhyCode = "FOOD_DAYS" | "WEIGH_INS" | "FOUND" | "FOOD_NONE" | "WEIGHT_NONE" | "WAITING" | "NO_KEY";
export interface FunctionRow {
  on: boolean;
  why: { code: FunctionWhyCode; n: number | null } | null;
}
/** ADR 0034 section 9: `NONE` = never agreed, `CURRENT` = the current text (`energie-1`), `OUTDATED` = an older text. */
export type EnergyConsentState = "NONE" | "CURRENT" | "OUTDATED";
export interface EnergyRow {
  on: boolean;
  /** Always null for Energie (no reason line). */
  why: null;
  consent: EnergyConsentState;
}
/** The twelve parts of the coach consent, in the server's order (section 3.4). */
export type CoachSend = "RECOVERY" | "FEEL" | "WORKOUTS" | "WEIGHT" | "SPOTS" | "JOURNAL" | "GOALS" | "FREE_TIME" | "RECIPES" | "FOOD" | "ESTIMATES" | "CHAT";
/** `coachOff` names the off functions in the order WEEK, FOOD, WEIGHT. */
export type CoachOff = "WEEK" | "FOOD" | "WEIGHT";

/**
 * ADR 0051 section 6.1: help with planning. `on` is the stored answer (also while Weekplan is off), `chosen` = answered at least once, `ask` = the
 * server wants the one question asked now, `nextOn` = the date of the next Sunday 18:00 (server's local date). `paused` = no proposal comes
 * until "Weer sturen" (three ignored in a row, H20; missing = false, an older server).
 */
export interface PlanningView {
  on: boolean;
  chosen: boolean;
  ask: boolean;
  nextOn: string;
  paused?: boolean;
}

/** GET /api/functions (ADR 0033 section 9). */
export interface FunctionsView {
  garmin: GarminMode;
  garminAnswer: "YES" | "NO" | null;
  fixed: boolean;
  week: FunctionRow;
  food: FunctionRow;
  weight: FunctionRow;
  /** ADR 0034 section 9. An older server sends none: it is read as `{on: false, why: null, consent: "NONE"}`. */
  energy: EnergyRow;
  coach: { on: boolean };
  onCount: number;
  /** ADR 0034 section 9: `onCount` counts the old four; this one counts all five ("x van 5"). Absent on an older server: `onCount`. */
  onCountAll: number;
  /** Client-side, not on the wire: set by `parseFunctionsView` when the server sent no `onCountAll` (an older server counts four). */
  countsFour?: boolean;
  coachSends: CoachSend[];
  coachOff: CoachOff[];
  /** ADR 0051 section 6.1. Missing = an older server (or an odd value): no question, no row, nothing sent (H11). */
  planning?: PlanningView;
}

type FunctionsListener = (view: FunctionsView | null) => void;
const functionsListeners = new Set<FunctionsListener>();

const COACH_OFFS: readonly string[] = ["WEEK", "FOOD", "WEIGHT"];
const isRow = (r: unknown): boolean => typeof r === "object" && r !== null && typeof (r as { on?: unknown }).on === "boolean";

/**
 * The contract check of a /api/functions body (ADR 0033 sections 9 and E58): a body that is not the view (an odd proxy
 * answer) is null, which counts like a failed read. Unknown off-names are dropped; unknown consent parts stay (E60).
 */
export function parseFunctionsView(v: unknown): FunctionsView | null {
  if (typeof v !== "object" || v === null) return null;
  const o = v as Partial<Record<keyof FunctionsView, unknown>>;
  if (o.garmin !== "CONNECTED" && o.garmin !== "PENDING" && o.garmin !== "NONE") return null;
  if (!isRow(o.week) || !isRow(o.food) || !isRow(o.weight) || !isRow(o.coach)) return null;
  if (!Array.isArray(o.coachSends) || !Array.isArray(o.coachOff)) return null;
  const energy = o.energy as Partial<EnergyRow> | undefined;
  const consent = energy?.consent === "CURRENT" || energy?.consent === "OUTDATED" ? energy.consent : "NONE";
  const p = o.planning as Partial<PlanningView> | null | undefined;
  const planning: PlanningView | undefined =
    typeof p === "object" && p !== null && typeof p.on === "boolean" && typeof p.chosen === "boolean" && typeof p.ask === "boolean" && typeof p.nextOn === "string"
      ? { on: p.on, chosen: p.chosen, ask: p.ask, nextOn: p.nextOn, ...(p.paused === true ? { paused: true } : {}) }
      : undefined;
  return {
    ...(v as FunctionsView),
    planning,
    // ADR 0034 section 9 compatibility: an older server has no Energie (off, no consent) and counts four
    energy: { on: isRow(energy) && energy?.on === true, why: null, consent },
    onCountAll: typeof o.onCountAll === "number" ? o.onCountAll : (o.onCount as number),
    ...(typeof o.onCountAll === "number" ? {} : { countsFour: true }),
    // E60: an unknown consent part is kept (the card then says the full ADR 0021 text); only non-strings go
    coachSends: (o.coachSends as unknown[]).filter((p): p is CoachSend => typeof p === "string"),
    coachOff: (o.coachOff as unknown[]).filter((p): p is CoachOff => typeof p === "string" && COACH_OFFS.includes(p)),
  };
}

/** The shared function store (lib/functions.ts) hears every applied answer of /api/functions: a view, or null for a failed read. */
export function onFunctionsRead(listener: FunctionsListener): () => void {
  functionsListeners.add(listener);
  return () => void functionsListeners.delete(listener);
}

// E58: every functions request (GET or PUT) takes the next number when it is sent; an answer is applied only when it is
// newer than the last applied one and, for a GET, no PUT was sent after that GET.
let fnSeq = 0;
let fnApplied = 0;
let fnLastPut = 0;
let functionsFlight: { seq: number; promise: Promise<FunctionsView> } | null = null;
/** A read that waits longer than this is a failed read (all on). */
export const FUNCTIONS_TIMEOUT_MS = 10_000;

function applyFunctions(seq: number, view: FunctionsView | null): void {
  if (seq <= fnApplied) return;
  fnApplied = seq;
  functionsListeners.forEach((l) => l(view));
}

/**
 * GET /api/functions: a caller that comes while a read is in flight joins it (the shell, the Functies page and the
 * no-Garmin screens never double up), unless a write was sent after that read started (it would answer with the state
 * from before the write). Rejects on any non-200, timeout or odd body; the store is told.
 */
export function getFunctions(): Promise<FunctionsView> {
  if (functionsFlight && functionsFlight.seq > fnLastPut) return functionsFlight.promise;
  const seq = ++fnSeq;
  const promise = call<unknown>("GET", "/api/functions", undefined, FUNCTIONS_TIMEOUT_MS).then(
    (raw) => {
      const v = parseFunctionsView(raw);
      if (seq > fnLastPut) applyFunctions(seq, v);
      if (!v) throw new ApiError(T().day.api.invalidResponse, 200);
      return v;
    },
    (e: unknown) => {
      if (seq > fnLastPut) applyFunctions(seq, null);
      throw e;
    },
  );
  const flight = { seq, promise };
  void promise.then(
    () => undefined,
    () => undefined,
  ).then(() => {
    if (functionsFlight === flight) functionsFlight = null;
  });
  functionsFlight = flight;
  return promise;
}

/** A write's 200 is the view: it goes into the store like a read's (E58). Anything else rejects and changes nothing. */
async function writeFunctions(path: string, body: unknown): Promise<FunctionsView> {
  const seq = ++fnSeq;
  fnLastPut = seq;
  const v = parseFunctionsView(await call<unknown>("PUT", path, body, FUNCTIONS_TIMEOUT_MS));
  if (!v) throw new ApiError(T().day.api.invalidResponse, 200);
  applyFunctions(seq, v);
  return v;
}

/**
 * E63: the flow's preview is handed the view the flow already holds (no read). It goes through the same contract check and
 * the same counter as a read; an odd value changes nothing. Returns whether it was applied.
 */
export function pushFunctionsView(raw: unknown): boolean {
  const v = parseFunctionsView(raw);
  if (!v) return false;
  fnLastPut = ++fnSeq; // a read still on its way is older than what the flow just pushed
  applyFunctions(fnLastPut, v);
  return true;
}

/** After a sign-out or a change of user: an answer still on its way is for the previous person and is dropped. */
export function discardFunctionsInFlight(): void {
  fnApplied = fnSeq;
  functionsFlight = null;
}

/** PUT /api/functions/{name} {on}: 200 the view, applied to the store. 400 INVALID_PARAMETER. */
export const putFunction = (name: FunctionName, on: boolean) => writeFunctions(`/api/functions/${name}`, { on });
/** PUT /api/functions/planning {on} (ADR 0051 section 6.1): 200 the view, applied to the store. Callers send it only when the last view had `planning`. */
export const putPlanning = (on: boolean) => writeFunctions("/api/functions/planning", { on });
/** PUT /api/functions/planning/asked {friday} (ADR 0051 H8): 200 the view, applied to the store. 400 INVALID_PARAMETER for a date that is not a Friday. */
export const putPlanningAsked = (friday: string) => writeFunctions("/api/functions/planning/asked", { friday });
/** PUT /api/functions/garmin {answer: NO}: 200 the view, applied to the store; 409 GARMIN_CONNECTED while a key is stored. */
export const answerNoGarmin = () => writeFunctions("/api/functions/garmin", { answer: "NO" });
/** PUT /api/functions/garmin {answer}: step 1's Ja / Nee (ADR 0033 section 2.3); the 200 view goes into the store; 409 GARMIN_CONNECTED. */
export const answerGarmin = (answer: "YES" | "NO") => writeFunctions("/api/functions/garmin", { answer });

// ---- Energie: consent, settings, wipe, display (ADR 0034 sections 2, 9; E8a) ----

/** The error codes the Energie writes answer with (ADR 0034 section 9). */
export const ENERGY_CONSENT_REQUIRED = "ENERGY_CONSENT_REQUIRED";
export const CONSENT_VERSION_MISMATCH = "CONSENT_VERSION_MISMATCH";
export const ENERGY_OFF = "ENERGY_OFF";
/** GET/POST /api/energy/consent. */
export interface EnergyConsent {
  version: string;
  acceptedVersion: string | null;
  acceptedAt: string | null;
}
export const getEnergyConsent = () => call<EnergyConsent>("GET", "/api/energy/consent");
/** 200 the same shape; 400 CONSENT_VERSION_MISMATCH (the text changed: read again and show it). */
export const postEnergyConsent = (version: string) => call<EnergyConsent>("POST", "/api/energy/consent", { version });

/** GET/PUT /api/energy/settings. */
export interface EnergySettings {
  heartRateMedication: boolean | null;
  threshold: number;
  /** ADR 0034 section 20: the switch for questions about moments that stand out. Absent on an older server: no switch then. */
  questions?: boolean;
  /** ADR 0035 section 12.7: the switch for something small at a very low score. Absent on an older server: no switch then. */
  exercises?: boolean;
}
export const getEnergySettings = () => call<EnergySettings>("GET", "/api/energy/settings");
/** An absent key keeps the stored value; an explicit null clears `heartRateMedication`. 400 ENERGY_SETTINGS_INVALID, 409 ENERGY_CONSENT_REQUIRED. */
export const putEnergySettings = (patch: Partial<EnergySettings>) => call<EnergySettings>("PUT", "/api/energy/settings", patch);
/** DELETE /api/energy: 204, also when nothing is stored (ADR 0034 section 2.3). */
export const deleteEnergy = () => call<void>("DELETE", "/api/energy");

/** GET/PUT /api/display. `startScreen` is the effective value (TODAY while Energie is off), `storedStartScreen` the stored one. */
export type ColourMode = "SYSTEM" | "DARK" | "LIGHT";
export type AccentChoice = "VOLT" | "FLARE" | "PULSE";
/**
 * V5-2 (ADR 0034 section 17): `colourMode` and `accent`. A server older than V5-2 sends neither key: lib/display.ts reads
 * that as SYSTEM and VOLT, never as an error.
 */
export interface DisplayView {
  largeText: boolean;
  startScreen: "TODAY" | "ENERGY";
  storedStartScreen: "TODAY" | "ENERGY";
  colourMode: ColourMode;
  accent: AccentChoice;
}
export const getDisplayView = () => call<DisplayView>("GET", "/api/display");
/** An absent key keeps the stored value. 409 ENERGY_OFF for `startScreen: "ENERGY"` while Energie is off; 400 DISPLAY_INVALID. */
export const putDisplayView = (patch: { largeText?: boolean; startScreen?: "TODAY" | "ENERGY"; colourMode?: ColourMode; accent?: AccentChoice }) =>
  call<DisplayView>("PUT", "/api/display", patch);

// ---- Energie: the day, the log and the check (ADR 0034 sections 4, 5, 9; E8b) ----

/** The six fixed categories, in the grid's order (ADR 0034 section 4.3). */
export const ENERGY_CATEGORIES = ["VISIT", "GROCERIES", "THERAPY", "NAP", "REST", "SCREEN"] as const;
export type EnergyCategory = (typeof ENERGY_CATEGORIES)[number];
/** The twelve pictures of an own category (ADR 0034 section 4.4). */
export const ENERGY_ICONS = ["WALK", "HOUSE", "CAR", "PEOPLE", "PHONE", "BOOK", "MUSIC", "PLANT", "FOOD", "SPORT", "CALENDAR", "STAR"] as const;
export type EnergyIcon = (typeof ENERGY_ICONS)[number];
export type EnergyState = "CONSENT_MISSING" | "NO_GARMIN" | "NO_DATA_YET" | "OK";
export type EnergyComparison = "BELOW" | "WITHIN" | "ABOVE";

/** The error codes of the Energie log and check (ADR 0034 section 9; `field` on a 400 names the value). */
export const MOMENT_INVALID = "MOMENT_INVALID";
export const CATEGORY_NOT_FOUND = "CATEGORY_NOT_FOUND";
export const CATEGORY_INVALID = "CATEGORY_INVALID";
export const CATEGORY_LIMIT = "CATEGORY_LIMIT";
export const CATEGORY_EXISTS = "CATEGORY_EXISTS";

/** One logged moment of the day (also the 200 body of its PUT, which adds `date`). */
export interface EnergyMoment {
  id: string;
  category: EnergyCategory | null;
  ownCategory: number | null;
  /** ISO-8601 instant, UTC. */
  at: string;
  minutes: number | null;
  /**
   * The moment's effect on the curve (ADR 0034 section 9, E9): null = too few readings around it; absent (undefined) = not known
   * (a PUT answer, an optimistic tap, an older server): nothing is said then.
   */
  effect?: EnergyMomentEffect | null;
  /** ADR 0034 section 20.9: the moment names a question (it answers one). False from an older server. */
  asked: boolean;
}
/** The kinds of a question (ADR 0034 section 20.1; a high heart rate is not one). */
export const QUESTION_KINDS = ["DOWN", "UP", "NAP", "REST", "STRESS"] as const;
export type EnergyQuestionKind = (typeof QUESTION_KINDS)[number];
/** One open question about a moment that stands out (ADR 0034 section 20.9); `before` and `after` are null for the kinds from the watch. */
export interface EnergyQuestion {
  id: string;
  kind: EnergyQuestionKind;
  /** ISO-8601 instants, UTC. */
  start: string;
  end: string;
  before: number | null;
  after: number | null;
}
/** `before` and `after` are line levels; `usualDelta` and `extra` are null without 7 usual days. */
export interface EnergyMomentEffect {
  before: number;
  after: number;
  delta: number;
  usualDelta: number | null;
  extra: number | null;
}
export type OutlookState = "WAITING" | "LEARNING" | "READY";
export type OutlookLevel = "LOWER" | "USUAL" | "HIGHER";
export const OUTLOOK_SIGNALS = ["SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE"] as const;
export type OutlookSignal = (typeof OUTLOOK_SIGNALS)[number];
/** The morning outlook of the day (ADR 0034 section 10.1): three words and no score. */
export interface EnergyOutlook {
  state: OutlookState;
  level: OutlookLevel | null;
  signals: { key: OutlookSignal; cmp: EnergyComparison | null; excluded: boolean }[];
  likeToday: { days: number; lowestMedian: number; lowestAtMedian: string } | null;
  learningDays: number | null;
}
export interface EnergyOwnCategory {
  id: number;
  name: string;
  icon: EnergyIcon;
}
export interface EnergyCheck {
  /** 1 Niet moe ... 5 Uitgeput: higher = more tired. */
  level: number;
  overLimit: boolean | null;
  answeredAt: string;
}
/** ADR 0035 section 1: the three parts, in screen order. In code a "battery"; the UI says Lichaam, Gevoel, Hoofd. */
export const BATTERY_PARTS = ["BODY", "FEELING", "MIND"] as const;
export type BatteryPart = (typeof BATTERY_PARTS)[number];
/** One of the date's nine statements; `key` is stable forever and is what is stored. `answer` 0 (klopt niet) ... 4 (klopt helemaal), null = open. */
export interface BatteryItem {
  key: string;
  battery: BatteryPart;
  anchor: boolean;
  answer: number | null;
}
/** The `batteries` object of a day and the 200 body of its PUT (ADR 0035 section 5.3). `items` are the date's statements in screen order: clients never compute them. */
export interface Batteries {
  editable: boolean;
  items: BatteryItem[];
  /** Per part 0, 25, 50, 75 or 100, null = not enough answers (two on a date of nine statements, one on a date of three). */
  scores: Record<BatteryPart, number | null>;
  overLimit: boolean | null;
  /** Stored answers + 1 when the over-limit question is answered (0 to `total`). */
  answered: number;
  total: number;
  complete: boolean;
  updatedAt: string | null;
  /** ADR 0035 section 12.5: something small at a very low score. Left out = none (also an old server, or a part, state or number this client does not know). */
  exercise?: BatteryExercise;
}
/** The states of the exercise the server serves (ADR 0035 section 12.5); what the client sends is `OPENED`, `NOT_NOW`, `NEVER` or `OFFERED` (the undo). */
export const EXERCISE_STATES = ["OFFERED", "OPENED", "NOT_NOW", "NEVER"] as const;
export type ExerciseState = (typeof EXERCISE_STATES)[number];
export interface BatteryExercise {
  part: BatteryPart;
  /** 1 to 4: which of the part's four. */
  number: number;
  state: ExerciseState;
}
export interface EnergyRows {
  sleepMinutes: number | null;
  sleep: EnergyComparison | null;
  restingHr: number | null;
  restingHrCmp: EnergyComparison | null;
  hrv: number | null;
  hrvCmp: EnergyComparison | null;
  stressAvg: number | null;
  stress: EnergyComparison | null;
}
/** `GET /api/energy/day` (ADR 0034 section 9; with E9 also `outlook` and per-moment `effect`). */
export interface EnergyDay {
  date: string;
  state: EnergyState;
  consentVersion: string;
  threshold: number;
  now: { level: number; at: string; ageMinutes: number; stale: boolean } | null;
  usual: { low: number | null; high: number | null; days: number; valid: boolean; comparison: EnergyComparison | null } | null;
  wake: { level: number; usualMean: number | null; days: number; comparison: EnergyComparison | null } | null;
  lowest: { level: number; at: string } | null;
  /**
   * `firstOwnAt` (ADR 0034 D13): the time of the first own sample in the line; null for GARMIN and when there is no own point.
   * Absent (undefined) from an older server: the chart then connects nothing over an hour.
   */
  curve: { source: "GARMIN" | "MIXED" | null; points: { at: string; level: number }[]; firstOwnAt?: string | null };
  moments: EnergyMoment[];
  /** Every own category a moment of the day uses, archived ones too. */
  ownCategories: (EnergyOwnCategory & { archived: boolean })[];
  /** The date's old `fatigue_check` row (read only since ADR 0035); shown as "Moeheid: ...". */
  check: EnergyCheck | null;
  /** ADR 0035 section 5.3: null on an old day with only the old answer, on a past date without a day row, and from an older server (no card then). */
  batteries: Batteries | null;
  rows: EnergyRows | null;
  heartRateMedication: boolean | null;
  /** `RESTING_HR` and `HRV` while the medication answer is yes. */
  greyed: string[];
  /** The morning outlook; null with NO_GARMIN, CONSENT_MISSING and from an older server. */
  outlook: EnergyOutlook | null;
  /**
   * ADR 0034 section 22: `{ at: "HH:mm" }` = probably under the limit around then, `{ at: null }` = within the hour, `null` = nothing to say.
   * Absent (an older server) or anything else: null, nothing is drawn.
   */
  lookAhead: { at: string | null } | null;
  /** ADR 0034 section 20.9: at most two, by `start`. Absent (undefined) from an older server: no dots then. Kinds this client does not know are left out. */
  questions?: EnergyQuestion[];
  /**
   * ADR 0035 section 11.7: "HH:mm" of the evening reminder, present only when there is a question to ask (today, `batteries` not null, the answer NULL).
   * Absent from an older server: no block then.
   */
  askReminderAt?: string;
}

const isStr = (v: unknown): v is string => typeof v === "string";
const isNum = (v: unknown): v is number => typeof v === "number" && Number.isFinite(v);
const numOrNull = (v: unknown): number | null => (isNum(v) ? v : null);
const cmpOrNull = (v: unknown): EnergyComparison | null => (v === "BELOW" || v === "WITHIN" || v === "ABOVE" ? v : null);
const rec = (v: unknown): Record<string, unknown> | null => (typeof v === "object" && v !== null && !Array.isArray(v) ? (v as Record<string, unknown>) : null);

/** Reads one moment object (a day's list entry or a PUT answer); null when it is not one. */
export function parseEnergyMoment(v: unknown): EnergyMoment | null {
  const o = rec(v);
  if (!o || !isStr(o.id) || !isStr(o.at) || Number.isNaN(Date.parse(o.at))) return null;
  const category = (ENERGY_CATEGORIES as readonly unknown[]).includes(o.category) ? (o.category as EnergyCategory) : null;
  const ownCategory = isNum(o.ownCategory) ? o.ownCategory : null;
  if ((category === null) === (ownCategory === null)) return null;
  return { id: o.id, category, ownCategory, at: o.at, minutes: numOrNull(o.minutes), ...("effect" in o ? { effect: parseMomentEffect(o.effect) } : {}), asked: o.asked === true };
}

/** The `questions` of a day body: undefined when the key is absent (an older server); an entry of a kind or shape this client does not know is left out. */
function parseQuestions(v: unknown): EnergyQuestion[] | undefined {
  if (!Array.isArray(v)) return undefined;
  const seen = new Set<string>();
  return v.flatMap((x): EnergyQuestion[] => {
    const q = rec(x);
    if (!q || !isStr(q.id) || !isStr(q.start) || !isStr(q.end) || Number.isNaN(Date.parse(q.start)) || Number.isNaN(Date.parse(q.end))) return [];
    if (!(QUESTION_KINDS as readonly unknown[]).includes(q.kind)) return [];
    // a question that cannot be drawn or answered is left out: no time span, a second one with the same id, a level kind without both levels
    if (Date.parse(q.end) <= Date.parse(q.start) || seen.has(q.id)) return [];
    if ((q.kind === "DOWN" || q.kind === "UP") && !(isNum(q.before) && isNum(q.after))) return [];
    seen.add(q.id);
    return [{ id: q.id, kind: q.kind as EnergyQuestionKind, start: q.start, end: q.end, before: numOrNull(q.before), after: numOrNull(q.after) }];
  });
}

function parseMomentEffect(v: unknown): EnergyMomentEffect | null {
  const o = rec(v);
  if (!o || !isNum(o.before) || !isNum(o.after) || !isNum(o.delta)) return null;
  return { before: o.before, after: o.after, delta: o.delta, usualDelta: numOrNull(o.usualDelta), extra: numOrNull(o.extra) };
}

/** The outlook of a day body; null when absent or not one (a state this client does not know says nothing). */
function parseOutlook(v: unknown): EnergyOutlook | null {
  const o = rec(v);
  if (!o || (o.state !== "WAITING" && o.state !== "LEARNING" && o.state !== "READY")) return null;
  const like = rec(o.likeToday);
  return {
    state: o.state,
    level: o.level === "LOWER" || o.level === "USUAL" || o.level === "HIGHER" ? o.level : null,
    signals: Array.isArray(o.signals)
      ? (o.signals as unknown[]).flatMap((s) => {
          const r = rec(s);
          const key = (OUTLOOK_SIGNALS as readonly unknown[]).includes(r?.key) ? (r?.key as OutlookSignal) : null;
          return r && key ? [{ key, cmp: cmpOrNull(r.cmp), excluded: r.excluded === true }] : [];
        })
      : [],
    likeToday: like && isNum(like.days) && isNum(like.lowestMedian) && isStr(like.lowestAtMedian) ? { days: like.days, lowestMedian: like.lowestMedian, lowestAtMedian: like.lowestAtMedian } : null,
    learningDays: numOrNull(o.learningDays),
  };
}

/** `lookAhead` of a day body: a local "HH:mm", null (within the hour), or nothing; any other shape says nothing. */
function parseLookAhead(v: unknown): { at: string | null } | null {
  const o = rec(v);
  if (!o || !("at" in o)) return null;
  if (o.at === null) return { at: null };
  return isStr(o.at) && /^\d{2}:\d{2}$/.test(o.at) ? { at: o.at } : null;
}

/** Reads one check object (a day's `check` or the PUT answer); null when it is not one. */
export function parseEnergyCheck(v: unknown): EnergyCheck | null {
  const o = rec(v);
  if (!o || !isNum(o.level) || o.level < 1 || o.level > 5) return null;
  return { level: o.level, overLimit: typeof o.overLimit === "boolean" ? o.overLimit : null, answeredAt: isStr(o.answeredAt) ? o.answeredAt : "" };
}

/** Reads a `batteries` object (a day's or the PUT answer); null when it is not one (the card is then not drawn). */
export function parseBatteries(v: unknown): Batteries | null {
  const o = rec(v);
  const s = rec(o?.scores);
  if (!o || !s || typeof o.editable !== "boolean" || typeof o.complete !== "boolean" || !Array.isArray(o.items) || o.items.length === 0) return null;
  const items: BatteryItem[] = [];
  for (const raw of o.items as unknown[]) {
    const r = rec(raw);
    const part = (BATTERY_PARTS as readonly unknown[]).includes(r?.battery) ? (r?.battery as BatteryPart) : null;
    const answer = r && (r.answer === null || (isNum(r.answer) && Number.isInteger(r.answer) && r.answer >= 0 && r.answer <= 4)) ? (r.answer as number | null) : undefined;
    if (!r || !isStr(r.key) || !part || answer === undefined) return null;
    items.push({ key: r.key, battery: part, anchor: r.anchor === true, answer });
  }
  const ex = rec(o.exercise);
  const exPart = (BATTERY_PARTS as readonly unknown[]).includes(ex?.part) ? (ex?.part as BatteryPart) : null;
  const exState = (EXERCISE_STATES as readonly unknown[]).includes(ex?.state) ? (ex?.state as ExerciseState) : null;
  const exNumber = ex && isNum(ex.number) && Number.isInteger(ex.number) && ex.number >= 1 && ex.number <= 4 ? ex.number : null;
  const exercise: BatteryExercise | null = exPart && exState && exNumber !== null ? { part: exPart, number: exNumber, state: exState } : null;
  return {
    ...(exercise ? { exercise } : {}),
    editable: o.editable,
    items,
    scores: { BODY: numOrNull(s.BODY), FEELING: numOrNull(s.FEELING), MIND: numOrNull(s.MIND) },
    overLimit: typeof o.overLimit === "boolean" ? o.overLimit : null,
    answered: numOrNull(o.answered) ?? 0,
    total: numOrNull(o.total) ?? items.length + 1, // the list's length + the over-limit question
    complete: o.complete,
    updatedAt: isStr(o.updatedAt) ? o.updatedAt : null,
  };
}

/**
 * The contract check of a `GET /api/energy/day` body: anything that is not the day is null (a failed read). A state without
 * a curve, a `now` or rows (NO_GARMIN, NO_DATA_YET, CONSENT_MISSING) gets null / empty values, so the screen never reads
 * a missing key.
 */
export function parseEnergyDay(v: unknown): EnergyDay | null {
  const o = rec(v);
  if (!o || !isStr(o.date) || !isStr(o.consentVersion)) return null;
  if (o.state !== "CONSENT_MISSING" && o.state !== "NO_GARMIN" && o.state !== "NO_DATA_YET" && o.state !== "OK") return null;
  const now = rec(o.now);
  const usual = rec(o.usual);
  const wake = rec(o.wake);
  const lowest = rec(o.lowest);
  const curve = rec(o.curve);
  const rows = rec(o.rows);
  const points = Array.isArray(curve?.points)
    ? (curve.points as unknown[]).flatMap((p) => {
        const r = rec(p);
        return r && isStr(r.at) && isNum(r.level) ? [{ at: r.at, level: r.level }] : [];
      })
    : [];
  return {
    date: o.date,
    state: o.state,
    consentVersion: o.consentVersion,
    threshold: numOrNull(o.threshold) ?? 25,
    now: now && isNum(now.level) && isStr(now.at) ? { level: now.level, at: now.at, ageMinutes: numOrNull(now.ageMinutes) ?? 0, stale: now.stale === true } : null,
    usual: usual ? { low: numOrNull(usual.low), high: numOrNull(usual.high), days: numOrNull(usual.days) ?? 0, valid: usual.valid === true, comparison: cmpOrNull(usual.comparison) } : null,
    wake: wake && isNum(wake.level) ? { level: wake.level, usualMean: numOrNull(wake.usualMean), days: numOrNull(wake.days) ?? 0, comparison: cmpOrNull(wake.comparison) } : null,
    lowest: lowest && isNum(lowest.level) && isStr(lowest.at) ? { level: lowest.level, at: lowest.at } : null,
    curve: {
      source: curve?.source === "GARMIN" || curve?.source === "MIXED" ? curve.source : null,
      points,
      ...(curve && "firstOwnAt" in curve ? { firstOwnAt: isStr(curve.firstOwnAt) ? curve.firstOwnAt : null } : {}),
    },
    moments: Array.isArray(o.moments) ? (o.moments as unknown[]).flatMap((m) => parseEnergyMoment(m) ?? []) : [],
    ownCategories: Array.isArray(o.ownCategories)
      ? (o.ownCategories as unknown[]).flatMap((c) => {
          const r = rec(c);
          return r && isNum(r.id) && isStr(r.name) ? [{ id: r.id, name: r.name, icon: iconOf(r.icon), archived: r.archived === true }] : [];
        })
      : [],
    check: parseEnergyCheck(o.check),
    batteries: parseBatteries(o.batteries),
    rows: rows
      ? {
          sleepMinutes: numOrNull(rows.sleepMinutes),
          sleep: cmpOrNull(rows.sleep),
          restingHr: numOrNull(rows.restingHr),
          restingHrCmp: cmpOrNull(rows.restingHrCmp),
          hrv: numOrNull(rows.hrv),
          hrvCmp: cmpOrNull(rows.hrvCmp),
          stressAvg: numOrNull(rows.stressAvg),
          stress: cmpOrNull(rows.stress),
        }
      : null,
    heartRateMedication: typeof o.heartRateMedication === "boolean" ? o.heartRateMedication : null,
    greyed: Array.isArray(o.greyed) ? (o.greyed as unknown[]).filter(isStr) : [],
    outlook: parseOutlook(o.outlook),
    lookAhead: parseLookAhead(o.lookAhead),
    ...("questions" in o ? { questions: parseQuestions(o.questions) } : {}),
    // an older server, or nothing to ask: absent. Only a time of day counts (it is spoken in a sentence)
    ...(isStr(o.askReminderAt) && /^\d{2}:\d{2}$/.test(o.askReminderAt) ? { askReminderAt: o.askReminderAt } : {}),
  };
}

/**
 * `GET /api/energy/day?date=` (default today; today and 27 days back, else 400 INVALID_PARAMETER). Rejects on a body that is not the day.
 * `askForNew` adds `questions=new` (ADR 0034 section 20.4): the only read that makes the server look for new questions.
 */
export async function getEnergyDay(date?: string, askForNew = false): Promise<EnergyDay> {
  const query = [date ? `date=${encodeURIComponent(date)}` : null, askForNew ? "questions=new" : null].filter(Boolean).join("&");
  const day = parseEnergyDay(await call<unknown>("GET", query ? `/api/energy/day?${query}` : "/api/energy/day"));
  if (!day) throw new ApiError(T().day.api.invalidResponse, 200);
  return day;
}

// ---- Energie: "Wat je ziet in je gegevens" (ADR 0034 section 9 "Insights", E9; design section 9.3) ----

export type EnergyItemKind = "CATEGORY" | "OWN" | "JOURNAL" | "GARMIN";
/** What a card, a progress line or a moment effect is about: `code` is the fixed category, the journal item or the Garmin item. */
export interface EnergyItem {
  kind: EnergyItemKind;
  code: string | null;
  ownCategory: number | null;
  /** The own category's name as typed (archived ones too); null for the other kinds. */
  name: string | null;
}
/** ADR 0035 6.1 order (the server's tie-break order); the FATIGUE_* values retire in place but stay for old cards. */
export const ENERGY_METRICS = [
  "BODY_NEXT",
  "FEELING_NEXT",
  "MIND_NEXT",
  "BB_WAKE_NEXT",
  "OVER_LIMIT_NEXT",
  "FATIGUE_NEXT",
  "LOWEST_SAME",
  "BODY_SAME",
  "FEELING_SAME",
  "MIND_SAME",
  "FATIGUE_SAME",
] as const;
export type EnergyMetric = (typeof ENERGY_METRICS)[number];
export interface EnergyPatternCard {
  item: EnergyItem;
  metric: EnergyMetric;
  valence: "WORSE" | "BETTER";
  withDays: number;
  withoutDays: number;
}
/** ADR 0034 section 21: what the watch measured against what was filled in. The values, in the order of the page. */
export const MEASURED_VALUES = ["SLEEP", "WAKE", "STRESS", "LOWEST"] as const;
export type MeasuredValue = (typeof MEASURED_VALUES)[number];
export const MEASURED_PARTS = ["BODY", "FEELING", "MIND"] as const;
export type MeasuredPart = (typeof MEASURED_PARTS)[number];
export interface MeasuredCard {
  value: MeasuredValue;
  part: MeasuredPart;
  direction: "LOWER" | "HIGHER";
  lowDays: number;
  highDays: number;
}
export interface EnergyMeasured {
  neededDays: number;
  days: number;
  /** `STRESS` when the person uses something that changes the heart rate, else empty. */
  excluded: "STRESS"[];
  cards: MeasuredCard[];
  unclear: MeasuredValue[];
}
export type EnergyPatterns =
  | { state: "CONSENT_MISSING" }
  | {
      state: "OK";
      loggingDays: number;
      since: string | null;
      /** ADR 0034 19.5: over how many weeks the page looks and the days logged in them; an old server (absent or malformed) = 8 weeks and `loggingDays`. */
      lookback: { weeks: number; loggingDays: number };
      /** Items done often enough where no clear difference shows, in the server's order; empty for an old server. */
      unclear: { item: EnergyItem }[];
      /** OK cards only, in the server's ranking. */
      cards: EnergyPatternCard[];
      /** Items with too few days, most days first, at most 5. */
      progress: { item: EnergyItem; sampleSize: number }[];
      /** Per item the mean extra drop around its moments (negative = dropped more), only with n >= 3. */
      momentEffects: { item: EnergyItem; extraMean: number; n: number }[];
      /** ADR 0034 section 21.9: null = the part is not drawn (old server, no Garmin, a broken field). */
      measured: EnergyMeasured | null;
    };

/** Tolerant: not an object or a broken `days`/`neededDays` is null; a card, a name or an exclusion this client does not know is dropped. */
export function parseMeasured(v: unknown): EnergyMeasured | null {
  const o = rec(v);
  if (!o || !isNum(o.days) || o.days < 0 || !isNum(o.neededDays) || o.neededDays < 1) return null;
  const known = <T extends string>(set: readonly T[], x: unknown): x is T => (set as readonly unknown[]).includes(x);
  const seen = new Set<string>(); // one card per value: the first
  return {
    neededDays: o.neededDays,
    days: o.days,
    excluded: list(o.excluded).includes("STRESS") ? ["STRESS"] : [],
    cards: list(o.cards).flatMap((c) => {
      const r = rec(c);
      if (!r || !known(MEASURED_VALUES, r.value) || !known(MEASURED_PARTS, r.part) || (r.direction !== "LOWER" && r.direction !== "HIGHER")) return [];
      if (!isNum(r.lowDays) || !isNum(r.highDays) || r.lowDays < 0 || r.highDays < 0 || seen.has(r.value)) return [];
      seen.add(r.value);
      return [{ value: r.value, part: r.part, direction: r.direction, lowDays: r.lowDays, highDays: r.highDays }];
    }),
    unclear: list(o.unclear).flatMap((u) => (known(MEASURED_VALUES, u) ? [u] : [])),
  };
}

const ITEM_KINDS: readonly unknown[] = ["CATEGORY", "OWN", "JOURNAL", "GARMIN"];
function parseItem(v: unknown): EnergyItem | null {
  const o = rec(v);
  if (!o || !ITEM_KINDS.includes(o.kind)) return null;
  const code = isStr(o.code) ? o.code : null;
  const ownCategory = isNum(o.ownCategory) ? o.ownCategory : null;
  const name = isStr(o.name) && o.name.trim() !== "" ? o.name : null;
  if (o.kind === "OWN" ? ownCategory === null || name === null : code === null) return null;
  return { kind: o.kind as EnergyItemKind, code, ownCategory, name };
}
const list = (v: unknown): unknown[] => (Array.isArray(v) ? v : []);

/** The contract check of a `GET /api/energy/patterns` body; null for anything that is not one. A row that is not one is left out. */
export function parseEnergyPatterns(v: unknown): EnergyPatterns | null {
  const o = rec(v);
  if (!o) return null;
  if (o.state === "CONSENT_MISSING") return { state: "CONSENT_MISSING" };
  if (o.state !== "OK") return null;
  const loggingDays = numOrNull(o.loggingDays) ?? 0;
  const lb = rec(o.lookback);
  const lookback = lb && isNum(lb.weeks) && lb.weeks >= 1 && isNum(lb.loggingDays) && lb.loggingDays >= 0 ? { weeks: lb.weeks, loggingDays: lb.loggingDays } : { weeks: 8, loggingDays };
  return {
    state: "OK",
    loggingDays,
    since: isStr(o.since) ? o.since : null,
    lookback,
    unclear: list(o.unclear).flatMap((u) => {
      const item = parseItem(rec(u)?.item);
      return item ? [{ item }] : [];
    }),
    cards: list(o.cards).flatMap((c) => {
      const r = rec(c);
      const item = parseItem(r?.item);
      const h = rec(r?.headline);
      // CLEAR cards only (ADR 0034 D15): a card of any other strength has no WORSE/BETTER sentence and is not drawn
      if (!r || !item || !h || r.status !== "OK" || r.strength !== "CLEAR") return [];
      if (!(ENERGY_METRICS as readonly unknown[]).includes(h.metric) || (h.valence !== "WORSE" && h.valence !== "BETTER")) return [];
      return [{ item, metric: h.metric as EnergyMetric, valence: h.valence, withDays: numOrNull(r.withDays) ?? 0, withoutDays: numOrNull(r.withoutDays) ?? 0 }];
    }),
    progress: list(o.progress).flatMap((p) => {
      const r = rec(p);
      const item = parseItem(r?.item);
      return r && item && isNum(r.sampleSize) ? [{ item, sampleSize: r.sampleSize }] : [];
    }),
    momentEffects: list(o.momentEffects).flatMap((p) => {
      const r = rec(p);
      const item = parseItem(r?.item);
      return r && item && isNum(r.extraMean) && isNum(r.n) ? [{ item, extraMean: r.extraMean, n: r.n }] : [];
    }),
    measured: parseMeasured(o.measured),
  };
}

/** `GET /api/energy/patterns`. Rejects on a body that is not the patterns. */
export async function getEnergyPatterns(): Promise<EnergyPatterns> {
  const p = parseEnergyPatterns(await call<unknown>("GET", "/api/energy/patterns"));
  if (!p) throw new ApiError(T().day.api.invalidResponse, 200);
  return p;
}

// ---- Energie: looking back, seven days and twelve weeks (ADR 0034 section 23, design docs/design/ux/2026-12-28-energy-week.md) ----

export const WEEK_KINDS = ["FULL", "PART", "NONE"] as const;
export type WeekKind = (typeof WEEK_KINDS)[number];
/** What the client holds: a kind it knows, or UNKNOWN for a word of a newer server (never sent). */
export type WeekMeasured = WeekKind | "UNKNOWN";
/** An icon the client does not know (a newer server) is the star: the activity and its name stay. */
const iconOf = (v: unknown): EnergyIcon => ((ENERGY_ICONS as readonly unknown[]).includes(v) ? (v as EnergyIcon) : "STAR");
/** The four series of the twelve weeks, in the server's order: three answers and one measurement. */
export const WEEK_SERIES_KEYS = ["BODY", "FEELING", "MIND", "LOWEST"] as const;
export type WeekSeriesKey = (typeof WEEK_SERIES_KEYS)[number];
/** A moment of the seven days: what was done, no id (the page only reads). */
export interface EnergyWeekMoment {
  category: EnergyCategory | null;
  ownCategory: number | null;
  at: string;
  minutes: number | null;
}
export interface EnergyWeekDay {
  date: string;
  /** The day runs from its own midnight to the next one, in the sync zone: a day of 23 or 25 hours is right without counting (ADR 0034 section 23.2). */
  start: string;
  end: string;
  measured: WeekMeasured;
  /** On a `FULL` day, and on one of an unknown kind (UNKNOWN). */
  lowest: { level: number; at: string } | null;
  curve: { source: "GARMIN" | "MIXED" | null; firstOwnAt: string | null; points: { at: string; level: number }[] };
  moments: EnergyWeekMoment[];
  /** Null when no part has a score. */
  scores: Record<BatteryPart, number | null> | null;
  overLimit: boolean | null;
}
export interface EnergyWeekSeries {
  key: WeekSeriesKey;
  /** Only days that have a value, oldest first. */
  days: { date: string; value: number }[];
  /** Three entries, one per block of 28 days; null with fewer than 5 days in the block. */
  averages: (number | null)[];
}
export interface EnergyWeekTwelve {
  from: string;
  to: string;
  /** The first day of each of the three blocks. */
  blocks: string[];
  series: EnergyWeekSeries[];
}
export type EnergyWeek =
  | { state: "CONSENT_MISSING" }
  | {
      state: "OK";
      from: string;
      to: string;
      earlier: string | null;
      later: string | null;
      threshold: number;
      days: EnergyWeekDay[];
      ownCategories: (EnergyOwnCategory & { archived: boolean })[];
      /** Null when the weeks block is not usable: the page then has no twelve weeks. */
      weeks: EnergyWeekTwelve | null;
    };

const isoDate = (v: unknown): v is string => isStr(v) && /^\d{4}-\d{2}-\d{2}$/.test(v);
const instant = (v: unknown): v is string => isStr(v) && !Number.isNaN(Date.parse(v));
const level100 = (v: unknown): v is number => isNum(v) && v >= 0 && v <= 100;

function parseWeekDay(v: unknown): EnergyWeekDay | null {
  const o = rec(v);
  // a day that cannot be placed on the time axis is not a day: the answer is not one
  if (!o || !isoDate(o.date) || !instant(o.start) || !instant(o.end) || Date.parse(o.end) <= Date.parse(o.start)) return null;
  const c = rec(o.curve);
  const points = list(c?.points).flatMap((p) => {
    const r = rec(p);
    return r && instant(r.at) && level100(r.level) ? [{ at: r.at, level: r.level }] : [];
  });
  const srcOf = c?.source;
  const ownAt = c?.firstOwnAt;
  const lw = rec(o.lowest);
  const lowest = lw && instant(lw.at) && level100(lw.level) ? { level: lw.level, at: lw.at } : null;
  // a FULL day without a usable lowest has no number to show, so it is PART. A word this client does not know (a newer server) is a kind of its
  // own, UNKNOWN: the line and the lowest that are served are drawn, and nothing is said of that day (ADR 0034 section 23.5)
  const said = (WEEK_KINDS as readonly unknown[]).includes(o.measured) ? (o.measured as WeekKind) : "UNKNOWN";
  const measured: WeekMeasured = said === "FULL" && !lowest ? "PART" : said;
  const sc = rec(o.scores);
  const scores = sc ? { BODY: numOrNull(sc.BODY), FEELING: numOrNull(sc.FEELING), MIND: numOrNull(sc.MIND) } : null;
  return {
    date: o.date,
    start: o.start,
    end: o.end,
    measured,
    lowest: measured === "FULL" || measured === "UNKNOWN" ? lowest : null,
    curve: {
      source: srcOf === "GARMIN" || srcOf === "MIXED" ? srcOf : null,
      firstOwnAt: instant(ownAt) ? ownAt : null,
      points: points.sort((a, b) => Date.parse(a.at) - Date.parse(b.at)),
    },
    moments: list(o.moments).flatMap((m) => {
      const r = rec(m);
      if (!r || !instant(r.at)) return [];
      const category = (ENERGY_CATEGORIES as readonly unknown[]).includes(r.category) ? (r.category as EnergyCategory) : null;
      const ownCategory = isNum(r.ownCategory) ? r.ownCategory : null;
      if ((category === null) === (ownCategory === null)) return [];
      return [{ category, ownCategory, at: r.at, minutes: isNum(r.minutes) && r.minutes > 0 ? r.minutes : null }];
    }),
    scores: scores && (scores.BODY !== null || scores.FEELING !== null || scores.MIND !== null) ? scores : null,
    overLimit: typeof o.overLimit === "boolean" ? o.overLimit : null,
  };
}

function parseWeekTwelve(v: unknown): EnergyWeekTwelve | null {
  const o = rec(v);
  if (!o || !isoDate(o.from) || !isoDate(o.to) || !Array.isArray(o.blocks) || o.blocks.length !== 3 || !o.blocks.every(isoDate)) return null;
  const seen = new Set<string>();
  const series = list(o.series).flatMap((s) => {
    const r = rec(s);
    if (!r || !(WEEK_SERIES_KEYS as readonly unknown[]).includes(r.key) || seen.has(r.key as string)) return [];
    seen.add(r.key as string);
    const averages = list(r.averages);
    return [
      {
        key: r.key as WeekSeriesKey,
        days: list(r.days).flatMap((d) => {
          const x = rec(d);
          return x && isoDate(x.date) && level100(x.value) ? [{ date: x.date, value: x.value }] : [];
        }),
        averages: [0, 1, 2].map((i) => (level100(averages[i]) ? (averages[i] as number) : null)),
      },
    ];
  });
  return { from: o.from, to: o.to, blocks: o.blocks as string[], series };
}

/** The contract check of a `GET /api/energy/week` body; null for anything that is not one. A value that is not one is dropped, not the page. */
export function parseEnergyWeek(v: unknown): EnergyWeek | null {
  const o = rec(v);
  if (!o) return null;
  if (o.state === "CONSENT_MISSING") return { state: "CONSENT_MISSING" };
  if (o.state !== "OK" || !isoDate(o.from) || !isoDate(o.to) || !Array.isArray(o.days) || o.days.length !== 7) return null;
  const days: EnergyWeekDay[] = [];
  for (const d of o.days) {
    const day = parseWeekDay(d);
    if (!day) return null;
    days.push(day);
  }
  return {
    state: "OK",
    from: o.from,
    to: o.to,
    earlier: isoDate(o.earlier) ? o.earlier : null,
    later: isoDate(o.later) ? o.later : null,
    threshold: isNum(o.threshold) ? o.threshold : 25,
    days,
    ownCategories: list(o.ownCategories).flatMap((c) => {
      const r = rec(c);
      return r && isNum(r.id) && isStr(r.name) ? [{ id: r.id, name: r.name, icon: iconOf(r.icon), archived: r.archived === true }] : [];
    }),
    weeks: parseWeekTwelve(o.weeks),
  };
}

/**
 * `GET /api/energy/week?end=` (default yesterday; `end` may be yesterday and 92 days back, else 400 INVALID_PARAMETER). Rejects on a body that is not
 * the answer; an old server answers 404 (`ApiError.status`).
 */
export async function getEnergyWeek(end?: string): Promise<EnergyWeek> {
  const w = parseEnergyWeek(await call<unknown>("GET", end ? `/api/energy/week?end=${encodeURIComponent(end)}` : "/api/energy/week"));
  if (!w) throw new ApiError(T().day.api.invalidResponse, 200);
  return w;
}

/** `GET /api/energy/categories`: the active own categories, oldest first, and the limit. Needs no consent. */
export interface EnergyCategories {
  fixed: EnergyCategory[];
  own: EnergyOwnCategory[];
  ownMax: number;
}
export async function getEnergyCategories(): Promise<EnergyCategories> {
  const o = rec(await call<unknown>("GET", "/api/energy/categories"));
  if (!o || !Array.isArray(o.own)) throw new ApiError(T().day.api.invalidResponse, 200);
  return {
    fixed: [...ENERGY_CATEGORIES],
    own: (o.own as unknown[]).flatMap((c) => {
      const r = rec(c);
      return r && isNum(r.id) && isStr(r.name) && (ENERGY_ICONS as readonly unknown[]).includes(r.icon) ? [{ id: r.id, name: r.name, icon: r.icon as EnergyIcon }] : [];
    }),
    ownMax: numOrNull(o.ownMax) ?? 5,
  };
}
/** 201 the category | 400 CATEGORY_INVALID (`field` name | icon) | 409 CATEGORY_LIMIT | 409 CATEGORY_EXISTS | 409 ENERGY_CONSENT_REQUIRED. */
export async function postEnergyCategory(name: string, icon: EnergyIcon): Promise<EnergyOwnCategory> {
  const r = rec(await call<unknown>("POST", "/api/energy/categories", { name, icon }));
  if (!r || !isNum(r.id) || !isStr(r.name) || !(ENERGY_ICONS as readonly unknown[]).includes(r.icon)) throw new ApiError(T().day.api.invalidResponse, 201);
  return { id: r.id, name: r.name, icon: r.icon as EnergyIcon };
}
/** 200 the category | 400 CATEGORY_INVALID (`field` name | icon) | 409 CATEGORY_EXISTS | 404 CATEGORY_NOT_FOUND (also another user's id). */
export async function putEnergyCategory(id: number, name: string, icon: EnergyIcon): Promise<EnergyOwnCategory> {
  const r = rec(await call<unknown>("PUT", `/api/energy/categories/${id}`, { name, icon }));
  if (!r || !isNum(r.id) || !isStr(r.name) || !(ENERGY_ICONS as readonly unknown[]).includes(r.icon)) throw new ApiError(T().day.api.invalidResponse, 200);
  return { id: r.id, name: r.name, icon: r.icon as EnergyIcon };
}
/** 204: archived when moments use it, removed otherwise (the answer does not say which) | 404 CATEGORY_NOT_FOUND. */
export const deleteEnergyCategory = (id: number) => call<void>("DELETE", `/api/energy/categories/${id}`);
/** The body of a moment's PUT. `ownCategory` or `category`, exactly one. `minutes` 1-600 or null. */
export interface EnergyMomentWrite {
  category: EnergyCategory | null;
  ownCategory: number | null;
  at: string;
  minutes: number | null;
  /** The question this moment answers (ADR 0034 section 20.5). Absent: what is stored stays. */
  question?: string;
}
/** The 200 body of the moment PUT: the moment and the sync-zone date it belongs to. */
export type EnergyMomentSaved = EnergyMoment & { date: string };
/** Create-or-update by the client's uuid, so a retry or a double tap is one row. 400 MOMENT_INVALID (`field`), 409 ENERGY_CONSENT_REQUIRED. */
export async function putEnergyMoment(id: string, body: EnergyMomentWrite): Promise<EnergyMomentSaved> {
  const raw = await call<unknown>("PUT", `/api/energy/moments/${encodeURIComponent(id)}`, body);
  const m = parseEnergyMoment(raw);
  const date = rec(raw)?.date;
  if (!m || !isStr(date)) throw new ApiError(T().day.api.invalidResponse, 200);
  return { ...m, date };
}
/**
 * 204, also when there is no such moment; allowed at any time. `undo` (`?undo=true`, ADR 0034 section 20.5) says this takes back an
 * answer: the question it named goes back to what it was, unless another moment still names it.
 */
export const deleteEnergyMoment = (id: string, undo = false) => call<void>("DELETE", `/api/energy/moments/${encodeURIComponent(id)}${undo ? "?undo=true" : ""}`);
/** "Niets bijzonders" for one question (ADR 0034 section 20.9): 204, also for an unknown id. The body is not read. */
export const putEnergyQuestionNothing = (id: string) => call<void>("PUT", `/api/energy/questions/${encodeURIComponent(id)}/nothing`);
/** The undo of "Niets bijzonders": 204; reopens only a question that is `NOTHING`. */
export const deleteEnergyQuestionNothing = (id: string) => call<void>("DELETE", `/api/energy/questions/${encodeURIComponent(id)}/nothing`);
/** The 400 code of a refused battery write; `field` is `date`, `item`, `answer` or `overLimit` (ADR 0035 section 5.3). */
export const BATTERY_INVALID = "BATTERY_INVALID";
/** The body of a battery PUT. An absent key keeps the stored answer; `null` clears it; `overLimit` the same. */
export interface BatteriesWrite {
  answers?: Record<string, number | null>;
  overLimit?: boolean | null;
}
/**
 * `PUT /api/energy/batteries/{date}` (today or yesterday; ADR 0035 section 5.3): 200 the date's `batteries` | 400 BATTERY_INVALID (`field`) |
 * 400 INVALID_PARAMETER | 409 ENERGY_CONSENT_REQUIRED. The old `PUT/DELETE /api/energy/check/{date}` answer 410: the web never calls them.
 */
export async function putEnergyBatteries(date: string, body: BatteriesWrite): Promise<Batteries> {
  const b = parseBatteries(await call<unknown>("PUT", `/api/energy/batteries/${encodeURIComponent(date)}`, body));
  if (!b) throw new ApiError(T().day.api.invalidResponse, 200);
  return b;
}
/** The wait for an exercise write (ADR 0035 section 12.12): out of time = failed. */
export const EXERCISE_TIMEOUT_MS = 15_000;
/** The body of an exercise PUT: the state the person's tap sends, the part and the number the page shows. */
export interface ExerciseWrite {
  state: ExerciseState;
  part: BatteryPart;
  number: number;
}
/**
 * `PUT /api/energy/exercise/{date}` (ADR 0035 section 12.6): 200 the day's `batteries` | 400 EXERCISE_INVALID | 409 EXERCISE_GONE | 409 ENERGY_CONSENT_REQUIRED.
 * A time limit of 15 s, as `putDayCheck`.
 */
export async function putEnergyExercise(date: string, body: ExerciseWrite): Promise<Batteries> {
  const b = parseBatteries(await call<unknown>("PUT", `/api/energy/exercise/${encodeURIComponent(date)}`, body, EXERCISE_TIMEOUT_MS));
  if (!b) throw new ApiError(T().day.api.invalidResponse, 200);
  return b;
}

// ---- The onboarding flow (ADR 0033 sections 2, 9) ----
export type OnboardingStep = "WELCOME" | "GARMIN" | "FUNCTIONS" | "COACH";
export const ONBOARDING_STEPS: readonly OnboardingStep[] = ["WELCOME", "GARMIN", "FUNCTIONS", "COACH"];
export interface OnboardingView {
  show: boolean;
  step: OnboardingStep;
  completedAt: string | null;
  completedVia: "DONE" | "LATER" | "EXISTING" | null;
}

function parseOnboarding(v: unknown): OnboardingView | null {
  if (typeof v !== "object" || v === null) return null;
  const o = v as Partial<Record<keyof OnboardingView, unknown>>;
  if (typeof o.show !== "boolean") return null;
  const step = ONBOARDING_STEPS.find((s) => s === o.step) ?? "WELCOME";
  return { ...(v as OnboardingView), step };
}

/**
 * GET /api/onboarding. ANY non-200 (an older server answers 404, a network error, an odd body) is "no flow": `show: false`
 * (ADR 0033 section 9, compatibility). Never rejects.
 */
export async function getOnboarding(): Promise<OnboardingView> {
  try {
    const v = parseOnboarding(await call<unknown>("GET", "/api/onboarding", undefined, FUNCTIONS_TIMEOUT_MS));
    if (v) return v;
  } catch {
    // no flow
  }
  return { show: false, step: "WELCOME", completedAt: null, completedVia: null };
}

// E63 (the rule of E58 for the flow): one counter over onboarding reads and writes. A read sent before the newest step write
// or finish never applies.
let obSeq = 0;
let obLastWrite = 0;

/**
 * GET /api/onboarding for the flow itself: like `getOnboarding`, but null when a step write or finish was sent after this
 * read was (its answer is from before the write and must not move the person back).
 */
export async function readOnboarding(): Promise<OnboardingView | null> {
  const seq = ++obSeq;
  const v = await getOnboarding();
  return seq < obLastWrite ? null : v;
}

/** The 200 body of a write is the view (E63): `show: false` closes the flow. An odd body is null (nothing to apply). */
async function writeOnboarding(method: "PUT" | "POST", path: string, body: unknown): Promise<OnboardingView | null> {
  obLastWrite = ++obSeq;
  return parseOnboarding(await call<unknown>(method, path, body, FUNCTIONS_TIMEOUT_MS));
}

/** PUT /api/onboarding {step}: every navigation writes the step it lands on (section 2.2). Rejects on failure. */
export const putOnboardingStep = (step: OnboardingStep) => writeOnboarding("PUT", "/api/onboarding", { step });
/** POST /api/onboarding/finish {via}: the only way out (LATER from Welkom, DONE from step 3). Idempotent. Rejects on failure. */
export const finishOnboarding = (via: "DONE" | "LATER") => writeOnboarding("POST", "/api/onboarding/finish", { via });

/**
 * The last answer this page session had on "is manual entry open" (mode != CONNECTED), from a 200 of /api/functions or
 * `canEnter` on /api/weight; null while neither was read. A hint for a tap that must not wait (Week's "Gedaan", O3 fix
 * W10), never a stored mode: every read refreshes it, and a stale hint is corrected by the server (409 GARMIN_CONNECTED).
 */
let entryOpen: boolean | null = null;
let modeRead: Promise<GarminMode> | null = null;
export const manualEntryOpen = (): boolean | null => entryOpen;
/** Tests: start every test without a hint. */
export function forgetGarminMode(): void {
  entryOpen = null;
  modeRead = null;
  functionsFlight = null;
}

/** The Garmin mode. Any non-200 (an older server without the endpoint, a network error) reads as CONNECTED (section 9, compatibility). */
export async function getGarminMode(): Promise<GarminMode> {
  try {
    const v = await getFunctions();
    const mode = v.garmin === "NONE" || v.garmin === "PENDING" ? v.garmin : "CONNECTED";
    entryOpen = mode !== "CONNECTED";
    return mode;
  } catch {
    return "CONNECTED";
  }
}

/** The mode, joining the background read of `warmGarminMode` while it is in flight (O3 fix 2 W10: never a second GET). */
export const readGarminMode = (): Promise<GarminMode> => modeRead ?? getGarminMode();

/** Read the mode once in the background when no hint is there yet (the Week page, so its first "Gedaan" does not wait). */
export function warmGarminMode(): void {
  if (entryOpen !== null || modeRead !== null) return;
  modeRead = getGarminMode().finally(() => {
    modeRead = null;
  });
}

/** PUT /api/weight/manual/{date} -> the GET /api/weight body. 400 WEIGHT_INVALID (field kg | date), 409 GARMIN_CONNECTED. */
export const putManualWeight = (date: string, kg: number) => call<Weight>("PUT", `/api/weight/manual/${encodeURIComponent(date)}`, { kg });
/** 204, also when there was none. */
export const deleteManualWeight = (date: string) => call<void>("DELETE", `/api/weight/manual/${encodeURIComponent(date)}`);

export const GARMIN_CONNECTED = "GARMIN_CONNECTED";
export const MANUAL_WORKOUT_NOT_FOUND = "MANUAL_WORKOUT_NOT_FOUND";

export interface ManualWorkout {
  id: number;
  date: string;
  kind: PlannedKind;
  title: string | null;
  minutes: number;
  intensity: "EASY" | "NORMAL" | "HARD";
  distanceKm: number | null;
  /** The Week item this workout was entered from (set DONE with it), else null. */
  planItem: number | null;
  createdAt: string;
}

/** The POST/PUT body; `planItem` only on POST (ignored on edit). Values the form could not fill are null, never made up. */
export interface ManualWorkoutInput {
  date: string;
  kind: PlannedKind | null;
  title: string | null;
  minutes: number | null;
  intensity: "EASY" | "NORMAL" | "HARD" | null;
  distanceKm: number | null;
  planItem?: number;
}

export const getManualWorkouts = () => call<{ workouts: ManualWorkout[] }>("GET", "/api/workouts/manual");
export const postManualWorkout = (input: ManualWorkoutInput) => call<ManualWorkout>("POST", "/api/workouts/manual", input);
export const putManualWorkout = (id: number, input: ManualWorkoutInput) => call<ManualWorkout>("PUT", `/api/workouts/manual/${id}`, input);
export const deleteManualWorkout = (id: number) => call<void>("DELETE", `/api/workouts/manual/${id}`);

export type BodySex = "MALE" | "FEMALE" | "UNSAID";
export type BodyActivity = "SITTING" | "STANDING" | "HEAVY";
export interface BodyData {
  heightCm: number;
  birthYear: number;
  sex: BodySex;
  activity: BodyActivity;
}
/** Body data never goes to the coach and never into a log (ADR 0033 section 7). A field the form could not fill is null. */
export interface BodyInput {
  heightCm: number | null;
  birthYear: number | null;
  sex: BodySex;
  activity: BodyActivity | null;
}

export const getFoodBody = () => call<{ body: BodyData | null }>("GET", "/api/food/body");
export const putFoodBody = (input: BodyInput) => call<{ body: BodyData }>("PUT", "/api/food/body", input);
export const deleteFoodBody = () => call<void>("DELETE", "/api/food/body");

export const getIntegrations = () => call<Integrations>("GET", "/api/integrations");
/** 201 feed status | 400 INVALID_URL | 409 TOO_MANY_FEEDS | 503 SECRETS_KEY_MISSING. The url is never read back. */
export const addCalendarFeed = (label: string, url: string) => call<CalendarFeed>("POST", "/api/integrations/calendar/feeds", { label, url });
export const removeCalendarFeed = (id: number) => call<void>("DELETE", `/api/integrations/calendar/feeds/${id}`);
/** 200 mealie status | 400 INVALID_URL | 422 MEALIE_TOKEN_REJECTED | 502 MEALIE_UNREACHABLE | 503 SECRETS_KEY_MISSING. */
export const putMealie = (baseUrl: string | null, token: string) => call<MealieStatus>("PUT", "/api/integrations/mealie", { baseUrl, token });
export const removeMealie = () => call<void>("DELETE", "/api/integrations/mealie");

/** ADR 0027 section 3: GET /api/coach/note. No parameters (the server's clock decides the day and the part of the day). */
export type PartOfDay = "MORNING" | "AFTERNOON" | "EVENING";
export type CoachNote =
  /** `feelAsk`: the note asks how this workout went and nobody has answered yet (ADR 0027 N8). */
  | { status: "READY"; date: string; partOfDay: PartOfDay; text: string; writtenAt: string; feelAsk?: { activityId: number } }
  | { status: "WRITING"; date: string; partOfDay: PartOfDay }
  | { status: "NONE" };
/** A status this client does not know (a newer server) is NONE: no card, silent. */
export const getCoachNote = (): Promise<CoachNote> =>
  call<CoachNote>("GET", "/api/coach/note").then((n) => {
    if (n?.status === "READY" && typeof n.text === "string" && n.text.trim() !== "") return n;
    if (n?.status === "WRITING") return n;
    return { status: "NONE" };
  });

export const getCoachProfile = () => call<CoachProfile>("GET", "/api/coach/profile");
/** 200 | 400 INVALID_PROFILE. Turning `enabled` on is the section 0 opt-in. */
export const putCoachProfile = (profile: CoachProfileWrite) => call<CoachProfile>("PUT", "/api/coach/profile", profile);

export const getCoachMessages = (before?: number, limit = 30) =>
  call<CoachMessages>("GET", `/api/coach/messages?${before === undefined ? "" : `before=${before}&`}limit=${limit}`);
/** 200 reply | 409 COACH_DISABLED | 503 COACH_UNAVAILABLE | 429 COACH_DAILY_LIMIT | 502 COACH_FAILED. 120 s timeout. */
export const postCoachMessage = (text: string, language: "nl" | "en", photo?: PhotoBody) =>
  call<CoachReply>("POST", "/api/coach/messages", photo ? { text, language, photo } : { text, language }, CHAT_TIMEOUT_MS);

/** R37: the answer of the opening turn; `reply` is null when the server did not open (nothing to do, no model call). */
export interface CoachOpened {
  reply: CoachMessage | null;
  proposals: CoachProposal[];
}
/** 200 (reply or null) | 409 COACH_DISABLED | 503 COACH_UNAVAILABLE | 502 COACH_FAILED | 400 INVALID_LANGUAGE. 120 s timeout. */
export const openCoachChat = (language: "nl" | "en", intent?: "CHECKIN") =>
  call<CoachOpened>("POST", "/api/coach/messages/open", intent ? { language, intent } : { language }, CHAT_TIMEOUT_MS);

// ---- Per-user model connection (R16.3), first-time setup (R15.4 + R16.6), admin Mealie address (R15.3/R16.3) ----

export interface CoachConnection {
  /** The adapter id ("none" when no model is linked); never shown, only used to tell linked from not linked. */
  provider: string;
  baseUrl: string | null;
  model: string | null;
  /** R39: the backup model, null = none. */
  fallbackModel: string | null;
  providerName: string | null;
  /** The key itself is never returned. */
  apiKeySet: boolean;
  structuredOutput: boolean;
  /** ENV: set by the server configuration (owner only), read-only here. */
  managedBy: "ENV" | "UI" | null;
  lastCheck: { ok: boolean; at: string | null; errorCode: string | null } | null;
  /** ADR 0043 C9: the user's (UI) or ENV price of the main model, USD per million tokens; null = none set. */
  price: CoachPrice | null;
  /** ADR 0043 C9: what the coach costs per month; null only when `provider` is "none". */
  cost: CoachCost | null;
}

export interface CoachPrice {
  inputUsdPerMillion: number;
  outputUsdPerMillion: number;
}

/** ADR 0043 section 5. `days`/`calls`: MEASURED only; `priceSource` and the two prices: the main model's, null for LOCAL and UNKNOWN_PRICE. */
export interface CoachCost {
  basis: "MEASURED" | "ESTIMATE";
  state: "PRICED" | "LOCAL" | "UNKNOWN_PRICE";
  /** PRICED a number, LOCAL 0, UNKNOWN_PRICE null. */
  eurPerMonth: number | null;
  days: number | null;
  calls: number | null;
  priceSource: "USER" | "ENV" | "TABLE" | null;
  inputUsdPerMillion: number | null;
  outputUsdPerMillion: number | null;
  /** ISO date of the price table. */
  pricesAsOf: string;
  usdToEur: number;
  /** ADR 0043 section 5 (#225): a price change that is known already, with the amount of a month at the new prices. Absent on an older server = null. */
  nextPrice?: CoachNextPrice | null;
}

export interface CoachNextPrice {
  /** ISO date the new price applies from. */
  from: string;
  eurPerMonth: number;
}

export interface CoachConnectionInput {
  provider: string;
  baseUrl: string | null;
  model: string | null;
  /** R39: null (or blank) = no backup model. */
  fallbackModel: string | null;
  providerName: string | null;
  /** null = keep the stored key. */
  apiKey: string | null;
  structuredOutput: boolean;
  /** ADR 0043 C10: absent keeps the stored price (dropped when the model changes), both null clears, exactly one set is a 400. */
  inputUsdPerMillion?: number | null;
  outputUsdPerMillion?: number | null;
}

export const getCoachConnection = () => call<CoachConnection>("GET", "/api/coach/connection");
/** 200 | 400 INVALID_URL | 400 INVALID_FORMAT (price) | 422 COACH_KEY_REJECTED | 502 COACH_UNREACHABLE | 409 ENV_MANAGED | 503 SECRETS_KEY_MISSING. */
export const putCoachConnection = (input: CoachConnectionInput) => call<CoachConnection>("PUT", "/api/coach/connection", input);
export interface CoachEstimateInput {
  baseUrl: string;
  model: string;
  inputUsdPerMillion: number | null;
  outputUsdPerMillion: number | null;
}
/** ADR 0043 C11: the link form's live estimate; pure computation, nothing stored, no 409. 200 {cost} (null for a blank model) | 400 INVALID_FORMAT. */
export const estimateCoachCost = (input: CoachEstimateInput) => call<{ cost: CoachCost | null }>("POST", "/api/coach/connection/estimate", input);
export interface CoachModelsInput {
  provider: string;
  baseUrl: string;
  /** null = the stored key, used by the server only for the same scheme/host/port (R29.3). */
  apiKey: string | null;
}
/** R34: 200 {models} (sorted, max 200) | 400 INVALID_URL/INVALID_FORMAT | 422 COACH_KEY_REJECTED | 502 COACH_UNREACHABLE | 503 SECRETS_KEY_MISSING | 409 ENV_MANAGED. Nothing is stored. */
export const listCoachModels = (input: CoachModelsInput) => call<{ models: string[] }>("POST", "/api/coach/connection/models", input);
export const deleteCoachConnection = () => call<void>("DELETE", "/api/coach/connection");

export type SetupStepId = "GARMIN_KEY" | "GOAL" | "MEALIE_SERVER" | "MEALIE_TOKEN" | "CALENDAR" | "COACH_MODEL" | "COACH_ON";
export interface Setup {
  steps: { id: SetupStepId; done: boolean }[];
  /** Not dismissed and any step not done. */
  show: boolean;
}
export const getSetup = () => call<Setup>("GET", "/api/setup");
export const dismissSetup = () => call<void>("POST", "/api/setup/dismiss");

export interface AdminSetup {
  mealie: { defaultUrl: string | null; managedBy: "ENV" | "UI" | null };
}
/** 403 for a USER. */
export const getAdminSetup = () => call<AdminSetup>("GET", "/api/admin/setup");
/** 200 | 400 INVALID_URL | 409 ENV_MANAGED. */
export const putAdminMealie = (defaultUrl: string | null) => call<AdminSetup>("PUT", "/api/admin/mealie", { defaultUrl });

// ---- Food log and daily target (ADR 0022 section 7 + Rulings F1, F5, F8, F10) ----
// kcal/macros null = unknown (never 0). Dates are calendar dates "YYYY-MM-DD" in the sync zone.

export type FoodSlot = MealSlot;
export type FoodSource = "PLANNED" | "MEALIE" | "OFF" | "OWN" | "ESTIMATE" | "QUICK" | "GARMIN";
/** Wire units; QUICK sends `serving` (F1.4). */
export type FoodUnit = "g" | "ml" | "serving";
export type TargetSource = "GARMIN" | "ADAPTIVE" | "BODY";
/** The day-intake rule (section 1): OpenCoach entries, else Garmin's totals, else nothing. */
export type IntakeSource = "GARMINCOACH" | "GARMIN" | "NONE";
export type WeightPace = 0 | 0.25 | 0.5 | 0.75;
/** ADR 0022 F23: the weight direction; `weightPaceKgPerWeek` is its magnitude. */
export type WeightDirection = "LOSE" | "HOLD" | "GAIN";
export type PaceCap = "WEIGHT" | "KCAL";

export interface FoodTarget {
  kcal: number;
  /** F7.3: null when there is neither a goal weight nor a weigh-in. */
  proteinG: number | null;
  source: TargetSource;
  expenditureKcal: number;
  deficitKcal: number;
  trainingAdjustKcal: number;
  floorApplied: boolean;
  /** ADR 0022 F23 (B7), optional so an older server still works: the direction this target was computed with (null = not chosen). */
  direction?: WeightDirection | null;
  /** F23: the pace magnitude in kg per week. */
  paceKgPerWeek?: number;
  /** F23: >= 0; at most one of `deficitKcal` and `surplusKcal` is non-zero. */
  surplusKcal?: number;
  /** F23: which cap bound the pace, null when none. */
  paceCap?: PaceCap | null;
  /** ADR 0022 F22 (B5), all optional so an older server still works. */
  trainingMinutes?: number;
  longSpreadKcal?: number;
  carbGuide?: CarbGuide;
  carbs?: CarbTarget | null;
  carbsNone?: CarbsNone | null;
  /** ADR 0022 F24, optional so an older server still works (missing = OK): can the weigh-ins feed the adaptive estimate? */
  weightGrip?: WeightGrip;
  /**
   * ADR 0022 F30.7 / ADR 0033 E35 + section 9: what set the floor (NONE = only the 1200 kcal minimum). Optional so an older
   * server still works: a missing field shows `target.floorNote` (E35). E48: null for a stored earlier day (no floor-basis
   * column; the server never guesses it): `target.floorNote` with a connected Garmin, no floor note without one.
   */
  floorBasis?: FloorBasis | null;
}

export type FloorBasis = "GARMIN" | "BODY" | "NONE";

export type WeightGripState = "OK" | "SPARSE" | "NOISY";
/** F24: `weighIns` = weigh-in days in the 28-day window. */
export interface WeightGrip {
  state: WeightGripState;
  weighIns: number;
  /** ADR 0048 R16 (#95): with SPARSE, `FEW` (too few weigh-ins) or `SHORT` (too short a period); null otherwise. Missing from an older server; a word this client does not know counts as none. */
  reason?: string | null;
}

export type CarbGuide = "OFF" | "OFFER" | "ON";
export type CarbsNone = "NO_WEIGHT" | "NO_ROOM";
export type CarbDayClass = "REST" | "LIGHT" | "MODERATE" | "HARD" | "LONG";

/** F22: the carb guideline of the day; `refKg` says which weight the g per kilo refers to. */
export interface CarbTarget {
  g: number;
  gPerKg: number;
  guideG: number;
  capped: boolean;
  dayClass: CarbDayClass;
  refKg: "GOAL" | "WEIGHT";
}

export interface FoodTotals {
  kcal: number;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  /** ADR 0022 F27: the sum of the known values; null when none is known and for intake GARMIN or NONE; absent on an older server. */
  alcoholG?: number | null;
}

/** F8: `proteinG` is null when the day has intake but no entry states protein. */
export interface FoodRemaining {
  kcal: number;
  proteinG: number | null;
  /** F22: null without a carb target or when the intake states no carbs; absent on an older server. */
  carbsG?: number | null;
}

export interface Per100 {
  kcal: number | null;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  /** ADR 0022 F27: grams of alcohol per 100 (OFF: % vol x 0.789); absent = null. */
  alcoholG?: number | null;
  /** ADR 0041 section 6: per 100 g or ml; null or absent = none known. */
  micros?: Record<string, number> | null;
}

/** ADR 0030 section 5: what ONE portion (a name of the fixed list) weighs or holds; exactly one of `grams` and `ml` is set. */
export interface FoodPortion {
  name: string;
  grams: number | null;
  ml: number | null;
}

/** `GET /api/food/portions`: the fixed list in both languages. */
export interface FoodPortionWords {
  name: string;
  singular: { nl: string; en: string };
  plural: { nl: string; en: string };
}

/** F5.1: the entry JSON of GET, POST and PATCH. `hidden` is the user's flag, `invalid` is S1's. */
export interface FoodEntry {
  id: number;
  date: string;
  slot: FoodSlot;
  source: FoodSource;
  name: string;
  brand: string | null;
  amount: number;
  unit: FoodUnit;
  /** The ADR example shows a number; the backend type is nullable (a Garmin item may lack it), so this is too. */
  kcal: number | null;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  /** ADR 0022 F27: grams of alcohol of this entry; absent = null = none. */
  alcoholG?: number | null;
  productCode: string | null;
  /** ADR 0022 F28: the own product an OWN entry was logged from; null after the product was deleted; absent = null. */
  ownProductId?: number | null;
  recipeId: string | null;
  plannedMealId: number | null;
  /** ADR 0022 F15.6: set on an entry logged from a fixed meal. */
  fixedMealId: string | null;
  per100: Per100 | null;
  servingG: number | null;
  servingLabel: string | null;
  editable: boolean;
  hidden: boolean;
  invalid: boolean;
  /** ADR 0030: the portion the entry counts and how many; `amount` and `unit` stay the grams or ml. Both null without one. */
  portion?: FoodPortion | null;
  count?: number | null;
  /** ADR 0041 section 6: the known fibre, vitamins and minerals of this entry (wire ids, its own amount); null or absent = none known. */
  micros?: Record<string, number> | null;
  /** ADR 0042 section 6: the NOVA group of this entry (never on a GARMIN entry); null or absent = unknown. */
  nova?: Nova | null;
}

export interface FoodPlannedMeal {
  /** null on a fixed meal (ADR 0022 F15.4), which carries `fixedMealId` instead. */
  plannedMealId: number | null;
  fixedMealId: string | null;
  slot: FoodSlot;
  recipeName: string;
  kcalPerServing: number | null;
  proteinPerServingG: number | null;
  logged: boolean;
  /** ADR 0022 F35: marked "not eaten" for this day; always sent (F35.3). True only while `logged` is false. */
  skipped: boolean;
}

export interface FoodDay {
  date: string;
  /** null when the source is NONE. */
  target: FoodTarget | null;
  totals: FoodTotals;
  /** null together with `target`. */
  remaining: FoodRemaining | null;
  intakeSource: IntakeSource;
  incomplete: boolean;
  /** ADR 0022 F40: why the day counts or not (as `TargetHistoryDay.logStatus`); null without an intake and for today; absent on an older server = null. */
  logStatus?: TargetHistoryDay["logStatus"];
  entries: FoodEntry[];
  plannedMeals: FoodPlannedMeal[];
  offAttribution: boolean;
  /** ADR 0022 F23: the server decides when the 7-day line shows (non-null exactly then); `kcal` is signed (negative = under), rounded to 10. */
  weekBalance?: WeekBalance | null;
  /** ADR 0033 section 9: what a missing target needs (BODY: body data; WEIGHT: a weigh-in of the last 30 days); null or absent = nothing. */
  targetNeeds?: "BODY" | "WEIGHT" | null;
  /** ADR 0041 section 6: the day's vitamins and minerals, counted by the server (V12); null for intake GARMIN or NONE; absent on an older server. */
  micros?: MicroDay | null;
  /** ADR 0042 section 6: the day's ultra-processed share, counted by the server; null for intake GARMIN or NONE; absent on an older server. */
  nova?: NovaDay | null;
}

/** ADR 0041 section 6: one nutrient of the day, always all 21 in section 1 order; `amount` and `percent` are null while `known` is 0. */
export interface MicroNutrient {
  id: string;
  unit: string;
  amount: number | null;
  known: number;
  reference: number;
  kind: "GOAL" | "MAX";
  percent: number | null;
}

/** ADR 0041 section 6: `counted` entries count, `withAny` of them know at least one value. */
export interface MicroDay {
  counted: number;
  withAny: number;
  nutrients: MicroNutrient[];
}

export interface WeekBalance {
  kcal: number;
  countedDays: number;
  through: string;
}

export interface FoodProduct {
  code: string;
  name: string;
  brand: string | null;
  per100: Per100;
  servingG: number | null;
  servingLabel: string | null;
  unit: "g" | "ml";
  /** ADR 0030: the portion the product usually comes in for the person and how many make the default serving. */
  portion?: FoodPortion | null;
  count?: number | null;
  /** ADR 0022 F28: where the product comes from; absent = "OFF" (an older server). An OWN product's `code` is its barcode, else "own:<id>". */
  source?: "OFF" | "OWN";
  ownProductId?: number | null;
  /** ADR 0042 (2026-12-26): Open Food Facts' NOVA group of the product; null for none and for an own product, absent from an older server. */
  nova?: Nova | null;
}

/** ADR 0022 F28.3: the body of POST and PUT /api/food/own-products (PUT replaces everything). */
export interface OwnProductInput {
  name: string;
  brand: string | null;
  barcode: string | null;
  unit: "g" | "ml";
  per100: { kcal: number; proteinG: number | null; carbsG: number | null; fatG: number | null; alcoholG: number | null };
}

/** F1.1 */
export interface FoodRecipe {
  recipeId: string;
  name: string;
  kcalPerServing: number | null;
  proteinPerServingG: number | null;
  carbsPerServingG: number | null;
  fatPerServingG: number | null;
}

/** F1.2 */
export interface FoodRecentItem {
  name: string;
  brand: string | null;
  source: FoodSource;
  productCode: string | null;
  recipeId: string | null;
  amount: number;
  unit: FoodUnit;
  kcal: number | null;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  alcoholG?: number | null;
  /** ADR 0041 section 6: for the item's amount; null or absent = none known. */
  micros?: Record<string, number> | null;
  /** ADR 0042 section 6: the NOVA group of the item; null or absent = unknown. */
  nova?: Nova | null;
  /** ADR 0022 F28: the live own product of an OWN item. */
  ownProductId?: number | null;
  per100: Per100 | null;
  portion?: FoodPortion | null;
  count?: number | null;
  /** ADR 0022 F29: the meals this item was logged under (enum order); absent (older server) = none. */
  slots?: FoodSlot[];
}

export interface FoodEstimateItem {
  name: string;
  amount: number;
  unit: FoodUnit;
  kcal: number;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  alcoholG?: number | null;
  /** ADR 0041 section 6: the known fibre, vitamins and minerals for exactly this amount (wire ids); null or absent = none known. */
  micros?: Record<string, number> | null;
  /** ADR 0042 section 6: OFF when the product gave it, else ESTIMATE; null or absent = unknown. */
  nova?: Nova | null;
  /** ADR 0029 section 5: set when the item came from Open Food Facts. */
  product?: { code: string; name: string; brand: string | null } | null;
  /** ADR 0030: the natural portion and how many; `amount` = count x grams (g or ml). Both null for a plain item. */
  portion?: FoodPortion | null;
  count?: number | null;
  /** ADR 0029 P6: what the person can choose instead, whole items for the same amount: products, then the model's own estimate (`product` null). Absent or [] = no choice. */
  options?: FoodEstimateItem[];
  /** ADR 0029 P7: a product was named for it and Open Food Facts gave no answer; absent otherwise (and on an older server). */
  lookupFailed?: boolean;
}

export interface FoodEstimate {
  items: FoodEstimateItem[];
  dropped: number;
  /** ADR 0022 F17.1: the names of the dropped items (at most 10, 60 characters each); empty when none is readable. */
  droppedNames: string[];
  /** ADR 0029 section 5: the model's one clause (at most 160 characters), e.g. "ongeveer 1 bord, ~450 g". */
  assumption?: string | null;
}

export interface TargetHistoryDay {
  date: string;
  intakeKcal: number | null;
  complete: boolean;
  weightAvg7Kg: number | null;
  expenditureKcal: number | null;
  source: "GARMIN" | "ADAPTIVE" | "BODY" | "NONE";
  targetKcal: number | null;
  /** F22 */
  carbTargetG?: number | null;
  /** ADR 0022 F37 (whole kcal; absent on an older server = null; all null without a Garmin). */
  burnedKcal?: number | null;
  burnedRestingKcal?: number | null;
  burnedActiveKcal?: number | null;
  /** Eaten minus burned of a complete day (negative = ate less); the server decides it, a client never subtracts. */
  balanceKcal?: number | null;
  /**
   * ADR 0022 F38: why the day counts or not. CONFIRMED = the person said everything is logged, MARKED = said something is missing,
   * ENOUGH / LOW = the server's guess; null without an intake; absent on an older server = null.
   */
  logStatus?: "CONFIRMED" | "MARKED" | "ENOUGH" | "LOW" | null;
}

/** ADR 0022 F37.3: one ISO week (`from` = its Monday), oldest first; the mean is null under 4 counted days. */
export interface TargetHistoryWeek {
  from: string;
  countedDays: number;
  meanBalanceKcal: number | null;
}

export interface TargetHistory {
  days: TargetHistoryDay[];
  /** Absent on an older server = empty. */
  weeks?: TargetHistoryWeek[];
}

/** POST body (section 7 + F1.4): PLANNED/MEALIE nutrition is computed by the server, client values are ignored. */
export interface FoodEntryInput {
  date: string;
  slot: FoodSlot;
  source: Exclude<FoodSource, "GARMIN">;
  name: string;
  amount: number;
  unit: FoodUnit;
  kcal: number | null;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  /** ADR 0022 F27: QUICK and ESTIMATE only (computed sources ignore it); the five values are sent together. */
  alcoholG?: number | null;
  /** ADR 0041 section 6: ESTIMATE only (the server cleans them; OFF computes its own, others ignore); never typed by hand, never on a PATCH. */
  micros?: Record<string, number> | null;
  /** ADR 0042 section 6: read for ESTIMATE and QUICK only (the server cleans it; OFF computes its own); null = none (an unknown source is never sent back). */
  nova?: Nova | null;
  productCode?: string;
  /** ADR 0022 F28: source OWN; the server computes the nutrition from the product's per 100 and ignores the values here. */
  ownProductId?: number;
  recipeId?: string;
  plannedMealId?: number;
  servings?: number;
  /** ADR 0030: only ESTIMATE and OFF; `portion` is what ONE weighs or holds, the server sets amount = count x grams. */
  portion?: FoodPortion;
  count?: number;
}

/** PATCH: the same fields, all optional; a GARMIN entry only takes `hidden` (F5.2). */
export type FoodEntryPatch = Partial<Omit<FoodEntryInput, "date" | "source" | "micros" | "nova">> & {
  hidden?: boolean;
  /** ADR 0042 section 6: `{group: 1..4}` sets it (source USER), `{group: null}` clears it; absent = unchanged; never a `source`. */
  nova?: { group: number | null };
};

export const INVALID_NUTRITION = "INVALID_NUTRITION";
export const INVALID_SOURCE = "INVALID_SOURCE";
export const ENTRY_NOT_FOUND = "ENTRY_NOT_FOUND";
export const PRODUCT_NOT_FOUND = "PRODUCT_NOT_FOUND";
export const BARCODE_TAKEN = "BARCODE_TAKEN";
export const OWN_PRODUCT_LIMIT = "OWN_PRODUCT_LIMIT";
export const OWN_PRODUCT_NOT_FOUND = "OWN_PRODUCT_NOT_FOUND";
export const FOOD_RATE_LIMIT = "FOOD_RATE_LIMIT";
export const FOOD_SOURCE_UNAVAILABLE = "FOOD_SOURCE_UNAVAILABLE";
export const QUERY_TOO_SHORT = "QUERY_TOO_SHORT";
export const ESTIMATE_DAILY_LIMIT = "ESTIMATE_DAILY_LIMIT";
export const ESTIMATE_FAILED = "ESTIMATE_FAILED";
/** POST /api/food/estimate waits for the model (30 s on the server): 45 s here. */
export const ESTIMATE_TIMEOUT_MS = 45_000;

/** 200 | 400 INVALID_PARAMETER (a malformed date). Default = today. */
export const getFoodDay = (date?: string) => call<FoodDay>("GET", date ? `/api/food?date=${encodeURIComponent(date)}` : "/api/food");
/** 201 entry | 400 INVALID_NUTRITION (+`field` in the body, see {@link ApiError.field}) | 400 INVALID_SOURCE. */
/** ADR 0022 F15.6: logging a fixed meal sends only the id; name and nutrition come from the stored meal. */
export interface FixedMealEntryInput {
  date: string;
  slot: FoodSlot;
  source: "PLANNED";
  fixedMealId: string;
}

export const postFoodEntry = (input: FoodEntryInput | FixedMealEntryInput) => call<FoodEntry>("POST", "/api/food/entries", input);

/** ADR 0022 F35: one meal of a day, by `plannedMealId` or by `fixedMealId`. */
export type FoodSkipTarget = { plannedMealId: number } | { fixedMealId: string };
/** 204 | 400 INVALID_PARAMETER / INVALID_DATE | 404 MEAL_NOT_FOUND (the meal is not on that day any more). */
export const putFoodSkip = (date: string, target: FoodSkipTarget, skipped: boolean) =>
  call<void>("PUT", `/api/food/days/${encodeURIComponent(date)}/skips`, { ...target, skipped });

export const COPY_STALE = "COPY_STALE";
/**
 * ADR 0022 F20: copies the counted entries of `from`'s slot to `date`'s slot in one transaction. 201 `{entries}` (the created
 * entries, in order) | 409 COPY_STALE (the target slot has an entry, or `from` has nothing to copy) | 400 INVALID_DATE.
 */
export const copyFood = (date: string, from: string, slot: FoodSlot) => call<{ entries: FoodEntry[] }>("POST", `/api/food/days/${encodeURIComponent(date)}/copy`, { from, slot });
// ---- ADR 0022 F36: "Mijn maaltijden" (saved meals) --------------------------------------------------------------------------
export const SAVED_MEAL_NOT_FOUND = "SAVED_MEAL_NOT_FOUND";
export const SAVED_MEAL_NAME_TAKEN = "SAVED_MEAL_NAME_TAKEN";
export const SAVED_MEAL_LIMIT = "SAVED_MEAL_LIMIT";
export const MEAL_STALE = "MEAL_STALE";

/** F36.5: one item of a saved meal; `portion` and `count` as in the F5.1 entry. Micros and NOVA are kept on the server, not shown. */
export interface SavedMealItem {
  id: number;
  source: FoodSource;
  name: string;
  brand: string | null;
  amount: number;
  unit: FoodUnit;
  portion: FoodPortion | null;
  count: number | null;
  kcal: number;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  alcoholG: number | null;
}

/** F36.5: the totals are the sums of ONE portion; a macro is null when any item does not know it. */
export interface SavedMeal {
  id: number;
  name: string;
  kcal: number;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  items: SavedMealItem[];
}

/** The PUT's item: a size only for an item whose text changed (`amount` or `count`, never both). */
export interface SavedMealItemPut {
  id: number;
  amount?: number;
  count?: number;
}

/** 200 `{meals}`, last used first | 404 = an older server without the feature (no door, no verb, no group). */
export const getSavedMeals = () => call<{ meals: SavedMeal[] }>("GET", "/api/food/meals");
/** 201 meal | 400 INVALID_NUTRITION (field `name`) | 400 INVALID_PARAMETER | 409 MEAL_STALE | 409 SAVED_MEAL_NAME_TAKEN | 409 SAVED_MEAL_LIMIT. */
export const postSavedMeal = (name: string, entryIds: number[], replace: boolean) => call<SavedMeal>("POST", "/api/food/meals", { name, entryIds, replace });
/** 200 meal | 404 SAVED_MEAL_NOT_FOUND | 400 INVALID_PARAMETER / INVALID_NUTRITION | 409 SAVED_MEAL_NAME_TAKEN. */
export const putSavedMeal = (id: number, name: string, items: SavedMealItemPut[]) => call<SavedMeal>("PUT", `/api/food/meals/${id}`, { name, items });
/** 204 | 404 SAVED_MEAL_NOT_FOUND. */
export const deleteSavedMeal = (id: number) => call<void>("DELETE", `/api/food/meals/${id}`);
/** 201 `{entries}` in item order | 404 SAVED_MEAL_NOT_FOUND | 400 INVALID_NUTRITION / INVALID_PARAMETER / INVALID_DATE. */
export const logSavedMeal = (date: string, mealId: number, slot: FoodSlot, portions: number) =>
  call<{ entries: FoodEntry[] }>("POST", `/api/food/days/${encodeURIComponent(date)}/meals`, { mealId, slot, portions });

/** 200 entry | 400 | 404 ENTRY_NOT_FOUND. */
export const patchFoodEntry = (id: number, patch: FoodEntryPatch) => call<FoodEntry>("PATCH", `/api/food/entries/${id}`, patch);
/** 204 | 400 INVALID_SOURCE (GARMIN) | 404 ENTRY_NOT_FOUND. */
export const deleteFoodEntry = (id: number) => call<void>("DELETE", `/api/food/entries/${id}`);
export const putFoodDay = (date: string, incomplete: boolean) => call<void>("PUT", `/api/food/days/${date}`, { incomplete });
/** ADR 0022 F38.5: exactly one of the two statements; 204 | 400 INVALID_PARAMETER (none or both). */
export const putFoodDayStatement = (date: string, body: { incomplete: boolean } | { complete: boolean }) => call<void>("PUT", `/api/food/days/${date}`, body);
/** 200 product | 404 PRODUCT_NOT_FOUND | 429 FOOD_RATE_LIMIT | 502 FOOD_SOURCE_UNAVAILABLE. */
export const getFoodBarcode = (code: string) => call<FoodProduct>("GET", `/api/food/products/barcode/${encodeURIComponent(code)}`);
/** ADR 0022 F28.3: the person's own products per 100 g or ml, by name. 200 `{products}`. */
export const getOwnProducts = () => call<{ products: FoodProduct[] }>("GET", "/api/food/own-products");
/** 201 product | 400 INVALID_NUTRITION (+`field`) | 409 BARCODE_TAKEN | 409 OWN_PRODUCT_LIMIT. */
export const createOwnProduct = (input: OwnProductInput) => call<FoodProduct>("POST", "/api/food/own-products", input);
/** Full replace. 200 product | 400 INVALID_NUTRITION | 404 OWN_PRODUCT_NOT_FOUND | 409 BARCODE_TAKEN. */
export const updateOwnProduct = (id: number, input: OwnProductInput) => call<FoodProduct>("PUT", `/api/food/own-products/${id}`, input);
/** 204 | 404 OWN_PRODUCT_NOT_FOUND. Entries logged with the product keep their copy (F28.4). */
export const deleteOwnProduct = (id: number) => call<void>("DELETE", `/api/food/own-products/${id}`);
/** 200 (max 20) | 400 QUERY_TOO_SHORT | 429 FOOD_RATE_LIMIT | 502 FOOD_SOURCE_UNAVAILABLE. */
export const searchFoodProducts = (q: string) => call<{ products: FoodProduct[] }>("GET", `/api/food/products?q=${encodeURIComponent(q)}`);
export const getFoodRecent = (limit = 20) => call<{ items: FoodRecentItem[] }>("GET", `/api/food/recent?limit=${limit}`);
export const getFoodRecipes = (q = "") => call<{ recipes: FoodRecipe[] }>("GET", `/api/food/recipes?q=${encodeURIComponent(q)}`);
/** 200 | 400 INVALID_PARAMETER | 400 PHOTO_INVALID | 409 COACH_DISABLED | 503 COACH_UNAVAILABLE | 422 PHOTO_UNSUPPORTED | 429 ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED. Stores nothing. ADR 0029: `photo` (text may then be empty). */
export const postFoodEstimate = (text: string, language: "nl" | "en", photo?: PhotoBody) =>
  call<FoodEstimate>("POST", "/api/food/estimate", photo ? { text, language, photo } : { text, language }, ESTIMATE_TIMEOUT_MS);
/** ADR 0022 F32.2: the entry's macros after the coach's fill; `filled` names the fields the coach supplied (protein, carbs, fat, alcohol order). */
export interface MacroEstimate {
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  alcoholG: number | null;
  filled: ("proteinG" | "carbsG" | "fatG" | "alcoholG")[];
}
/**
 * ADR 0022 F32: the coach's split of one QUICK or ESTIMATE entry's unknown macros. 200 | 404 ENTRY_NOT_FOUND (a 404 WITHOUT a
 * code is an older server without the route) | 400 INVALID_PARAMETER (the language) | 409 MACROS_KNOWN | 409 COACH_DISABLED | 503 COACH_UNAVAILABLE | 429
 * ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED | 503 MODEL_BUSY | 422 MACROS_NOT_ESTIMATED. Stores nothing.
 */
export const estimateMacros = (id: number, language: "nl" | "en") =>
  call<MacroEstimate>("POST", `/api/food/entries/${id}/estimate-macros`, { language }, ESTIMATE_TIMEOUT_MS);
/**
 * ADR 0022 F34.2: the coach's split of one fixed-meal item's unknown macros, the item as the editor reads it now. Stateless:
 * stores nothing. 200 | 400 INVALID_PARAMETER | 400 INVALID_FORMAT | 400 INVALID_NUTRITION | 409 MACROS_KNOWN | 409 COACH_DISABLED |
 * 503 COACH_UNAVAILABLE | 429 ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED | 503 MODEL_BUSY | 422 MACROS_NOT_ESTIMATED (a 404 WITHOUT a
 * code is an older server without the route).
 */
export const estimateItemMacros = (item: FixedMealItem, language: "nl" | "en") =>
  // ADR 0041 V10/V11: the body never carries micros (the item is sent with micros null; the editor keeps them for the save).
  // ADR 0042 row 18: nor the nova (the estimate does not touch it; the editor keeps the item's own for the save).
  call<MacroEstimate>("POST", "/api/food/estimate-macros", { language, item: { ...item, micros: null, nova: null } }, ESTIMATE_TIMEOUT_MS);
export const getFoodPortions = () => call<{ portions: FoodPortionWords[] }>("GET", "/api/food/portions");
/** A read of the history that waits longer than this is a failed read: one that hung kept every later one of the visit away, "Probeer opnieuw" too (#218). */
export const HISTORY_TIMEOUT_MS = 20_000;
export const getTargetHistory = (weeks = 8) => call<TargetHistory>("GET", `/api/food/target/history?weeks=${weeks}`, undefined, HISTORY_TIMEOUT_MS);

// --- Push notifications (ADR 0031 section 6; D79) ---
// Every path under /api/notifications and PUT/DELETE /api/workouts/{id}/feel; the same /api filter and login session.

export type WeighCadence = "WEEKLY" | "BIWEEKLY" | "OFF";
export type NotificationType = "workout" | "weighIn" | "bodyCheck" | "garmin" | "week" | "energyLow" | "dayCheck";

/** GET/PUT /api/notifications/settings; GET returns the effective values (defaults filled in). */
export interface NotificationSettings {
  enabled: boolean;
  /**
   * `weighIn` is derived (weighCadence != OFF) in every response and ignored on PUT (ADR 0031 A1). `dayCheck` (ADR 0035 section 11.7, the
   * evening reminder): absent from an older server, and NULL (not asked) reads as false.
   */
  types: Record<Exclude<NotificationType, "dayCheck">, boolean> & { dayCheck?: boolean };
  /** ADR 0035 section 11.7: "HH:mm" of the evening reminder. Absent from an older server: the Meldingen row is not drawn. */
  dayCheckAt?: string;
  /** ADR 0035 section 11.7: notifications on and at least one device enabled (a pause does not count). Absent from an older server = false. */
  reachesDevice?: boolean;
  /** The single source for T2: OFF = off. */
  weighCadence: WeighCadence;
  /** GET only: what to preselect when the user turns T2 on from OFF (WEEKLY for LOSE/GAIN, else BIWEEKLY). */
  suggestedWeighCadence: "WEEKLY" | "BIWEEKLY";
  /** ADR 0031 A6 (read-only echo of the coach profile's weigh days): non-empty = T2 is in plan mode; absent on an older server (= no plan). Never sent on PUT. */
  weighDays?: number[];
  /** GET only (ADR 0033 section 9): the `types` keys the page does not show (an off function; workout/garmin without a key). PUT still stores their values. */
  hidden?: NotificationType[];
  /** "HH:mm"; equal = no quiet hours. */
  quietFrom: string;
  quietTo: string;
  /** 1 to 3. */
  dailyCap: number;
  details: boolean;
  /** ISO instant while paused, else null. */
  pausedUntil: string | null;
  language: "nl" | "en";
}

export interface NotificationDevice {
  id: number;
  label: string;
  enabled: boolean;
  createdAt: string;
  lastSuccessAt: string | null;
  lastFailureAt: string | null;
}

/** The browser's PushSubscription as JSON (endpoint + keys), plus a label and the UI language. */
export interface DeviceSubscription {
  endpoint: string;
  keys: { p256dh: string; auth: string };
  label: string;
  language: "nl" | "en";
}

/** POST /devices/{id}/test: sends now; `ok` false carries the push service's `status` and `reason`. */
export interface DeviceTestResult {
  ok: boolean;
  status: number | null;
  reason: string | null;
}

export type FeelValue = "GOOD" | "HARD";
/** A workout's feel (PUT answer, and the detail's `feel` field, null when none is stored). */
export interface Feel {
  feel: FeelValue;
  note: string | null;
  updatedAt: string;
}

export const FEEL_NOTE_MAX = 200;

export const getVapidKey = () => call<{ publicKey: string }>("GET", "/api/notifications/vapid-key");
export const getNotificationSettings = () => call<NotificationSettings>("GET", "/api/notifications/settings");
/**
 * Answers the effective settings (same shape as GET). `suggestedWeighCadence` is read-only and `pausedUntil` is ignored by
 * the server (ADR 0031 A3.5: a pause changes only through POST /pause), so neither is sent.
 */
export const putNotificationSettings = (settings: NotificationSettings) => {
  const { suggestedWeighCadence, pausedUntil, weighDays, hidden, dayCheckAt, reachesDevice, ...body } = settings;
  void hidden; // read-only (ADR 0033 section 9)
  void dayCheckAt; // read-only (ADR 0035 section 11.7)
  void reachesDevice;
  void suggestedWeighCadence;
  void pausedUntil;
  void weighDays; // read-only echo (ADR 0031 A6): edited on the coach profile
  return call<NotificationSettings>("PUT", "/api/notifications/settings", body);
};
/** The wait for the answer to the reminder question (ADR 0035 section 11.12): out of time = failed. */
export const DAY_CHECK_TIMEOUT_MS = 15_000;
/**
 * `PUT /api/notifications/day-check` (ADR 0035 section 11.7): the answer to the reminder question, `true` = yes, `false` = no. 200 the notification
 * settings | 401 | 400 INVALID_PARAMETER | 400 INVALID_NOTIFICATION_SETTINGS (`field: on`). A plain call, no consent check.
 */
export const putDayCheck = (on: boolean) => call<NotificationSettings>("PUT", "/api/notifications/day-check", { on }, DAY_CHECK_TIMEOUT_MS);
/** `until` "morning" = the next end of quiet hours, "7d" = seven days, null = resume. */
export const postNotificationPause = (until: "morning" | "7d" | null) => call<NotificationSettings>("POST", "/api/notifications/pause", { until });
export const getNotificationDevices = () => call<NotificationDevice[]>("GET", "/api/notifications/devices");
export const postNotificationDevice = (subscription: DeviceSubscription) => call<NotificationDevice>("POST", "/api/notifications/devices", subscription);
export const patchNotificationDevice = (id: number, patch: { enabled?: boolean; label?: string }) =>
  call<NotificationDevice | undefined>("PATCH", `/api/notifications/devices/${id}`, patch);
export const deleteNotificationDevice = (id: number) => call<void>("DELETE", `/api/notifications/devices/${id}`);
export const postDeviceTest = (id: number) => call<DeviceTestResult>("POST", `/api/notifications/devices/${id}/test`);

const feelPath = (activityId: number | string) => `/api/workouts/${encodeURIComponent(String(activityId))}/feel`;
export const FEEL_CLOSED = "FEEL_CLOSED";
/**
 * 200 {feel, note, updatedAt} | 409 FEEL_CLOSED outside the window. ADR 0031 A3.4: no `note` key keeps the stored note;
 * `note: null` (or "") clears it, so a form passes null when its field is empty and the ask buttons pass undefined.
 */
export const putFeel = (activityId: number | string, feel: FeelValue, note?: string | null) =>
  call<Feel>("PUT", feelPath(activityId), note === undefined ? { feel } : { feel, note });
/** 204 | 409 FEEL_CLOSED outside the window. */
export const deleteFeel = (activityId: number | string) => call<void>("DELETE", feelPath(activityId));

// --- Feedback as a GitHub issue (ADR 0032 section 6; D88) ---

/** GET /api/feedback. `available` false hides the Instellingen row; `screenshots` false hides the picker and its warning. */
export interface FeedbackInfo {
  available: boolean;
  screenshots: boolean;
  dailyLimit: number;
}

export const FEEDBACK_OFF: FeedbackInfo = { available: false, screenshots: false, dailyLimit: 5 };

/** Any non-200 answer, a network error or an unusable body is "not available" (quiet: no error line on the root). */
export async function getFeedback(): Promise<FeedbackInfo> {
  try {
    const res = await apiFetch("/api/feedback", { cache: "no-store" });
    if (res.status !== 200) return FEEDBACK_OFF;
    const b = (await res.json()) as Partial<FeedbackInfo>;
    if (typeof b.available !== "boolean") return FEEDBACK_OFF;
    return { available: b.available, screenshots: b.screenshots === true, dailyLimit: typeof b.dailyLimit === "number" ? b.dailyLimit : 5 };
  } catch {
    return FEEDBACK_OFF;
  }
}

export interface FeedbackInput {
  text: string;
  /** The first path segment of the last page outside Instellingen (lib/lastPage.ts), or null. */
  page: string | null;
  appVersion: string | null;
  screenshot?: PhotoBody;
}

/** The problem codes the form words (ADR 0032 section 8.1 `feedback.error.*`). Any other failure is FEEDBACK_FAILED. */
export type FeedbackProblem = "FEEDBACK_DAILY_LIMIT" | "FEEDBACK_FAILED" | "FEEDBACK_UNAVAILABLE" | "PHOTO_INVALID" | typeof DEMO_READ_ONLY;

/** POST /api/feedback: 204 -> undefined; otherwise the problem code (a network error or an unexpected status is FEEDBACK_FAILED). */
export async function sendFeedback(input: FeedbackInput): Promise<void | FeedbackProblem> {
  const body: Record<string, unknown> = { text: input.text, page: input.page, appVersion: input.appVersion };
  if (input.screenshot) body.screenshot = input.screenshot;
  let res: Response;
  try {
    res = await apiFetch("/api/feedback", { method: "POST", cache: "no-store", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
  } catch {
    return "FEEDBACK_FAILED";
  }
  if (res.status === 204) return;
  let code: unknown = null;
  try {
    code = ((await res.json()) as { code?: unknown }).code;
  } catch {
    // no usable body
  }
  if (res.status === 403 && code === DEMO_READ_ONLY) return DEMO_READ_ONLY;
  if (res.status === 429 && code === "FEEDBACK_DAILY_LIMIT") return "FEEDBACK_DAILY_LIMIT";
  if (res.status === 503 && code === "FEEDBACK_UNAVAILABLE") return "FEEDBACK_UNAVAILABLE";
  if (res.status === 400 && code === "PHOTO_INVALID") return "PHOTO_INVALID";
  return "FEEDBACK_FAILED";
}

/** GET /api/admin/feedback/{userId}/{id}/screenshot (admin): the image, or the HTTP status that refused it (0 = no answer). */
export async function getFeedbackScreenshot(userId: string, id: string): Promise<Blob | number> {
  try {
    const res = await apiFetch(`/api/admin/feedback/${encodeURIComponent(userId)}/${encodeURIComponent(id)}/screenshot`, { cache: "no-store" });
    return res.status === 200 ? await res.blob() : res.status;
  } catch {
    return 0;
  }
}
