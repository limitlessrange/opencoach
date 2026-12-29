package dev.opencoach.core.energy

import dev.opencoach.core.energy.port.BatteryRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.energy.port.ExerciseRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0035 section 12.2: what became of the last offer. In code it is an "exercise"; no screen uses that word. */
enum class ExerciseState { OFFERED, OPENED, NOT_NOW, NEVER }

/**
 * The one row per person (V75, ADR 0035 section 12.8): the last offer. [offeredOn] null = withdrawn or never seen (then it is due, with the same [number]).
 * Health data: redacted in [toString].
 */
data class StoredExercise(val offeredOn: LocalDate?, val part: Battery, val number: Int, val state: ExerciseState) {
    override fun toString(): String = "StoredExercise(redacted)"
}

/** The row and the switch `energy_settings.exercises`, read in one statement ([dev.opencoach.core.energy.port.ExerciseRepository.findWithSwitch]). Redacted in [toString]. */
data class ExerciseAndSwitch(val row: StoredExercise, val switchOn: Boolean) {
    override fun toString(): String = "ExerciseAndSwitch(redacted)"
}

/** What `batteries.exercise` shows (ADR 0035 section 12.5). Redacted in [toString]. */
data class ServedExercise(val part: Battery, val number: Int, val state: ExerciseState) {
    override fun toString(): String = "ServedExercise(redacted)"
}

/** What a sent state does (ADR 0035 section 12.6): the new row (null = nothing is stored) and the switch to set (null = leave it). */
class ExerciseChange(val row: StoredExercise?, val switch: Boolean?) {
    override fun toString(): String = "ExerciseChange(redacted)"
}

/**
 * ADR 0035 section 12 and EB14: the ONE place that knows when something small is offered, for which part, which number, what is served and what a
 * state does. The answers' save, the exercise PUT and the day's read all use it. Pure: no Clock, no repository.
 */
object ExerciseRules {
    /** A part is low at this score or under it, with all three of its statements answered. */
    const val LOW_SCORE = 25

    /** The numbers 1 to this, for all parts together. */
    const val NUMBERS = 4

    /** A new offer waits this many days after one that was opened or put away for good... */
    const val OPENED_DAYS = 7L

    /** ...and this many after one that was not (offered and not looked at, or "Niet nu"). */
    const val UNOPENED_DAYS = 28L

    private fun low(day: BatteryDay, part: Battery): Boolean {
        val own = day.items.filter { it.item.battery == part }
        val score = day.scores[part]
        return own.isNotEmpty() && own.all { it.answer != null } && score != null && score <= LOW_SCORE
    }

    /** Section 12.1: the part to offer for [day] (today's), or null when the day is not complete or no part is low. All three low: BODY; else the lowest; a tie: the first. */
    fun part(day: BatteryDay): Battery? {
        if (!day.complete) return null
        val lows = Battery.entries.filter { low(day, it) }
        if (lows.size == Battery.entries.size) return Battery.BODY
        return lows.minWithOrNull(compareBy<Battery> { checkNotNull(day.scores[it]) }.thenBy { it.ordinal })
    }

    /** Section 12.2: whether a new offer may be made on [today]. */
    fun due(stored: StoredExercise?, today: LocalDate): Boolean {
        val on = stored?.offeredOn ?: return true
        val wait = if (stored.state == ExerciseState.OPENED || stored.state == ExerciseState.NEVER) OPENED_DAYS else UNOPENED_DAYS
        return !today.isBefore(on.plusDays(wait))
    }

    /** Section 12.3: the number of a new offer: 1 without a row, the stored one when it was never seen, else the next, 4 is followed by 1. */
    fun number(stored: StoredExercise?): Int = when {
        stored == null -> 1
        stored.offeredOn == null -> stored.number
        else -> stored.number % NUMBERS + 1
    }

    /**
     * Section 12.4: what the save of an answer for TODAY does to the row, [day] being today's day after the save. Null = nothing is stored. Called only when the
     * request held an answer or an over-limit answer (also one that was stored already).
     */
    fun onAnswers(stored: StoredExercise?, today: LocalDate, switchOn: Boolean, day: BatteryDay): StoredExercise? {
        if (stored != null && stored.offeredOn == today) {
            if (stored.state != ExerciseState.OFFERED) return null
            val part = part(day)
            val next = if (part == null) stored.copy(offeredOn = null) else stored.copy(part = part)
            return next.takeIf { it != stored }
        }
        if (!switchOn || !due(stored, today)) return null
        val part = part(day) ?: return null
        return StoredExercise(today, part, number(stored), ExerciseState.OFFERED)
    }

    /** Section 12.5: what `batteries.exercise` holds for [day] (today's), or null when there is nothing to show. */
    fun served(stored: StoredExercise?, today: LocalDate, switchOn: Boolean, day: BatteryDay): ServedExercise? {
        if (stored == null || stored.offeredOn != today) return null
        if (part(day) == null || !low(day, stored.part)) return null
        val shown = if (switchOn) stored.state != ExerciseState.NEVER else stored.state == ExerciseState.NEVER
        return if (shown) ServedExercise(stored.part, stored.number, stored.state) else null
    }

    /** Section 12.6, the table of what a state does. [number] is the number sent (it counts for `OPENED` only). [stored] is the served row. */
    fun transition(stored: StoredExercise, sent: ExerciseState, number: Int): ExerciseChange {
        val none = ExerciseChange(null, null)
        return when (sent) {
            ExerciseState.OPENED -> if (stored.state == ExerciseState.NEVER) none else ExerciseChange(stored.copy(state = ExerciseState.OPENED, number = number), null)
            ExerciseState.NOT_NOW -> if (stored.state == ExerciseState.OFFERED) ExerciseChange(stored.copy(state = ExerciseState.NOT_NOW), null) else none
            ExerciseState.NEVER -> if (stored.state == ExerciseState.NEVER) none else ExerciseChange(stored.copy(state = ExerciseState.NEVER), false)
            ExerciseState.OFFERED -> when (stored.state) {
                ExerciseState.NOT_NOW -> ExerciseChange(stored.copy(state = ExerciseState.OFFERED), null)
                ExerciseState.NEVER -> ExerciseChange(stored.copy(state = ExerciseState.OFFERED), true)
                else -> none
            }
        }.let { change -> if (change.row == stored) ExerciseChange(null, change.switch) else change }
    }
}

/** The body of `PUT /api/energy/exercise/{date}` as sent: every field the raw JSON value (the service judges it). Redacted in [toString]. */
class ExerciseInput(val state: Any?, val part: Any?, val number: Any?) {
    override fun toString(): String = "ExerciseInput(redacted)"
}

/** 400 EXERCISE_INVALID with the [field] (`date`, `state`, `part` or `number`), never the value. */
class InvalidExerciseException(val field: String) : RuntimeException("The exercise has a value that is out of range")

/** 409 EXERCISE_GONE: nothing is served now, or its part is another. Fixed text. */
class ExerciseGoneException : RuntimeException("That is no longer offered")

/**
 * ADR 0035 section 12.6 and 12.5: the exercise PUT and the day's read of what is served. Under the Energie write lock, consent first (409), then the fields
 * (400 EXERCISE_INVALID `date`, `state`, `part`, `number`), then GONE (409). Nothing here logs a value (section 12.9).
 */
class ExerciseService(
    private val settings: EnergySettingsService,
    private val settingsRepository: EnergySettingsRepository,
    private val batteries: BatteryRepository,
    private val exercises: ExerciseRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** @throws EnergyConsentRequiredException @throws InvalidExerciseException @throws ExerciseGoneException */
    fun put(userId: UserId, date: String, input: ExerciseInput): BatteryDay = transactions.run {
        batteries.lockWrites(userId) // the lock BEFORE the consent, as every Energie write
        val consent = settings.requireConsent(userId)
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        if (runCatching { LocalDate.parse(date) }.getOrNull() != today) throw InvalidExerciseException("date")
        val state = (input.state as? String)?.let { text -> ExerciseState.entries.firstOrNull { it.name == text } } ?: throw InvalidExerciseException("state")
        val part = (input.part as? String)?.let { text -> Battery.entries.firstOrNull { it.name == text } } ?: throw InvalidExerciseException("part")
        val number = whole(input.number) ?: throw InvalidExerciseException("number")
        val day = BatteryDay.of(today, batteries.find(userId, today), editable = true)
        val stored = exercises.find(userId)
        val current = stored?.takeIf { ExerciseRules.served(it, today, consent.exercises, day)?.part == part } ?: throw ExerciseGoneException()
        val change = ExerciseRules.transition(current, state, number)
        change.row?.let { exercises.save(userId, it, now) }
        change.switch?.let { check(settingsRepository.setExercises(userId, it, now)) { "no energy_settings row after the consent check" } }
        val row = change.row ?: current
        day.withExercise(ExerciseRules.served(row, today, change.switch ?: consent.exercises, day))
    }

    /** The day of [date] with what is served; every date but today is returned as it is. A read: nothing is written. */
    fun serve(userId: UserId, date: LocalDate, day: BatteryDay): BatteryDay {
        val today = LocalDate.ofInstant(clock.instant(), zone)
        if (date != today) return day.withExercise(null)
        // statements only when something can be served (the read-endpoint line of /api/energy/day is a fixed count)
        if (ExerciseRules.part(day) == null) return day.withExercise(null)
        // the row and the switch in ONE statement: a NEVER in between cannot show the block with the switch it replaced
        val found = exercises.findWithSwitch(userId) ?: return day.withExercise(null)
        return day.withExercise(ExerciseRules.served(found.row, today, found.switchOn, day))
    }

    /** A JSON whole number from 1 to 4, else null. */
    private fun whole(value: Any?): Int? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }?.takeIf { it in 1L..ExerciseRules.NUMBERS.toLong() }?.toInt()
}
