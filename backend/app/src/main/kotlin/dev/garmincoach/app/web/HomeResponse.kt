package dev.garmincoach.app.web

import dev.garmincoach.core.body.PainPattern
import dev.garmincoach.core.body.PainPatterns
import dev.garmincoach.core.body.PartPatterns
import dev.garmincoach.core.body.PatternObservation
import dev.garmincoach.core.call.Call
import dev.garmincoach.core.call.CallReason
import dev.garmincoach.core.call.RecoverySign
import dev.garmincoach.core.home.Home
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0009 section 7 `GET /api/home`. Web-only DTOs; nulls are explicit `null`, enums by name. Reasons are one class
 * per code so that fields that do not belong to a code are absent, not null.
 */
data class HomeResponse(
    val date: LocalDate,
    val lastSyncedAt: Instant?,
    val checkin: CheckInResponse?,
    val body: BodyResponse,
    val call: CallResponse,
    val lastWorkout: LastWorkoutResponse?,
    val painPatterns: PainPatternsResponse,
    val journal: JournalResponse,
    /** ADR 0011 section 1: always 5, factor order. */
    val ranges: List<KeyedRangeResponse>,
)

data class KeyedRangeResponse(val key: String, val status: String, val low: Double?, val high: Double?, val source: String?, val nightsNeeded: Int?)

data class CallResponse(val status: String, val level: String?, val reasons: List<ReasonResponse>, val signs: List<SignResponse>, val basis: String)

data class SignResponse(val metric: String, val verdict: String, val value: Int?, val usual: Double?, val delta: Double?)

sealed interface ReasonResponse {
    val code: String
    val effect: String
    val cap: String?
}

data class SignWorseReasonResponse(
    override val code: String, override val effect: String, override val cap: String?,
    val metric: String, val value: Int, val usual: Double, val delta: Double,
) : ReasonResponse

data class ComplaintReasonResponse(
    override val code: String, override val effect: String, override val cap: String?,
    val part: String, val kind: String, val severity: String, val since: LocalDate, val trend: String?,
) : ReasonResponse

data class LoadHighReasonResponse(
    override val code: String, override val effect: String, override val cap: String?, val ratio: Double,
) : ReasonResponse

data class EnergyLowReasonResponse(
    override val code: String, override val effect: String, override val cap: String?, val energy: Int,
) : ReasonResponse

data class HardYesterdayReasonResponse(
    override val code: String, override val effect: String, override val cap: String?,
    val activityId: Long, val typeKey: String?, val aerobicTrainingEffect: Double?, val anaerobicTrainingEffect: Double?,
) : ReasonResponse

data class ReadinessReasonResponse(
    override val code: String, override val effect: String, override val cap: String?, val score: Int, val band: String,
) : ReasonResponse

data class RestPaidOffReasonResponse(
    override val code: String, override val effect: String, override val cap: String?,
    val yesterdayBand: String, val score: Int, val band: String,
) : ReasonResponse

/** ADR 0020 section 6. */
data class WeekCarefulReasonResponse(
    override val code: String, override val effect: String, override val cap: String?, val early: Boolean, val signals: List<String>,
) : ReasonResponse

data class WeekFitterReasonResponse(
    override val code: String, override val effect: String, override val cap: String?, val signals: List<String>,
) : ReasonResponse

data class AllInLineReasonResponse(
    override val code: String, override val effect: String, override val cap: String?,
) : ReasonResponse

/** `workout`, `response` and `route` are exactly the members of `GET /api/workouts/{id}` (same mappers). */
data class LastWorkoutResponse(
    val workout: WorkoutDetailHeaderResponse,
    val response: WorkoutResponseSectionResponse,
    val route: RouteResponse?,
)

data class PainPatternsResponse(val minObservations: Int, val parts: List<PartPatternsResponse>)

data class PartHeadlineResponse(val worse: String?, val better: String?)

data class PartPatternsResponse(
    val part: String,
    val open: Boolean,
    val observations: Int,
    val headline: PartHeadlineResponse,
    val patterns: List<PatternResponse>,
)

data class OtherDaysResponse(val n: Int, val worse: Int, val same: Int, val better: Int)

data class PatternObservationResponse(val date: LocalDate, val outcome: String, val source: String, val activityId: Long?)

data class PatternResponse(
    val typeKey: String?,
    val journalItem: String?,
    val status: String,
    val direction: String?,
    val n: Int,
    val worse: Int,
    val same: Int,
    val better: Int,
    val tagged: Int,
    val auto: Int,
    val otherDays: OtherDaysResponse,
    val observations: List<PatternObservationResponse>,
)

fun Home.toResponse(): HomeResponse {
    val detail = lastWorkout?.detail?.toResponse()
    return HomeResponse(
        date = date,
        lastSyncedAt = lastSyncedAt,
        checkin = checkin?.toResponse(),
        body = body.toResponse(),
        call = call.toResponse(),
        lastWorkout = detail?.let { LastWorkoutResponse(it.workout, it.response, it.route) },
        painPatterns = painPatterns.toResponse(),
        journal = journal.toResponse(),
        ranges = ranges.map { KeyedRangeResponse(it.key.name, it.range.status.name, it.range.low, it.range.high, it.range.source?.name, it.range.nightsNeeded) },
    )
}

internal fun Call.toResponse() = CallResponse(status.name, level?.name, reasons.map { it.toResponse() }, signs.map { it.toResponse() }, basis.name)

private fun RecoverySign.toResponse() = SignResponse(metric.name, verdict.name, value, usual, delta)

internal fun CallReason.toResponse(): ReasonResponse {
    val code = code.name
    val effect = effect.name
    val cap = cap?.name
    return when (this) {
        is CallReason.SignWorse -> SignWorseReasonResponse(code, effect, cap, metric.name, value, usual, delta)
        is CallReason.Complaint -> ComplaintReasonResponse(code, effect, cap, part.id, kind.name, severity.name, since, trend?.name)
        is CallReason.LoadHigh -> LoadHighReasonResponse(code, effect, cap, ratio)
        is CallReason.EnergyLow -> EnergyLowReasonResponse(code, effect, cap, energy)
        is CallReason.HardYesterday ->
            HardYesterdayReasonResponse(code, effect, cap, activityId, typeKey, aerobicTrainingEffect, anaerobicTrainingEffect)
        is CallReason.Readiness -> ReadinessReasonResponse(code, effect, cap, score, band.name)
        is CallReason.RestPaidOff -> RestPaidOffReasonResponse(code, effect, cap, yesterdayBand.name, score, band.name)
        is CallReason.AllInLine -> AllInLineReasonResponse(code, effect, cap)
        is CallReason.WeekCareful -> WeekCarefulReasonResponse(code, effect, cap, early, signals.map { it.name })
        is CallReason.WeekFitter -> WeekFitterReasonResponse(code, effect, cap, signals.map { it.name })
    }
}

private fun PainPatterns.toResponse() = PainPatternsResponse(minObservations, parts.map { it.toResponse() })

internal fun PartPatterns.toResponse() = PartPatternsResponse(
    part.id, open, observations, PartHeadlineResponse(headline.worse, headline.better), patterns.map { it.toResponse() },
)

private fun PainPattern.toResponse() = PatternResponse(
    typeKey, journalItem?.name, status.name, direction?.name, n, worse, same, better, tagged, auto,
    OtherDaysResponse(otherDays.n, otherDays.worse, otherDays.same, otherDays.better),
    observations.map { it.toResponse() },
)

private fun PatternObservation.toResponse() = PatternObservationResponse(date, outcome.name, source.name, activityId)
