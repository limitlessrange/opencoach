package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.journal.MomentDetector
import dev.opencoach.core.journal.SameMoment
import dev.opencoach.core.journal.port.StoredBbEvent
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

/** ADR 0034 section 20.1: what a question is about. `DOWN` and `UP` are Garmin's report points, the other three Garmin's own moments. */
enum class QuestionKind { DOWN, UP, NAP, REST, STRESS }

/** ADR 0034 section 20.5: `OPEN` is handed out, `ANSWERED` has an activity that names it, `NOTHING` is the person's "niets bijzonders". */
enum class QuestionStatus { OPEN, ANSWERED, NOTHING }

/** Every constant of ADR 0034 sections 20.1 to 20.3 in one place; tuned only through a ruling in the ADR. */
object EnergyQuestionRules {
    // 20.1 detection
    const val QUARTER_MINUTES = 15

    /** `level(q + SPAN_QUARTERS) - level(q)`: one hour. */
    const val SPAN_QUARTERS = 4
    const val DOWN_CHANGE = -8
    const val UP_CHANGE = 4

    /** A moment gives nothing until a report point lies this long after its end. */
    const val OVER_MINUTES = 30L
    const val ROUND_MINUTES = 5L
    const val MIN_MINUTES = 15L
    const val MAX_MINUTES = 600L

    // 20.2 when it may be asked
    val OPENS: LocalTime = LocalTime.of(8, 0)
    val CLOSES: LocalTime = LocalTime.of(22, 0)

    /** The end of a moment of yesterday when the sleep of the day after is not known. */
    val CLOSES_WITHOUT_NEXT_SLEEP: LocalTime = LocalTime.of(20, 0)
    const val UNLENGTHED_MOMENT_MINUTES = 60L
    const val WORKOUT_MARGIN_MOVE_MINUTES = 15L

    /** A new question needs a point at most this old (`NowReading.stale`, one rule). */
    const val FRESH_POINT_MINUTES = EnergyDayRules.STALE_AFTER_MINUTES

    // 20.3 which, and how many
    const val MAX_PER_DATE = 2
    const val SAME_MOMENT_APART_MINUTES = 30L
}

/** A closed span of time (workout, diary moment). Health data: [toString] says nothing of it. */
data class QuestionSpan(val start: Instant, val end: Instant) {
    override fun toString(): String = "QuestionSpan(redacted)"
}

/** The sleep of one date as stored: [end] is `sleep_end`. A moment of the night ends where it began: `end - sleeping - awake`. Null anywhere = not known. */
data class SleepNight(val end: Instant?, val sleepingSeconds: Long?, val awakeSeconds: Long?) {
    /** `sleep_end` minus sleeping and awake time; null when any of the three is not reported (unknown sleep is not "no sleep"). */
    fun start(): Instant? {
        val e = end ?: return null
        val sleeping = sleepingSeconds ?: return null
        val awake = awakeSeconds ?: return null
        return e.minusSeconds(sleeping + awake)
    }

    override fun toString(): String = "SleepNight(redacted)"
}

/** One stored question as the rules see it (a row of `energy_question`; the persistence-only columns are the adapter's). */
data class StoredQuestion(
    val id: UUID,
    val date: LocalDate,
    val kind: QuestionKind,
    val start: Instant,
    val end: Instant,
    val before: Int?,
    val after: Int?,
    val status: QuestionStatus,
) {
    override fun toString(): String = "StoredQuestion(redacted)"
}

/** A stored question with [nothingAt], when somebody put it aside (section 20.5): what an answer and an undo decide on. */
data class AnsweredQuestion(val question: StoredQuestion, val nothingAt: Instant?) {
    override fun toString(): String = "AnsweredQuestion(redacted)"
}

/** A question to store: found now, the server gives it its random id. [before] and [after] only and always for `DOWN` and `UP`. */
data class NewQuestion(
    val date: LocalDate,
    val kind: QuestionKind,
    val start: Instant,
    val end: Instant,
    val before: Int?,
    val after: Int?,
) {
    override fun toString(): String = "NewQuestion(redacted)"
}

/**
 * Everything [EnergyQuestions.open] reads, for ONE local [date]; nothing in it is fetched by the function. Times come in as instants, dates are in [zone].
 *
 * - [reportPoints] and [ownPoints]: the Body Battery points of [date] (the function builds the day's line from them, ADR 0034 section 3.6);
 * - [events]: `body_battery_event` rows of [date]; [workouts]: the person's workouts, of any date;
 * - [sleepEnd]: `sleep_end` of the sleep of [date]; [nextSleep]: the sleep of the date after it;
 * - [moments]: the person's logged moments around [date]; [actedDiary]: the own times of diary moments the person labelled or put aside;
 * - [stored]: every stored question of [date], whatever became of it.
 *
 * Health data: [toString] says nothing of it.
 */
data class QuestionInput(
    val now: Instant,
    val today: LocalDate,
    val zone: ZoneId,
    val date: LocalDate,
    /** `questions=new` (ADR 0034 section 20.4): only then are new questions looked for. */
    val askForNew: Boolean,
    val switchOn: Boolean,
    val consentCurrent: Boolean,
    val connected: Boolean,
    val medication: Boolean?,
    val reportPoints: List<CurvePoint>,
    val ownPoints: List<CurvePoint>,
    val events: List<StoredBbEvent>,
    val workouts: List<QuestionSpan>,
    val sleepEnd: Instant?,
    val nextSleep: SleepNight?,
    val moments: List<EnergyMoment>,
    val actedDiary: List<QuestionSpan>,
    val stored: List<StoredQuestion>,
) {
    override fun toString(): String = "QuestionInput(redacted)"
}

/**
 * [handedOut]: the stored questions of the date that are open and still allowed, by start. [fresh]: the new ones to store (empty unless the caller asked for
 * new ones). Once stored, the answer is both lists together, by start; never more than [EnergyQuestionRules.MAX_PER_DATE] for a date.
 */
data class QuestionResult(val handedOut: List<StoredQuestion>, val fresh: List<NewQuestion>) {
    override fun toString(): String = "QuestionResult(redacted)"
}

/** ADR 0034 section 20 (pure): which questions about a moment that stands out may be asked now, and which new ones to store. */
object EnergyQuestions {
    fun open(input: QuestionInput): QuestionResult {
        val rules = Rules(input)
        val handedOut = input.stored
            .filter { it.date == input.date && it.status == QuestionStatus.OPEN && rules.allowed(it.kind, it.start, it.end) }
            .sortedBy { it.start }
        val fresh = if (input.askForNew) rules.fresh() else emptyList()
        return QuestionResult(handedOut, fresh)
    }
}

/** A found moment before the rules of section 20.2 and 20.3 judge it. [runBegin] is where the run it comes from began; [size] orders it inside its group. */
private class Found(
    val kind: QuestionKind,
    val start: Instant,
    val end: Instant,
    val before: Int?,
    val after: Int?,
    val runBegin: Instant,
    val group: Int,
    val size: Double,
)

private class Rules(private val i: QuestionInput) {
    private val zone = i.zone
    private val date = i.date
    private val cut: Instant = if (date == i.today) i.now else date.plusDays(1).atStartOfDay(zone).toInstant()
    private val dayReport = i.reportPoints.filter { LocalDate.ofInstant(it.at, zone) == date }
    private val line = EnergyCurve.build(dayReport, i.ownPoints.filter { LocalDate.ofInstant(it.at, zone) == date }, cut, zone)

    /** Garmin's own report points of the date, cleaned as the line is (levels 0..100, nothing after the cut, one per instant). */
    private val garmin: List<CurvePoint> = EnergyCurve.build(dayReport, emptyList(), cut, zone).line

    private val opens: Instant = at(date, EnergyQuestionRules.OPENS)
    private val closes: Instant = at(date, EnergyQuestionRules.CLOSES)

    /** 20.2: no start before this: 08:00, and the end of the sleep of the date (12:00 when not known, as `Mornings.wake`). */
    private val lowerBound: Instant = maxOf(opens, Mornings.wake(date, i.sleepEnd, zone))

    /** 20.2: no end after this: the start of the next sleep; not known and the date is yesterday = 20:00; and never after 22:00. */
    private val upperBound: Instant = run {
        val next = i.nextSleep?.start()
        val bound = when {
            next != null -> next
            date == i.today.minusDays(1) -> at(date, EnergyQuestionRules.CLOSES_WITHOUT_NEXT_SLEEP)
            else -> null
        }
        if (bound == null) closes else minOf(closes, bound)
    }

    private fun at(day: LocalDate, time: LocalTime): Instant = day.atTime(time).atZone(zone).toInstant()

    private fun quarterStart(quarter: Int): Instant =
        date.atStartOfDay().plusMinutes(quarter.toLong() * EnergyQuestionRules.QUARTER_MINUTES).atZone(zone).toInstant()

    private fun quarterOf(instant: Instant): Int {
        val local = instant.atZone(zone).toLocalTime()
        return (local.hour * MINUTES_PER_HOUR + local.minute) / EnergyQuestionRules.QUARTER_MINUTES
    }

    private fun minutes(value: Long): Duration = Duration.ofMinutes(value)

    /** Section 20.2, one predicate for a new and for a stored question, on the (rounded) times as stored. */
    fun allowed(kind: QuestionKind, start: Instant, end: Instant): Boolean {
        val dateOk = date == i.today || date == i.today.minusDays(1)
        val moveKind = kind == QuestionKind.DOWN || kind == QuestionKind.UP
        return dateOk && i.switchOn && i.consentCurrent && i.connected &&
            (moveKind || i.medication != true) &&
            !start.isBefore(lowerBound) && !end.isAfter(upperBound) &&
            i.moments.none { sharesAnInstant(it.at, it.at.plus(minutes(it.minutes?.toLong() ?: EnergyQuestionRules.UNLENGTHED_MOMENT_MINUTES)), start, end) } &&
            i.workouts.none { sharesAnInstant(it.start, it.end.plus(minutes(workoutMargin(kind))), start, end) } &&
            i.actedDiary.none { SameMoment.of(it.start, it.end, start, end) }
    }

    private fun workoutMargin(kind: QuestionKind): Long = when (kind) {
        QuestionKind.DOWN, QuestionKind.UP -> EnergyQuestionRules.WORKOUT_MARGIN_MOVE_MINUTES
        QuestionKind.NAP, QuestionKind.REST, QuestionKind.STRESS -> 0L
    }

    private fun sharesAnInstant(aStart: Instant, aEnd: Instant, bStart: Instant, bEnd: Instant): Boolean = !aStart.isAfter(bEnd) && !bStart.isAfter(aEnd)

    // ---------------------------------------------------------------------------------------------------------------------------- new ones

    fun fresh(): List<NewQuestion> {
        val taken = i.stored.filter { it.date == date }.map { it.start to it.end }.toMutableList()
        var places = EnergyQuestionRules.MAX_PER_DATE - taken.size
        if (places <= 0 || !pointIsFresh()) return emptyList()
        val chosen = mutableListOf<NewQuestion>()
        // A blocked moment never takes a place: the rules of 20.2 are applied before the order of 20.3.
        val candidates = found().filter { it.runBegin >= lowerBound && allowed(it.kind, it.start, it.end) }
            .sortedWith(compareBy<Found>({ it.group }, { -it.size }, { it.start }))
        for (c in candidates) {
            if (places <= 0) break
            if (taken.any { (s, e) -> apartLessThanLimit(c.start, c.end, s, e) }) continue
            taken += c.start to c.end
            chosen += NewQuestion(date, c.kind, c.start, c.end, c.before, c.after)
            places--
        }
        return chosen.sortedBy { it.start }
    }

    /** 20.2 last sentence: a new one for today needs a point at most 60 minutes old. */
    private fun pointIsFresh(): Boolean {
        if (date != i.today) return true
        val now = line.now ?: return false
        val age = maxOf(Duration.ZERO, Duration.between(now.at, i.now))
        return age <= minutes(EnergyQuestionRules.FRESH_POINT_MINUTES)
    }

    /** 20.3: less than 30 minutes between them (a negative gap = they overlap) is the same moment. */
    private fun apartLessThanLimit(aStart: Instant, aEnd: Instant, bStart: Instant, bEnd: Instant): Boolean {
        val gap = maxOf(Duration.between(aEnd, bStart), Duration.between(bEnd, aStart))
        return gap < minutes(EnergyQuestionRules.SAME_MOMENT_APART_MINUTES)
    }

    private fun found(): List<Found> = (moves() + watch()).mapNotNull { it.rounded() }

    /** Rounded to 5 minutes, at least 15 and at most 600 minutes long (20.1 last point). */
    private fun Found.rounded(): Found? {
        val s = round(start)
        val e = round(end)
        val length = Duration.between(s, e)
        if (length < minutes(EnergyQuestionRules.MIN_MINUTES) || length > minutes(EnergyQuestionRules.MAX_MINUTES)) return null
        return Found(kind, s, e, before, after, runBegin, group, size)
    }

    private fun round(instant: Instant): Instant {
        val step = EnergyQuestionRules.ROUND_MINUTES * SECONDS_PER_MINUTE
        return Instant.ofEpochSecond(Math.floorDiv(instant.epochSecond + step / 2, step) * step)
    }

    private fun isOver(runEnd: Instant): Boolean =
        date != i.today || garmin.any { !it.at.isBefore(runEnd.plus(minutes(EnergyQuestionRules.OVER_MINUTES))) }

    // ---------------------------------------------------------------------------------------------------------------------------- DOWN, UP

    private fun moves(): List<Found> {
        if (line.source != CurveSource.GARMIN) return emptyList() // an own sample carries the time we saw it, a late sync would look like a drop (20.1)
        val levels = HashMap<Int, CurvePoint>()
        for (p in garmin) levels[quarterOf(p.at)] = p // in time order: the last report point of the quarter wins
        return runsOf(levels, down = true) + runsOf(levels, down = false)
    }

    private fun runsOf(levels: Map<Int, CurvePoint>, down: Boolean): List<Found> {
        val span = EnergyQuestionRules.SPAN_QUARTERS
        val hits = levels.keys.sorted().filter { q ->
            val a = levels[q]
            val b = levels[q + span]
            a != null && b != null && if (down) b.level - a.level <= EnergyQuestionRules.DOWN_CHANGE else b.level - a.level >= EnergyQuestionRules.UP_CHANGE
        }
        val runs = mutableListOf<MutableList<Int>>()
        for (q in hits) {
            val last = runs.lastOrNull()
            if (last != null && q <= last.last() + span) last += q else runs += mutableListOf(q) // the spans [q, q + 4] share a quarter
        }
        return runs.mapNotNull { run -> moveOf(run, levels, down) }
    }

    private fun moveOf(run: List<Int>, levels: Map<Int, CurvePoint>, down: Boolean): Found? {
        val first = run.first()
        val last = run.last() + EnergyQuestionRules.SPAN_QUARTERS
        val quarters = (first..last).filter { it in levels }
        fun level(q: Int): Int = levels.getValue(q).level
        // down: the first quarter with the lowest level, and before it the last quarter with the highest; up: mirrored
        val extreme = quarters.reduce { best, q -> if (if (down) level(q) < level(best) else level(q) > level(best)) q else best }
        val before = quarters.filter { it < extreme }
        val origin = before.reduceOrNull { best, q -> if (if (down) level(q) >= level(best) else level(q) <= level(best)) q else best } ?: return null
        val from = levels.getValue(origin)
        val to = levels.getValue(extreme)
        if (!isOver(quarterStart(last + 1))) return null
        return Found(
            if (down) QuestionKind.DOWN else QuestionKind.UP, from.at, to.at, from.level, to.level,
            runBegin = quarterStart(first), group = 0, size = abs(from.level - to.level).toDouble(),
        )
    }

    // ---------------------------------------------------------------------------------------------------------------------------- NAP, REST, STRESS

    private fun watch(): List<Found> = i.events.filter { LocalDate.ofInstant(it.start, zone) == date }.mapNotNull { e ->
        val c = MomentDetector.classify(e) ?: return@mapNotNull null
        val kind = when (c.eventType) {
            "NAP" -> QuestionKind.NAP
            "RECOVERY" -> QuestionKind.REST
            "STRESS" -> QuestionKind.STRESS
            else -> return@mapNotNull null
        }
        if (!isOver(c.end)) return@mapNotNull null
        Found(kind, c.start, c.end, null, null, runBegin = c.start, group = 1, size = abs(c.impact).toDouble())
    }

    private companion object {
        const val MINUTES_PER_HOUR = 60
        const val SECONDS_PER_MINUTE = 60L
    }
}
