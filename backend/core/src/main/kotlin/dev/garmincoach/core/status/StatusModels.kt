package dev.garmincoach.core.status

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyFlag
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.ClosedBy
import dev.garmincoach.core.body.PartPatterns
import dev.garmincoach.core.call.Call
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.call.CallReason
import dev.garmincoach.core.call.SignVerdict
import dev.garmincoach.core.dashboard.DailyValue
import dev.garmincoach.core.dashboard.FactorRange
import dev.garmincoach.core.dashboard.Readiness
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.fitness.WeekAnswer
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.insights.EffectPoint
import dev.garmincoach.core.insights.InsightCard
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.model.Vo2MaxSport
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

// ADR 0014. Codes and numbers only (copy is the clients'); every enum here is a closed contract set.

enum class Phase { MORNING, AFTER_SESSION, EVENING }

enum class NightStatus { IN, PENDING, MISSING }

enum class AvailabilityStatus { OK, NOT_IN_YET, LEARNING, NO_DATA }

enum class AvailabilityUnit { NIGHTS, DAYS }

/** [have], [need] and [unit] are set exactly when [status] is LEARNING. */
data class Availability(val status: AvailabilityStatus, val have: Int?, val need: Int?, val unit: AvailabilityUnit?) {
    companion object {
        val OK = Availability(AvailabilityStatus.OK, null, null, null)
        val NOT_IN_YET = Availability(AvailabilityStatus.NOT_IN_YET, null, null, null)
        val NO_DATA = Availability(AvailabilityStatus.NO_DATA, null, null, null)

        fun learning(have: Int, need: Int, unit: AvailabilityUnit) =
            Availability(AvailabilityStatus.LEARNING, have.coerceIn(0, need), need, unit)
    }
}

enum class PerformingState { BUILDING, HOLDING, LOWER, MUCH_MORE, NO_TRAINING }

enum class RecoveryState { RECOVERED, IN_PROGRESS, BEHIND }

enum class SleepStressState { GOOD, NEARLY_ENOUGH, SHORT, RESTLESS, BUSY }

enum class HealingState { NEW, IMPROVING, ON_TRACK, UNCHANGED, WORSE, SLOWER_THAN_USUAL, NEARLY_GONE }

/** The lead's `state` when the domain is FEEL (ADR 0014 S8: ENERGY_LOW leads with `LOW`). */
enum class FeelState { LOW }

enum class LeadDomain { RECOVERY, SLEEP_STRESS, PERFORMING, BODY, FEEL, NIGHT_PENDING, LEARNING, NONE }

enum class Disagreement { NONE, FEEL_HIGHER, FEEL_LOWER }

enum class Intensity { LIGHT, MODERATE, HARD, UNKNOWN }

enum class AvoidBecause { LEVEL, PATTERN }

/** Garmin's published stress scale (S5): REST 0-25, LOW 26-50, MEDIUM 51-75, HIGH 76-100. */
enum class StressLevel { REST, LOW, MEDIUM, HIGH }

enum class StressUsual { ABOVE, IN_LINE, BELOW, NOT_ENOUGH_DATA }

enum class ThenVsNowMetric { RESTING_HR, HRV, SLEEP_DURATION, VO2_MAX, PAIN_DAYS }

data class Night(val status: NightStatus, val expectedAround: LocalTime?, val expectedBasis: Int)

data class Yesterday(val stressAvg: Int?, val stressLevel: StressLevel?, val bodyBatteryEnd: Int?, val bodyBatteryEndAt: Instant?)

data class Learning(val active: Boolean, val day: Int, val fullAt: Int)

data class LeadSession(val activityId: Long, val typeKey: String?, val date: LocalDate)

/** [state] is a code of [domain]'s own enum (or null); [part] only for BODY; [session] only for RECOVERY. */
data class Lead(val domain: LeadDomain, val state: Enum<*>?, val part: BodyPart?, val session: LeadSession?)

data class SpotAnswer(val part: BodyPart, val answer: BodyAnswer)

data class VerdictCheckin(val done: Boolean, val energy: Int?, val spotAnswers: List<SpotAnswer>)

data class FitOk(val typeKey: String, val intensity: Intensity, val sessions56d: Int)

/** [part] and [kind] are set exactly when [because] is PATTERN. */
data class FitAvoid(val typeKey: String, val intensity: Intensity, val because: AvoidBecause, val part: BodyPart?, val kind: BodyKind?)

data class FitsResult(val ok: List<FitOk>, val avoid: List<FitAvoid>)

data class Verdict(
    /** ADR 0009 call, verbatim (S26). */
    val call: Call,
    val baseLevel: CallLevel?,
    val step: Int?,
    val readiness: Readiness,
    val provisional: Boolean,
    val lead: Lead,
    val because: List<CallReason>,
    val checkin: VerdictCheckin,
    val disagreement: Disagreement?,
    val fits: FitsResult,
)

data class NormalWeek(val low: Double, val median: Double, val high: Double, val weeks: Int)

data class LoadWeek(val end: LocalDate, val load: Double, val sessions: Int)

data class TodaySession(
    val activityId: Long,
    val typeKey: String?,
    val start: Instant,
    val end: Instant,
    val durationMinutes: Int,
    val load: Double?,
    val intensity: Intensity,
    val label: String?,
)

data class PerformingDay(
    val date: LocalDate,
    val load: Double,
    val sessions: Int,
    val typeKeys: List<String>,
    val acute7d: Double,
    val chronic28dWeekly: Double,
)

data class IntensityMinutes7d(val total: Int?, val goal: Int?)

data class FitnessPoint(val date: LocalDate, val value: Double?)

data class Vo2MaxView(
    val value: Double,
    val sport: Vo2MaxSport,
    val asOf: LocalDate,
    val change12w: Double?,
    val direction: TrendDirection?,
    val series: List<FitnessPoint>,
)

data class FitnessAgeView(val value: Double?, val chronologicalAge: Int?, val achievable: Double?, val asOf: LocalDate, val change12w: Double?)

data class Fitness(val vo2max: Vo2MaxView?, val fitnessAge: FitnessAgeView?)

data class LabelCount(val label: String, val sessions: Int)

data class Mix28d(val labels: List<LabelCount>, val unlabeled: Int)

data class PerformingAnswer(
    val state: PerformingState?,
    val availability: Availability,
    val load7d: Double,
    val sessions7d: Int,
    val sessionsWithoutLoad7d: Int,
    val loadWeekAvg28d: Double,
    val normalWeek: NormalWeek?,
    val weeks: List<LoadWeek>,
    val todaySessions: List<TodaySession>,
    val days: List<PerformingDay>,
    val intensityMinutes7d: IntensityMinutes7d,
    val fitness: Fitness,
    val mix28d: Mix28d,
    /** ADR 0020 `performing.week`. */
    val week: WeekAnswer,
)

data class RecoveryMetric(
    val metric: EffectMetric,
    val value: Int?,
    val range: FactorRange,
    val sign: SignVerdict,
    val off: Boolean,
    val farOff: Boolean,
    val last7: List<DailyValue>,
)

data class Usual(val low: Int, val median: Int, val high: Int, val episodes: Int)

data class SpotDay(val date: LocalDate, val severity: BodySeverity?, val answer: BodyAnswer?)

data class Spot(
    val part: BodyPart,
    val kind: BodyKind,
    val severity: BodySeverity,
    val onsetSeverity: BodySeverity,
    val since: LocalDate,
    val day: Int,
    val lastEntryDate: LocalDate,
    val trend: BodyAnswer?,
    val healingState: HealingState,
    val usual: Usual?,
    val earlierEpisodes: Int,
    val answeredToday: Boolean,
    val days: List<SpotDay>,
    val flags: List<BodyFlag>,
)

data class RecoveryAnswer(
    val state: RecoveryState?,
    val availability: Availability,
    val keyMetric: EffectMetric?,
    /** Always 3: HRV, RESTING_HR, BODY_BATTERY_AT_WAKE. */
    val metrics: List<RecoveryMetric>,
    val spots: List<Spot>,
)

data class SleepNight(
    val sleepMinutes: Int,
    val needMinutes: Int?,
    val percentOfNeed: Int?,
    val awakeMinutes: Int?,
    val score: Int?,
    val scoreRange: FactorRange,
)

data class SleepDay(val date: LocalDate, val sleepMinutes: Int?, val needMinutes: Int?)

data class StressSoFar(val avgSoFar: Int, val level: StressLevel, val observedAt: Instant, val usual: StressUsual, val n: Int)

data class BodyBatteryPoint(val ts: Instant, val level: Int)

data class BodyBatteryToday(val latest: Int, val at: Instant, val today: List<BodyBatteryPoint>)

data class SleepStressAnswer(
    val state: SleepStressState?,
    val availability: Availability,
    val night: SleepNight?,
    val last7: List<SleepDay>,
    val debt7dMinutes: Int?,
    val needTonightMinutes: Int?,
    val usualWake: LocalTime?,
    val bedtimeAround: LocalTime?,
    val stress: StressSoFar?,
    val bodyBattery: BodyBatteryToday?,
)

data class EffectOfTheDay(val card: InsightCard, val points: List<EffectPoint>)

data class ThenVsNowRow(
    val metric: ThenVsNowMetric,
    val then: Double?,
    val now: Double?,
    val nThen: Int,
    val nNow: Int,
    val direction: TrendDirection?,
    val valence: Valence?,
)

data class VerloopWeek(
    val from: LocalDate,
    val to: LocalDate,
    val performingState: PerformingState?,
    val recoveredMornings: Int,
    val judgedMornings: Int,
    val shortNights: Int,
    val nights: Int,
    /** ADR 0020: the weekly verdict of this week (a past week: at its Sunday; the current week: WATCH on an early warning, else null). */
    val fitness: WeekVerdict? = null,
    /** ADR 0014 S16c: the week's sessions per sport type; empty when the week has none. */
    val sports: List<VerloopSport> = emptyList(),
)

/** ADR 0014 S16c: one sport type of a Verloop week. Null distance/load = no session of that type reported one (never 0). */
data class VerloopSport(val typeKey: String?, val sessions: Int, val distanceMeters: Int?, val load: Double?)

/** Everything of `GET /api/status` (ADR 0014 section 2) as core types. */
data class Status(
    val date: LocalDate,
    val now: Instant,
    val lastSyncedAt: Instant?,
    val phase: Phase,
    val night: Night,
    val yesterday: Yesterday?,
    val learning: Learning,
    val verdict: Verdict,
    val performing: PerformingAnswer,
    val recovery: RecoveryAnswer,
    val sleepStress: SleepStressAnswer,
    val effectOfTheDay: EffectOfTheDay?,
    val thenVsNow: List<ThenVsNowRow>,
    val weeks: List<VerloopWeek>,
)

data class SessionThatDay(val activityId: Long, val typeKey: String, val name: String?)

data class HealingReport(
    val date: LocalDate,
    val kind: BodyKind?,
    val severity: BodySeverity?,
    val answer: BodyAnswer?,
    val sessionsThatDay: List<SessionThatDay>,
)

data class PastEpisode(val since: LocalDate, val until: LocalDate, val days: Int, val kind: BodyKind, val closedBy: ClosedBy)

/** Everything of `GET /api/healing/{part}` (ADR 0014 section 3). */
data class Healing(
    val part: BodyPart,
    val open: Spot?,
    val reports: List<HealingReport>,
    val past: List<PastEpisode>,
    val usual: Usual?,
    val patterns: PartPatterns?,
)
