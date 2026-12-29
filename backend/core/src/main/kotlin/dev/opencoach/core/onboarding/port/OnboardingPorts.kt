package dev.opencoach.core.onboarding.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.CompletedVia
import dev.opencoach.core.onboarding.Evidence
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.GarminAnswer
import dev.opencoach.core.onboarding.OnboardingStep
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.onboarding.StoredOnboarding
import java.time.Instant
import java.time.LocalDate

/** V46 `user_functions` (ADR 0033 sections 3, 8). SQL only in the adapter; every call names the user (ADR 0019). `FunctionsService` is the only caller of the writes. */
interface FunctionsRepository {
    /** The user's row, or null while the functions are not fixed (the defaults are then computed live). */
    fun find(userId: UserId): StoredFunctions?

    /** Inserts [row] unless the user has one (`ON CONFLICT DO NOTHING`, the fix of section 3.2); true when this call inserted it. */
    fun insertIfAbsent(userId: UserId, row: StoredFunctions): Boolean

    /** Sets one switch and marks it chosen; false when the user has no row (fix first). */
    fun set(userId: UserId, function: FunctionName, on: Boolean, at: Instant): Boolean

    /**
     * ADR 0051 H4: stores the answer to "Hulp bij plannen" and `planning_chosen_at = at` (also when the value stays the same); false when the user has no row.
     * On also clears `planning_paused_at` (H20).
     */
    fun setPlanning(userId: UserId, on: Boolean, at: Instant): Boolean

    /** ADR 0051 H20: sets `planning_paused_at = at` while the answer is still the yes of [answeredAt] and there is no pause; true when this call set it. */
    fun pausePlanning(userId: UserId, answeredAt: Instant, at: Instant): Boolean

    /**
     * ADR 0051 H8: stores [friday] in `planning_asked_on` only where it is null and the person never answered; true when this call stored it.
     * Whether [friday] is not in the future is the caller's rule (`PlanningAsk.reportable`).
     */
    fun reportAsked(userId: UserId, friday: LocalDate): Boolean
}

/** V46 `user_onboarding` (ADR 0033 sections 2, 8). SQL only in the adapter; every call names the user. */
interface OnboardingRepository {
    /** The user's row, or null (never started: `show` is true at WELCOME). */
    fun find(userId: UserId): StoredOnboarding?

    /** Upserts the step the person is on; a completed row is left unchanged (the step after completion is ignored). */
    fun saveStep(userId: UserId, step: OnboardingStep, at: Instant)

    /** Stores the answer to "Heb je een Garmin?"; creates the row at WELCOME when there is none. The 409 while a key is stored is the service's check. */
    fun saveGarminAnswer(userId: UserId, answer: GarminAnswer, at: Instant)

    /** Completes the flow: step COACH, [via], [at]. Idempotent: a completed row keeps its first `completedAt` and `completedVia`. */
    fun finish(userId: UserId, via: CompletedVia, at: Instant)
}

/** The read-only evidence behind the defaults and the `why` line (ADR 0033 section 3.2). Derived, never stored; Garmin data only. */
interface FunctionEvidence {
    /** Distinct dates in [today - 28, today - 1] with a `garmin_food_day` row whose kcal > 0; `known` once the FOOD_LOG backfill covers the window. */
    fun foodDays28(userId: UserId, today: LocalDate): Evidence

    /** Distinct dates in [today - 90, today] with a Garmin `weight_entry`; `known` once the WEIGHT backfill covers the window. */
    fun weighIns90(userId: UserId, today: LocalDate): Evidence
}
