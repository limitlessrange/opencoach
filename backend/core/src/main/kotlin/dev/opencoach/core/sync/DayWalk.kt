package dev.opencoach.core.sync

import dev.opencoach.core.model.DateRange
import dev.opencoach.core.sync.port.GarminSourceException
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * ADR 0048 R41: one run of a [SyncStream.Kind.PER_DAY] stream, where a day Garmin refuses does not hold up the days behind it.
 *
 * A refused day is stepped over and remembered in [SyncState.refusedDays] only when Garmin answers for another day of the stream in the
 * same run: then the fault lies with that day. When no day answers, nothing is counted and nothing is stepped over. [save] is called after
 * every day that changes the state, so an interrupted run resumes where it stopped. Unauthorized, RateLimited and interruption propagate,
 * and so does everything that is not Garmin's answer (a database that is gone).
 */
internal class DayWalk(
    private val syncer: StreamSyncer,
    private val settings: SyncSettings,
    private val clock: Clock,
    private val today: LocalDate,
    private val save: (SyncState) -> Unit,
) {
    /**
     * [finished]: every planned day was asked. [refusal]: what the stream fails with, null when nothing was refused or only days that were
     * given up on. [answered] is false when Garmin refused every day asked.
     */
    class Outcome(val state: SyncState, val stored: Int, val finished: Boolean, val answered: Boolean, val refusal: GarminSourceException?)

    private class Refusal(val date: LocalDate, val error: GarminSourceException)

    private val asked = mutableSetOf<LocalDate>()
    private var stored = 0
    private var answered = false
    private var refusal: GarminSourceException? = null

    /** [floor]: a refused day before it lies outside the history that is kept and is forgotten. */
    fun run(start: SyncState, chunks: List<DateRange>, floor: LocalDate): Outcome {
        var state = start.copy(refusedDays = start.refusedDays.filterNot { it.date.isBefore(floor) })
        val waiting = mutableListOf<Refusal>() // refused before any day answered: not judged yet
        var newlyRefused = 0
        var finished = true
        for (chunk in chunks) {
            val date = chunk.start
            val error = ask(date)
            if (error == null) {
                state = judge(state, waiting).covering(chunk, clock.instant()).also(save)
                continue
            }
            // Only days that were not known yet count: the re-read ones must not use up the room to get past a long row.
            if (state.attemptsOf(date) == 0) newlyRefused++
            waiting += Refusal(date, error)
            if (answered) state = judge(state, waiting).also(save)
            if (newlyRefused >= settings.maxNewlyRefusedDaysPerRun) {
                finished = false
                break
            }
        }
        if (waiting.isNotEmpty()) {
            if (finished || !answersElsewhere(chunks)) return Outcome(state, stored, finished = false, answered = false, refusal = waiting.first().error)
            state = judge(state.answeredElsewhere(clock.instant()), waiting).also(save)
        }
        if (answered) state = retry(state)
        return Outcome(state, stored, finished, answered = true, refusal ?: stillOpen(state))
    }

    /**
     * The walk stopped at a row of refused days and none answered: is it an outage, or a long row? Asks today and the far end of the plan, at
     * most two days more. An answer is stored but NOT covered: the days between were not asked, and the walk comes there by itself.
     */
    private fun answersElsewhere(chunks: List<DateRange>): Boolean {
        val planned = chunks.map { it.start }
        return listOf(today, planned.last()).distinct().filter { it in planned && it !in asked }.any { ask(it) == null }
    }

    /** Garmin answers for this stream, so the days that [waiting] holds were refused for themselves: they are stepped over and remembered. */
    private fun judge(start: SyncState, waiting: MutableList<Refusal>): SyncState =
        waiting.fold(start) { state, refused -> remember(state, refused, planned = true) }.also { waiting.clear() }

    /** The remembered days this run did not ask yet and that are due again: those not given up on first, then the longest waiting. */
    private fun retry(start: SyncState): SyncState {
        val due = start.refusedDays.filter { it.date !in asked && isDue(it) }
            .sortedWith(compareBy({ gaveUp(it.attempts) }, { it.lastAttemptAt }))
            .take(settings.failedRetry.maxPerRun)
        return due.fold(start) { state, day ->
            val error = ask(day.date)
            val next = if (error == null) state.covering(DateRange.single(day.date), clock.instant()) else remember(state, Refusal(day.date, error), planned = false)
            next.also(save)
        }
    }

    private fun gaveUp(attempts: Int) = attempts >= settings.maxRefusedDayAttempts

    private fun isDue(day: RefusedDay): Boolean {
        if (!gaveUp(day.attempts)) return true
        val rule = settings.failedRetry
        val wait = if (day.attempts >= rule.slowFromAttempts) rule.slowAfter else rule.after
        return Duration.between(day.lastAttemptAt, clock.instant()) >= wait
    }

    /** More days wait for their first attempts than one run retries: the stream is not complete yet, and must say so. */
    private fun stillOpen(state: SyncState): GarminSourceException? {
        val open = state.refusedDays.count { !gaveUp(it.attempts) }
        return if (open == 0) null else GarminSourceException.Unavailable("$open refused days are still to be asked again")
    }

    /** Fetches and stores one day; returns why Garmin refused it, or null when it answered. */
    private fun ask(date: LocalDate): GarminSourceException? = try {
        asked += date
        stored += syncer.sync(DateRange.single(date))
        answered = true
        null
    } catch (e: GarminSourceException) {
        if (e.abortsRun()) throw e
        e
    }

    /** A day given up on that a run re-reads anyway ([planned]) costs no attempt, or a dozen runs a day would make it a weekly one at once. */
    private fun remember(state: SyncState, refused: Refusal, planned: Boolean): SyncState {
        val before = state.attemptsOf(refused.date)
        val attempts = if (planned && gaveUp(before)) before else before + 1
        if (!gaveUp(before)) refusal = refusal ?: refused.error
        // How many days back, not the date, which a 403 or 404 has in its message (issue #307: is it one fixed day?).
        log.warn(
            "Garmin refused {} of {} days back, attempt {}: {} {}",
            state.stream, ChronoUnit.DAYS.between(refused.date, today), attempts, refused.error::class.simpleName,
            refused.error.message?.replace("${refused.date}", "<day>"),
        )
        return state.refusing(refused.date, attempts, clock.instant())
    }

    private companion object {
        val log = LoggerFactory.getLogger(DayWalk::class.java)
    }
}
