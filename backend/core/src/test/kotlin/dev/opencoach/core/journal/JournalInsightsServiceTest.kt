package dev.opencoach.core.journal

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.owner.*
import dev.opencoach.core.insights.InsightsWorld
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0010 section 3 on the flat history of [InsightsWorld] (margins are the fixed ones unless a test varies the series). */
class JournalInsightsServiceTest {
    private val world = InsightsWorld()
    private val today = world.today
    private val repo = FakeJournalRepository()
    private val queries = FakeJournalQueries()
    private val base = today.minusDays(400)

    private fun entry(date: LocalDate, item: JournalItem, source: EntrySource = EntrySource.USER) =
        repo.upsert(TEST_USER, JournalEntry(date, item, null, emptyList(), source, null, Instant.EPOCH, Instant.EPOCH))

    /** Entries on [first] + k * [stride] and a next-morning spike on each. Spiked mornings stay >= 30 days apart. */
    private fun log(
        item: JournalItem, first: LocalDate, count: Int = 6, stride: Long = 60,
        hrv: Int = 0, rhr: Int = 0, source: EntrySource = EntrySource.USER,
    ): List<LocalDate> = (0 until count).map { k ->
        val day = first.plusDays(k * stride)
        entry(day, item, source)
        world.spike(day.plusDays(1), hrv = hrv, rhr = rhr)
        day
    }

    private fun service(): JournalInsightsService {
        world.service() // fills the Body Battery samples
        return JournalInsightsService(repo, queries, world.queries, world.inputs.effectDays(), world.inputs, world.clock, world.zone)
    }

    private fun card(item: JournalItem) = service().insights(TEST_USER).cards.single { it.item == item }

    private fun JournalCard.effect(group: JournalGroupKey, metric: JournalMetric) =
        groups.single { it.key == group }.effects.single { it.metric == metric }

    private fun recharge(date: LocalDate, impact: Int?, type: String = "RECOVERY") {
        queries.events += StoredBbEvent(date, type, date.atTime(15, 0).toInstant(java.time.ZoneOffset.UTC), 1800, impact)
    }

    /** A `body_battery` row on every day of the window, so the recharge series exists (0 without events). */
    private fun rowsEverywhere() {
        var d = base.minusDays(40)
        while (d <= today) {
            queries.rowDays += d
            d = d.plusDays(1)
        }
    }

    @Test
    fun `no entries means no start and no cards`() {
        assertThat(service().insights(TEST_USER)).isEqualTo(JournalInsights(5, null, emptyList()))
    }

    @Test
    fun `alcohol on 6 days against 5 or more days without is OK CLEAR and WORSE with the group values`() {
        val days = log(JournalItem.ALCOHOL, base, hrv = -10)
        val result = service().insights(TEST_USER)
        val c = result.cards.single()
        assertThat(result.startedOn).isEqualTo(base)
        assertThat(c.id).isEqualTo("JOURNAL:ALCOHOL")
        assertThat(c.status).isEqualTo(CardStatus.OK)
        assertThat(c.strength).isEqualTo(Strength.CLEAR)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.HRV)
        assertThat(c.headline?.valence).isEqualTo(Valence.WORSE)
        assertThat(c.headline?.delta).isLessThan(-9.0)
        assertThat(c.headline?.effectSd).isLessThan(-3.0)
        assertThat(c.sampleSize).isEqualTo(6)
        assertThat(c.groups.map { it.key }).containsExactly(JournalGroupKey.WITH, JournalGroupKey.WITHOUT)
        assertThat(c.groups.map { it.effects.map { e -> e.metric } }).allSatisfy { assertThat(it).isEqualTo(JournalMetric.entries) }
        val with = c.effect(JournalGroupKey.WITH, JournalMetric.HRV)
        assertThat(with.sampleSize).isEqualTo(6)
        assertThat(with.delta).isEqualTo(-10.0)
        assertThat(with.effectSd).isEqualTo(-3.3)
        assertThat(with.sameDirection).isEqualTo(6)
        assertThat(c.effect(JournalGroupKey.WITHOUT, JournalMetric.HRV).sampleSize).isGreaterThanOrEqualTo(5)
        assertThat(c.days).isEqualTo(days.sortedDescending())
    }

    @Test
    fun `sauna on 2 days is NOT_ENOUGH_DATA with the largest min of both groups as sample size`() {
        log(JournalItem.ALCOHOL, base)
        entry(base.plusDays(10), JournalItem.SAUNA)
        entry(base.plusDays(20), JournalItem.SAUNA)
        val c = card(JournalItem.SAUNA)
        assertThat(c.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(c.sampleSize).isEqualTo(2)
        assertThat(c.headline).isNull()
        assertThat(c.strength).isNull()
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.HRV).let { listOf(it.sampleSize, it.delta, it.effectSd, it.sameDirection) })
            .containsExactly(2, null, null, null)
    }

    @Test
    fun `a small difference is OK SMALL without a valence`() {
        log(JournalItem.ALCOHOL, base, hrv = -1)
        val c = card(JournalItem.ALCOHOL)
        assertThat(c.status).isEqualTo(CardStatus.OK)
        assertThat(c.strength).isEqualTo(Strength.SMALL)
        assertThat(c.headline?.valence).isNull()
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.HRV)
    }

    @Test
    fun `the headline tie goes to the earlier JournalMetric`() {
        // HRV -3 (margin 3) and resting HR +2 (margin 2): both |z| = 1 on the same days.
        log(JournalItem.ALCOHOL, base, hrv = -3, rhr = 2)
        assertThat(card(JournalItem.ALCOHOL).headline?.metric).isEqualTo(JournalMetric.HRV)
    }

    @Test
    fun `z uses the 28-day SD when it is valid and above zero`() {
        // HRV alternates 58 / 62: SD about 2.04, so a -10 spike is about -6 SD (the fixed margin 3 would give -4.1).
        var d = world.firstDay
        while (d <= today) {
            world.edit(d) { it.copy(hrvLastNight = if (d.toEpochDay() % 2 == 0L) 58 else 62) }
            d = d.plusDays(1)
        }
        val first = if ((base.toEpochDay() + 1) % 2 == 0L) base else base.plusDays(1) // spiked morning (D + 1) is an even day: 58
        log(JournalItem.ALCOHOL, first, stride = 60, hrv = -10)
        val sd = card(JournalItem.ALCOHOL).effect(JournalGroupKey.WITH, JournalMetric.HRV).effectSd.orFail()
        assertThat(sd).isBetween(-6.4, -5.6)
    }

    @Test
    fun `DAY_STRESS is the average stress of the day itself and lower is better`() {
        var d = world.firstDay
        while (d <= today) {
            world.edit(d) { it.copy(stressAvg = 25) }
            d = d.plusDays(1)
        }
        val days = log(JournalItem.STRESSFUL_DAY, base)
        days.forEach { day -> world.edit(day) { it.copy(stressAvg = 40) } }
        val c = card(JournalItem.STRESSFUL_DAY)
        val with = c.effect(JournalGroupKey.WITH, JournalMetric.DAY_STRESS)
        assertThat(listOf(with.sampleSize, with.delta, with.effectSd)).containsExactly(6, 15.0, 5.0)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.DAY_STRESS)
        assertThat(c.headline?.valence).isEqualTo(Valence.WORSE)
    }

    @Test
    fun `DAY_RECHARGE sums RECOVERY and NAP events, ignores other types, and a row without events is 0`() {
        rowsEverywhere()
        val days = log(JournalItem.SAUNA, base, count = 6)
        days.take(5).forEach { recharge(it, 7); recharge(it, 3, "NAP"); recharge(it, 50, "ACTIVITY") }
        // days[5] has a body_battery row but no events: its recharge is 0
        val with = card(JournalItem.SAUNA).effect(JournalGroupKey.WITH, JournalMetric.DAY_RECHARGE)
        assertThat(with.sampleSize).isEqualTo(6)
        assertThat(with.delta).isEqualTo(8.3) // (5 * 10 + 0) / 6
    }

    @Test
    fun `a null impact counts as 0 in DAY_RECHARGE and the day still has a value (ADR 0010 J12)`() {
        rowsEverywhere()
        val days = log(JournalItem.SAUNA, base, count = 6)
        days.take(3).forEach { recharge(it, 10); recharge(it, null, "NAP") } // 10 + 0
        days.drop(3).forEach { recharge(it, null) } // only a null-impact event: 0, not absent
        val with = card(JournalItem.SAUNA).effect(JournalGroupKey.WITH, JournalMetric.DAY_RECHARGE)
        assertThat(with.sampleSize).isEqualTo(6)
        assertThat(with.delta).isEqualTo(5.0) // (3 * 10 + 3 * 0) / 6
    }

    @Test
    fun `DAY_RECHARGE is absent for a day without a body_battery row`() {
        rowsEverywhere()
        val days = log(JournalItem.SAUNA, base, count = 6)
        days.forEach { recharge(it, 10) }
        days.take(2).forEach { queries.rowDays -= it; queries.events.removeAll { e -> e.date == it } }
        val with = card(JournalItem.SAUNA).effect(JournalGroupKey.WITH, JournalMetric.DAY_RECHARGE)
        assertThat(with.sampleSize).isEqualTo(4)
        assertThat(with.delta).isNull()
        assertThat(card(JournalItem.SAUNA).effect(JournalGroupKey.WITH, JournalMetric.HRV).sampleSize).isEqualTo(6)
    }

    @Test
    fun `AUTO_CONFIRMED WITH days are skipped for DAY_RECHARGE only`() {
        rowsEverywhere()
        val days = log(JournalItem.SAUNA, base, count = 4) + log(JournalItem.SAUNA, base.plusDays(30), count = 2, stride = 120, source = EntrySource.AUTO_CONFIRMED)
        days.forEach { recharge(it, 10) }
        val c = card(JournalItem.SAUNA)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.DAY_RECHARGE).sampleSize).isEqualTo(4)
        assertThat(c.effect(JournalGroupKey.WITHOUT, JournalMetric.DAY_RECHARGE).sampleSize).describedAs("the two confirmed days are no WITHOUT days either").isEqualTo(400 - 6)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.HRV).sampleSize).isEqualTo(6)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.DAY_STRESS).sampleSize).isEqualTo(0)
    }

    @Test
    fun `days whose next morning is after today are not counted for next-morning metrics`() {
        val days = log(JournalItem.ALCOHOL, today.minusDays(180), count = 5, stride = 40) + today.minusDays(1)
        entry(today.minusDays(1), JournalItem.ALCOHOL)
        entry(today, JournalItem.ALCOHOL) // morning of today + 1 is in the future
        world.edit(today) { it.copy(hrvLastNight = 20) } // would be a very visible sample if wrongly counted for D = today
        val c = card(JournalItem.ALCOHOL)
        val with = c.effect(JournalGroupKey.WITH, JournalMetric.HRV)
        assertThat(with.sampleSize).isEqualTo(6) // 5 + today - 1 (morning = today), not today itself
        assertThat(c.groups.first().dayCount).isEqualTo(6)
        assertThat(c.days).isEqualTo((days + today).sortedDescending()) // `days` lists every WITH date (ADR 0010 section 3)
    }

    @Test
    fun `days before the first entry belong to neither group`() {
        val start = today.minusDays(100)
        log(JournalItem.ALCOHOL, start, count = 3, stride = 30)
        val c = card(JournalItem.ALCOHOL)
        assertThat(c.groups.map { it.dayCount }).containsExactly(3, 97) // start..today-1 = 100 days
    }

    @Test
    fun `alsoWorkoutDays counts WITH days with a typed activity starting that local day`() {
        val days = log(JournalItem.ALCOHOL, base, count = 6)
        world.session("run", days[0])
        world.session("run", days[0], hour = 18)
        world.session("ride", days[2])
        world.session(null, days[3])
        world.session("run", days[4].plusDays(1))
        assertThat(card(JournalItem.ALCOHOL).alsoWorkoutDays).isEqualTo(2)
    }

    @Test
    fun `cards rank OK CLEAR before OK SMALL before NOT_ENOUGH_DATA`() {
        log(JournalItem.SAUNA, base.plusDays(30), hrv = -1)
        entry(base.plusDays(10), JournalItem.STRETCHING)
        log(JournalItem.ALCOHOL, base, hrv = -10)
        val cards = service().insights(TEST_USER).cards
        assertThat(cards.map { it.item }).containsExactly(JournalItem.ALCOHOL, JournalItem.SAUNA, JournalItem.STRETCHING)
        assertThat(cards.map { it.strength }).containsExactly(Strength.CLEAR, Strength.SMALL, null)
    }

    @Test
    fun `one batched read of days and sessions serves every card`() {
        log(JournalItem.ALCOHOL, base)
        log(JournalItem.SAUNA, base.plusDays(30))
        service().insights(TEST_USER)
        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(world.queries.calls).isEqualTo(1)
    }

    // ---- WITH minus WITHOUT (ADR 0010 J4), on exactly periodic series -------------------------------------------
    //
    // A series that repeats every 7 days has, on every day, a 7-day baseline equal to its weekly mean (so delta = the
    // pattern's deviation) and a 28-day sample SD that is the same constant (28 values = 4 full weeks, n-1 = 27).
    // That makes z = deviation / sd exact with no contamination between days (unlike spikes). The deviations of every
    // pattern below sum to 0 over a week, and the window is a whole number of weeks, so over the window
    // sum(z, WITH) + sum(z, WITHOUT) = 0 and  meanZ(WITHOUT) = -sumWithZ / (N - k).  N = days start..today-1, k = WITH days.
    //   pattern SD4  : deviations [6, 6, -3, -3, -3, -3, 0]            sum of squares 108 -> sd = sqrt(4*108/27) = 4
    //   pattern SD8s : deviations [3, -15, -6, 0, 0, 9, 9]             sum of squares 432 -> sd = 8
    //   pattern SD12 : deviations [5, -22, -11, 0, 2, 13, 13]          sum of squares 972 -> sd = 12
    //   pattern SD16 : deviations [7, -34, -10, 2, 9, 13, 13]          sum of squares 1728 -> sd = 16
    // Index 0 is the first day of the window (offset 0), so WITH days on offsets 0, 7, 14, ... have deviation devs[0].

    private val sd4 = listOf(6, 6, -3, -3, -3, -3, 0)
    private val sd8Small = listOf(3, -15, -6, 0, 0, 9, 9)
    private val sd12 = listOf(5, -22, -11, 0, 2, 13, 13)
    private val sd16 = listOf(7, -34, -10, 2, 9, 13, 13)

    /** Same-day average stress follows [devs] around [level], pattern day 0 = [start]. */
    private fun periodicStress(start: LocalDate, devs: List<Int>, level: Int = 50) {
        var d = world.firstDay
        while (d <= today) {
            val dev = devs[Math.floorMod(d.toEpochDay() - start.toEpochDay(), 7L).toInt()]
            world.edit(d) { it.copy(stressAvg = level + dev) }
            d = d.plusDays(1)
        }
    }

    /** Sleep score of the MORNING after D follows [devs] by D: a next-morning metric sees the same pattern index as D. */
    private fun periodicSleepScore(start: LocalDate, devs: List<Int>, level: Int = 60) {
        var d = world.firstDay
        while (d <= today) {
            val dev = devs[Math.floorMod(d.toEpochDay() - start.toEpochDay() - 1, 7L).toInt()]
            world.edit(d) { it.copy(sleepScore = level + dev) }
            d = d.plusDays(1)
        }
    }

    private fun withOn(item: JournalItem, start: LocalDate, offsets: List<Int>) =
        offsets.forEach { entry(start.plusDays(it.toLong()), item) }

    /** WITH on pattern day 0 of [weeks] consecutive weeks of a window of whole weeks ending yesterday. */
    private fun weeklyDays(item: JournalItem, start: LocalDate, weeks: Int) = withOn(item, start, (0 until weeks).map { it * 7 })

    @Test
    fun `the headline is WITH minus WITHOUT when the WITHOUT days have a clearly non-zero mean z`() {
        // N = 35, WITH = 5 days of deviation +6 (offsets 0, 7, .. 28), WITHOUT = 30 days.
        // WITH: every z = 6/4 = 1.5, mean 1.5, mean delta 6.
        // WITHOUT: 5 days +6 (z 1.5), 20 days -3 (z -0.75), 5 days 0  ->  z sum 7.5 - 15 = -7.5, mean -0.25;
        //          delta sum 30 - 60 = -30, mean delta -1.
        // Headline = WITH - WITHOUT: effectSd 1.5 - (-0.25) = 1.75 -> 1.8 (HALF_UP); delta 6 - (-1) = 7.0.
        // WITH alone would give 1.5 / 6.0, WITHOUT alone -0.3 / -1.0.
        val start = today.minusDays(35)
        periodicStress(start, sd4, level = 30)
        weeklyDays(JournalItem.STRESSFUL_DAY, start, 5)
        val c = card(JournalItem.STRESSFUL_DAY)
        val with = c.effect(JournalGroupKey.WITH, JournalMetric.DAY_STRESS)
        val without = c.effect(JournalGroupKey.WITHOUT, JournalMetric.DAY_STRESS)
        assertThat(listOf(with.sampleSize, with.delta, with.effectSd)).containsExactly(5, 6.0, 1.5)
        assertThat(listOf(without.sampleSize, without.delta, without.effectSd)).containsExactly(30, -1.0, -0.3)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.DAY_STRESS)
        assertThat(c.headline?.effectSd).isEqualTo(1.8)
        assertThat(c.headline?.delta).isEqualTo(7.0)
        assertThat(c.headline?.valence).isEqualTo(Valence.WORSE) // positive stress difference, lower is better
        assertThat(c.sampleSize).isEqualTo(5)
        assertThat(c.fixedDays).describedAs("always the same weekday, so it may also be that day").isTrue()
    }

    // The two below need many weeks: a difference of 0.5 is only clear once chance is unlikely (ADR 0008 amendment #337). With k weekly WITH days in N = 7k
    // days the difference is (7/6) d/sd, whatever k is.
    private val manyWeeks = 80
    private val manyWeeksStart = today.minusDays(7L * manyWeeks)

    @Test
    fun `CLEAR is judged on the rounded difference so 0 point 486 is CLEAR and 0 point 4375 is SMALL`() {
        // meanZ(WITH) = d/sd, meanZ(WITHOUT) = -d/(6 sd), difference = (7/6) d/sd.
        // SD12, d = 5: 35/72 = 0.48611 (< 0.5 unrounded) -> shown 0.5 -> CLEAR (ADR 0008 I10).
        periodicStress(manyWeeksStart, sd12)
        weeklyDays(JournalItem.STRESSFUL_DAY, manyWeeksStart, manyWeeks)
        val clear = card(JournalItem.STRESSFUL_DAY)
        assertThat(clear.headline?.effectSd).isEqualTo(0.5)
        assertThat(clear.strength).isEqualTo(Strength.CLEAR)
        assertThat(clear.headline?.valence).isEqualTo(Valence.WORSE)
    }

    @Test
    fun `a difference that rounds to 0 point 4 is SMALL without a valence`() {
        // SD8, d = 3: 7/6 * 3/8 = 0.4375 -> shown 0.4 -> SMALL.
        periodicStress(manyWeeksStart, sd8Small)
        weeklyDays(JournalItem.STRESSFUL_DAY, manyWeeksStart, manyWeeks)
        val small = card(JournalItem.STRESSFUL_DAY)
        assertThat(small.headline?.effectSd).isEqualTo(0.4)
        assertThat(small.strength).isEqualTo(Strength.SMALL)
        assertThat(small.headline?.valence).isNull()
    }

    @Test
    fun `the headline metric is chosen on unrounded differences so a later metric with a larger unrounded one wins a rounded tie`() {
        // Weekly on pattern day 0, difference = (7/6) d/sd.
        // SLEEP_SCORE (earlier in JournalMetric): SD12, d = 5 -> 35/72  = 0.48611 -> rounds to 0.5
        // DAY_STRESS  (later):                     SD16, d = 7 -> 49/96 = 0.51042 -> rounds to 0.5
        // Both show 0.5; DAY_STRESS has the larger unrounded difference and must win (comparing the rounded values
        // would keep the first metric, SLEEP_SCORE). Other metrics are flat (difference 0).
        periodicSleepScore(manyWeeksStart, sd12)
        periodicStress(manyWeeksStart, sd16)
        weeklyDays(JournalItem.STRESSFUL_DAY, manyWeeksStart, manyWeeks)
        val c = card(JournalItem.STRESSFUL_DAY)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.SLEEP_SCORE).effectSd).isEqualTo(0.4) // 5/12 = 0.41667
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.DAY_STRESS)
        assertThat(c.headline?.effectSd).isEqualTo(0.5)
        assertThat(c.strength).isEqualTo(Strength.CLEAR)
    }

    @Test
    fun `OK CLEAR cards rank by absolute effectSd then sample size then catalogue order`() {
        // A flat history with one spiked morning every 30 days (margin 3): 12 of +10 (z 3.33), one of +9 (z 3) and 6 of +20 (z 6.67), over all weekdays.
        //   LATE_MEAL  the 6 days of +20: the largest effect, although the latest in the catalogue
        //   ALCOHOL    the 7 days of +10 with the one of +9: the same shown effect as SAUNA, but a little smaller unrounded; it wins on the larger sample
        //   SAUNA and STRETCHING share the other 6 days of +10: all equal, so catalogue order
        val start = today.minusDays(600)
        for (i in 0 until 19) {
            val day = start.plusDays(i * 30L)
            when (i % 3) {
                0 -> entry(day, JournalItem.ALCOHOL)
                1 -> listOf(JournalItem.STRETCHING, JournalItem.SAUNA).forEach { entry(day, it) }
                else -> entry(day, JournalItem.LATE_MEAL)
            }
            world.spike(day.plusDays(1), hrv = if (i % 3 == 2) 20 else if (i == 3) 9 else 10)
        }
        val cards = service().insights(TEST_USER).cards
        assertThat(cards.map { it.item }).containsExactly(JournalItem.LATE_MEAL, JournalItem.ALCOHOL, JournalItem.SAUNA, JournalItem.STRETCHING)
        val effects = cards.map { it.headline?.effectSd.orFail() }
        assertThat(effects[0]).isGreaterThan(effects[1])
        assertThat(effects.drop(1).distinct()).describedAs("a tie on what is shown").hasSize(1)
        assertThat(cards[1].headline?.delta.orFail()).describedAs("ALCOHOL is the smaller one before rounding").isLessThan(cards[2].headline?.delta.orFail())
        assertThat(cards.map { it.sampleSize }).containsExactly(6, 7, 6, 6)
        assertThat(cards.map { it.strength }).containsOnly(Strength.CLEAR)
        assertThat(cards.map { it.fixedDays }).describedAs("their days move through the week").containsOnly(false)
    }

    // ---- gaps closed in the Level 7 test pass ---------------------------------------------------------------------

    @Test
    fun `a same-day metric excludes an entry today even when today's stress is extreme`() {
        var d = world.firstDay
        while (d <= today) {
            world.edit(d) { it.copy(stressAvg = 25) }
            d = d.plusDays(1)
        }
        log(JournalItem.STRESSFUL_DAY, base, count = 6)
        entry(today, JournalItem.STRESSFUL_DAY)
        world.edit(today) { it.copy(stressAvg = 95) } // would dominate the mean if D = today were eligible
        val c = card(JournalItem.STRESSFUL_DAY)
        val with = c.effect(JournalGroupKey.WITH, JournalMetric.DAY_STRESS)
        assertThat(listOf(with.sampleSize, with.delta, with.effectSd)).containsExactly(6, 0.0, 0.0)
        assertThat(c.groups.first().dayCount).isEqualTo(6) // today is eligible for no metric
        assertThat(c.days.first()).isEqualTo(today) // but it is still listed as a WITH date
    }

    @Test
    fun `WITH of 5 or more but WITHOUT below 5 for every metric is NOT_ENOUGH_DATA with the WITHOUT count as sample size`() {
        // 11 dates start..today: WITH = start..start+5 (6), WITHOUT = start+6..today; eligible WITHOUT = start+6..start+9 (4).
        val start = today.minusDays(10)
        withOn(JournalItem.ALCOHOL, start, (0..5).toList())
        val c = card(JournalItem.ALCOHOL)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.HRV).sampleSize).isEqualTo(6)
        assertThat(c.effect(JournalGroupKey.WITHOUT, JournalMetric.HRV).sampleSize).isEqualTo(4)
        assertThat(c.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(c.sampleSize).isEqualTo(4)
        assertThat(c.headline).isNull()
        assertThat(c.strength).isNull()
    }

    @Test
    fun `OK SMALL cards rank by sample size desc then catalogue order`() {
        // Flat history: every difference is 0, so all four are OK+SMALL with equal |effectSd|; the sample size is the WITH count.
        fun on(item: JournalItem, count: Int) = (0 until count).forEach { entry(base.plusDays(it * 10L), item) }
        on(JournalItem.SAUNA, 5)
        on(JournalItem.LATE_MEAL, 6)
        on(JournalItem.ALCOHOL, 6)
        on(JournalItem.STRETCHING, 7)
        val cards = service().insights(TEST_USER).cards
        assertThat(cards.map { it.item }).containsExactly(JournalItem.STRETCHING, JournalItem.ALCOHOL, JournalItem.LATE_MEAL, JournalItem.SAUNA)
        assertThat(cards.map { it.sampleSize }).containsExactly(7, 6, 6, 5)
        assertThat(cards.map { it.strength }).containsOnly(Strength.SMALL)
        assertThat(cards.map { it.status }).containsOnly(CardStatus.OK)
    }

    @Test
    fun `NOT_ENOUGH_DATA cards rank by sample size desc then catalogue order`() {
        fun on(item: JournalItem, count: Int) = (0 until count).forEach { entry(base.plusDays(it * 10L), item) }
        on(JournalItem.LATE_MEAL, 4) // earliest dates and latest catalogue position among the 4-day items
        on(JournalItem.SAUNA, 2)
        on(JournalItem.STRETCHING, 4)
        on(JournalItem.ALCOHOL, 3)
        val cards = service().insights(TEST_USER).cards
        assertThat(cards.map { it.item }).containsExactly(JournalItem.STRETCHING, JournalItem.LATE_MEAL, JournalItem.ALCOHOL, JournalItem.SAUNA)
        assertThat(cards.map { it.sampleSize }).containsExactly(4, 4, 3, 2)
        assertThat(cards.map { it.status }).containsOnly(CardStatus.NOT_ENOUGH_DATA)
    }

    @Test
    fun `a clear rise in HRV after the item is BETTER`() {
        log(JournalItem.SAUNA, base, hrv = 10)
        val c = card(JournalItem.SAUNA)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.HRV)
        assertThat(c.strength).isEqualTo(Strength.CLEAR)
        assertThat(c.headline?.delta).isGreaterThan(9.0)
        assertThat(c.headline?.valence).isEqualTo(Valence.BETTER)
    }

    @Test
    fun `a clear fall in resting HR after the item is BETTER because down is better`() {
        log(JournalItem.SAUNA, base, rhr = -6)
        val c = card(JournalItem.SAUNA)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.RESTING_HR)
        assertThat(c.strength).isEqualTo(Strength.CLEAR)
        assertThat(c.headline?.effectSd).isLessThan(-0.5)
        assertThat(c.headline?.valence).isEqualTo(Valence.BETTER)
    }

    // ---- the chance bar (ADR 0008 amendment #337) ----------------------------------------------------------------

    @Test
    fun `one week of an item is one stretch and no clear effect, however large the difference`() {
        for (k in 0L until 7L) {
            entry(base.plusDays(k), JournalItem.SAUNA)
            world.spike(base.plusDays(k + 1), hrv = 6 + (k * 4).toInt())
        }
        val c = card(JournalItem.SAUNA)
        assertThat(c.status).isEqualTo(CardStatus.OK)
        assertThat(c.sampleSize).isEqualTo(7)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.HRV)
        assertThat(c.headline?.effectSd).describedAs("clear on the old bar").isGreaterThan(0.5)
        assertThat(c.strength).isEqualTo(Strength.SMALL)
        assertThat(c.headline?.valence).isNull()
        assertThat(c.fixedDays).isFalse()
    }

    @Test
    fun `the largest difference that chance explains loses the headline to a smaller one that is proven`() {
        // resting HR: one morning of +60 and nothing on the other five; HRV: about +9 every time
        val days = log(JournalItem.SAUNA, base)
        days.forEachIndexed { i, d -> world.spike(d.plusDays(1), hrv = 8 + i % 3, rhr = if (i == 2) 60 else 0) }
        val c = card(JournalItem.SAUNA)
        assertThat(c.effect(JournalGroupKey.WITH, JournalMetric.RESTING_HR).effectSd.orFail()).isGreaterThan(c.effect(JournalGroupKey.WITH, JournalMetric.HRV).effectSd.orFail())
        assertThat(c.strength).isEqualTo(Strength.CLEAR)
        assertThat(c.headline?.metric).isEqualTo(JournalMetric.HRV)
        assertThat(c.headline?.valence).isEqualTo(Valence.BETTER)
    }

    @Test
    fun `alsoWorkoutDays counts an activity at 23 30 UTC on the local date of the next day`() {
        // Europe/Amsterdam is UTC+1 or +2: 23:30Z is local 00:30/01:30 of the NEXT date, which is days[1], a WITH day.
        // days[1] - 1 is not a WITH day, so counting by the UTC date would give 0.
        val days = log(JournalItem.ALCOHOL, base, count = 6)
        world.queries.all += InsightSession(
            900, "run", days[1].minusDays(1).atTime(23, 30).toInstant(java.time.ZoneOffset.UTC), null, 3600.0, null,
        )
        assertThat(card(JournalItem.ALCOHOL).alsoWorkoutDays).isEqualTo(1)
    }

    @Test
    fun `an activity at 23 30 UTC does not count on the UTC date when the local date is the next one`() {
        val days = log(JournalItem.ALCOHOL, base, count = 6)
        world.queries.all += InsightSession(
            901, "run", days[2].atTime(23, 30).toInstant(java.time.ZoneOffset.UTC), null, 3600.0, null,
        ) // local date days[2] + 1, which is no WITH day
        assertThat(card(JournalItem.ALCOHOL).alsoWorkoutDays).isEqualTo(0)
    }

    private fun <T : Any> T?.orFail(): T = checkNotNull(this) { "expected a value but was null" }
}
