package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.PlannedKind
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

/** A recipe of the user's Mealie (ADR 0021 section 6.3). [kcalPerServing] is null when Mealie holds no numeric value. */
data class MealieRecipe(
    val id: String,
    val slug: String?,
    val name: String,
    val tags: List<String>,
    val kcalPerServing: Double?,
    /** ADR 0022 section 4: Mealie's `proteinContent`, `carbohydrateContent`, `fatContent` per serving when numeric. */
    val proteinPerServingG: Double? = null,
    val carbsPerServingG: Double? = null,
    val fatPerServingG: Double? = null,
)

/** Outbound read port: the cached Mealie recipes of the user. Empty when Mealie is not linked. */
interface MealieRecipeQueries {
    fun recipes(userId: UserId): List<MealieRecipe>

    /** Only the recipes whose id is in [ids] (the ones a screen references); ids Mealie no longer holds are absent. */
    fun recipes(userId: UserId, ids: Collection<String>): List<MealieRecipe> =
        if (ids.isEmpty()) emptyList() else ids.toSet().let { wanted -> recipes(userId).filter { it.id in wanted } }
}

/** The meal slots of a plan; each maps onto a Mealie `entryType` (ADR 0021 section 6.3). */
enum class MealSlot { BREAKFAST, LUNCH, DINNER, SNACK }

/** Why a Mealie meal-plan write failed. Never carries a URL or a token. */
class MealieWriteException(val reason: Reason) : RuntimeException("Mealie meal plan write failed: ${reason.name}") {
    enum class Reason { NOT_CONFIGURED, TOKEN_REJECTED, UNREACHABLE, FAILED }
}

/** Outbound write port: GarminCoach's own entries in the user's Mealie meal plan. Throws [MealieWriteException]. */
interface MealPlanWriter {
    /** Creates the entry and returns Mealie's id for it (stored so that only entries GarminCoach created are ever deleted). */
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
