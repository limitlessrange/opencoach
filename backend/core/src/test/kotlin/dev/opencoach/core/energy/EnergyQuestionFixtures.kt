package dev.opencoach.core.energy

import dev.opencoach.core.journal.port.StoredBbEvent
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** Builders for the tests of ADR 0034 section 20 (the rules of a question). Times are written "HH:mm" in the sync zone of the date. */
internal object QF {
    val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    val today: LocalDate = LocalDate.parse("2026-12-27")
    val yesterday: LocalDate = today.minusDays(1)

    fun at(date: LocalDate, hhmm: String): Instant = date.atTime(LocalTime.parse(hhmm)).atZone(zone).toInstant()

    /** A point on every quarter between the key points, the level straight between two of them (rounded); nothing outside the first and the last key. */
    fun curve(date: LocalDate, vararg keys: Pair<String, Int>): List<CurvePoint> {
        val out = mutableListOf<CurvePoint>()
        for ((a, b) in keys.toList().zipWithNext()) {
            val from = LocalTime.parse(a.first)
            val to = LocalTime.parse(b.first)
            val quarters = (to.toSecondOfDay() - from.toSecondOfDay()) / (15 * 60)
            for (k in 0 until quarters) {
                val level = a.second + Math.round((b.second - a.second).toDouble() * k / quarters).toInt()
                out += CurvePoint(at(date, from.plusMinutes(15L * k).toString()), level)
            }
        }
        keys.lastOrNull()?.let { out += CurvePoint(at(date, it.first), it.second) }
        return out
    }

    /** A flat line of [level] from 08:00 to [until]. */
    fun flat(date: LocalDate, until: String, level: Int = 60): List<CurvePoint> = curve(date, "08:00" to level, until to level)

    fun event(date: LocalDate, type: String, from: String, minutes: Int, impact: Int?) =
        StoredBbEvent(date, type, at(date, from), minutes * 60L, impact)

    fun moment(date: LocalDate, hhmm: String, minutes: Int?, question: UUID? = null) =
        EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(date, hhmm), date, minutes, question)

    fun span(date: LocalDate, from: String, to: String) = QuestionSpan(at(date, from), at(date, to))

    fun stored(
        date: LocalDate = today,
        kind: QuestionKind = QuestionKind.NAP,
        from: String = "13:00",
        to: String = "13:40",
        status: QuestionStatus = QuestionStatus.OPEN,
        before: Int? = null,
        after: Int? = null,
    ) = StoredQuestion(UUID.randomUUID(), date, kind, at(date, from), at(date, to), before, after, status)

    /** Today, now = [now], everything allowed, a known night before and after, a flat Garmin line up to [lineUntil], nothing else. */
    @Suppress("LongParameterList")
    fun input(
        now: String = "17:00",
        date: LocalDate = QF.today,
        today: LocalDate = QF.today,
        askForNew: Boolean = true,
        switchOn: Boolean = true,
        consentCurrent: Boolean = true,
        connected: Boolean = true,
        medication: Boolean? = null,
        report: List<CurvePoint>? = null,
        own: List<CurvePoint> = emptyList(),
        events: List<StoredBbEvent> = emptyList(),
        workouts: List<QuestionSpan> = emptyList(),
        sleepEnd: Instant? = at(date, "07:00"),
        nextSleep: SleepNight? = SleepNight(at(date.plusDays(1), "07:00"), 7 * 3600L, 1800L),
        moments: List<EnergyMoment> = emptyList(),
        actedDiary: List<QuestionSpan> = emptyList(),
        stored: List<StoredQuestion> = emptyList(),
    ) = QuestionInput(
        now = at(today, now), today = today, zone = zone, date = date, askForNew = askForNew, switchOn = switchOn, consentCurrent = consentCurrent,
        connected = connected, medication = medication, reportPoints = report ?: flat(date, "16:30"), ownPoints = own, events = events,
        workouts = workouts, sleepEnd = sleepEnd, nextSleep = nextSleep, moments = moments, actedDiary = actedDiary, stored = stored,
    )

    fun StoredQuestion.asNew() = NewQuestion(date, kind, start, end, before, after)
}
