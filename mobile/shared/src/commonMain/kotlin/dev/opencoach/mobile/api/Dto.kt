package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of the REST contract (section 6 of ADRs 0004, 0007, 0008, 0009, 0010, 0011; frontend/lib/api.ts is the
// web's mirror of the same JSON). Unknown fields are ignored (see ApiJson); nullable = the API may send null;
// a default = the field may be absent. Measured values are Double (the backend rounds to 1 decimal), counts Int,
// ids Long.

// ---- Sync (ADR 0001) ----

@Serializable
data class SyncRun(
    val id: Long,
    val trigger: String,
    val status: String,
    val startedAt: String,
    val finishedAt: String? = null,
    val error: String? = null,
)

@Serializable
data class StreamStatus(
    val stream: String,
    val oldestSyncedDate: String? = null,
    val newestSyncedDate: String? = null,
    val backfillComplete: Boolean = false,
    val lastAttemptAt: String? = null,
    val lastSuccessAt: String? = null,
    val lastError: String? = null,
)

@Serializable
data class SyncStatus(
    val enabled: Boolean,
    val disabledReason: String? = null,
    val running: Boolean,
    val lastRun: SyncRun? = null,
    val streams: List<StreamStatus> = emptyList(),
    /** ADR 0033 section 4: the first sync's progress; null when the mode is not CONNECTED (and from an older server). */
    val backfill: Backfill? = null,
)

// ---- Dashboard (ADR 0004, 0011) ----

@Serializable
data class Baseline(val mean: Double? = null, val sampleDays: Int = 0, val valid: Boolean = false, val sd: Double? = null)

@Serializable
data class DayValue(val date: String, val value: Double? = null)

@Serializable
data class Metric(
    val value: Double? = null,
    val unit: MetricUnit = MetricUnit.UNKNOWN,
    val baseline7d: Baseline? = null,
    val baseline28d: Baseline? = null,
    val deltaVs7d: Double? = null,
    val last7Days: List<DayValue> = emptyList(),
)

@Serializable
data class HrvBand(val lowUpper: Double? = null, val balancedLow: Double? = null, val balancedUpper: Double? = null)

@Serializable
data class FactorRange(
    val key: FactorKey = FactorKey.UNKNOWN,
    val status: RangeStatus,
    val low: Double? = null,
    val high: Double? = null,
    val source: RangeSource? = null,
    val nightsNeeded: Int? = null,
)

@Serializable
data class ReadinessFactor(
    val key: FactorKey,
    val status: FactorStatus,
    val missingReason: MissingReason? = null,
    val weight: Double = 0.0,
    val effectiveWeight: Double = 0.0,
    val value: Double? = null,
    val unit: MetricUnit = MetricUnit.UNKNOWN,
    val reference: Map<String, Double>? = null,
    val subScore: Double? = null,
    val contribution: Double? = null,
    val range: FactorRange? = null,
)

@Serializable
data class Readiness(
    val status: DataStatus,
    val score: Double? = null,
    val band: ReadinessBand? = null,
    val coverage: Double = 0.0,
    val factors: List<ReadinessFactor> = emptyList(),
)

@Serializable
data class TrendWindow(val mean: Double? = null, val n: Int = 0)

@Serializable
data class Trend(
    val metric: TrendMetric,
    val status: DataStatus,
    val recent: TrendWindow = TrendWindow(),
    val longTerm: TrendWindow = TrendWindow(),
    val delta: Double? = null,
    val direction: TrendDirection? = null,
    val threshold: Double? = null,
)

@Serializable
data class SleepFeedback(val score: String? = null, val insight: String? = null)

@Serializable
data class SleepStages(
    val deepSeconds: Double? = null,
    val lightSeconds: Double? = null,
    val remSeconds: Double? = null,
    val awakeSeconds: Double? = null,
)

@Serializable
data class SleepNeed(val actual: Double? = null, val baseline: Double? = null)

@Serializable
data class Sleep(
    val score: Metric,
    val duration: Metric,
    /** Garmin's open set (EXCELLENT, GOOD, FAIR, POOR, ...). */
    val qualifier: String? = null,
    val stages: SleepStages = SleepStages(),
    val needMinutes: SleepNeed = SleepNeed(),
    val feedback: SleepFeedback? = null,
)

@Serializable
data class Hrv(
    val lastNight: Metric,
    val weeklyAvg: Double? = null,
    /** Garmin's open set (POOR, LOW, UNBALANCED, BALANCED, NONE, ...). */
    val status: String? = null,
    val band: HrvBand = HrvBand(),
)

@Serializable
data class BodyBattery(
    val atWake: Metric,
    val charged: Double? = null,
    val drained: Double? = null,
    val highest: Double? = null,
    val lowest: Double? = null,
)

@Serializable
data class StressDurations(
    val restSeconds: Double? = null,
    val lowSeconds: Double? = null,
    val mediumSeconds: Double? = null,
    val highSeconds: Double? = null,
)

@Serializable
data class Stress(val average: Metric, val max: Double? = null, val durations: StressDurations = StressDurations())

@Serializable
data class IntensityBreakdown(val moderate: Double? = null, val vigorous: Double? = null, val goal: Double? = null)

@Serializable
data class DayActivity(
    val steps: Metric,
    val stepGoal: Double? = null,
    val intensityMinutes: Metric,
    val intensityMinutesBreakdown: IntensityBreakdown = IntensityBreakdown(),
)

@Serializable
data class Load(val acute7d: Double = 0.0, val chronic28dWeekly: Double = 0.0, val ratio: Double? = null)

@Serializable
data class DayWorkout(
    val id: Long,
    val typeKey: String? = null,
    val name: String? = null,
    val startTimeLocal: String? = null,
    val durationSeconds: Double? = null,
)

@Serializable
data class YouVsGarminDay(
    val date: String,
    val energy: Int? = null,
    val readinessScore: Double? = null,
    val readinessBand: ReadinessBand? = null,
    val agreement: Agreement? = null,
)

@Serializable
data class DashboardDay(
    val date: String,
    val lastSyncedAt: String? = null,
    val readiness: Readiness,
    val sleep: Sleep,
    val hrv: Hrv,
    val bodyBattery: BodyBattery,
    val restingHeartRate: Metric,
    val stress: Stress,
    val activity: DayActivity,
    val load: Load = Load(),
    val workouts: List<DayWorkout> = emptyList(),
    /** Top 3 OK + CLEAR cards; null when the date is not today. */
    val insights: List<InsightCard>? = null,
    val checkin: CheckIn? = null,
    val body: List<TodayEntry> = emptyList(),
    val youVsGarmin: List<YouVsGarminDay> = emptyList(),
    val trends: List<Trend> = emptyList(),
)

// ---- Workouts (ADR 0007) ----

@Serializable
data class WorkoutSummary(
    val id: Long,
    val name: String? = null,
    val typeKey: String? = null,
    val startTime: String,
    val startTimeLocal: String? = null,
    val durationSeconds: Double? = null,
    val distanceMeters: Double? = null,
    val averageHeartRate: Double? = null,
    val maxHeartRate: Double? = null,
    val aerobicTrainingEffect: Double? = null,
    val anaerobicTrainingEffect: Double? = null,
    val trainingEffectLabel: String? = null,
    val trainingLoad: Double? = null,
    val hasHeartRate: Boolean = false,
    val hasRoute: Boolean = false,
    // Detail only.
    val endTime: String? = null,
    val calories: Double? = null,
    val bodyBatteryDifference: Double? = null,
)

@Serializable
data class WorkoutTypeCount(val typeKey: String, val count: Int)

@Serializable
data class WorkoutList(
    val workouts: List<WorkoutSummary> = emptyList(),
    /** Opaque cursor: pass back verbatim as `before`, never parse it. */
    val nextBefore: String? = null,
    val types: List<WorkoutTypeCount> = emptyList(),
)

@Serializable
data class HeartRatePoint(val t: Double, val bpm: Double)

@Serializable
data class HeartRateZones(val sport: String? = null, val floors: List<Double?> = emptyList())

@Serializable
data class WorkoutHeartRate(
    val points: List<HeartRatePoint> = emptyList(),
    val sampleCount: Int = 0,
    val zones: HeartRateZones? = null,
    val timeInZoneSeconds: List<Double?>? = null,
)

@Serializable
data class WorkoutRecovery(
    val garminRecoveryHeartRate: Double? = null,
    val drop60s: Double? = null,
    val drop120s: Double? = null,
)

@Serializable
data class WorkoutOverlap(
    val id: Long,
    val typeKey: String? = null,
    val name: String? = null,
    val startTime: String,
    val startTimeLocal: String? = null,
)

@Serializable
data class ReadinessSummary(val status: DataStatus, val score: Double? = null, val band: ReadinessBand? = null)

@Serializable
data class MorningResponse(
    val index: Int,
    val date: String,
    val status: DataStatus,
    val readiness: ReadinessSummary? = null,
    val sleepScore: Metric? = null,
    val sleepDuration: Metric? = null,
    val hrv: Metric? = null,
    val hrvBand: HrvBand? = null,
    val restingHeartRate: Metric? = null,
    val bodyBatteryAtWake: Metric? = null,
    val overlaps: List<WorkoutOverlap> = emptyList(),
)

@Serializable
data class ResponseWindow(val start: String, val end: String)

@Serializable
data class MorningBefore(val date: String, val readiness: ReadinessSummary? = null)

@Serializable
data class WorkoutResponse(
    val window: ResponseWindow,
    val before: MorningBefore,
    /** Always 2: morning 1 and morning 2. */
    val mornings: List<MorningResponse> = emptyList(),
)

@Serializable
data class NextMorning(
    val date: String,
    val status: DataStatus,
    val readinessScore: Double? = null,
    val readinessBand: ReadinessBand? = null,
)

@Serializable
data class ComparisonSession(
    val id: Long,
    val startTimeLocal: String? = null,
    val current: Boolean = false,
    val durationSeconds: Double? = null,
    val averageHeartRate: Double? = null,
    val maxHeartRate: Double? = null,
    val timeInZoneSeconds: List<Double?>? = null,
    val aerobicTrainingEffect: Double? = null,
    val anaerobicTrainingEffect: Double? = null,
    val trainingLoad: Double? = null,
    val nextMorning: NextMorning? = null,
)

@Serializable
data class ComparisonTypical(
    val durationSeconds: Double? = null,
    val averageHeartRate: Double? = null,
    val maxHeartRate: Double? = null,
    val aerobicTrainingEffect: Double? = null,
    val anaerobicTrainingEffect: Double? = null,
    val trainingLoad: Double? = null,
    val nextMorningReadinessScore: Double? = null,
)

@Serializable
data class Comparison(
    val typeKey: String? = null,
    val sessions: List<ComparisonSession> = emptyList(),
    val typical: ComparisonTypical? = null,
)

@Serializable
data class RoutePoint(
    val x: Double,
    val y: Double,
    val t: Double,
    val bpm: Double? = null,
    val zone: Int? = null,
    val speedMps: Double? = null,
)

@Serializable
data class Route(
    val pointCount: Int = 0,
    val widthMeters: Double = 0.0,
    val heightMeters: Double = 0.0,
    val points: List<RoutePoint> = emptyList(),
)

@Serializable
data class WorkoutDetail(
    val workout: WorkoutSummary,
    val heartRate: WorkoutHeartRate = WorkoutHeartRate(),
    val route: Route? = null,
    val recovery: WorkoutRecovery = WorkoutRecovery(),
    val response: WorkoutResponse,
    val comparison: Comparison = Comparison(),
    /** ADR 0031 section 6: how the person said it went; null = not answered. */
    val feel: WorkoutFeel? = null,
)

// ---- What works + check-in (ADR 0008) ----

@Serializable
data class MetricEffect(
    val metric: EffectMetric,
    val sampleSize: Int = 0,
    val delta: Double? = null,
    val effectSd: Double? = null,
    val sameDirection: Int? = null,
)

@Serializable
data class InsightHeadline(
    val metric: EffectMetric,
    val delta: Double,
    val effectSd: Double,
    val valence: Valence? = null,
)

@Serializable
data class InsightGroup(
    val key: InsightGroupKey,
    val sessionCount: Int = 0,
    /** Journal groups count days instead of sessions. */
    val dayCount: Int = 0,
    val effects: List<MetricEffect> = emptyList(),
)

@Serializable
data class InsightSession(val id: Long, val startTimeLocal: String, val group: InsightGroupKey? = null)

@Serializable
data class InsightCard(
    val id: String,
    val kind: InsightKind,
    val typeKey: String,
    val status: DataStatus,
    val strength: InsightStrength? = null,
    val sampleSize: Int = 0,
    val excludedOverlap: Int = 0,
    val headline: InsightHeadline? = null,
    val recoveredBy: RecoveredBy? = null,
    val groups: List<InsightGroup> = emptyList(),
    val sessions: List<InsightSession> = emptyList(),
    /** ADR 0008 amendment 2026-12-28 point 5: true only for a CLEAR card whose sessions nearly always fall on fixed days of the week; a missing field is false. */
    val fixedDays: Boolean = false,
)

@Serializable
data class JournalCard(
    val id: String,
    val item: JournalItem,
    val status: DataStatus,
    val strength: InsightStrength? = null,
    val sampleSize: Int = 0,
    val alsoWorkoutDays: Int = 0,
    val headline: InsightHeadline? = null,
    val groups: List<InsightGroup> = emptyList(),
    val days: List<String> = emptyList(),
    /** As on [InsightCard]. */
    val fixedDays: Boolean = false,
)

@Serializable
data class JournalInsights(val minDays: Int = 0, val startedOn: String? = null, val cards: List<JournalCard> = emptyList())

@Serializable
data class InsightsResponse(
    val asOf: String,
    val minSessions: Int = 5,
    val cards: List<InsightCard> = emptyList(),
    val journal: JournalInsights = JournalInsights(),
)

@Serializable
data class CheckIn(val date: String, val energy: Int, val updatedAt: String)

@Serializable
data class CheckInToday(val date: String, val checkin: CheckIn? = null)

@Serializable
data class CheckInInput(val energy: Int)

// ---- Experience home, body log (ADR 0009, 0011) ----

@Serializable
data class OnsetActivity(
    val activityId: Long,
    val typeKey: String? = null,
    val name: String? = null,
    val startTimeLocal: String,
    val source: EntrySource = EntrySource.UNKNOWN,
)

@Serializable
data class OpenPart(
    val part: String,
    val kind: BodyKind,
    val severity: BodySeverity,
    val since: String,
    val lastEntryDate: String,
    val trend: BodyAnswer? = null,
    val source: EntrySource = EntrySource.UNKNOWN,
    val flags: List<BodyFlag> = emptyList(),
    val onsetAfter: List<OnsetActivity> = emptyList(),
)

@Serializable
data class TodayEntry(
    val part: String,
    val kind: BodyKind? = null,
    val severity: BodySeverity? = null,
    val answer: BodyAnswer? = null,
    val ratingTagActivityId: Long? = null,
    val answerTagActivityId: Long? = null,
    val updatedAt: String,
)

@Serializable
data class LastRating(val date: String, val kind: BodyKind, val severity: BodySeverity)

@Serializable
data class FollowUp(val part: String, val last: LastRating, val onsetAfter: List<OnsetActivity> = emptyList(), val since: String)

@Serializable
data class TagOption(val activityId: Long, val typeKey: String? = null, val name: String? = null, val startTimeLocal: String)

@Serializable
data class Body(
    val open: List<OpenPart> = emptyList(),
    val today: List<TodayEntry> = emptyList(),
    val followUps: List<FollowUp> = emptyList(),
    val tagOptions: List<TagOption> = emptyList(),
)

@Serializable
data class BodyRatingInput(val kind: BodyKind, val severity: BodySeverity, val tagActivityId: Long? = null)

@Serializable
data class FollowUpInput(val answer: BodyAnswer, val tagActivityId: Long? = null)

/** One reason of the call; which optional fields are set depends on `code` (ADR 0009 section 5.4). */
@Serializable
data class CallReason(
    val code: CallReasonCode,
    val effect: ReasonEffect = ReasonEffect.UNKNOWN,
    val cap: CallLevel? = null,
    val metric: EffectMetric? = null,
    val value: Double? = null,
    val usual: Double? = null,
    val delta: Double? = null,
    val part: String? = null,
    val kind: BodyKind? = null,
    val severity: BodySeverity? = null,
    val since: String? = null,
    val trend: BodyAnswer? = null,
    val ratio: Double? = null,
    val energy: Double? = null,
    val activityId: Long? = null,
    val typeKey: String? = null,
    val aerobicTrainingEffect: Double? = null,
    val anaerobicTrainingEffect: Double? = null,
    val score: Double? = null,
    val band: ReadinessBand? = null,
    val yesterdayBand: ReadinessBand? = null,
    /** ADR 0020 WEEK_CAREFUL / WEEK_FITTER: the early warning is the reason's wording; signals <= 2. */
    val early: Boolean = false,
    val signals: List<WeekSignal> = emptyList(),
)

@Serializable
data class CallSign(
    val metric: EffectMetric,
    val verdict: SignVerdict,
    val value: Double? = null,
    val usual: Double? = null,
    val delta: Double? = null,
)

@Serializable
data class TodaysCall(
    val status: DataStatus,
    val level: CallLevel? = null,
    val reasons: List<CallReason> = emptyList(),
    val signs: List<CallSign> = emptyList(),
    /** ADR 0033 section 5.2: CHECKIN = built from today's check-in and spots alone (no Garmin). An older server sends none: GARMIN. */
    val basis: CallBasis = CallBasis.GARMIN,
)

@Serializable
data class PainObservation(val date: String, val outcome: BodyAnswer, val source: EntrySource = EntrySource.UNKNOWN, val activityId: Long? = null)

@Serializable
data class OtherDays(val n: Int = 0, val worse: Int = 0, val same: Int = 0, val better: Int = 0)

@Serializable
data class PainPattern(
    val typeKey: String? = null,
    val status: DataStatus,
    val direction: PatternDirection? = null,
    val n: Int = 0,
    val worse: Int = 0,
    val same: Int = 0,
    val better: Int = 0,
    val tagged: Int = 0,
    val auto: Int = 0,
    val otherDays: OtherDays = OtherDays(),
    val journalItem: JournalItem? = null,
    val observations: List<PainObservation> = emptyList(),
)

@Serializable
data class PatternHeadline(val worse: String? = null, val better: String? = null)

@Serializable
data class PainPartPatterns(
    val part: String,
    val open: Boolean = false,
    val observations: Int = 0,
    val headline: PatternHeadline = PatternHeadline(),
    val patterns: List<PainPattern> = emptyList(),
)

@Serializable
data class PainPatterns(val minObservations: Int = 0, val parts: List<PainPartPatterns> = emptyList())

@Serializable
data class Home(
    val date: String,
    val lastSyncedAt: String? = null,
    val checkin: CheckIn? = null,
    val body: Body = Body(),
    val call: TodaysCall,
    val painPatterns: PainPatterns = PainPatterns(),
    /** Always 5 (SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD). */
    val ranges: List<FactorRange> = emptyList(),
    val journal: Journal = Journal(),
)

// ---- Journal (ADR 0010) ----

@Serializable
data class JournalEntry(
    val date: String,
    val item: JournalItem,
    /** "HH:mm" local, or null. */
    val time: String? = null,
    val parts: List<String> = emptyList(),
    val source: EntrySource = EntrySource.UNKNOWN,
    val momentId: String? = null,
    val updatedAt: String,
)

@Serializable
data class JournalDay(val date: String = "", val entries: List<JournalEntry> = emptyList())

@Serializable
data class MomentHeartRate(val mean: Double, val usual: Double, val delta: Double)

@Serializable
data class Moment(
    val id: String,
    val date: String,
    val kind: MomentKind,
    val eventType: MomentEventType = MomentEventType.UNKNOWN,
    val start: String,
    val end: String,
    val durationMinutes: Int = 0,
    val bodyBatteryImpact: Double = 0.0,
    val heartRate: MomentHeartRate? = null,
    val labelOptions: List<JournalItem> = emptyList(),
)

@Serializable
data class Journal(
    val today: JournalDay = JournalDay(),
    val yesterday: JournalDay = JournalDay(),
    /** Open moments, newest first. */
    val moments: List<Moment> = emptyList(),
)

@Serializable
data class JournalEntryInput(val time: String? = null, val parts: List<String> = emptyList())

@Serializable
data class MomentLabelInput(val item: JournalItem, val parts: List<String> = emptyList())

@Serializable
data class MomentDismissInput(val reason: DismissReason? = null)

/** The ProblemDetail body of an error answer; only `code` is used. */
@Serializable
data class Problem(val code: String? = null, val status: Int? = null, /** ADR 0022 F1.3: the field an INVALID_NUTRITION names. */ val field: String? = null)

// ---- History series (ADR 0013) ----

/** One calendar day of GET /api/history; every value nullable (not reported / readiness not OK). */
@Serializable
data class HistoryDay(
    val date: String,
    val readinessScore: Double? = null,
    val readinessBand: ReadinessBand? = null,
    val readinessStatus: DataStatus? = null,
    val sleepScore: Double? = null,
    val sleepSeconds: Double? = null,
    val hrv: Double? = null,
    val restingHr: Double? = null,
    val bodyBatteryAtWake: Double? = null,
    val loadRatio: Double? = null,
)

/** `bands` are TODAY's ranges (the same as /api/home `ranges`), keyed by factor. */
@Serializable
data class History(
    val from: String,
    val to: String,
    val days: List<HistoryDay> = emptyList(),
    val bands: Map<FactorKey, FactorRange> = emptyMap(),
)

/** The fixed chart ranges (design v2 §8: 7 d · 4 w · 3 m · 1 j). */
enum class HistoryRange(val days: Int) { WEEK(7), FOUR_WEEKS(28), THREE_MONTHS(90), YEAR(365) }

// ---- Strength progression coach (ADR 0015 section 5) ----

/** What the last open session lifted, as the advice shows it: "3 × 12 gehaald". */
@Serializable
data class AdviceEvidence(
    val sets: Int = 0,
    val repsPerSet: List<Int> = emptyList(),
    val weightKg: Double? = null,
    val repHigh: Int = 0,
)

/** One open piece of advice: a workout edit (UPDATE_WORKOUT) or a weight to try (ADD_WEIGHT). The id is stable. */
@Serializable
data class StrengthAdvice(
    val id: String,
    val kind: AdviceKind = AdviceKind.UNKNOWN,
    val reason: AdviceReason = AdviceReason.UNKNOWN,
    val exerciseKey: String,
    val category: String? = null,
    val exerciseName: String? = null,
    val workoutName: String? = null,
    val sessionDate: String,
    val activityId: Long = 0,
    val fromKg: Double,
    val toKg: Double,
    val evidence: AdviceEvidence = AdviceEvidence(),
    /** ADR 0016: the body part a HOLD advice waits for; null for every other kind. */
    val part: String? = null,
)

/** ADR 0015 K16: the best set of one of the last five sessions of a pinned exercise ([kg] null = bodyweight). */
@Serializable
data class RecentSet(
    val date: String,
    val activityId: Long = 0,
    val kg: Double? = null,
    val reps: Int = 0,
    val e1rmKg: Double? = null,
)

/**
 * One exercise of the overview; top, planned and next weight are null for bodyweight exercises. K16 (B19): [pinned], the latest session's
 * [e1rmKg] and (pinned exercises only) the best set of the last five sessions, oldest first.
 */
@Serializable
data class StrengthExercise(
    val exerciseKey: String,
    val category: String? = null,
    val exerciseName: String? = null,
    val sessions: Int = 0,
    val lastDate: String,
    val topKg: Double? = null,
    val plannedKg: Double? = null,
    val nextKg: Double? = null,
    val trend: StrengthTrend = StrengthTrend.UNKNOWN,
    val openAdvice: Boolean = false,
    val pinned: Boolean = false,
    val e1rmKg: Double? = null,
    val recent: List<RecentSet> = emptyList(),
)

/** GET /api/strength (and the answer of every advice write). */
@Serializable
data class StrengthOverview(
    val advice: List<StrengthAdvice> = emptyList(),
    val exercises: List<StrengthExercise> = emptyList(),
    /** ADR 0015, amendment 2026-12-26: decided suggestions that are still candidates; an older server sends none. */
    val decided: List<DecidedAdvice> = emptyList(),
)

@Serializable
enum class AdviceState { DONE, DISMISSED, UNKNOWN }

@Serializable
data class DecidedAdvice(val advice: StrengthAdvice, val decision: AdviceState = AdviceState.UNKNOWN)

@Serializable
data class StrengthSettings(
    val repLow: Int,
    val repHigh: Int,
    val sets: Int,
    val stepKg: Double,
    val source: SettingsSource = SettingsSource.UNKNOWN,
)

@Serializable
data class StrengthSession(
    val date: String,
    val activityId: Long = 0,
    val workoutName: String? = null,
    val topKg: Double? = null,
    val plannedKg: Double? = null,
    val volumeKg: Double = 0.0,
    val sets: Int = 0,
    val reps: Int = 0,
    val repsPerSet: List<Int> = emptyList(),
    val targetReached: Boolean = false,
    /** K14: the estimated max of the session's best set; null for bodyweight or sets above 12 reps. */
    val e1rmKg: Double? = null,
)

/** GET /api/strength/exercises/{key}?days= (and the answer of the settings writes). */
@Serializable
data class StrengthExerciseDetail(
    val exerciseKey: String,
    val category: String? = null,
    val exerciseName: String? = null,
    val from: String,
    val to: String,
    val settings: StrengthSettings,
    val sessions: List<StrengthSession> = emptyList(),
    val advice: List<StrengthAdvice> = emptyList(),
    /** K16 (B19): the exercise is pinned to the top of Kracht. */
    val pinned: Boolean = false,
)

/** Body of PUT /api/strength/exercises/{key}/settings. */
@Serializable
data class StrengthSettingsInput(val repLow: Int, val repHigh: Int, val sets: Int, val stepKg: Double)

/** The progress page's range control (ADR 0015 section 5: days 90 / 182 / 365; 182 is the server default). */
enum class StrengthRange(val days: Int) { THREE_MONTHS(90), SIX_MONTHS(182), YEAR(365) }

// ---- Pain-aware coach (ADR 0016 section 5) ----

/** One suggested exercise of a spot; `photo` is a server path (prefix it with the server address). */
@Serializable
data class SuggestedExercise(
    val id: String,
    val role: ExerciseRole = ExerciseRole.UNKNOWN,
    val name: String,
    val level: String? = null,
    val equipment: String? = null,
    val primaryMuscles: List<String> = emptyList(),
    /** Garmin's exercise key, `CATEGORY.NAME`; null when the library has no match. */
    val garmin: String? = null,
    val photo: String? = null,
    val doneToday: Boolean = false,
)

/** One open spot with what helps; REST spots (and the list endpoint's rows) have no exercises. */
@Serializable
data class SuggestionSpot(
    val part: String,
    val kind: BodyKind = BodyKind.UNKNOWN,
    val severity: BodySeverity = BodySeverity.UNKNOWN,
    val since: String? = null,
    val mode: SuggestionMode = SuggestionMode.UNKNOWN,
    val physio: Boolean = false,
    val recurring: Boolean = false,
    val exercises: List<SuggestedExercise> = emptyList(),
)

/** A strength weight held back for a spot: "Blijf op 30 kg". */
@Serializable
data class HeldAdvice(
    val adviceId: String,
    val exerciseKey: String,
    val part: String,
    val kind: BodyKind = BodyKind.UNKNOWN,
    val severity: BodySeverity = BodySeverity.UNKNOWN,
    val stayKg: Double? = null,
)

/** GET /api/body/suggestions: the open spots in the order of Vandaag, and the weights held back. */
@Serializable
data class BodySuggestions(
    val date: String = "",
    val spots: List<SuggestionSpot> = emptyList(),
    val held: List<HeldAdvice> = emptyList(),
)

/** GET /api/body/suggestions/{part} (and the answer of both Gedaan writes). `spot` is null when the part has no open spot. */
@Serializable
data class PartSuggestions(
    val part: String,
    val open: Boolean = false,
    val spot: SuggestionSpot? = null,
    val held: List<HeldAdvice> = emptyList(),
)

@Serializable
data class ExerciseInstructions(val en: List<String> = emptyList(), val nl: List<String> = emptyList())

/** GET /api/exercises/{id}: the exercise page. Photos are server paths. */
@Serializable
data class ExerciseDetail(
    val id: String,
    val name: String,
    val role: ExerciseRole = ExerciseRole.UNKNOWN,
    val gentle: Boolean = false,
    val level: String? = null,
    val equipment: String? = null,
    val force: String? = null,
    val mechanic: String? = null,
    val primaryMuscles: List<String> = emptyList(),
    val secondaryMuscles: List<String> = emptyList(),
    val instructions: ExerciseInstructions = ExerciseInstructions(),
    val photos: List<String> = emptyList(),
    val garmin: String? = null,
    val source: ExerciseSource? = null,
)

/** Where the library entry comes from (shown nowhere; mirrored so a strict decode passes). */
@Serializable
data class ExerciseSource(val library: String = "", val commit: String = "")

/** Body of PUT /api/exercises/{id}/done. */
@Serializable
data class ExerciseDoneInput(val part: String)

/** ADR 0018 `GET /api/auth/session`: `authEnabled=false` means a local server without login. */
@Serializable
data class AuthSession(
    val authEnabled: Boolean = false,
    val authenticated: Boolean = false,
    val user: AuthUser? = null,
    /** ADR 0044 D3: only a demo server announces its public account; absent (or null) on every other server. */
    val demo: DemoAccount? = null,
    /** ADR 0044 section 4: which server this is. Absent = a server from before it was sent: api 0, version unknown. */
    val server: ServerInfo? = null,
)

/** `server` of the session answer: the server's release [version] (may be missing) and its [api] integer (ADR 0044 section 4). */
@Serializable
data class ServerInfo(val version: String? = null, val api: Int = 0)

/** The demo server's public account (ADR 0044 D3). The password lives in memory for the one login call; never shown, stored or logged. */
@Serializable
data class DemoAccount(val username: String = "", val password: String = "") {
    /** Never prints the password. */
    override fun toString() = "DemoAccount(username=$username, password=***)"
}

@Serializable
data class AuthUser(
    val username: String = "",
    val role: String = "",
    /** ADR 0019 U9: the user must choose their own password first (in the web app). A missing field means false. */
    val mustChangePassword: Boolean = false,
)

/** `POST /api/auth/login` body; [client] is "APP" (the answer is `{token}`, not a cookie). */
@Serializable
data class LoginInput(val username: String, val password: String, val client: String, val label: String) {
    /** Never prints the password. */
    override fun toString() = "LoginInput(username=$username, password=***, client=$client, label=$label)"
}

/** The login body once the server asked for the second step (ADR 0049 section 3.3): [code] is sent only then, so an older server never sees the field. Never prints the password or the code. */
@Serializable
data class LoginInputWithCode(val username: String, val password: String, val client: String, val label: String, val code: String) {
    override fun toString() = "LoginInputWithCode(username=$username, password=***, client=$client, label=$label, code=***)"
}

@Serializable
data class LoginResponse(val token: String) {
    /** Never prints the token. */
    override fun toString() = "LoginResponse(token=***)"
}

/** `GET /api/feedback` (ADR 0032 section 6): whether the server has feedback on, whether it takes a screenshot, and the daily limit. */
@Serializable
data class FeedbackInfo(val available: Boolean = false, val screenshots: Boolean = false, val dailyLimit: Int = 5)

/** `POST /api/feedback` (ADR 0032 section 6): `screenshot` is left out of the body when there is none; `page` and `appVersion` may be null. 204 on success. */
@Serializable
data class FeedbackBody(val text: String, val page: String? = null, val appVersion: String? = null, val screenshot: PhotoInput? = null)
