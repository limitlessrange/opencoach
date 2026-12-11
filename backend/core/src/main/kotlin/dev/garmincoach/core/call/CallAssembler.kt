package dev.garmincoach.core.call

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.Body
import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.dashboard.ReadinessStatus
import dev.garmincoach.core.fitness.WeekCall
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.workout.WorkoutResponseService
import java.time.LocalDate

/** The call plus the ADR 0009 section 5.3 base level of the readiness band (null without an OK readiness). */
data class AssembledCall(val call: Call, val baseLevel: CallLevel?)

/**
 * ADR 0014 section 6 (S26): the one place that builds the [CallInput], so `/api/home` and `/api/status` decide the
 * identical call from the same request facts.
 */
class CallAssembler(
    private val workouts: WorkoutResponseService,
    /** ADR 0033 section 5.2: the call is check-in only while the mode is not CONNECTED; null (old callers, tests) = CONNECTED. */
    private val modes: GarminModes? = null,
) {

    fun assemble(userId: UserId, today: LocalDate, dashboard: Dashboard, yesterdayDashboard: Dashboard, body: Body, checkin: CheckIn?, week: WeekCall?): AssembledCall {
        val input = CallInput(
            dashboard = dashboard,
            openParts = body.open,
            worsenedToday = body.today.filter { it.answer == BodyAnswer.WORSE }.map { it.part }.toSet(),
            energy = checkin?.energy,
            // onLocalDate is oldest first; the call wants newest first (ADR 0009 B12: HARD_YESTERDAY cites the newest).
            yesterday = workouts.onLocalDate(userId, today.minusDays(1)).asReversed().map {
                YesterdayActivity(it.id, it.typeKey, it.aerobicTrainingEffect, it.anaerobicTrainingEffect)
            },
            yesterdayReadinessBand = yesterdayDashboard.readiness.takeIf { it.status == ReadinessStatus.OK }?.band,
            week = week,
            checkinOnly = modes != null && modes.mode(userId) != GarminMode.CONNECTED,
        )
        return AssembledCall(TodayCall.decide(input), baseLevel(dashboard))
    }

    companion object {
        /** ADR 0009 section 5.3: the base from the readiness band; null when readiness is not OK (ADR 0014 S26). */
        fun baseLevel(dashboard: Dashboard): CallLevel? {
            val readiness = dashboard.readiness
            if (readiness.status != ReadinessStatus.OK) return null
            return when (readiness.band) {
                ReadinessBand.READY -> CallLevel.GO
                ReadinessBand.MODERATE -> CallLevel.NORMAL
                ReadinessBand.TAKE_IT_EASY -> CallLevel.EASY
                null -> null
            }
        }
    }
}
