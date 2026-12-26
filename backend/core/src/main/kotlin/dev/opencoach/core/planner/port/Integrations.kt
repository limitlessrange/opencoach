package dev.opencoach.core.planner.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlannedKind
import java.time.Instant
import java.time.LocalDate

/**
 * One block of time the user is busy (ADR 0021 section 6.2). No title, location or attendee exists anywhere: only the
 * interval. An all-day block (an explicit `TRANSP:OPAQUE` all-day event) spans whole days in the sync zone.
 */
data class BusyInterval(val start: Instant, val end: Instant, val allDay: Boolean, val sport: PlannedKind? = null)

/** Outbound read port: the stored busy intervals of the user's calendar feeds (ADR 0021 section 6.2). */
interface CalendarBusyQueries {
    /** The user's busy intervals (all feeds) that overlap `[from, to)`, ordered by start. Failed feeds contribute their last good intervals. */
    fun busy(userId: UserId, from: Instant, to: Instant): List<BusyInterval>
}

/** Why a Mealie meal-plan write failed. Never carries a URL or a token. */
class MealieWriteException(val reason: Reason) : RuntimeException("Mealie meal plan write failed: ${reason.name}") {
    enum class Reason { NOT_CONFIGURED, TOKEN_REJECTED, UNREACHABLE, FAILED }
}

/** Outbound write port: OpenCoach's own entries in the user's Mealie meal plan. Throws [MealieWriteException]. */
interface MealPlanWriter {
    /** Creates the entry and returns Mealie's id for it (stored so that only entries OpenCoach created are ever deleted). */
    fun createEntry(userId: UserId, date: LocalDate, slot: MealSlot, recipeId: String): String

    fun deleteEntry(userId: UserId, entryId: String)
}

/**
 * The coach block of `GET /api/integrations` for one user (ADR 0021 R4, R16): [provider] is the adapter id of the
 * user's own connection (`none` without one), [providerName] what clients show, [available] whether that connection
 * can serve a model, [enabled] the user's opt-in (`coach_profile.enabled`).
 */
data class CoachStatus(val provider: String, val providerName: String?, val available: Boolean, val enabled: Boolean) {
    companion object {
        val NOT_CONFIGURED = CoachStatus("none", null, available = false, enabled = false)
    }
}

/**
 * SEAM for tasks A3 (`coach_profile`, V16) and A4 (`coach_connection`, the user's own model key): the per-user coach
 * status. Neither table exists yet, so the only adapter answers [CoachStatus.NOT_CONFIGURED] for everyone until A3/A4
 * replace it. No server-wide coach configuration is read here.
 */
interface CoachStatusQueries {
    fun status(userId: UserId): CoachStatus
}
