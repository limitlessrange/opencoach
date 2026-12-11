package dev.garmincoach.core.energy

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.BatteryRepository
import dev.garmincoach.core.port.TransactionRunner
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0035 section 1.1: the three parts, in this order. In code and the contract the word "battery" is internal; no screen shows it. */
enum class Battery { BODY, FEELING, MIND }

/** ADR 0035 section 1.2: the role of a statement in the daily mix. The anchor is asked every day; a group's two statements on the dates of that group. */
enum class BatteryGroup { A, B, C }

/**
 * ADR 0035 section 1.2: the 21 statements. The name is the stored key and stable forever. [group] null = the anchor of its part. A statement that is
 * retired keeps its key here (and in the database CHECK) so old answers keep their meaning. Within a group the declaration order is the table's order.
 */
enum class BatteryItem(val battery: Battery, val group: BatteryGroup?, val retired: Boolean = false) {
    BODY_STRENGTH(Battery.BODY, null),
    BODY_WOKE_RESTED(Battery.BODY, BatteryGroup.A),
    BODY_WALK(Battery.BODY, BatteryGroup.A),
    BODY_AFTER_BREAK(Battery.BODY, BatteryGroup.B),
    BODY_PAIN(Battery.BODY, BatteryGroup.B),
    BODY_MOVE(Battery.BODY, BatteryGroup.C),
    BODY_LIGHT(Battery.BODY, BatteryGroup.C),
    FEELING_CALM(Battery.FEELING, null),
    FEELING_CONTACT(Battery.FEELING, BatteryGroup.A),
    FEELING_TOMORROW(Battery.FEELING, BatteryGroup.A),
    FEELING_COPE(Battery.FEELING, BatteryGroup.B),
    FEELING_NEEDS(Battery.FEELING, BatteryGroup.B),
    FEELING_JOY(Battery.FEELING, BatteryGroup.C),
    FEELING_PATIENT(Battery.FEELING, BatteryGroup.C),
    MIND_CLEAR(Battery.MIND, null),
    MIND_STIMULI(Battery.MIND, BatteryGroup.A),
    MIND_PLAN(Battery.MIND, BatteryGroup.A),
    MIND_FOCUS(Battery.MIND, BatteryGroup.B),
    MIND_CONVERSATION(Battery.MIND, BatteryGroup.B),
    MIND_SWITCH(Battery.MIND, BatteryGroup.C),
    MIND_READ_TV(Battery.MIND, BatteryGroup.C),
    ;

    val anchor: Boolean get() = group == null
}

/** The limits of the batteries (ADR 0035 sections 1.4, 1.5, 5.3). */
object BatteryRules {
    const val ANSWER_MIN = 0
    const val ANSWER_MAX = 4

    /** Statements per date (3 per part). */
    const val ITEMS_PER_DAY = 9

    /** The nine statements plus the over-limit question. */
    const val TOTAL = 10

    /** A part's score needs this many of its three statements answered. */
    const val SCORE_MIN_ANSWERS = 2

    /** One answer step on the 0-4 scale in score points. */
    const val SCALE = 25
}

/**
 * ADR 0035 section 1.3, rule version 1: `group = floorMod(epochDay, 3)`, 0 = A, 1 = B, 2 = C, the same group for all parts. Pure: no Clock, no zone;
 * the date is the one being answered. A later rule is a dated amendment that keeps this one for earlier dates.
 */
object BatteryRotation {
    private const val GROUPS = 3

    fun groupOf(date: LocalDate): BatteryGroup = BatteryGroup.entries[Math.floorMod(date.toEpochDay(), GROUPS.toLong()).toInt()]

    /** The date's nine statements: per part the anchor, then the group's two in table order. Retired statements are never asked. */
    fun itemsFor(date: LocalDate): List<BatteryItem> {
        val group = groupOf(date)
        return Battery.entries.flatMap { part ->
            val own = BatteryItem.entries.filter { it.battery == part && !it.retired }
            own.filter { it.anchor } + own.filter { it.group == group }
        }
    }
}

/** ADR 0035 section 1.5: the score of one part. Computed on read, never stored. */
object BatteryScore {
    /** The mean of [answers] (each 0-4) x 25, rounded half up; null with fewer than 2 answers. */
    fun of(answers: List<Int>): Int? {
        if (answers.size < BatteryRules.SCORE_MIN_ANSWERS) return null
        val mean = BigDecimal(answers.sum()).multiply(BigDecimal(BatteryRules.SCALE)).divide(BigDecimal(answers.size), 6, java.math.RoundingMode.HALF_UP)
        return Rounding.roundToInt(mean)
    }
}

/** What is stored for one date: the answers and the over-limit answer, with the day row's `updated_at`. Health data: redacted in [toString]. */
class StoredBatteryDay(val overLimit: Boolean?, val updatedAt: Instant, val answers: Map<BatteryItem, Int>) {
    override fun toString(): String = "StoredBatteryDay(redacted)"
}

/** One of the date's nine statements with its stored answer (null = not answered). Redacted in [toString]. */
data class BatteryItemState(val item: BatteryItem, val answer: Int?) {
    override fun toString(): String = "BatteryItemState(redacted)"
}

/**
 * The `batteries` object of the day response and of the PUT's 200 (ADR 0035 section 5.3): the date's nine statements in screen order, the three
 * part scores, [answered] (stored answers plus one when the over-limit answer is given), [total] 10, [complete] (all three scores present).
 */
class BatteryDay(
    val editable: Boolean,
    val items: List<BatteryItemState>,
    val scores: Map<Battery, Int?>,
    val overLimit: Boolean?,
    val answered: Int,
    val total: Int,
    val complete: Boolean,
    val updatedAt: Instant?,
) {
    override fun toString(): String = "BatteryDay(redacted)"

    companion object {
        /** [date]'s nine statements with what is [stored]; [editable] is whether the date is today or yesterday. */
        fun of(date: LocalDate, stored: StoredBatteryDay?, editable: Boolean): BatteryDay {
            val items = BatteryRotation.itemsFor(date).map { BatteryItemState(it, stored?.answers?.get(it)) }
            val scores = Battery.entries.associateWith { part -> BatteryScore.of(items.filter { it.item.battery == part }.mapNotNull { it.answer }) }
            val answers = items.count { it.answer != null }
            return BatteryDay(
                editable = editable,
                items = items,
                scores = scores,
                overLimit = stored?.overLimit,
                answered = answers + if (stored?.overLimit != null) 1 else 0,
                total = BatteryRules.TOTAL,
                complete = scores.values.all { it != null },
                updatedAt = stored?.updatedAt,
            )
        }
    }
}

/**
 * The body of `PUT /api/energy/batteries/{date}` as the client sent it. [answers] null = key absent (an object whose entries are a JSON value each:
 * a whole number to set, null to clear); [overLimit] is [Patch.Absent] or a [Patch.Value] of a JSON value (a boolean or null; the service judges it).
 * The controller has already refused a body or an `answers` that is not an object. Redacted in [toString].
 */
class BatteryInput(val answers: Map<*, *>?, val overLimit: Patch<Any?>) {
    override fun toString(): String = "BatteryInput(redacted)"
}

/** 400 BATTERY_INVALID with the [field] (`date`, `item`, `answer` or `overLimit`), never the value. */
class InvalidBatteryException(val field: String) : RuntimeException("The batteries have a value that is out of range")

/**
 * ADR 0035 sections 1.3, 5: the daily answers per statement. A save is for today or yesterday (the sync zone, from the Clock), all or nothing
 * (every field is judged before anything is written, in one transaction), idempotent (upserts on the natural key). Check order: consent 409, then
 * `date`, `item`, `answer`, `overLimit` (400 BATTERY_INVALID with `field`). A day row exists only while it holds an answer or an over-limit answer.
 * Nothing here logs a value (ADR 0035 section 4.3).
 */
class BatteryService(
    private val settings: EnergySettingsService,
    private val batteries: BatteryRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** @throws EnergyConsentRequiredException @throws InvalidBatteryException */
    fun save(userId: UserId, date: String, input: BatteryInput): BatteryDay = transactions.run {
        batteries.lockWrites(userId) // the lock BEFORE the consent: a save queued behind a wipe re-reads the consent once the wipe has committed
        settings.requireConsent(userId)
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val day = editableDate(date, today)
        val allowed = BatteryRotation.itemsFor(day).associateBy { it.name }
        val entries = input.answers.orEmpty().entries
        val items = entries.map { entry ->
            val item = allowed[entry.key as? String] ?: throw InvalidBatteryException("item")
            item to entry.value
        }
        val changes = items.map { (item, value) ->
            item to (if (value == null) null else wholeAnswer(value) ?: throw InvalidBatteryException("answer"))
        }
        val overLimit: Patch<Boolean?> = when (val field = input.overLimit) {
            Patch.Absent -> Patch.Absent
            Patch.Malformed -> throw InvalidBatteryException("overLimit")
            is Patch.Value -> when (val value = field.value) {
                null -> Patch.Value(null)
                is Boolean -> Patch.Value(value)
                else -> throw InvalidBatteryException("overLimit")
            }
        }
        if (changes.isNotEmpty() || overLimit !is Patch.Absent) apply(userId, day, changes, overLimit, now)
        BatteryDay.of(day, batteries.find(userId, day), editable = true)
    }

    private fun apply(userId: UserId, day: LocalDate, changes: List<Pair<BatteryItem, Int?>>, overLimit: Patch<Boolean?>, now: Instant) {
        val stored = batteries.find(userId, day)
        val merged = (stored?.answers.orEmpty()).toMutableMap()
        for ((item, answer) in changes) if (answer == null) merged.remove(item) else merged[item] = answer
        val over = if (overLimit is Patch.Value) overLimit.value else stored?.overLimit
        if (merged.isEmpty() && over == null) {
            batteries.deleteDay(userId, day)
            return
        }
        batteries.upsertDay(userId, day, over, now)
        for ((item, answer) in changes) if (answer == null) batteries.deleteAnswer(userId, day, item) else batteries.upsertAnswer(userId, day, item, answer, now)
    }

    /** `date` must be a calendar date of today or yesterday (the person's zone). */
    private fun editableDate(text: String, today: LocalDate): LocalDate {
        val day = runCatching { LocalDate.parse(text) }.getOrNull() ?: throw InvalidBatteryException("date")
        if (day != today && day != today.minusDays(1)) throw InvalidBatteryException("date")
        return day
    }

    /** A JSON whole number from 0 to 4, else null. */
    private fun wholeAnswer(value: Any?): Int? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }?.takeIf { it in BatteryRules.ANSWER_MIN.toLong()..BatteryRules.ANSWER_MAX.toLong() }?.toInt()
}
