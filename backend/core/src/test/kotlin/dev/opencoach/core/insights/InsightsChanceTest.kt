package dev.opencoach.core.insights

import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.owner.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Random
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * ADR 0008 "Amendment 2026-12-28 (#337)": which mornings every kind of session card compares, and what makes it CLEAR. On the flat history of
 * [InsightsWorld], where a spike of 3 HRV is one SD unless a test says otherwise.
 */
class InsightsChanceTest {
    private val w = InsightsWorld()
    private val first = LocalDate.of(2025, 3, 1)

    /** Twenty weekly days from here end in the last week, so no week without the item is left to tell the weekday from the item. */
    private val twentyWeeksAgo = w.today.minusDays(139)
    private val around6 = listOf(4, 8, 5, 7, 6, 6, 6)

    private fun card(kind: CardKind, type: String = "yoga", world: InsightsWorld = w) = checkNotNull(world.cards().singleOrNull { it.kind == kind && it.typeKey == type })
    private fun InsightCard.effect(metric: EffectMetric, group: GroupKey = groups.first().key) = groups.first { it.key == group }.effects.first { it.metric == metric }
    private fun InsightCard.sd(metric: EffectMetric, group: GroupKey = groups.first().key): Double = checkNotNull(effect(metric, group).effectSd)

    private fun assertNotClear(card: InsightCard) {
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.strength).isEqualTo(Strength.SMALL)
        assertThat(card.headline?.valence).isNull()
        assertThat(card.fixedDays).isFalse()
    }

    /** Seven days of yoga [stride] days apart, each with its own HRV spike the next morning. */
    private fun yoga(stride: Long = 30, hrv: List<Int> = around6, start: LocalDate = first): List<LocalDate> = hrv.mapIndexed { k, up ->
        val day = start.plusDays(k * stride)
        w.session("yoga", day)
        w.spike(day.plusDays(1), hrv = up)
        day
    }

    /** Sleep of [from] up to [until] gets a swing of about [size] seconds, the same for every run. */
    private fun restless(from: LocalDate, until: LocalDate, size: Int = 3000) {
        val r = Random(5)
        generateSequence(from) { it.plusDays(1) }.takeWhile { it < until }.forEach { w.spike(it, sleep = (r.nextGaussian() * size).roundToInt()) }
    }

    // ---- TYPE ----

    @Test
    fun `a card that one week of yoga made clear is not clear any more`() {
        yoga(stride = 1, hrv = listOf(6, 12, 15, 19, 24, 28, 33))
        val card = card(CardKind.TYPE)
        assertThat(card.sampleSize).isEqualTo(7)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("clear on the old bar").isGreaterThan(0.5)
        assertThat(card.effect(EffectMetric.HRV).sameDirection).isEqualTo(7)
        assertNotClear(card)
    }

    @Test
    fun `the mornings before the first session of the type are not compared with`() {
        // a year and a half of quiet nights, and restless ones only before the first session: counted in, they would drown an effect of 1 SD
        restless(w.firstDay, first.minusDays(30))
        w.session("run", w.firstDay.plusDays(20)) // so that those nights are read
        around6.forEachIndexed { k, i ->
            w.session("yoga", first.plusDays(k * 30L))
            w.spike(first.plusDays(k * 30L + 1), sleep = 200 * i)
        }
        val card = card(CardKind.TYPE)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.SLEEP_DURATION)
        assertThat(card.headline?.effectSd).isEqualTo(1.0)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
    }

    @Test
    fun `the morning after an overlapped session of the type is in neither group`() {
        // every other yoga day has a second activity the same evening, and a wild night: no reading of the card and no morning to compare with
        yoga(stride = 60)
        for (k in 0L until 6L) {
            val day = first.plusDays(30 + k * 60)
            w.session("yoga", day)
            w.session(null, day, hour = 18)
            w.spike(day.plusDays(1), hrv = if (k % 2 == 0L) 60 else -50)
        }
        val card = card(CardKind.TYPE)
        assertThat(card.excludedOverlap).isEqualTo(6)
        assertThat(card.effect(EffectMetric.HRV).sampleSize).isEqualTo(7)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
    }

    @Test
    fun `two sessions on one morning count once`() {
        // one night in the week swings a lot, so the bar asks a lot of six mornings; recorded on two devices they are still six
        fun strength(sessions: Int, twice: Boolean): Strength? {
            val world = InsightsWorld()
            val r = Random(11)
            val days = (0 until sessions).map { first.plusDays(it * 11L) }
            val values = mutableMapOf<LocalDate, Int>()
            var d = world.firstDay
            while (d <= world.today) {
                val month = (1L..28L).mapNotNull { values[d.minusDays(it)]?.toDouble() }
                val week = (1L..7L).mapNotNull { values[d.minusDays(it)]?.toDouble() }
                val sd = if (month.size == 28) sqrt(month.sumOf { (it - month.average()) * (it - month.average()) } / 27) else 0.0
                // the morning after a session is always 1.5 SD up
                values[d] = if (d.minusDays(1) in days) (week.average() + 1.5 * sd).roundToInt() else 27_000 + (r.nextGaussian() * 3000).roundToInt()
                d = d.plusDays(1)
            }
            for ((date, seconds) in values) world.edit(date) { it.copy(sleepSeconds = seconds) }
            for (day in days) repeat(if (twice) 2 else 1) { world.session("yoga", day) }
            val card = card(CardKind.TYPE, world = world)
            assertThat(card.effect(EffectMetric.SLEEP_DURATION).sampleSize).describedAs("the card still counts sessions").isEqualTo(sessions * (if (twice) 2 else 1))
            assertThat(card.effect(EffectMetric.SLEEP_DURATION).effectSd).isEqualTo(1.5)
            return card.strength
        }

        assertThat(strength(sessions = 12, twice = false)).describedAs("twelve mornings").isEqualTo(Strength.CLEAR)
        assertThat(strength(sessions = 6, twice = true)).describedAs("twelve sessions on six mornings").isEqualTo(Strength.SMALL)
    }

    @Test
    fun `the largest shown metric loses the headline to a smaller one that is proven`() {
        val days = yoga()
        w.spike(days[2].plusDays(1), rhr = 60) // one morning of +60 and six of nothing: the largest mean by far, and chance
        val card = card(CardKind.TYPE)
        assertThat(card.sd(EffectMetric.RESTING_HR)).isGreaterThan(card.sd(EffectMetric.HRV))
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, 6.0, 2.0, Valence.BETTER))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.sampleSize).isEqualTo(7)
    }

    @Test
    fun `a card on the same weekday every week is clear and says that it may be that day`() {
        yoga(stride = 7, hrv = List(20) { 5 + it % 3 }, start = twentyWeeksAgo)
        val card = card(CardKind.TYPE)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.valence).isEqualTo(Valence.BETTER)
        assertThat(card.fixedDays).isTrue()
    }

    @Test
    fun `a card on days that move through the week is clear without that sentence`() {
        yoga()
        assertThat(card(CardKind.TYPE).strength).isEqualTo(Strength.CLEAR)
        assertThat(card(CardKind.TYPE).fixedDays).isFalse()
    }

    @Test
    fun `sessions mostly on a day that is better anyway give no clear card, as the days could be told apart`() {
        // every Sunday morning is better; yoga on three Saturdays in five and on a Wednesday now and then
        val saturdays = generateSequence(first) { it.plusDays(7) }.takeWhile { it < w.today }.toList()
        assertThat(saturdays.first().dayOfWeek).isEqualTo(DayOfWeek.SATURDAY)
        saturdays.forEachIndexed { i, day ->
            w.spike(day.plusDays(1), hrv = 5 + i % 3)
            if (i % 5 < 3) w.session("yoga", day)
            if (i % 5 == 1) w.session("yoga", day.plusDays(4))
        }
        val card = card(CardKind.TYPE)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("clear on the old bar").isGreaterThan(1.0)
        assertNotClear(card)
    }

    @Test
    fun `a card does not call something better when the mornings without it are proven to be better still`() {
        // Yoga every day, but with a second activity in the evening, so those mornings are in neither group. Left are, a month apart, a day of yoga alone
        // (a little up the next morning) and halfway between them a day without yoga (far up the next morning).
        generateSequence(first) { it.plusDays(1) }.takeWhile { it < w.today }.forEach { day ->
            val n = (day.toEpochDay() - first.toEpochDay()).toInt()
            when (n % 30) {
                0 -> { w.session("yoga", day); w.spike(day.plusDays(1), hrv = 2 + n / 30 % 2) }
                15 -> w.spike(day.plusDays(1), hrv = 9 + n / 30 % 3)
                else -> { w.session("yoga", day); w.session(null, day, hour = 18) }
            }
        }
        val card = card(CardKind.TYPE)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("up, and clear on the old bar").isGreaterThan(0.5)
        assertNotClear(card)
    }

    // ---- RECOVERY ----

    /** Seven runs with this HRV and resting HR on the first and the second morning after. */
    private fun recovery(hrv1: List<Int>, hrv2: List<Int>, rhr1: List<Int> = List(7) { 0 }, rhr2: List<Int> = List(7) { 0 }): InsightCard {
        for (k in 0 until 7) {
            val day = first.plusDays(k * 30L)
            w.session("run", day)
            w.spike(day.plusDays(1), hrv = hrv1[k], rhr = rhr1[k])
            w.spike(day.plusDays(2), hrv = hrv2[k], rhr = rhr2[k])
        }
        return card(CardKind.RECOVERY, "run")
    }

    private val none = List(7) { 0 }
    private val dip = listOf(-9, -7, -11, -8, -10, -9, -9)

    @Test
    fun `a proven dip that is over at the second morning recovers by then`() {
        val card = recovery(dip, none)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_2)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, -9.0, -3.0, Valence.WORSE))
    }

    @Test
    fun `a proven dip that is still there at the second morning is not over within two`() {
        val card = recovery(dip, List(7) { -20 })
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.NOT_WITHIN_2)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
    }

    @Test
    fun `a second metric that is low at the second morning but never proved a dip at the first does not count`() {
        // resting HR: one bad first morning of seven (a mean of half an SD and more, and chance), and high on every second morning
        val card = recovery(dip, none, rhr1 = listOf(0, 0, 0, 30, 0, 0, 0), rhr2 = List(7) { 20 })
        assertThat(card.sd(EffectMetric.RESTING_HR, GroupKey.MORNING_1)).isGreaterThan(0.5)
        assertThat(card.sd(EffectMetric.RESTING_HR, GroupKey.MORNING_2)).isGreaterThan(0.5)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_2)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
    }

    @Test
    fun `a dip that chance explains is no dip, and the card says recovered by the first morning`() {
        val card = recovery(listOf(0, 0, 0, -60, 0, 0, 0), List(7) { -20 })
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("clear on the old bar").isLessThan(-0.5)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_1)
        assertNotClear(card)
    }

    @Test
    fun `a proven gain at the first morning is no dip`() {
        val card = recovery(dip.map { -it }, none)
        assertThat(card.sd(EffectMetric.HRV, GroupKey.MORNING_1)).isEqualTo(3.0)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_1)
        assertNotClear(card)
    }

    @Test
    fun `a dip on the same weekday every week says that it may be that day`() {
        for (k in 0 until 20) {
            val day = twentyWeeksAgo.plusDays(k * 7L)
            w.session("run", day)
            w.spike(day.plusDays(1), hrv = -8 - k % 3)
        }
        val card = card(CardKind.RECOVERY, "run")
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_2)
        assertThat(card.fixedDays).isTrue()
    }

    // ---- TIME_OF_DAY and BACK_TO_BACK ----

    @Test
    fun `evening against morning is not clear when one evening makes the whole difference`() {
        for (k in 0 until 7) {
            w.session("lift", first.plusDays(k * 60L), hour = 8)
            val evening = first.plusDays(30 + k * 60L)
            w.session("lift", evening, hour = 19)
            w.spike(evening.plusDays(1), hrv = if (k == 3) 42 else 0)
        }
        val card = card(CardKind.TIME_OF_DAY, "lift")
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("clear on the old bar").isEqualTo(2.0)
        assertNotClear(card)
    }

    @Test
    fun `an evening and a morning session on their own weekdays give a clear card that may be those days`() {
        for (k in 0 until 20) {
            w.session("lift", first.plusDays(k * 7L), hour = 8)
            val evening = first.plusDays(3 + k * 7L)
            w.session("lift", evening, hour = 19)
            w.spike(evening.plusDays(1), hrv = 5 + k % 3)
        }
        val card = card(CardKind.TIME_OF_DAY, "lift")
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline?.valence).isEqualTo(Valence.BETTER)
        assertThat(card.fixedDays).isTrue()
    }

    @Test
    fun `a second day in a row is compared with single days, so what every session of the type does is no effect of the second day`() {
        around6.forEachIndexed { k, up ->
            val second = first.plusDays(k * 60L)
            w.session("ball", second.minusDays(1), hour = 10)
            w.session("ball", second)
            w.spike(second.plusDays(1), hrv = up)
            val single = first.plusDays(30 + k * 60L)
            w.session("ball", single)
            w.spike(single.plusDays(1), hrv = up)
        }
        val card = card(CardKind.BACK_TO_BACK, "ball")
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.effectSd).describedAs("the second days on their own: clear on the old bar").isEqualTo(2.0)
        assertNotClear(card)
    }

    @Test
    fun `a second day in a row that is always the same weekday gives a clear card that may be that day`() {
        for (k in 0 until 20) {
            val saturday = twentyWeeksAgo.plusDays(k * 7L)
            w.session("ball", saturday)
            w.session("ball", saturday.plusDays(1))
            w.spike(saturday.plusDays(2), hrv = -7 - k % 3)
        }
        val card = card(CardKind.BACK_TO_BACK, "ball")
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline?.metric).isEqualTo(EffectMetric.HRV)
        assertThat(card.headline?.valence).isEqualTo(Valence.WORSE)
        assertThat(card.fixedDays).isTrue()
    }

    @Test
    fun `a card without enough sessions never has fixed days`() {
        yoga(stride = 7, hrv = listOf(5, 6, 7, 5))
        val card = card(CardKind.TYPE)
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.fixedDays).isFalse()
    }
}
