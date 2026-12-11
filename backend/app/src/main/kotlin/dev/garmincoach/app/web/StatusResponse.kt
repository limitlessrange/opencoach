package dev.garmincoach.app.web

import dev.garmincoach.core.dashboard.DailyValue
import dev.garmincoach.core.fitness.EvidenceRow
import dev.garmincoach.core.fitness.WeekAnswer
import dev.garmincoach.core.fitness.WeekSignal
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.status.Availability
import dev.garmincoach.core.status.Healing
import dev.garmincoach.core.status.Spot
import dev.garmincoach.core.status.Status
import dev.garmincoach.core.status.ThenVsNowMetric
import dev.garmincoach.core.status.Usual
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * ADR 0014 section 2 `GET /api/status`. Web-only DTOs: enums by name, explicit `null`, local times as "HH:mm", codes
 * and numbers only. `verdict.call`, `because`, ranges, the effect card and the pattern entry reuse the existing mappers
 * of `/api/home` and `/api/insights` (served verbatim, S26).
 */
data class StatusResponse(
    val date: LocalDate,
    val now: Instant,
    val lastSyncedAt: Instant?,
    val phase: String,
    val night: NightResponse,
    val yesterday: YesterdayResponse?,
    val learning: LearningResponse,
    val verdict: VerdictResponse,
    val performing: PerformingResponse,
    val recovery: RecoveryAnswerResponse,
    val sleepStress: SleepStressResponse,
    val effectOfTheDay: EffectOfTheDayResponse?,
    val thenVsNow: List<ThenVsNowResponse>,
    val weeks: List<VerloopWeekResponse>,
)

data class NightResponse(val status: String, val expectedAround: String?, val expectedBasis: Int)
data class YesterdayResponse(val stressAvg: Int?, val stressLevel: String?, val bodyBatteryEnd: Int?, val bodyBatteryEndAt: Instant?)
data class LearningResponse(val active: Boolean, val day: Int, val fullAt: Int)
data class AvailabilityResponse(val status: String, val have: Int?, val need: Int?, val unit: String?)
data class StatusReadinessResponse(val status: String, val score: Int?, val band: String?)
data class LeadSessionResponse(val activityId: Long, val typeKey: String?, val date: LocalDate)
data class LeadResponse(val domain: String, val state: String?, val part: String?, val session: LeadSessionResponse?)
data class SpotAnswerResponse(val part: String, val answer: String)
data class VerdictCheckinResponse(val done: Boolean, val energy: Int?, val spotAnswers: List<SpotAnswerResponse>)
data class FitOkResponse(val typeKey: String, val intensity: String, val sessions56d: Int)
data class FitAvoidResponse(val typeKey: String, val intensity: String, val because: String, val part: String?, val kind: String?)
data class FitsResponse(val ok: List<FitOkResponse>, val avoid: List<FitAvoidResponse>)

data class VerdictResponse(
    val call: CallResponse,
    val baseLevel: String?,
    val step: Int?,
    val readiness: StatusReadinessResponse,
    val provisional: Boolean,
    val lead: LeadResponse,
    val because: List<ReasonResponse>,
    val checkin: VerdictCheckinResponse,
    val disagreement: String?,
    val fits: FitsResponse,
)

data class NormalWeekResponse(val low: Double, val median: Double, val high: Double, val weeks: Int)
data class LoadWeekResponse(val end: LocalDate, val load: Double, val sessions: Int)
data class TodaySessionResponse(
    val activityId: Long, val typeKey: String?, val start: Instant, val end: Instant, val durationMinutes: Int,
    val load: Double?, val intensity: String, val label: String?,
)
data class PerformingDayResponse(
    val date: LocalDate, val load: Double, val sessions: Int, val typeKeys: List<String>, val acute7d: Double, val chronic28dWeekly: Double,
)
data class IntensityMinutesResponse(val total: Int?, val goal: Int?)
data class FitnessPointResponse(val date: LocalDate, val value: Double?)
data class Vo2MaxResponse(
    val value: Double, val sport: String, val asOf: LocalDate, val change12w: Double?, val direction: String?, val series: List<FitnessPointResponse>,
)
data class FitnessAgeResponse(val value: Double?, val chronologicalAge: Int?, val achievable: Double?, val asOf: LocalDate, val change12w: Double?)
data class FitnessResponse(val vo2max: Vo2MaxResponse?, val fitnessAge: FitnessAgeResponse?)
data class LabelCountResponse(val label: String, val sessions: Int)
data class Mix28dResponse(val labels: List<LabelCountResponse>, val unlabeled: Int)

data class PerformingResponse(
    val state: String?,
    val availability: AvailabilityResponse,
    val load7d: Double,
    val sessions7d: Int,
    val sessionsWithoutLoad7d: Int,
    val loadWeekAvg28d: Double,
    val normalWeek: NormalWeekResponse?,
    val weeks: List<LoadWeekResponse>,
    val todaySessions: List<TodaySessionResponse>,
    val days: List<PerformingDayResponse>,
    val intensityMinutes7d: IntensityMinutesResponse,
    val fitness: FitnessResponse,
    val mix28d: Mix28dResponse,
    /** ADR 0020 section 6: always present. */
    val week: WeekResponse,
)

data class RecoveryMetricResponse(
    val metric: String, val value: Int?, val unit: String, val range: RangeResponse, val sign: String, val off: Boolean, val farOff: Boolean,
    val last7: List<DailyValueResponse>,
)

data class UsualResponse(val low: Int, val median: Int, val high: Int, val episodes: Int)
data class SpotDayResponse(val date: LocalDate, val severity: String?, val answer: String?)

/** ADR 0014 section 2 shared shape `Spot`. */
data class SpotResponse(
    val part: String,
    val kind: String,
    val severity: String,
    val onsetSeverity: String,
    val since: LocalDate,
    val day: Int,
    val lastEntryDate: LocalDate,
    val trend: String?,
    val healingState: String,
    val usual: UsualResponse?,
    val earlierEpisodes: Int,
    val answeredToday: Boolean,
    val days: List<SpotDayResponse>,
    val flags: List<String>,
)

data class RecoveryAnswerResponse(
    val state: String?,
    val availability: AvailabilityResponse,
    val keyMetric: String?,
    val metrics: List<RecoveryMetricResponse>,
    val spots: List<SpotResponse>,
)

data class SleepNightResponse(
    val sleepMinutes: Int, val needMinutes: Int?, val percentOfNeed: Int?, val awakeMinutes: Int?, val score: Int?, val scoreRange: RangeResponse,
)
data class SleepDayResponse(val date: LocalDate, val sleepMinutes: Int?, val needMinutes: Int?)
data class StressSoFarResponse(val avgSoFar: Int, val level: String, val observedAt: Instant, val usual: String, val n: Int)
data class BodyBatteryPointResponse(val ts: Instant, val level: Int)
data class BodyBatteryTodayResponse(val latest: Int, val at: Instant, val today: List<BodyBatteryPointResponse>)

data class SleepStressResponse(
    val state: String?,
    val availability: AvailabilityResponse,
    val night: SleepNightResponse?,
    val last7: List<SleepDayResponse>,
    val debt7dMinutes: Int?,
    val needTonightMinutes: Int?,
    val usualWake: String?,
    val bedtimeAround: String?,
    val stress: StressSoFarResponse?,
    val bodyBattery: BodyBatteryTodayResponse?,
)

data class EffectPointResponse(
    val activityId: Long, val startTimeLocal: LocalDateTime, val morning: LocalDate, val group: String, val delta: Double, val z: Double,
)
data class EffectOfTheDayResponse(val card: InsightCardResponse, val points: List<EffectPointResponse>)

data class ThenVsNowResponse(
    val metric: String, val unit: String, val then: Double?, val now: Double?, val nThen: Int, val nNow: Int, val direction: String?, val valence: String?,
)

data class VerloopWeekResponse(
    val from: LocalDate, val to: LocalDate, val performingState: String?, val recoveredMornings: Int, val judgedMornings: Int,
    val shortNights: Int, val nights: Int,
    /** ADR 0020: FITTER | STABLE | WATCH | null. */
    val fitness: String?,
    /** ADR 0014 S16c: per sport type; `[]` when the week has no session. */
    val sports: List<VerloopSportResponse>,
)

data class VerloopSportResponse(val typeKey: String?, val sessions: Int, val distanceMeters: Int?, val load: Double?)

/** ADR 0020 section 6 `performing.week`. [now] is a whole number for RECOVERY (mornings), else a decimal. */
data class WeekResponse(
    val verdict: String?,
    val availability: AvailabilityResponse,
    val from: LocalDate,
    val to: LocalDate,
    val signals: List<String>,
    val evidence: List<WeekEvidenceResponse>,
    val early: EarlyWeekResponse?,
)

data class WeekEvidenceResponse(
    val signal: String,
    val unit: String,
    val now: Number?,
    val then: Double?,
    val of: Int?,
    val direction: String?,
    val valence: String?,
    val push: String,
    val judged: Boolean,
    val strong: Boolean,
    val acute7d: Double?,
    val chronic28dWeekly: Double?,
)

data class EarlyWeekResponse(val verdict: String, val asOf: LocalDate, val signals: List<String>, val evidence: List<WeekEvidenceResponse>)

/** ADR 0014 section 3 `GET /api/healing/{part}`. */
data class HealingResponse(
    val part: String,
    val open: SpotResponse?,
    val reports: List<HealingReportResponse>,
    val past: List<PastEpisodeResponse>,
    val usual: UsualResponse?,
    val patterns: PartPatternsResponse?,
)

data class SessionThatDayResponse(val activityId: Long, val typeKey: String, val name: String?)
data class HealingReportResponse(
    val date: LocalDate, val kind: String?, val severity: String?, val answer: String?, val sessionsThatDay: List<SessionThatDayResponse>,
)
data class PastEpisodeResponse(val since: LocalDate, val until: LocalDate, val days: Int, val kind: String, val closedBy: String)

private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun LocalTime.hhmm(): String = format(HH_MM)

private fun Availability.toResponse() = AvailabilityResponse(status.name, have, need, unit?.name)

private fun Usual.toResponse() = UsualResponse(low, median, high, episodes)

private fun unitOf(metric: EffectMetric) = when (metric) {
    EffectMetric.HRV -> "ms"
    EffectMetric.RESTING_HR -> "bpm"
    EffectMetric.SLEEP_SCORE -> "score"
    EffectMetric.SLEEP_DURATION -> "seconds"
    EffectMetric.BODY_BATTERY_AT_WAKE -> "level"
}

private fun DailyValue.toResponse() = DailyValueResponse(date, value)

fun Spot.toResponse() = SpotResponse(
    part = part.id,
    kind = kind.name,
    severity = severity.name,
    onsetSeverity = onsetSeverity.name,
    since = since,
    day = day,
    lastEntryDate = lastEntryDate,
    trend = trend?.name,
    healingState = healingState.name,
    usual = usual?.toResponse(),
    earlierEpisodes = earlierEpisodes,
    answeredToday = answeredToday,
    days = days.map { SpotDayResponse(it.date, it.severity?.name, it.answer?.name) },
    flags = flags.map { it.name },
)

fun Status.toResponse(): StatusResponse = StatusResponse(
    date = date,
    now = now,
    lastSyncedAt = lastSyncedAt,
    phase = phase.name,
    night = NightResponse(night.status.name, night.expectedAround?.hhmm(), night.expectedBasis),
    yesterday = yesterday?.let { YesterdayResponse(it.stressAvg, it.stressLevel?.name, it.bodyBatteryEnd, it.bodyBatteryEndAt) },
    learning = LearningResponse(learning.active, learning.day, learning.fullAt),
    verdict = with(verdict) {
        VerdictResponse(
            call = call.toResponse(),
            baseLevel = baseLevel?.name,
            step = step,
            readiness = StatusReadinessResponse(readiness.status.name, readiness.score, readiness.band?.name),
            provisional = provisional,
            lead = LeadResponse(lead.domain.name, lead.state?.name, lead.part?.id, lead.session?.let { LeadSessionResponse(it.activityId, it.typeKey, it.date) }),
            because = because.map { it.toResponse() },
            checkin = VerdictCheckinResponse(checkin.done, checkin.energy, checkin.spotAnswers.map { SpotAnswerResponse(it.part.id, it.answer.name) }),
            disagreement = disagreement?.name,
            fits = FitsResponse(
                fits.ok.map { FitOkResponse(it.typeKey, it.intensity.name, it.sessions56d) },
                fits.avoid.map { FitAvoidResponse(it.typeKey, it.intensity.name, it.because.name, it.part?.id, it.kind?.name) },
            ),
        )
    },
    performing = with(performing) {
        PerformingResponse(
            state = state?.name,
            availability = availability.toResponse(),
            load7d = load7d,
            sessions7d = sessions7d,
            sessionsWithoutLoad7d = sessionsWithoutLoad7d,
            loadWeekAvg28d = loadWeekAvg28d,
            normalWeek = normalWeek?.let { NormalWeekResponse(it.low, it.median, it.high, it.weeks) },
            weeks = weeks.map { LoadWeekResponse(it.end, it.load, it.sessions) },
            todaySessions = todaySessions.map {
                TodaySessionResponse(it.activityId, it.typeKey, it.start, it.end, it.durationMinutes, it.load, it.intensity.name, it.label)
            },
            days = days.map { PerformingDayResponse(it.date, it.load, it.sessions, it.typeKeys, it.acute7d, it.chronic28dWeekly) },
            intensityMinutes7d = IntensityMinutesResponse(intensityMinutes7d.total, intensityMinutes7d.goal),
            fitness = FitnessResponse(
                fitness.vo2max?.let { v ->
                    Vo2MaxResponse(v.value, v.sport.name, v.asOf, v.change12w, v.direction?.name, v.series.map { FitnessPointResponse(it.date, it.value) })
                },
                fitness.fitnessAge?.let { FitnessAgeResponse(it.value, it.chronologicalAge, it.achievable, it.asOf, it.change12w) },
            ),
            mix28d = Mix28dResponse(mix28d.labels.map { LabelCountResponse(it.label, it.sessions) }, mix28d.unlabeled),
            week = week.toResponse(),
        )
    },
    recovery = with(recovery) {
        RecoveryAnswerResponse(
            state = state?.name,
            availability = availability.toResponse(),
            keyMetric = keyMetric?.name,
            metrics = metrics.map {
                RecoveryMetricResponse(
                    it.metric.name, it.value, unitOf(it.metric), it.range.toResponse(), it.sign.name, it.off, it.farOff, it.last7.map { d -> d.toResponse() },
                )
            },
            spots = spots.map { it.toResponse() },
        )
    },
    sleepStress = with(sleepStress) {
        SleepStressResponse(
            state = state?.name,
            availability = availability.toResponse(),
            night = night?.let { SleepNightResponse(it.sleepMinutes, it.needMinutes, it.percentOfNeed, it.awakeMinutes, it.score, it.scoreRange.toResponse()) },
            last7 = last7.map { SleepDayResponse(it.date, it.sleepMinutes, it.needMinutes) },
            debt7dMinutes = debt7dMinutes,
            needTonightMinutes = needTonightMinutes,
            usualWake = usualWake?.hhmm(),
            bedtimeAround = bedtimeAround?.hhmm(),
            stress = stress?.let { StressSoFarResponse(it.avgSoFar, it.level.name, it.observedAt, it.usual.name, it.n) },
            bodyBattery = bodyBattery?.let { b -> BodyBatteryTodayResponse(b.latest, b.at, b.today.map { BodyBatteryPointResponse(it.ts, it.level) }) },
        )
    },
    effectOfTheDay = effectOfTheDay?.let { e ->
        EffectOfTheDayResponse(e.card.toResponse(), e.points.map { EffectPointResponse(it.activityId, it.startTimeLocal, it.morning, it.group.name, it.delta, it.z) })
    },
    thenVsNow = thenVsNow.map {
        ThenVsNowResponse(it.metric.name, unitOf(it.metric), it.then, it.now, it.nThen, it.nNow, it.direction?.name, it.valence?.name)
    },
    weeks = weeks.map { VerloopWeekResponse(it.from, it.to, it.performingState?.name, it.recoveredMornings, it.judgedMornings, it.shortNights, it.nights, it.fitness?.name, it.sports.map { s -> VerloopSportResponse(s.typeKey, s.sessions, s.distanceMeters, s.load) }) },
)

internal fun WeekAnswer.toResponse() = WeekResponse(
    verdict = verdict?.name,
    availability = availability.toResponse(),
    from = from,
    to = to,
    signals = signals.map { it.name },
    evidence = evidence.map { it.toResponse() },
    early = early?.let { EarlyWeekResponse(WeekVerdict.WATCH.name, it.asOf, it.signals.map { s -> s.name }, it.evidence.map { e -> e.toResponse() }) },
)

private fun EvidenceRow.toResponse() = WeekEvidenceResponse(
    signal = signal.name,
    unit = when (signal) {
        WeekSignal.VO2_MAX -> "ml/kg/min"
        WeekSignal.FITNESS_AGE -> "years"
        WeekSignal.RESTING_HR -> "bpm"
        WeekSignal.HRV -> "ms"
        WeekSignal.LOAD -> "ratio"
        WeekSignal.RECOVERY -> "mornings"
    },
    now = if (signal == WeekSignal.RECOVERY) now?.toInt() else now,
    then = then,
    of = of,
    direction = direction?.name,
    valence = valence?.name,
    push = push.name,
    judged = judged,
    strong = strong,
    acute7d = acute7d,
    chronic28dWeekly = chronic28dWeekly,
)

private fun unitOf(metric: ThenVsNowMetric) = when (metric) {
    ThenVsNowMetric.RESTING_HR -> "bpm"
    ThenVsNowMetric.HRV -> "ms"
    ThenVsNowMetric.SLEEP_DURATION -> "minutes"
    ThenVsNowMetric.VO2_MAX -> "ml/kg/min"
    ThenVsNowMetric.PAIN_DAYS -> "days"
}

fun Healing.toResponse() = HealingResponse(
    part = part.id,
    open = open?.toResponse(),
    reports = reports.map { r ->
        HealingReportResponse(r.date, r.kind?.name, r.severity?.name, r.answer?.name, r.sessionsThatDay.map { SessionThatDayResponse(it.activityId, it.typeKey, it.name) })
    },
    past = past.map { PastEpisodeResponse(it.since, it.until, it.days, it.kind.name, it.closedBy.name) },
    usual = usual?.toResponse(),
    patterns = patterns?.toResponse(),
)
