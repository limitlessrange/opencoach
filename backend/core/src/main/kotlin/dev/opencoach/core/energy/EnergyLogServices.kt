package dev.opencoach.core.energy

import dev.opencoach.core.energy.port.EnergyCategoryRepository
import dev.opencoach.core.energy.port.EnergyMomentRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** A JSON number the client sent as a whole number, or null for anything else (text, fraction, out of range). */
private fun wholeNumber(value: Any?): Long? = when (value) {
    is Int -> value.toLong()
    is Long -> value
    else -> null
}

/**
 * ADR 0034 section 4.4: the person's own categories. Every write needs the current consent first (409), then every field is judged (400), then the
 * rows (404, 409). Writes of one person are serialised by [EnergyCategoryRepository.lockWrites], so the limit of five and the unique name hold
 * under double taps. Acts as the user it is given (RLS). Nothing here logs a value (section 2.4).
 */
class EnergyCategoryService(
    private val settings: EnergySettingsService,
    private val categories: EnergyCategoryRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    /** A read: like the settings it needs no consent (the grid of a person without consent is the fixed ones and nothing else). */
    fun list(userId: UserId): CategoriesView = CategoriesView(FixedCategory.entries, categories.listActive(userId), EnergyLogRules.OWN_MAX)

    /** @throws EnergyConsentRequiredException @throws InvalidCategoryException @throws CategoryLimitException @throws CategoryExistsException */
    fun create(userId: UserId, input: CategoryInput): OwnCategory = transactions.run {
        categories.lockWrites(userId) // the lock BEFORE the consent: a write queued behind a wipe re-reads the consent once the wipe has committed
        settings.requireConsent(userId)
        val (name, icon) = validate(input)
        if (categories.listActive(userId).size >= EnergyLogRules.OWN_MAX) throw CategoryLimitException()
        if (categories.activeNameExists(userId, name, null)) throw CategoryExistsException()
        categories.insert(userId, name, icon, clock.instant())
    }

    /** @throws CategoryNotFoundException an unknown id, another person's, or an archived category. */
    fun update(userId: UserId, id: Long, input: CategoryInput): OwnCategory = transactions.run {
        categories.lockWrites(userId)
        settings.requireConsent(userId)
        val (name, icon) = validate(input)
        val stored = categories.find(userId, id)?.takeIf { !it.archived } ?: throw CategoryNotFoundException()
        if (categories.activeNameExists(userId, name, id)) throw CategoryExistsException()
        check(categories.update(userId, id, name, icon, clock.instant())) { "the category vanished under the write lock" }
        stored.copy(name = name, icon = icon)
    }

    /**
     * ADR 0034 section 4.4: a category that moments use is archived (hidden from the grid, kept on those moments), one without moments is deleted.
     * An archived category with no moment left (they were deleted) is deleted now. Deleting an archived one that is still used is a no-op (204).
     * @throws CategoryNotFoundException an unknown id or another person's.
     */
    fun delete(userId: UserId, id: Long) = transactions.run {
        categories.lockWrites(userId)
        settings.requireConsent(userId)
        categories.find(userId, id) ?: throw CategoryNotFoundException()
        if (categories.usedByMoments(userId, id)) categories.archive(userId, id, clock.instant()) else categories.delete(userId, id)
    }

    /** Name: trimmed text of 1-24 characters (as the database counts them: code points) without control characters. Icon: one of the 12. */
    private fun validate(input: CategoryInput): Pair<String, CategoryIcon> {
        val name = (input.name as? String)?.trim()
        if (name == null || name.codePointCount(0, name.length) !in 1..EnergyLogRules.NAME_MAX || name.codePoints().anyMatch { Character.isISOControl(it) }) {
            throw InvalidCategoryException("name")
        }
        val icon = CategoryIcon.entries.firstOrNull { it.name == input.icon } ?: throw InvalidCategoryException("icon")
        return name to icon
    }
}

/**
 * ADR 0034 section 4: one-tap moments. `PUT` creates or updates by the id the client made (a retry writes the same row). Check order: consent 409,
 * then the fields (400 MOMENT_INVALID with `field`). Writes only for a local date of today or yesterday and an `at` at most 5 minutes ahead; an own
 * category that is unknown, another person's or archived (for a moment that does not already use it) is `ownCategory`. Delete works any time and
 * also when there is no such moment. One `now` and one `today` (in the sync zone) per request. Nothing here logs a value (section 2.4).
 */
class EnergyMomentService(
    private val settings: EnergySettingsService,
    private val categories: EnergyCategoryRepository,
    private val moments: EnergyMomentRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun save(userId: UserId, id: UUID, input: MomentInput): EnergyMoment = transactions.run {
        categories.lockWrites(userId)
        settings.requireConsent(userId)
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val (fixed, own) = categoryOf(input)
        val at = (input.at as? String)?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: throw InvalidMomentException("at")
        val minutes = minutesOf(input.minutes)
        val localDate = LocalDate.ofInstant(at, zone)
        if (localDate != today && localDate != today.minusDays(1)) throw InvalidMomentException("at")
        if (at.isAfter(now.plus(EnergyLogRules.FUTURE_SLACK))) throw InvalidMomentException("at")
        if (own != null) {
            val usable = categories.find(userId, own)?.let { !it.archived || moments.find(userId, id)?.ownCategory == own } ?: false
            if (!usable) throw InvalidMomentException("ownCategory")
        }
        val moment = EnergyMoment(id, fixed, own, at, localDate, minutes)
        moments.upsert(userId, moment, now)
        moment
    }

    /** Any time. 204 also when there is no such moment. */
    fun delete(userId: UserId, id: UUID) = transactions.run {
        categories.lockWrites(userId)
        settings.requireConsent(userId)
        moments.delete(userId, id)
    }

    /** Exactly one of a fixed category and an own category id (section 4.2); otherwise `category`. */
    private fun categoryOf(input: MomentInput): Pair<FixedCategory?, Long?> {
        if ((input.category == null) == (input.ownCategory == null)) throw InvalidMomentException("category")
        if (input.category != null) {
            val fixed = FixedCategory.entries.firstOrNull { it.name == input.category } ?: throw InvalidMomentException("category")
            return fixed to null
        }
        return null to (wholeNumber(input.ownCategory) ?: throw InvalidMomentException("ownCategory"))
    }

    private fun minutesOf(value: Any?): Int? {
        if (value == null) return null
        val minutes = wholeNumber(value)
        if (minutes == null || minutes !in EnergyLogRules.MINUTES_MIN.toLong()..EnergyLogRules.MINUTES_MAX.toLong()) throw InvalidMomentException("minutes")
        return minutes.toInt()
    }
}
