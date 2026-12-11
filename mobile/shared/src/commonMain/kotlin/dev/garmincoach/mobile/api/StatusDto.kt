package dev.garmincoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0014 (GET /api/status, GET /api/healing/{part}). Codes and numbers only; every word is client copy
// (V3Dict, StatusText). Same rules as Dto.kt: unknown fields ignored, unknown codes decode to UNKNOWN (the UI then
// treats them as absent), nullable = the API may send null, a default = the field may be absent.

@Serializable(with = Phase.S::class)
enum class Phase { MORNING, AFTER_SESSION, EVENING, UNKNOWN; object S : LenientEnumSerializer<Phase>("Phase", entries, UNKNOWN) }

@Serializable(with = NightStatus.S::class)
enum class NightStatus { IN, PENDING, MISSING, UNKNOWN; object S : LenientEnumSerializer<NightStatus>("NightStatus", entries, UNKNOWN) }

/** Garmin's stress scale (REST 0–25, LOW 26–50, MEDIUM 51–75, HIGH 76–100): a scale, not a judgement. */
@Serializable(with = StressLevel.S::class)
enum class StressLevel { REST, LOW, MEDIUM, HIGH, UNKNOWN; object S : LenientEnumSerializer<StressLevel>("StressLevel", entries, UNKNOWN) }

@Serializable(with = StressUsual.S::class)
enum class StressUsual { ABOVE, IN_LINE, BELOW, NOT_ENOUGH_DATA, UNKNOWN; object S : LenientEnumSerializer<StressUsual>("StressUsual", entries, UNKNOWN) }

@Serializable(with = LeadDomain.S::class)
enum class LeadDomain {
    RECOVERY, SLEEP_STRESS, PERFORMING, BODY, FEEL, NIGHT_PENDING, LEARNING, NONE, UNKNOWN;
    object S : LenientEnumSerializer<LeadDomain>("LeadDomain", entries, UNKNOWN)
}

@Serializable(with = PerformingState.S::class)
enum class PerformingState {
    BUILDING, HOLDING, LOWER, MUCH_MORE, NO_TRAINING, UNKNOWN;
    object S : LenientEnumSerializer<PerformingState>("PerformingState", entries, UNKNOWN)
}

@Serializable(with = RecoveryState.S::class)
enum class RecoveryState { RECOVERED, IN_PROGRESS, BEHIND, UNKNOWN; object S : LenientEnumSerializer<RecoveryState>("RecoveryState", entries, UNKNOWN) }

/** BUSY only in the EVENING phase; there is no "calm" code (the morning word stays). */
@Serializable(with = SleepStressState.S::class)
enum class SleepStressState {
    GOOD, NEARLY_ENOUGH, SHORT, RESTLESS, BUSY, UNKNOWN;
    object S : LenientEnumSerializer<SleepStressState>("SleepStressState", entries, UNKNOWN)
}

@Serializable(with = HealingState.S::class)
enum class HealingState {
    NEW, IMPROVING, ON_TRACK, SLOWER_THAN_USUAL, NEARLY_GONE, UNCHANGED, WORSE, UNKNOWN;
    object S : LenientEnumSerializer<HealingState>("HealingState", entries, UNKNOWN)
}

@Serializable(with = AvailabilityStatus.S::class)
enum class AvailabilityStatus {
    OK, NOT_IN_YET, LEARNING, NO_DATA, UNKNOWN;
    object S : LenientEnumSerializer<AvailabilityStatus>("AvailabilityStatus", entries, UNKNOWN)
}

@Serializable(with = AvailabilityUnit.S::class)
enum class AvailabilityUnit { NIGHTS, DAYS, UNKNOWN; object S : LenientEnumSerializer<AvailabilityUnit>("AvailabilityUnit", entries, UNKNOWN) }

@Serializable(with = Disagreement.S::class)
enum class Disagreement { NONE, FEEL_HIGHER, FEEL_LOWER, UNKNOWN; object S : LenientEnumSerializer<Disagreement>("Disagreement", entries, UNKNOWN) }

@Serializable(with = Intensity.S::class)
enum class Intensity { LIGHT, MODERATE, HARD, UNKNOWN; object S : LenientEnumSerializer<Intensity>("Intensity", entries, UNKNOWN) }

@Serializable(with = AvoidBecause.S::class)
enum class AvoidBecause { LEVEL, PATTERN, UNKNOWN; object S : LenientEnumSerializer<AvoidBecause>("AvoidBecause", entries, UNKNOWN) }

@Serializable(with = RecoveryMetric.S::class)
enum class RecoveryMetric {
    HRV, RESTING_HR, BODY_BATTERY_AT_WAKE, UNKNOWN;
    object S : LenientEnumSerializer<RecoveryMetric>("RecoveryMetric", entries, UNKNOWN)
}

@Serializable(with = SlopeMetric.S::class)
enum class SlopeMetric {
    RESTING_HR, HRV, VO2_MAX, SLEEP_DURATION, PAIN_DAYS, UNKNOWN;
    object S : LenientEnumSerializer<SlopeMetric>("SlopeMetric", entries, UNKNOWN)
}

@Serializable(with = ClosedBy.S::class)
enum class ClosedBy { GONE, LAPSED, UNKNOWN; object S : LenientEnumSerializer<ClosedBy>("ClosedBy", entries, UNKNOWN) }

/** ADR 0020: the weekly verdict (settled week, early warning, Verloop word). */
@Serializable(with = WeekVerdict.S::class)
enum class WeekVerdict { FITTER, STABLE, WATCH, UNKNOWN; object S : LenientEnumSerializer<WeekVerdict>("WeekVerdict", entries, UNKNOWN) }

@Serializable(with = WeekSignal.S::class)
enum class WeekSignal {
    VO2_MAX, FITNESS_AGE, RESTING_HR, HRV, LOAD, RECOVERY, UNKNOWN;
    object S : LenientEnumSerializer<WeekSignal>("WeekSignal", entries, UNKNOWN)
}

@Serializable(with = WeekPush.S::class)
enum class WeekPush { FITTER, CAREFUL, NONE, UNKNOWN; object S : LenientEnumSerializer<WeekPush>("WeekPush", entries, UNKNOWN) }

// ---- Shared shapes ----

@Serializable
data class Availability(
    val status: AvailabilityStatus = AvailabilityStatus.OK,
    val have: Int? = null,
    val need: Int? = null,
    val unit: AvailabilityUnit? = null,
)

@Serializable
data class Usual(val low: Int, val median: Int, val high: Int, val episodes: Int = 0)

@Serializable
data class SpotDay(val date: String, val severity: BodySeverity? = null, val answer: BodyAnswer? = null)

@Serializable
data class Spot(
    val part: String,
    val kind: BodyKind,
    val severity: BodySeverity,
    val onsetSeverity: BodySeverity? = null,
    val since: String,
    val day: Int,
    val lastEntryDate: String? = null,
    val trend: BodyAnswer? = null,
    val healingState: HealingState = HealingState.UNKNOWN,
    val usual: Usual? = null,
    val earlierEpisodes: Int = 0,
    val answeredToday: Boolean = false,
    val days: List<SpotDay> = emptyList(),
    val flags: List<BodyFlag> = emptyList(),
)

// ---- GET /api/status ----

@Serializable
data class Night(val status: NightStatus, val expectedAround: String? = null, val expectedBasis: Int = 0)

@Serializable
data class Yesterday(
    val stressAvg: Double? = null,
    val stressLevel: StressLevel? = null,
    val bodyBatteryEnd: Double? = null,
    val bodyBatteryEndAt: String? = null,
)

@Serializable
data class Learning(val active: Boolean = false, val day: Int? = null, val fullAt: Int? = null)

@Serializable
data class LeadSession(val activityId: Long? = null, val typeKey: String? = null, val date: String? = null)

/** `state` is the lead domain's own code (RecoveryState, SleepStressState, PerformingState, HealingState, "LOW"). */
@Serializable
data class Lead(
    val domain: LeadDomain = LeadDomain.NONE,
    val state: String? = null,
    val part: String? = null,
    val session: LeadSession? = null,
)

@Serializable
data class SpotAnswer(val part: String, val answer: BodyAnswer)

@Serializable
data class StatusCheckin(val done: Boolean = false, val energy: Int? = null, val spotAnswers: List<SpotAnswer> = emptyList())

@Serializable
data class FitOk(val typeKey: String, val intensity: Intensity = Intensity.UNKNOWN, val sessions56d: Int = 0)

@Serializable
data class FitAvoid(
    val typeKey: String,
    val intensity: Intensity = Intensity.UNKNOWN,
    val because: AvoidBecause = AvoidBecause.UNKNOWN,
    val part: String? = null,
    val kind: BodyKind? = null,
)

@Serializable
data class Fits(val ok: List<FitOk> = emptyList(), val avoid: List<FitAvoid> = emptyList())

@Serializable
data class Verdict(
    /** ADR 0009 §7 call, verbatim. */
    val call: TodaysCall,
    val baseLevel: CallLevel? = null,
    /** REST 1 · EASY 2 · NORMAL 3 · GO 4; null without a level. */
    val step: Int? = null,
    val readiness: ReadinessSummary? = null,
    val provisional: Boolean = false,
    val lead: Lead = Lead(),
    /** 0..2 ADR 0009 reasons, READINESS excluded. */
    val because: List<CallReason> = emptyList(),
    val checkin: StatusCheckin = StatusCheckin(),
    /** null when there is no energy today. */
    val disagreement: Disagreement? = null,
    val fits: Fits = Fits(),
)

@Serializable
data class NormalWeek(val low: Double, val median: Double, val high: Double, val weeks: Int = 0)

@Serializable
data class LoadWeek(val end: String, val load: Double? = null, val sessions: Int = 0)

@Serializable
data class TodaySession(
    val activityId: Long,
    val typeKey: String? = null,
    val start: String? = null,
    val end: String? = null,
    val durationMinutes: Int? = null,
    val load: Double? = null,
    val intensity: Intensity = Intensity.UNKNOWN,
    val label: String? = null,
)

@Serializable
data class LoadDay(
    val date: String,
    val load: Double? = null,
    val sessions: Int = 0,
    val typeKeys: List<String> = emptyList(),
    val acute7d: Double? = null,
    val chronic28dWeekly: Double? = null,
)

@Serializable
data class IntensityMinutes(val total: Double? = null, val goal: Double? = null)

@Serializable
data class Vo2Max(
    val value: Double? = null,
    val sport: String? = null,
    val asOf: String? = null,
    val change12w: Double? = null,
    val direction: TrendDirection? = null,
    val series: List<DayValue> = emptyList(),
)

@Serializable
data class FitnessAge(
    val value: Double? = null,
    val chronologicalAge: Double? = null,
    val achievable: Double? = null,
    val asOf: String? = null,
    val change12w: Double? = null,
)

@Serializable
data class Fitness(val vo2max: Vo2Max? = null, val fitnessAge: FitnessAge? = null)

/** `label` is Garmin's open set (trainingEffectLabel). */
@Serializable
data class MixLabel(val label: String, val sessions: Int = 0)

@Serializable
data class Mix(val labels: List<MixLabel> = emptyList(), val unlabeled: Int = 0)

/** One of the 6 evidence rows (ADR 0020 section 2). RECOVERY `now` / `of` are whole numbers. */
@Serializable
data class WeekEvidence(
    val signal: WeekSignal = WeekSignal.UNKNOWN,
    val unit: String? = null,
    val now: Double? = null,
    val then: Double? = null,
    val of: Int? = null,
    val direction: TrendDirection? = null,
    val valence: Valence? = null,
    val push: WeekPush = WeekPush.NONE,
    val judged: Boolean = false,
    val strong: Boolean = false,
    val acute7d: Double? = null,
    val chronic28dWeekly: Double? = null,
)

/** The rolling evaluation at today (ADR 0020 section 3); served only when it is WATCH and the settled week is not. */
@Serializable
data class WeekEarly(
    val verdict: WeekVerdict = WeekVerdict.WATCH,
    val asOf: String,
    val signals: List<WeekSignal> = emptyList(),
    val evidence: List<WeekEvidence> = emptyList(),
)

/** `performing.week` (ADR 0020 section 6): the settled verdict of the last complete ISO week + the early warning. */
@Serializable
data class PerformingWeek(
    val verdict: WeekVerdict? = null,
    val availability: Availability = Availability(),
    val from: String? = null,
    val to: String? = null,
    val signals: List<WeekSignal> = emptyList(),
    /** Always 6, section 2 order. */
    val evidence: List<WeekEvidence> = emptyList(),
    val early: WeekEarly? = null,
)

@Serializable
data class Performing(
    val state: PerformingState? = null,
    val availability: Availability = Availability(),
    val load7d: Double? = null,
    val sessions7d: Int = 0,
    val sessionsWithoutLoad7d: Int = 0,
    val loadWeekAvg28d: Double? = null,
    val normalWeek: NormalWeek? = null,
    /** 9: eight past rolling weeks + the current, oldest first. */
    val weeks: List<LoadWeek> = emptyList(),
    val todaySessions: List<TodaySession> = emptyList(),
    /** 56, oldest first. */
    val days: List<LoadDay> = emptyList(),
    val intensityMinutes7d: IntensityMinutes? = null,
    val fitness: Fitness = Fitness(),
    val mix28d: Mix = Mix(),
    val week: PerformingWeek? = null,
)

@Serializable
data class RecoveryMetricValue(
    val metric: RecoveryMetric,
    val value: Double? = null,
    val unit: String? = null,
    /** ADR 0011 range, verbatim. */
    val range: FactorRange? = null,
    val sign: SignVerdict? = null,
    val off: Boolean = false,
    val farOff: Boolean = false,
    val last7: List<DayValue> = emptyList(),
)

@Serializable
data class Recovery(
    val state: RecoveryState? = null,
    val availability: Availability = Availability(),
    val keyMetric: RecoveryMetric? = null,
    /** Always 3: HRV, RESTING_HR, BODY_BATTERY_AT_WAKE. */
    val metrics: List<RecoveryMetricValue> = emptyList(),
    /** All open spots, served order. */
    val spots: List<Spot> = emptyList(),
)

@Serializable
data class SleepNight(
    val sleepMinutes: Int? = null,
    val needMinutes: Int? = null,
    val percentOfNeed: Int? = null,
    val awakeMinutes: Int? = null,
    val score: Double? = null,
    val scoreRange: FactorRange? = null,
)

@Serializable
data class SleepDay(val date: String, val sleepMinutes: Int? = null, val needMinutes: Int? = null)

@Serializable
data class StressSoFar(
    val avgSoFar: Double? = null,
    val level: StressLevel? = null,
    val observedAt: String? = null,
    val usual: StressUsual? = null,
    val n: Int = 0,
)

@Serializable
data class BbPoint(val ts: String, val level: Double)

@Serializable
data class BodyBatteryToday(val latest: Double? = null, val at: String? = null, val today: List<BbPoint> = emptyList())

@Serializable
data class SleepStress(
    val state: SleepStressState? = null,
    val availability: Availability = Availability(),
    val night: SleepNight? = null,
    /** 7, oldest first. */
    val last7: List<SleepDay> = emptyList(),
    val debt7dMinutes: Int? = null,
    val needTonightMinutes: Int? = null,
    /** Local "HH:mm". */
    val usualWake: String? = null,
    /** Local "HH:mm"; EVENING only. */
    val bedtimeAround: String? = null,
    val stress: StressSoFar? = null,
    val bodyBattery: BodyBatteryToday? = null,
)

@Serializable
data class EffectPoint(
    val activityId: Long? = null,
    val startTimeLocal: String? = null,
    val morning: String? = null,
    val group: InsightGroupKey? = null,
    val delta: Double? = null,
    val z: Double? = null,
)

@Serializable
data class EffectOfTheDay(val card: InsightCard, val points: List<EffectPoint> = emptyList())

@Serializable
data class ThenVsNow(
    val metric: SlopeMetric,
    val unit: String? = null,
    val then: Double? = null,
    val now: Double? = null,
    val nThen: Int = 0,
    val nNow: Int = 0,
    val direction: TrendDirection? = null,
    val valence: Valence? = null,
)

@Serializable
data class VerloopWeek(
    val from: String,
    val to: String,
    val performingState: PerformingState? = null,
    val recoveredMornings: Int = 0,
    val judgedMornings: Int = 0,
    val shortNights: Int = 0,
    val nights: Int = 0,
    /** ADR 0020: past weeks = the verdict at that Sunday; the current week = WATCH when early, else null. */
    val fitness: WeekVerdict? = null,
    /** ADR 0014 S16c (B10, B20): one entry per sport type of the week (sessions desc, then km desc); `[]` or absent = none. */
    val sports: List<VerloopSport> = emptyList(),
)

/** One sport of a Verloop week: [typeKey] verbatim (null = unknown type), [distanceMeters] and [load] null when not served. */
@Serializable
data class VerloopSport(
    val typeKey: String? = null,
    val sessions: Int = 0,
    val distanceMeters: Int? = null,
    val load: Double? = null,
)

@Serializable
data class Status(
    val date: String,
    val now: String? = null,
    val lastSyncedAt: String? = null,
    val phase: Phase = Phase.MORNING,
    val night: Night = Night(NightStatus.IN),
    val yesterday: Yesterday? = null,
    val learning: Learning = Learning(),
    val verdict: Verdict,
    val performing: Performing = Performing(),
    val recovery: Recovery = Recovery(),
    val sleepStress: SleepStress = SleepStress(),
    val effectOfTheDay: EffectOfTheDay? = null,
    /** Always 5: RESTING_HR, HRV, VO2_MAX, SLEEP_DURATION, PAIN_DAYS. */
    val thenVsNow: List<ThenVsNow> = emptyList(),
    /** 8 ISO weeks, oldest first; the last is the current, partial week. */
    val weeks: List<VerloopWeek> = emptyList(),
)

// ---- GET /api/healing/{part} ----

@Serializable
data class DaySession(val activityId: Long, val typeKey: String? = null, val name: String? = null)

@Serializable
data class HealingReport(
    val date: String,
    val kind: BodyKind? = null,
    val severity: BodySeverity? = null,
    val answer: BodyAnswer? = null,
    val sessionsThatDay: List<DaySession> = emptyList(),
)

@Serializable
data class PastEpisode(
    val since: String,
    val until: String,
    val days: Int,
    val kind: BodyKind? = null,
    val closedBy: ClosedBy = ClosedBy.UNKNOWN,
)

@Serializable
data class Healing(
    val part: String,
    val open: Spot? = null,
    val reports: List<HealingReport> = emptyList(),
    /** Newest first, max 20. */
    val past: List<PastEpisode> = emptyList(),
    val usual: Usual? = null,
    /** The ADR 0009 painPatterns entry for this part; null when there are no observations. */
    val patterns: PainPartPatterns? = null,
)
