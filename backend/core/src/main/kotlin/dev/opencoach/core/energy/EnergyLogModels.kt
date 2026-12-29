package dev.opencoach.core.energy

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** ADR 0034 section 4.3: the fixed categories, in the order of the grid. */
enum class FixedCategory { VISIT, GROCERIES, THERAPY, NAP, REST, SCREEN }

/** ADR 0034 section 4.4: the 12 icons an own category can have. */
enum class CategoryIcon { WALK, HOUSE, CAR, PEOPLE, PHONE, BOOK, MUSIC, PLANT, FOOD, SPORT, CALENDAR, STAR }

/** The limits of the log (ADR 0034 sections 4 and 5). */
object EnergyLogRules {
    const val OWN_MAX = 5
    const val NAME_MAX = 24
    const val MINUTES_MIN = 1
    const val MINUTES_MAX = 600

    /** A moment may lie this far in the future (clock drift of the phone). */
    val FUTURE_SLACK: Duration = Duration.ofMinutes(5)

    /** ADR 0034 section 20.5: a question of at most this many days ago can still be answered, and its "nothing" undone. */
    const val LATE_ANSWER_DAYS = 2L
}

/**
 * One own category of a person. The name is health data (ADR 0034 section 2.4): [toString] says nothing about it. [archived]: moments use it, so
 * it is hidden from the grid and kept on those moments.
 */
data class OwnCategory(val id: Long, val name: String, val icon: CategoryIcon, val archived: Boolean) {
    override fun toString(): String = "OwnCategory(redacted)"
}

/** `GET /api/energy/categories` (ADR 0034 section 9): the fixed ones, the person's active own ones oldest first, and the limit. */
data class CategoriesView(val fixed: List<FixedCategory>, val own: List<OwnCategory>, val ownMax: Int) {
    override fun toString(): String = "CategoriesView(redacted)"
}

/** The body of `POST` and `PUT /api/energy/categories` as the client sent it (a JSON value each, null when absent); the service judges both. */
class CategoryInput(val name: Any?, val icon: Any?) {
    override fun toString(): String = "CategoryInput(redacted)"
}

/**
 * One stored moment: exactly one of [category] and [ownCategory]. [localDate] is the sync-zone date of [at]. [question] is the Energie question this moment
 * answers (ADR 0034 section 20.5), null for a moment the person logged by themselves. Redacted in [toString].
 */
data class EnergyMoment(
    val id: UUID,
    val category: FixedCategory?,
    val ownCategory: Long?,
    val at: Instant,
    val localDate: LocalDate,
    val minutes: Int?,
    val question: UUID? = null,
) {
    /** ADR 0034 section 20.5: the moment names a question. Such a moment was found because energy moved (section 20.7). */
    val asked: Boolean get() = question != null

    override fun toString(): String = "EnergyMoment(redacted)"
}

/** The body of `PUT /api/energy/moments/{uuid}` as the client sent it (a JSON value each, null when absent); the service judges every field. */
class MomentInput(val category: Any?, val ownCategory: Any?, val at: Any?, val minutes: Any?, val question: Any? = null) {
    override fun toString(): String = "MomentInput(redacted)"
}

/** One fatigue check (ADR 0034 section 5): [level] 1 (not tired) to 5 (exhausted), [overLimit] null = not answered. Redacted in [toString]. */
data class FatigueCheck(val date: LocalDate, val level: Int, val overLimit: Boolean?, val answeredAt: Instant) {
    override fun toString(): String = "FatigueCheck(redacted)"
}

/** 400 CATEGORY_INVALID with the [field] (`name` or `icon`), never the value. */
class InvalidCategoryException(val field: String) : RuntimeException("The category has a value that is out of range")

/** 409 CATEGORY_LIMIT: the person has [EnergyLogRules.OWN_MAX] active own categories. */
class CategoryLimitException : RuntimeException("There are already five own categories")

/** 409 CATEGORY_EXISTS: an active own category has this name (case-insensitive). The name is not echoed. */
class CategoryExistsException : RuntimeException("An own category with this name exists")

/** 404 CATEGORY_NOT_FOUND: no such own category, or another person's (ADR 0019 U10). */
class CategoryNotFoundException : RuntimeException("No such category")

/** 400 MOMENT_INVALID with the [field] (`category`, `ownCategory`, `at`, `minutes` or `question`), never the value. */
class InvalidMomentException(val field: String) : RuntimeException("The moment has a value that is out of range")
