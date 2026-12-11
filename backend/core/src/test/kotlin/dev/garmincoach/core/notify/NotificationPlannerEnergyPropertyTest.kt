package dev.garmincoach.core.notify

import dev.garmincoach.core.energy.CurvePoint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * ADR 0034 section 8 EB1 (T6): seeded random worlds (a Body Battery line per day with points that reach the snapshot late, thresholds 5-60,
 * quiet hours incl. equal and across midnight, DST days, a stored ledger, Energie off or the consent missing (the scope), the switch, pause,
 * cap) run through [NotificationPlanner] on a 5-minute tick for three days; every push is "accepted" into the ledger. The oracle below
 * states section 7.2 with whole-day minutes and never calls the planner or [PushCandidates]:
 *
 * a T6 is planned only when the newest visible point of today is at or below the threshold, at most 45 minutes old, not before the end of
 * today's quiet hours (ruling D12: the day starts at the quiet end once now is past it, else at midnight), with an earlier point of today
 * after that start above the threshold, no T6 yet today, the switch and the scope on, and
 * the global gates open; never two T6 on one local date. Liveness: with all of that true (and nothing else due) the push goes out.
 * Non-vacuity: stale-blocked, no-crossing-blocked, quiet-blocked, once-a-day-blocked and scope-blocked ticks each occur.
 */
class NotificationPlannerEnergyPropertyTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)
    private val tick = Duration.ofMinutes(5)

    private class Reading(val point: CurvePoint, val visibleFrom: Instant)

    private class World(
        val settings: NotificationSettings,
        val threshold: Int,
        val scopeOn: Boolean,
        val firstSubscriptionAt: Instant?,
        val readings: List<Reading>,
        val prior: List<SentPush>,
        val start: Instant,
    )

    private fun Random.time(): LocalTime = LocalTime.of(nextInt(24), nextInt(4) * 15)

    private fun world(seed: Int): World {
        val r = Random(seed)
        // Every 8th world covers a DST change (spring forward 2026-03-29, fall back 2026-10-25).
        val startDay = when (seed % 8) {
            0 -> LocalDate.of(2026, 3, 28)
            1 -> LocalDate.of(2026, 10, 24)
            else -> LocalDate.of(2026, 1, 1).plusDays(r.nextLong(365))
        }
        val start = startDay.atStartOfDay(zone).toInstant()
        val quietFrom = r.time()
        val settings = NotificationSettings(
            enabled = r.nextInt(12) != 0,
            types = PushTypes(workout = true, weighIn = false, bodyCheck = true, garmin = true, week = false, energyLow = r.nextInt(10) != 0),
            weighCadence = WeighCadence.OFF,
            quietFrom = quietFrom,
            quietTo = if (r.nextInt(8) == 0) quietFrom else r.time(),
            dailyCap = r.nextInt(1, 4),
            details = r.nextBoolean(),
            pausedUntil = if (r.nextInt(10) == 0) start.plus(Duration.ofHours(r.nextLong(72))) else null,
            language = if (r.nextBoolean()) "nl" else "en",
        ).validated()
        val threshold = 5 * r.nextInt(1, 13)
        // A line per day: a point every 15 minutes with a random walk, mostly high at wake and falling; some points reach the snapshot late.
        val readings = buildList {
            for (day in 0 until DAYS + 1) {
                var level = r.nextInt(30, 95)
                var at = startDay.plusDays(day.toLong()).atStartOfDay(zone).toInstant()
                val end = startDay.plusDays(day + 1L).atStartOfDay(zone).toInstant()
                // A sync gap on half of the days: the points of 1-3 hours reach the snapshot together, when the gap ends.
                val gapFrom = at.plus(Duration.ofMinutes(r.nextLong(8 * 60, 20 * 60)))
                val gapTo = gapFrom.plus(Duration.ofMinutes(r.nextLong(60, 180)))
                val hasGap = r.nextBoolean()
                while (at.isBefore(end)) {
                    level = (level + r.nextInt(-14, 9)).coerceIn(0, 100)
                    val delay = if (r.nextInt(6) == 0) Duration.ofMinutes(r.nextLong(50, 200)) else Duration.ofMinutes(r.nextLong(0, 20))
                    val inGap = hasGap && !at.isBefore(gapFrom) && at.isBefore(gapTo)
                    // The older points of the gap arrive when it ends, the newest hour of them later still: right after the gap the newest point shown is old.
                    val lagged = at.isBefore(gapTo.minus(Duration.ofMinutes(60)))
                    val visible = if (!inGap) at.plus(delay) else gapTo.plus(Duration.ofMinutes(if (lagged) r.nextLong(0, 10) else r.nextLong(30, 90)))
                    add(Reading(CurvePoint(at, level), visible))
                    at = at.plus(Duration.ofMinutes(15))
                }
            }
        }
        val firstSubscription = if (r.nextInt(20) == 0) null else start.minus(Duration.ofHours(r.nextLong(1, 72)))
        val prior = (0 until r.nextInt(4)).map {
            val at = start.plus(Duration.ofMinutes(r.nextLong(0, 6 * 60)))
            SentPush(PushType.WORKOUT, "prior-$it", at, at.atZone(zone).toLocalDate())
        }
        return World(settings, threshold, scopeOn = r.nextInt(5) != 0, firstSubscription, readings, prior, start)
    }

    // ------------------------------------------------------------------------------------------------ what the world shows at a moment

    private fun today(t: Instant): LocalDate = t.atZone(zone).toLocalDate()

    /** Today's points the snapshot has at [t]: visible by then, not in the future, on today's local date, oldest first. */
    private fun shown(w: World, t: Instant): List<CurvePoint> =
        w.readings.filter { !it.visibleFrom.isAfter(t) && !it.point.at.isAfter(t) && today(it.point.at) == today(t) }.map { it.point }.sortedBy { it.at }

    private fun snapshot(w: World, t: Instant) = NotificationSnapshot(firstSubscriptionAt = w.firstSubscriptionAt, energy = EnergyLowInput(w.threshold, shown(w, t)))

    // ------------------------------------------------------------------------------------------------ the oracle (never calls the planner)

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute
    private fun localMinutes(t: Instant) = minutes(t.atZone(zone).toLocalTime())

    private fun quiet(s: NotificationSettings, t: Instant): Boolean {
        val m = localMinutes(t)
        val from = minutes(s.quietFrom)
        val to = minutes(s.quietTo)
        if (from == to) return false
        return if (from < to) m in from until to else m >= from || m < to
    }

    /**
     * ADR 0034 section 7.2 with ruling D12: the day's start is the quiet end only once [now] is past it (by the wall clock); before that
     * (a daytime window not yet reached) and with no quiet hours it is midnight. A point counts when it is not before that start.
     */
    private fun afterQuietEnd(s: NotificationSettings, p: CurvePoint, now: Instant): Boolean {
        val bound = if (s.quietFrom != s.quietTo && localMinutes(now) >= minutes(s.quietTo)) minutes(s.quietTo) else 0
        return localMinutes(p.at) >= bound
    }

    private fun pushesOn(ledger: List<SentPush>, date: LocalDate) = ledger.filter { it.localDate == date }.map { it.sentAt }.distinct().size

    private fun gatesOpen(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val s = w.settings
        val last = ledger.maxOfOrNull { it.sentAt }
        return s.enabled && (s.pausedUntil == null || !t.isBefore(s.pausedUntil)) && w.firstSubscriptionAt != null && !quiet(s, t) &&
            pushesOn(ledger, today(t)) < s.dailyCap && (last == null || Duration.between(last, t) >= Duration.ofMinutes(60))
    }

    /** Which of the section 7.2 conditions hold at [t] (the gates, the switch and the scope are separate). */
    private class Conditions(val low: Boolean, val fresh: Boolean, val afterEnd: Boolean, val crossing: Boolean, val firstToday: Boolean) {
        val all: Boolean get() = low && fresh && afterEnd && crossing && firstToday
    }

    private fun conditions(w: World, ledger: List<SentPush>, t: Instant): Conditions {
        val points = shown(w, t)
        val newest = points.lastOrNull() ?: return Conditions(low = false, fresh = false, afterEnd = false, crossing = false, firstToday = true)
        val s = w.settings
        return Conditions(
            low = newest.level <= w.threshold,
            fresh = Duration.between(newest.at, t).seconds <= 45 * 60,
            afterEnd = afterQuietEnd(s, newest, t),
            crossing = points.any { it.at.isBefore(newest.at) && afterQuietEnd(s, it, t) && it.level > w.threshold },
            firstToday = ledger.none { it.type == PushType.ENERGY_LOW && it.localDate == today(t) },
        )
    }

    private fun t6Allowed(w: World) = w.settings.types.energyLow && w.scopeOn

    // ------------------------------------------------------------------------------------------------ the property

    @Test
    fun `over 300 seeded worlds a T6 goes only when every condition of section 7_2 holds and goes whenever they all do`() {
        var sent = 0
        var staleBlocked = 0
        var noCrossingBlocked = 0
        var quietBlocked = 0
        var onceBlocked = 0
        var scopeBlocked = 0
        var liveness = 0
        var dstWorldsWithT6 = 0
        val problems = mutableListOf<String>()
        for (seed in 0 until SEEDS) {
            val w = world(seed)
            val scope = NotificationScope(week = true, weight = true, garmin = true, energy = w.scopeOn)
            val ledger = w.prior.toMutableList()
            var t = w.start.plus(Duration.ofHours(6))
            val end = w.start.plus(Duration.ofDays(DAYS.toLong()))
            var worldSent = 0
            while (t.isBefore(end)) {
                val push = planner.plan(w.settings, ledger, snapshot(w, t), t, scope)
                val open = gatesOpen(w, ledger, t)
                val c = conditions(w, ledger, t)
                if (push != null) {
                    // Only T6 can be planned in these worlds; every condition must hold.
                    val date = today(t)
                    if (push.type != PushType.ENERGY_LOW) problems += "seed $seed at $t: ${push.type} planned"
                    if (!t6Allowed(w)) problems += "seed $seed at $t: T6 with the switch or the scope off"
                    if (!open) problems += "seed $seed at $t: T6 with a global gate closed"
                    if (!c.low) problems += "seed $seed at $t: T6 above the threshold"
                    if (!c.fresh) problems += "seed $seed at $t: T6 on a point older than 45 minutes"
                    if (!c.afterEnd) problems += "seed $seed at $t: T6 before the end of quiet hours"
                    if (!c.crossing) problems += "seed $seed at $t: T6 without a crossing"
                    if (!c.firstToday) problems += "seed $seed at $t: a second T6 on $date"
                    if (push.subjects != listOf("low:$date")) problems += "seed $seed at $t: subject ${push.subjects}"
                    if (push.payload.url != "/energie" || push.payload.type != "energyLow") problems += "seed $seed at $t: payload ${push.payload.type} ${push.payload.url}"
                    val level = shown(w, t).last().level.toString()
                    if (w.settings.details != Regex("(energie op|was at) $level\\.").containsMatchIn(push.payload.body)) problems += "seed $seed at $t: the level must be named exactly with details on"
                    ledger += push.subjects.map { SentPush(push.type, it, t, date) }
                    sent++
                    worldSent++
                }
                // Liveness: everything true, gates open, nothing else can be due here: the push goes out.
                if (open && t6Allowed(w) && c.all) {
                    liveness++
                    if (push == null) problems += "seed $seed at $t: a due T6 was withheld"
                }
                // Non-vacuity: each reason alone held a T6 back.
                if (open && t6Allowed(w) && c.low && c.afterEnd && c.crossing && c.firstToday && !c.fresh) staleBlocked++
                if (open && t6Allowed(w) && c.low && c.fresh && c.afterEnd && !c.crossing && c.firstToday && shown(w, t).size > 1) noCrossingBlocked++
                if (!open && quiet(w.settings, t) && w.firstSubscriptionAt != null && w.settings.enabled && t6Allowed(w) && c.all) quietBlocked++
                if (open && t6Allowed(w) && c.low && c.fresh && c.afterEnd && c.crossing && !c.firstToday) onceBlocked++
                if (open && w.settings.types.energyLow && !w.scopeOn && c.all) scopeBlocked++
                t = t.plus(tick)
            }
            // Never two T6 on one local date, checked on the whole resulting ledger.
            ledger.filter { it.type == PushType.ENERGY_LOW }.groupBy { it.localDate }.forEach { (date, rows) ->
                if (rows.size > 1) problems += "seed $seed: ${rows.size} T6 rows on $date"
            }
            if (seed % 8 < 2 && worldSent > 0) dstWorldsWithT6++
        }
        assertThat(problems).describedAs(problems.take(20).joinToString("\n")).isEmpty()
        assertThat(sent).describedAs("T6 pushes were planned").isGreaterThan(50)
        assertThat(liveness).describedAs("the liveness clause was exercised").isGreaterThan(50)
        assertThat(staleBlocked).describedAs("stale-blocked ticks").isGreaterThan(0)
        assertThat(noCrossingBlocked).describedAs("no-crossing-blocked ticks").isGreaterThan(0)
        assertThat(quietBlocked).describedAs("quiet-blocked ticks").isGreaterThan(0)
        assertThat(onceBlocked).describedAs("once-a-day-blocked ticks").isGreaterThan(0)
        assertThat(scopeBlocked).describedAs("scope-blocked ticks").isGreaterThan(0)
        assertThat(dstWorldsWithT6).describedAs("worlds over a DST change that sent a T6").isGreaterThan(5)
    }

    private companion object {
        const val SEEDS = 300
        const val DAYS = 3
    }
}
