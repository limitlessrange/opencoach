package dev.garmincoach.core.energy

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.FakeDashboardInputs
import dev.garmincoach.core.dashboard.emptyDay
import dev.garmincoach.core.insights.FakeInsightsQueries
import dev.garmincoach.core.insights.Strength
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.journal.FakeJournalQueries
import dev.garmincoach.core.journal.FakeJournalRepository
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.FakeEnergySettingsRepository
import dev.garmincoach.core.onboarding.FakeGarminModes
import dev.garmincoach.core.onboarding.GarminMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/**
 * ADR 0034 section 10 (batch E9) through the two services: the outlook and the moment effects of `GET /api/energy/day`, and `GET /api/energy/patterns`.
 * The clock stands on 2026-12-07 13:55Z, the zone is UTC; the history is flat (sleep score 80, HRV 60, resting HR 50, Body Battery at wake 70), so the
 * margins are the fixed ones, and a "low" morning is far from usual on every signal.
 */
class EnergyInsightsServiceTest {
    private val now = Instant.parse("2026-12-07T13:55:00Z")
    private val today = LocalDate.parse("2026-12-07")
    private val u = TEST_USER
    private val other = UserId(TEST_USER.value + 1)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private val settings = FakeEnergySettingsRepository()
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val queries = FakeEnergyQueries()
    private val inputs = FakeDashboardInputs()
    private val journal = FakeJournalRepository()
    private val journalQueries = FakeJournalQueries()
    private val sessions = FakeInsightsQueries()
    private val day = EnergyDayService(settings, modes, queries, DashboardService(inputs), inputs, clock, ZoneOffset.UTC)
    private val patterns = EnergyPatternsService(settings, queries, journal, journalQueries, sessions, inputs, clock, ZoneOffset.UTC)

    init {
        for (user in listOf(u, other)) settings.rows[user] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 25, now)
    }

    private fun at(date: LocalDate, hhmm: String): Instant = Instant.parse("${date}T$hhmm:00Z")

    private fun p(date: LocalDate, hhmm: String, level: Int) = CurvePoint(at(date, hhmm), level)

    private fun low(date: LocalDate) = date in lowMornings

    private val lowMornings = mutableSetOf<LocalDate>()

    /** A night per day from [from] to today; a [lowMornings] night is far below the usual on all four signals. */
    private fun nights(from: LocalDate, user: UserId = u) {
        var d = from
        while (!d.isAfter(today)) {
            val l = low(d)
            inputs.of(user).put(
                emptyDay(d).copy(
                    sleepScore = if (l) 70 else 80, hrvLastNight = if (l) 54 else 60, restingHeartRate = if (l) 54 else 50,
                    sleepSeconds = 27_000, sleepEnd = at(d, "06:30"),
                ),
            )
            inputs.of(user).samples.removeAll { it.timestamp == at(d, "06:30") }
            inputs.of(user).samples += BodyBatterySample(at(d, "06:30"), if (l) 60 else 70)
            d = d.plusDays(1)
        }
    }

    /** A covered day (a point at least every 2 hours between 08:00 and 20:00, ADR 0034 D15) at 80 with one dip of [level] at [hhmm]. */
    private fun lowest(date: LocalDate, level: Int, hhmm: String) {
        val steady = listOf("08:00", "10:00", "12:00", "14:00", "16:00", "18:00", "20:00").filter { it != hhmm }
        queries.report.getOrPut(u) { mutableListOf() }.addAll(steady.map { p(date, it, 80) } + p(date, hhmm, level))
    }

    private fun outlookOf(date: LocalDate? = null): Outlook = checkNotNull((day.day(u, date) as EnergyDay.Full).outlook)

    // ------------------------------------------------------------------------------------------------ the outlook

    @Test
    fun `the outlook shows no level before 14 nights`() {
        nights(today.minusDays(10))

        val outlook = outlookOf()

        assertThat(outlook.state).isEqualTo(OutlookState.LEARNING)
        assertThat(outlook.level).isNull()
        assertThat(outlook.learningDays).describedAs("10 earlier nights").isEqualTo(10)
    }

    @Test
    fun `the outlook is READY from 14 earlier nights and says USUAL on an ordinary morning`() {
        nights(today.minusDays(14))

        val outlook = outlookOf()

        assertThat(outlook.state).isEqualTo(OutlookState.READY)
        assertThat(outlook.level).isEqualTo(OutlookLevel.USUAL)
        assertThat(outlook.signals.map { it.cmp }).containsOnly(EnergyComparison.WITHIN)
    }

    @Test
    fun `the outlook waits while today's night has not arrived`() {
        nights(today.minusDays(30))
        inputs.of(u).days.remove(today)

        assertThat(outlookOf().state).isEqualTo(OutlookState.WAITING)
    }

    @Test
    fun `with medication the outlook leaves out HRV and resting HR in the day view`() {
        lowMornings += today
        nights(today.minusDays(30))
        settings.rows[u] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, true, 25, now)

        val outlook = outlookOf()

        assertThat(outlook.signals.filter { it.excluded }.map { it.key }).containsExactly(OutlookSignal.HRV, OutlookSignal.RESTING_HR)
        assertThat(outlook.level).isEqualTo(OutlookLevel.LOWER)
    }

    @Test
    fun `likeToday needs five mornings of the same level`() {
        lowMornings += today
        val earlier = listOf(40L, 35L, 30L, 25L, 20L).map { today.minusDays(it) }
        lowMornings += earlier.take(4)
        nights(today.minusDays(84))
        lowest(earlier[0], 20, "16:00")
        lowest(earlier[1], 22, "15:30")
        lowest(earlier[2], 18, "16:30")
        lowest(earlier[3], 24, "16:00")

        val four = outlookOf()

        assertThat(four.level).isEqualTo(OutlookLevel.LOWER)
        assertThat(four.likeToday).describedAs("4 mornings like this").isNull()

        lowMornings += earlier[4]
        nights(today.minusDays(84))
        lowest(earlier[4], 20, "16:00")

        val five = outlookOf()

        assertThat(five.likeToday).isEqualTo(LikeToday(5, 20, "16:00"))
    }

    @Test
    fun `likeToday leaves out mornings of another level and mornings without a line`() {
        lowMornings += today
        val earlier = (1L..6L).map { today.minusDays(it * 5) }
        lowMornings += earlier
        nights(today.minusDays(84))
        // five of the six low mornings have a line; the sixth has none
        earlier.take(5).forEachIndexed { i, d -> lowest(d, 20 + i, "16:00") }
        val usualMorning = today.minusDays(3)
        lowest(usualMorning, 5, "03:00")

        val likeToday = checkNotNull(outlookOf().likeToday)

        assertThat(likeToday.days).isEqualTo(5)
        assertThat(likeToday.lowestMedian).isEqualTo(22)
    }

    @Test
    fun `likeToday takes the lowest inside 08-00 to 20-00, never the tail of the night`() {
        lowMornings += today
        val earlier = listOf(40L, 35L, 30L, 25L, 20L).map { today.minusDays(it) }
        lowMornings += earlier
        nights(today.minusDays(84))
        earlier.forEach { lowest(it, 20, "16:00") }
        // the evening before still draining at 00:10: lower than the day's own lowest, but not the day's lowest
        queries.report.getValue(u).addAll(earlier.map { p(it, "00:10", 3) })

        val likeToday = checkNotNull(outlookOf().likeToday)

        assertThat(likeToday).isEqualTo(LikeToday(5, 20, "16:00"))
    }

    @Test
    fun `likeToday leaves out a day the watch sat on the charger`() {
        lowMornings += today
        val earlier = (1L..6L).map { today.minusDays(it * 5) }
        lowMornings += earlier
        nights(today.minusDays(84))
        earlier.take(5).forEach { lowest(it, 20, "16:00") }
        // the sixth: a line from noon only, the lows would be a guess
        queries.report.getValue(u).addAll(listOf("12:00", "14:00", "16:00", "18:00", "20:00").map { p(earlier[5], it, 5) })

        val likeToday = checkNotNull(outlookOf().likeToday)

        assertThat(likeToday.days).describedAs("the charger day does not count").isEqualTo(5)
        assertThat(likeToday.lowestMedian).isEqualTo(20)
    }

    @Test
    fun `the outlook has no comparison words until it is READY`() {
        nights(today.minusDays(10))
        val learning = outlookOf()
        inputs.of(u).days.remove(today)
        val waiting = outlookOf()

        assertThat(learning.state).isEqualTo(OutlookState.LEARNING)
        assertThat(learning.signals.map { it.cmp }).describedAs("LEARNING").containsOnlyNulls()
        assertThat(waiting.state).isEqualTo(OutlookState.WAITING)
        assertThat(waiting.signals.map { it.cmp }).describedAs("WAITING").containsOnlyNulls()
    }

    @Test
    fun `a past date carries its own morning's outlook`() {
        val lowDay = today.minusDays(3)
        lowMornings += lowDay
        nights(today.minusDays(60))

        assertThat(outlookOf(lowDay).level).isEqualTo(OutlookLevel.LOWER)
        assertThat(outlookOf(today).level).isEqualTo(OutlookLevel.USUAL)
    }

    @Test
    fun `without a Garmin the day has no outlook and no effects`() {
        modes.modes[u] = GarminMode.NONE
        nights(today.minusDays(30))

        val full = day.day(u, null) as EnergyDay.Full

        assertThat(full.outlook).isNull()
        assertThat(full.momentEffects).isEmpty()
    }

    @Test
    fun `a moment of the day view carries its effect and a moment without points on both sides carries none`() {
        nights(today.minusDays(30))
        val visit = EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(today, "10:00"), today, 60)
        val late = EnergyMoment(UUID.randomUUID(), FixedCategory.NAP, null, at(today, "13:30"), today, 60) // its end is after now
        queries.momentRows[u] = mutableListOf(visit, late)
        queries.report[u] = mutableListOf(p(today, "09:45", 60), p(today, "11:20", 45), p(today, "13:20", 40))

        val full = day.day(u, null) as EnergyDay.Full

        assertThat(full.momentEffects[visit.id]).isEqualTo(MomentEffect(60, 45, -15, null, null))
        assertThat(full.momentEffects).describedAs("no point after the end yet").doesNotContainKey(late.id)
    }

    // ------------------------------------------------------------------------------------------------ the patterns

    @Test
    fun `patterns without consent read nothing`() {
        settings.rows.remove(u)

        val result = patterns.patterns(u)

        assertThat(result).isEqualTo(EnergyPatternsResult.ConsentMissing)
        assertThat(queries.calls).isEmpty()
        assertThat(inputs.sampleQueries).isEmpty()
        assertThat(sessions.calls).isZero()
    }

    @Test
    fun `patterns read the 56 days in a fixed number of queries`() {
        nights(today.minusDays(84))

        patterns.patterns(u)
        val few = queries.calls.size
        queries.calls.clear()
        for (i in 1L..50L) {
            queries.momentRows.getOrPut(u) { mutableListOf() }.add(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(today.minusDays(i), "10:00"), today.minusDays(i), 30))
        }
        patterns.patterns(u)

        assertThat(queries.calls).describedAs("the same reads with 50 moments as with none").hasSameSizeAs(List(few) { "" })
        assertThat(queries.calls.toSet().size).describedAs("each read once").isEqualTo(queries.calls.size)
        assertThat(queries.calls).containsExactlyInAnyOrder("report", "own", "momentsBetween", "checksBetween", "batteryDaysBetween", "allOwnCategories", "firstLoggingDay")
        assertThat(sessions.calls).describedAs("one read of the activities per request").isEqualTo(2)
    }

    @Test
    fun `the stored battery answers become the score of the part and a card names it`() {
        nights(today.minusDays(84))
        val days = (1L..30L).map { today.minusDays(it) }
        val visits = days.filterIndexed { i, _ -> i % 4 == 0 }
        for (d in visits) queries.momentRows.getOrPut(u) { mutableListOf() }.add(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(d, "10:00"), d, null))
        for (d in (days + today)) {
            // three Lichaam statements of the date: all 1 (score 25) the day after a visit, all 3 (score 75) otherwise
            val answer = if (d.minusDays(1) in visits) 1 else 3
            val own = BatteryRotation.itemsFor(d).filter { it.battery == Battery.BODY }.associateWith { answer }
            queries.batteryRows[u to d] = StoredBatteryDay(null, now, own)
        }
        // another person's battery day before the owner's first logging day, on a date the owner did not log: a leak would move `since`
        queries.batteryRows[other to today.minusDays(40)] = StoredBatteryDay(true, now, mapOf(BatteryItem.BODY_STRENGTH to 0))

        val result = (patterns.patterns(u) as EnergyPatternsResult.Ok).patterns

        val card = checkNotNull(result.cards.singleOrNull { it.item == EnergyItem(ItemKind.CATEGORY, "VISIT", null) })
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.BODY_NEXT)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
        assertThat(result.loggingDays).describedAs("every battery day of the 56 days is a logging day").isEqualTo(31)
        assertThat(result.since).describedAs("the first battery day, not another person's").isEqualTo(days.last())
    }

    @Test
    fun `a single answer of a part gives no score and so no card, but the day still counts as a logging day`() {
        nights(today.minusDays(84))
        val days = (1L..30L).map { today.minusDays(it) }
        val visits = days.filterIndexed { i, _ -> i % 4 == 0 }
        for (d in visits) queries.momentRows.getOrPut(u) { mutableListOf() }.add(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(d, "10:00"), d, null))
        for (d in days + today) {
            // only the Lichaam anchor: one answer, fewer than the two a score needs; 0 the day after a visit, 4 otherwise
            queries.batteryRows[u to d] = StoredBatteryDay(null, now, mapOf(BatteryItem.BODY_STRENGTH to if (d.minusDays(1) in visits) 0 else 4))
        }

        val result = (patterns.patterns(u) as EnergyPatternsResult.Ok).patterns

        assertThat(result.cards.map { it.headline.metric }).describedAs("no part score, no part card").doesNotContain(
            EnergyMetric.BODY_NEXT, EnergyMetric.BODY_SAME, EnergyMetric.FEELING_NEXT, EnergyMetric.MIND_NEXT,
        )
        assertThat(result.loggingDays).describedAs("the days with one answer are logging days").isEqualTo(31)
    }

    @Test
    fun `since is the first logging day ever, loggingDays only the 56 days`() {
        nights(today.minusDays(84))
        queries.checks[u to today.minusDays(200)] = FatigueCheck(today.minusDays(200), 2, null, now)
        queries.checks[u to today.minusDays(3)] = FatigueCheck(today.minusDays(3), 2, null, now)
        queries.checks[other to today.minusDays(300)] = FatigueCheck(today.minusDays(300), 2, null, now)

        val result = (patterns.patterns(u) as EnergyPatternsResult.Ok).patterns

        assertThat(result.since).describedAs("not the first day inside the window, not another person's").isEqualTo(today.minusDays(200))
        assertThat(result.loggingDays).isEqualTo(1)
    }

    @Test
    fun `a person's patterns never use another person's logs`() {
        nights(today.minusDays(84))
        nights(today.minusDays(84), other)
        // B logs a visit every 4th day and checks 4 the day after; A logs the same days' checks as 2 and no visit at all.
        val days = (1L..30L).map { today.minusDays(it) }
        val visits = days.filterIndexed { i, _ -> i % 4 == 0 }
        for (d in days) {
            queries.momentRows.getOrPut(other) { mutableListOf() }.takeIf { d in visits }?.add(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(d, "10:00"), d, null))
        }
        for (d in (days + today)) {
            queries.checks[other to d] = FatigueCheck(d, if (d.minusDays(1) in visits) 4 else 2, null, now)
            queries.checks[u to d] = FatigueCheck(d, 2, null, now)
        }

        val a = (patterns.patterns(u) as EnergyPatternsResult.Ok).patterns
        val b = (patterns.patterns(other) as EnergyPatternsResult.Ok).patterns

        val visit = EnergyItem(ItemKind.CATEGORY, "VISIT", null)
        assertThat(a.cards.map { it.item }).describedAs("A logged no visit").doesNotContain(visit)
        assertThat(a.progress.map { it.item }).describedAs("not even in progress").doesNotContain(visit)
        val card = checkNotNull(b.cards.singleOrNull { it.item == visit })
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
    }
}
