package dev.opencoach.core.profile

import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.cleanLine
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.weight.WeightDirection
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * One whitelisted profile field set from the loose value a model sends (ADR 0021 section 5). Used when a chat turn prepares a
 * PROFILE card (to check the value now) and when the person taps it (to write it to the profile as it is then), so both
 * read a value the same way.
 */
object ProfileFields {
    /**
     * [profile] with [field] set from [raw], NOT yet validated (call [CoachProfile.validated]).
     * @throws IllegalArgumentException, ArithmeticException, java.time.DateTimeException when [raw] has the wrong shape
     */
    fun apply(profile: CoachProfile, field: String, raw: Any?): CoachProfile = when (field) {
        "goalText" -> profile.copy(goalText = text(raw))
        "weightGoalKg" -> profile.copy(weightGoalKg = number(raw)?.toDouble())
        "weightGoalDate" -> profile.copy(weightGoalDate = text(raw).trim().takeUnless { it.isEmpty() || it == "null" }?.let { LocalDate.parse(it) })
        "sessionsPerWeek" -> profile.copy(sessionsPerWeek = number(raw)?.intValueExact())
        // ADR 0026 section 4: the model never sets a `workoutId`; a session it keeps (same weekday and start) keeps its link.
        "fixedSessions" -> profile.copy(
            fixedSessions = list(raw).map(::fixedSession).map { s ->
                s.copy(workoutId = profile.fixedSessions.firstOrNull { it.weekday == s.weekday && it.start == s.start }?.workoutId)
            },
        )
        "earliest" -> profile.copy(earliest = LocalTime.parse(text(raw).trim()))
        "latestEnd" -> profile.copy(latestEnd = LocalTime.parse(text(raw).trim()))
        "bufferMinutes" -> profile.copy(bufferMinutes = (number(raw) ?: throw IllegalArgumentException("value")).intValueExact())
        "mealSlots" -> profile.copy(mealSlots = list(raw).map { MealSlot.valueOf(it.toString().trim().uppercase()) })
        "dislikes" -> profile.copy(dislikes = text(raw))
        "notes" -> profile.copy(notes = text(raw))
        "weightPaceKgPerWeek" -> profile.copy(weightPaceKgPerWeek = (number(raw) ?: throw IllegalArgumentException("value")).toDouble())
        // F23: only the three names; the pace stays when it is allowed for the new direction, else that direction's default.
        "weightDirection" -> profile.withDirection(WeightDirection.parse(text(raw).trim().uppercase()) ?: throw IllegalArgumentException("weightDirection"))
        "intakeDone" -> profile.copy(intakeDone = bool(raw))
        "carbGuide" -> profile.copy(carbGuide = bool(raw))
        // ADR 0022 F25: a JSON list of weekdays (MONDAY..SUNDAY or ISO 1-7); [] = no plan.
        "weighDays" -> profile.copy(weighDays = list(raw).map(::weekday).toSet())
        else -> throw IllegalArgumentException("field")
    }

    /** A weekday as a name (`MONDAY`, any case) or an ISO number 1-7. */
    private fun weekday(raw: Any?): DayOfWeek = when (raw) {
        is BigDecimal -> raw.intValueExact().takeIf { it in 1..DAYS }?.let { DayOfWeek.of(it) } ?: throw IllegalArgumentException("weekday")
        is String -> raw.trim().let { text -> text.toIntOrNull()?.let { weekday(BigDecimal(it)) } ?: DayOfWeek.valueOf(text.uppercase()) }
        else -> throw IllegalArgumentException("weekday")
    }

    private const val DAYS = 7

    private fun text(raw: Any?): String = when (raw) {
        null -> ""
        is String -> cleanLine(raw)
        else -> MiniJson.write(raw)
    }

    private fun number(raw: Any?): BigDecimal? = when (raw) {
        null -> null
        is BigDecimal -> raw
        is String -> raw.trim().replace(',', '.').takeUnless { it.isEmpty() || it == "null" }?.let { BigDecimal(it) }
        else -> throw IllegalArgumentException("number")
    }

    private fun bool(raw: Any?): Boolean = when (raw) {
        is Boolean -> raw
        is String -> raw.trim().lowercase().let { if (it == "true") true else if (it == "false") false else throw IllegalArgumentException("boolean") }
        else -> throw IllegalArgumentException("boolean")
    }

    private fun list(raw: Any?): List<Any?> = when (raw) {
        is List<*> -> raw
        is String -> MiniJson.parse(raw) as? List<*> ?: throw IllegalArgumentException("array")
        else -> throw IllegalArgumentException("array")
    }

    private fun fixedSession(raw: Any?): FixedSession {
        val m = raw as? Map<*, *> ?: throw IllegalArgumentException("session")
        fun s(key: String) = m[key] as? String ?: throw IllegalArgumentException(key)
        return FixedSession(
            weekday = DayOfWeek.valueOf(s("weekday").trim().uppercase()),
            start = LocalTime.parse(s("start").trim()),
            minutes = (m["minutes"] as? BigDecimal ?: throw IllegalArgumentException("minutes")).intValueExact(),
            kind = PlannedKind.valueOf(s("kind").trim().uppercase()),
            intensity = Intensity.valueOf(s("intensity").trim().uppercase()),
            title = cleanLine(m["title"] as? String ?: ""),
        )
    }
}
