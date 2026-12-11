package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.CompletedVia
import dev.garmincoach.core.onboarding.Evidence
import dev.garmincoach.core.onboarding.FunctionName
import dev.garmincoach.core.onboarding.GarminAnswer
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.onboarding.OnboardingStep
import dev.garmincoach.core.onboarding.StoredFunctions
import dev.garmincoach.core.onboarding.StoredOnboarding
import java.time.Instant
import java.time.LocalDate

/** ADR 0033 section 1: the Garmin mode of the user, derived from the stored key and the answer. Read per request. */
fun interface GarminModes {
    fun mode(userId: UserId): GarminMode
}

/** V46 `user_functions` (ADR 0033 sections 3, 8). SQL only in the adapter; every call names the user (ADR 0019). `FunctionsService` is the only caller of the writes. */
interface FunctionsRepository {
    /** The user's row, or null while the functions are not fixed (the defaults are then computed live). */
    fun find(userId: UserId): StoredFunctions?

    /** Inserts [row] unless the user has one (`ON CONFLICT DO NOTHING`, the fix of section 3.2); true when this call inserted it. */
    fun insertIfAbsent(userId: UserId, row: StoredFunctions): Boolean

    /** Sets one switch and marks it chosen; false when the user has no row (fix first). */
    fun set(userId: UserId, function: FunctionName, on: Boolean, at: Instant): Boolean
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
