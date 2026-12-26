package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.port.CoachProfileQueries
import java.time.Clock
import java.time.ZoneId

enum class SundayOutcome { DRAFTED, SKIPPED_NOT_ENABLED, SKIPPED_WEEK_OFF, SKIPPED_PLAN_EXISTS }

/**
 * ADR 0021 section 3.4: on Sunday 18:00 (sync zone) a DRAFT for next week for every user whose profile has the coach
 * enabled and who has no DRAFT/ACCEPTED/GENERATING plan for that week yet. The plan is MODEL only when the user's model
 * is AVAILABLE, else FALLBACK with its reason ([WeekPlannerService.draft]). The app runs [run] per user inside that
 * user's scope on the coach executor.
 */
class SundayDraftJob(
    private val planner: WeekPlannerService,
    private val profiles: CoachProfileQueries,
    private val plans: WeekPlanRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 3.3: the user's functions; null = Weekplan on. */
    private val contexts: PlannerContexts? = null,
) {
    fun run(userId: UserId): SundayOutcome {
        val profile = profiles.find(userId)
        if (profile == null || !profile.enabled) return SundayOutcome.SKIPPED_NOT_ENABLED
        if (contexts?.active(userId)?.week == false) return SundayOutcome.SKIPPED_WEEK_OFF
        val today = clock.instant().atZone(zone).toLocalDate()
        val nextWeek = IsoWeeks.mondayOf(today).plusDays(7)
        if (plans.plansOfWeek(userId, nextWeek).any { it.status == PlanStatus.GENERATING || it.status == PlanStatus.DRAFT || it.status == PlanStatus.ACCEPTED }) {
            return SundayOutcome.SKIPPED_PLAN_EXISTS
        }
        val id = try {
            planner.startDraft(userId, nextWeek, null)
        } catch (_: PlannerException) {
            return SundayOutcome.SKIPPED_PLAN_EXISTS // a draft appeared in the meantime
        }
        planner.generate(userId, id)
        return SundayOutcome.DRAFTED
    }
}
