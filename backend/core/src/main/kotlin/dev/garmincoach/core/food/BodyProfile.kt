package dev.garmincoach.core.food

import java.time.Instant

/** ADR 0033 section 5.4: what the formula may use for the sex term. An unanswered choice is sent as [UNSAID] (ruling E15). */
enum class BodySex { MALE, FEMALE, UNSAID }

/** ADR 0033 section 5.4: daily life without workouts (workouts already add the training adjustment of ADR 0022 S2). */
enum class BodyActivity { SITTING, STANDING, HEAVY }

/**
 * The V47 `body_profile` row: one per user, all four fields required (ADR 0033 section 5.4). Birth **year** only, never a date.
 * Sensitive (section 7): [toString] never prints a value, so a log line or an exception message cannot leak it.
 */
data class BodyProfile(
    val heightCm: Int,
    val birthYear: Int,
    val sex: BodySex,
    val activity: BodyActivity,
    val updatedAt: Instant,
) {
    override fun toString(): String = "BodyProfile(redacted)"
}
