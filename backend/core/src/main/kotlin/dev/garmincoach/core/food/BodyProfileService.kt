package dev.garmincoach.core.food

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.BodyProfiles
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** The input names of `PUT /api/food/body` (ADR 0033 section 9), in the order they are checked. */
enum class BodyField(val wire: String) { HEIGHT_CM("heightCm"), BIRTH_YEAR("birthYear"), SEX("sex"), ACTIVITY("activity") }

/** `400 BODY_INVALID` with [field]. The message names the field only, never the value (section 7). */
class InvalidBodyException(val field: BodyField) : RuntimeException("The body data has a value that is out of range: ${field.wire}")

/** `400 BODY_UNDER_18` (section 5.4.6): no target under 18; logging still works. Fixed text, never the year. */
class BodyUnder18Exception : RuntimeException("A daily target is given from 18")

/**
 * What the client sent, each field as read from the JSON: null when it was missing or of the wrong type (the controller does not judge
 * ranges). Sensitive (section 7): [toString] never prints a value.
 */
data class BodyDraft(val heightCm: Int?, val birthYear: Int?, val sex: String?, val activity: String?) {
    override fun toString(): String = "BodyDraft(redacted)"
}

/**
 * ADR 0033 sections 5.4 and 9: the body data of the current user. Allowed in every mode (only used without `E_g`). All four fields are
 * required; the age is judged as the formula judges it (`year(today in the user's zone) - birthYear`).
 */
class BodyProfileService(private val profiles: BodyProfiles, private val clock: Clock, private val zone: ZoneId) {

    fun find(userId: UserId): BodyProfile? = profiles.find(userId)

    /**
     * Check order: `heightCm`, `birthYear`, `sex`, `activity` (each `BODY_INVALID` with its field), then the age (`BODY_UNDER_18`): the
     * refusal comes only for an otherwise valid form. A birth year that puts the person over 100, or in the future, is `BODY_INVALID birthYear`.
     */
    fun save(userId: UserId, draft: BodyDraft): BodyProfile {
        val today = LocalDate.now(clock.withZone(zone))
        val height = draft.heightCm?.takeIf { it in MIN_HEIGHT_CM..MAX_HEIGHT_CM } ?: throw InvalidBodyException(BodyField.HEIGHT_CM)
        val year = draft.birthYear?.takeIf { BodyEstimate.ageIn(today, it) in 0..BodyEstimate.MAX_AGE } ?: throw InvalidBodyException(BodyField.BIRTH_YEAR)
        val sex = BodySex.entries.firstOrNull { it.name == draft.sex } ?: throw InvalidBodyException(BodyField.SEX)
        val activity = BodyActivity.entries.firstOrNull { it.name == draft.activity } ?: throw InvalidBodyException(BodyField.ACTIVITY)
        if (BodyEstimate.ageIn(today, year) < BodyEstimate.MIN_AGE) throw BodyUnder18Exception()
        val profile = BodyProfile(height, year, sex, activity, clock.instant())
        profiles.save(userId, profile)
        return profile
    }

    /** Removes the row; a no-op without one. Without body data there is no calorie start (section 7). */
    fun delete(userId: UserId) = profiles.delete(userId)

    private companion object {
        const val MIN_HEIGHT_CM = 120
        const val MAX_HEIGHT_CM = 230
    }
}
