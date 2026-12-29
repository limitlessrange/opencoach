package dev.opencoach.core.notify

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * ADR 0035 section 11.10 SC1 (T7): seeded random worlds (the answer not asked / yes / no, Energie on or off, a pause, the master switch, quiet hours incl.
 * equal and across midnight, the cap, other pushes in the ledger, a day row that appears at a random moment of the day, DST days) run through
 * [NotificationPlanner] on a 5-minute tick for three days; every push is "accepted" into the ledger. The oracle below states section 11.5 in whole-day
 * minutes and never calls the planner, [PushCandidates] or [DayCheckTime]:
 *
 * a T7 is planned only with a yes, Energie on, no day row of today at that moment, now inside [remindAt, remindAt + 120 min) of its local date, outside the
 * quiet hours, with the global gates open, and never twice on one local date. Liveness: when all of that holds and nothing else is due, it goes out.
 * Non-vacuity: a not-asked tick, a filled-in tick, an out-of-window tick, a quiet-hours tick and a twice-blocked tick each occur.
 */
class DayCheckPlannerPropertyTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)
    private val tick = Duration.ofMinutes(5)

    private class World(
        val settings: NotificationSettings,
        val scopeOn: Boolean,
        val firstSubscriptionAt: Instant?,
        val filledAt: Map<LocalDate, Instant>,
        val prior: List<SentPush>,
        val start: Instant,
    )

    private fun Random.time(): java.time.LocalTime = java.time.LocalTime.of(nextInt(24), nextInt(4) * 15)

    private fun world(seed: Int): World {
        val r = Random(seed)
        val startDay = when (seed % 8) {
            0 -> LocalDate.of(2026, 3, 28)
            1 -> LocalDate.of(2026, 10, 24)
            else -> LocalDate.of(2026, 1, 1).plusDays(r.nextLong(365))
        }
        val start = startDay.atStartOfDay(zone).toInstant()
        val quietFrom = if (r.nextInt(3) == 0) java.time.LocalTime.of(21, 30) else r.time()
        val quietTo = when (r.nextInt(8)) {
            0 -> quietFrom
            1 -> java.time.LocalTime.of(7, 0)
            else -> r.time()
        }
        val answer = when (r.nextInt(5)) {
            0 -> null
            1 -> false
            else -> true
        }
        val settings = NotificationSettings(
            enabled = r.nextInt(12) != 0,
            types = PushTypes(workout = true, weighIn = false, bodyCheck = true, garmin = true, week = false, energyLow = true, dayCheck = answer),
            weighCadence = WeighCadence.OFF,
            quietFrom = quietFrom,
            quietTo = quietTo,
            dailyCap = r.nextInt(1, 4),
            details = r.nextBoolean(),
            pausedUntil = if (r.nextInt(10) == 0) start.plus(Duration.ofHours(r.nextLong(72))) else null,
            language = if (r.nextBoolean()) "nl" else "en",
        ).validated()
        // a day row appears at a random moment of half of the days (an answer or only the over-limit answer: the planner only sees "a row")
        val filledAt = (0 until DAYS + 1).mapNotNull { d ->
            val day = startDay.plusDays(d.toLong())
            if (r.nextInt(100) < 35) day to day.atStartOfDay(zone).plusMinutes(r.nextLong(0, 24 * 60)).toInstant() else null
        }.toMap()
        val prior = (0 until r.nextInt(4)).map {
            val at = start.plus(Duration.ofMinutes(r.nextLong(0, 24 * 60)))
            SentPush(PushType.WORKOUT, "prior-$it", at, at.atZone(zone).toLocalDate())
        }
        val firstSubscription = if (r.nextInt(20) == 0) null else start.minus(Duration.ofHours(r.nextLong(1, 72)))
        return World(settings, scopeOn = r.nextInt(6) != 0, firstSubscription, filledAt, prior, start)
    }

    private fun today(t: Instant): LocalDate = t.atZone(zone).toLocalDate()

    private fun filled(w: World, t: Instant): Boolean = w.filledAt[today(t)]?.let { !t.isBefore(it) } ?: false

    private fun snapshot(w: World, t: Instant) = NotificationSnapshot(firstSubscriptionAt = w.firstSubscriptionAt, dayCheck = DayCheckInput(filled(w, t)))

    // ------------------------------------------------------------------------------------------------ the oracle (never calls the planner)

    private fun minutes(t: java.time.LocalTime) = t.hour * 60 + t.minute
    private fun localMinutes(t: Instant) = minutes(t.atZone(zone).toLocalTime())

    private fun quiet(s: NotificationSettings, t: Instant): Boolean = inQuiet(minutes(s.quietFrom), minutes(s.quietTo), localMinutes(t))

    private fun inQuiet(from: Int, to: Int, m: Int): Boolean = when {
        from == to -> false
        from < to -> m in from until to
        else -> m >= from || m < to
    }

    /** Section 11.5: 20:00, or one hour before quiet hours that cover 21:00, not before 17:00. */
    private fun remindAtMinutes(s: NotificationSettings): Int {
        val from = minutes(s.quietFrom)
        val to = minutes(s.quietTo)
        if (!inQuiet(from, to, 21 * 60)) return 20 * 60
        return minOf(20 * 60, from - 60).coerceAtLeast(17 * 60)
    }

    private fun pushesOn(ledger: List<SentPush>, date: LocalDate) = ledger.filter { it.localDate == date }.map { it.sentAt }.distinct().size

    private fun gatesOpen(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val s = w.settings
        val last = ledger.maxOfOrNull { it.sentAt }
        return s.enabled && (s.pausedUntil == null || !t.isBefore(s.pausedUntil)) && w.firstSubscriptionAt != null && !quiet(s, t) &&
            pushesOn(ledger, today(t)) < s.dailyCap && (last == null || Duration.between(last, t) >= Duration.ofMinutes(60))
    }

    private fun inWindow(w: World, t: Instant): Boolean {
        val m = localMinutes(t)
        val at = remindAtMinutes(w.settings)
        return m >= at && m < at + 120
    }

    private fun t7Allowed(w: World) = w.settings.types.dayCheck == true && w.scopeOn

    // ------------------------------------------------------------------------------------------------ the property

    @Test
    fun `SC1 - over 300 seeded worlds a T7 goes only with a yes, no day row, inside its two hours, outside quiet hours, once a date, and goes whenever all hold`() {
        var sent = 0
        var liveness = 0
        var notAskedTicks = 0
        var filledTicks = 0
        var outOfWindowTicks = 0
        var quietTicks = 0
        var twiceBlocked = 0
        var scopeBlocked = 0
        var dstWorldsWithT7 = 0
        val problems = mutableListOf<String>()
        for (seed in 0 until SEEDS) {
            val w = world(seed)
            val scope = NotificationScope(week = true, weight = true, garmin = true, energy = w.scopeOn)
            val ledger = w.prior.toMutableList()
            var t = w.start
            val end = w.start.plus(Duration.ofDays(DAYS.toLong()))
            var worldSent = 0
            while (t.isBefore(end)) {
                val push = planner.plan(w.settings, ledger, snapshot(w, t), t, scope)
                val open = gatesOpen(w, ledger, t)
                val date = today(t)
                val first = ledger.none { it.type == PushType.DAY_CHECK && it.localDate == date }
                val all = open && t7Allowed(w) && !filled(w, t) && inWindow(w, t) && first
                if (push != null) {
                    if (push.type != PushType.DAY_CHECK) problems += "seed $seed at $t: ${push.type} planned"
                    if (w.settings.types.dayCheck != true) problems += "seed $seed at $t: T7 without a yes (${w.settings.types.dayCheck})"
                    if (!w.scopeOn) problems += "seed $seed at $t: T7 with Energie off"
                    if (filled(w, t)) problems += "seed $seed at $t: T7 on a day with a day row"
                    if (!inWindow(w, t)) problems += "seed $seed at $t: T7 outside its two hours (remind at ${remindAtMinutes(w.settings)})"
                    if (!open) problems += "seed $seed at $t: T7 with a global gate closed"
                    if (quiet(w.settings, t)) problems += "seed $seed at $t: T7 in quiet hours"
                    if (!first) problems += "seed $seed at $t: a second T7 on $date"
                    if (push.subjects != listOf("day:$date")) problems += "seed $seed at $t: subject ${push.subjects}"
                    if (push.payload.url != "/energie?check=1" || push.payload.type != "dayCheck" || push.payload.tag != "dayCheck") problems += "seed $seed at $t: payload"
                    ledger += push.subjects.map { SentPush(push.type, it, t, date) }
                    sent++
                    worldSent++
                }
                // Liveness: all of it true and nothing else due in these worlds: the push goes out.
                if (all) {
                    liveness++
                    if (push == null) problems += "seed $seed at $t: a due T7 was withheld"
                }
                // Non-vacuity: each reason alone held a T7 back.
                if (w.settings.types.dayCheck == null && open && w.scopeOn && !filled(w, t) && inWindow(w, t) && first) notAskedTicks++
                if (t7Allowed(w) && open && filled(w, t) && inWindow(w, t) && first) filledTicks++
                if (t7Allowed(w) && open && !filled(w, t) && !inWindow(w, t) && first) outOfWindowTicks++
                if (t7Allowed(w) && quiet(w.settings, t) && w.settings.enabled && !filled(w, t) && inWindow(w, t) && first) quietTicks++
                if (t7Allowed(w) && open && !filled(w, t) && inWindow(w, t) && !first) twiceBlocked++
                if (w.settings.types.dayCheck == true && !w.scopeOn && open && !filled(w, t) && inWindow(w, t) && first) scopeBlocked++
                t = t.plus(tick)
            }
            ledger.filter { it.type == PushType.DAY_CHECK }.groupBy { it.localDate }.forEach { (date, rows) ->
                if (rows.size > 1) problems += "seed $seed: ${rows.size} T7 rows on $date"
            }
            if (seed % 8 < 2 && worldSent > 0) dstWorldsWithT7++
        }
        assertThat(problems).describedAs(problems.take(20).joinToString("\n")).isEmpty()
        assertThat(sent).describedAs("T7 pushes were planned").isGreaterThan(100)
        assertThat(liveness).describedAs("the liveness clause was exercised").isGreaterThan(100)
        assertThat(notAskedTicks).describedAs("not-asked ticks").isGreaterThan(0)
        assertThat(filledTicks).describedAs("filled-in ticks").isGreaterThan(0)
        assertThat(outOfWindowTicks).describedAs("out-of-window ticks").isGreaterThan(0)
        assertThat(quietTicks).describedAs("quiet-hours ticks").isGreaterThan(0)
        assertThat(twiceBlocked).describedAs("twice-blocked ticks").isGreaterThan(0)
        assertThat(scopeBlocked).describedAs("scope-blocked ticks").isGreaterThan(0)
        assertThat(dstWorldsWithT7).describedAs("worlds over a DST change that sent a T7").isGreaterThan(5)
    }

    private companion object {
        const val SEEDS = 300
        const val DAYS = 3
    }
}
