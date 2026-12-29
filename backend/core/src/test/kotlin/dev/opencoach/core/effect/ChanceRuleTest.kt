package dev.opencoach.core.effect

import dev.opencoach.core.effect.PatternChance.Reading
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** ADR 0008 "Amendment 2026-12-28 (#337)" points 2 and 3 on made-up z values: when a metric counts, and when it may also be the weekday. */
class ChanceRuleTest {
    private val monday = LocalDate.parse("2026-06-01")
    private val halfYear = (0L until 26 * 7).map { monday.plusDays(it) }

    /** Readings on [dates] at [level] of the date, with a small swing that does not follow the weekday, so no group is constant. */
    private fun readings(dates: List<LocalDate>, level: (LocalDate) -> Double) =
        dates.map { Reading(it, level(it) + listOf(0.2, -0.1, -0.2, 0.1, 0.0)[(it.toEpochDay() % 5).toInt()]) }

    private fun split(with: (LocalDate) -> Boolean, level: (LocalDate, Boolean) -> Double): Pair<List<Reading>, List<Reading>> {
        val (w, o) = halfYear.partition(with)
        return readings(w) { level(it, true) } to readings(o) { level(it, false) }
    }

    @Test
    fun `a difference on days that move through the week counts without a word about the weekday`() {
        val (w, o) = split({ it.toEpochDay() % 4 == 0L }) { _, with -> if (with) 1.0 else 0.0 }

        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.YES)
    }

    @Test
    fun `a difference on the same weekday every week counts, but it may be that day`() {
        val (w, o) = split({ it.dayOfWeek == DayOfWeek.TUESDAY }) { _, with -> if (with) 1.0 else 0.0 }

        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.ON_FIXED_DAYS)
    }

    @Test
    fun `a difference that is gone without the weekday does not count when the days could be told apart`() {
        // every other Saturday and now and then a Wednesday; the Saturdays are high with and without
        val with = { d: LocalDate -> (d.dayOfWeek == DayOfWeek.SATURDAY && d.toEpochDay() / 7 % 2 == 0L) || (d.dayOfWeek == DayOfWeek.WEDNESDAY && d.toEpochDay() / 7 % 5 == 0L) }
        val (w, o) = split(with) { d, _ -> if (d.dayOfWeek == DayOfWeek.SATURDAY) 2.0 else 0.0 }

        assertThat(PatternChance.passes(w, o)).describedAs("chance alone does not explain it, the Saturday does").isTrue()
        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.NO)
    }

    @Test
    fun `the weekday tells the groups apart from 80 percent of each group on its own days`() {
        // every Saturday is WITH, plus [others] Wednesdays: the share of the WITH readings on a "with" weekday is 26 / (26 + others). A Saturday is high anyway.
        fun judged(others: Int): Counts {
            val wednesdays = halfYear.filter { it.dayOfWeek == DayOfWeek.WEDNESDAY }.filterIndexed { i, _ -> i % 3 == 0 }.take(others)
            val (w, o) = split({ it.dayOfWeek == DayOfWeek.SATURDAY || it in wednesdays }) { d, _ -> if (d.dayOfWeek == DayOfWeek.SATURDAY) 2.0 else 0.0 }
            assertThat(PatternChance.passes(w, o)).isTrue()
            return ChanceRule.judge(w, o, up = true)
        }

        assertThat(judged(6)).describedAs("26 of 32 is 81%").isEqualTo(Counts.ON_FIXED_DAYS)
        assertThat(judged(7)).describedAs("26 of 33 is 79%").isEqualTo(Counts.NO)
    }

    @Test
    fun `the weekday does not tell the groups apart when too many of the other days fall on the same weekdays`() {
        // WITH is every weekend day but one in four, the other days are only those and the Mondays: 10 to 13 of 36 to 39 of them on a "with" weekday
        val weekend = { d: LocalDate -> d.dayOfWeek >= DayOfWeek.SATURDAY }
        val w = readings(halfYear.filter { weekend(it) && it.toEpochDay() / 7 % 4 != 0L }) { 2.0 }
        val o = readings(halfYear.filter { (weekend(it) && it.toEpochDay() / 7 % 4 == 0L) }) { 2.0 } + readings(halfYear.filter { it.dayOfWeek == DayOfWeek.MONDAY }) { 0.0 }

        assertThat(PatternChance.passes(w, o)).isTrue()
        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.NO)
    }

    @Test
    fun `a difference to the other side than what the card shows does not count`() {
        // the card shows the mean of the WITH group on its own, +0.6; the other days lie at +1.6, so what is proven is lower, not higher
        val (w, o) = split({ it.toEpochDay() % 4 == 0L }) { _, with -> if (with) 0.6 else 1.6 }

        assertThat(PatternChance.passes(w, o)).isTrue()
        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.NO)
        assertThat(ChanceRule.judge(w, o, up = false)).isEqualTo(Counts.YES)
        assertThat(ChanceRule.counting(listOf("m"), { 0.6 }, { w }, { o })).isEmpty()
    }

    /** WITH on every Saturday but the five in [free] at +1; those five Saturdays at [freeSaturday]; every other day at 0. */
    private fun mostSaturdays(freeSaturday: Double): Pair<List<Reading>, List<Reading>> {
        val saturdays = halfYear.filter { it.dayOfWeek == DayOfWeek.SATURDAY }
        val free = saturdays.filterIndexed { i, _ -> i % 5 == 2 }
        assertThat(saturdays.size to free.size).isEqualTo(26 to 5)
        return split({ it in saturdays && it !in free }) { d, with -> if (with) 1.0 else if (d in free) freeSaturday else 0.0 }
    }

    @Test
    fun `a difference that turns to the other side once the weekday is off, and is proven there, does not count`() {
        // better than the other days of the week, but the Saturdays without it are better still
        val (w, o) = mostSaturdays(freeSaturday = 4.0)

        assertThat(PatternChance.passes(w, o)).isTrue()
        val corrected = ChanceRule.withoutWeekday(w + o)
        assertThat(PatternChance.passes(corrected.take(w.size), corrected.drop(w.size))).describedAs("the same weekday proves the opposite").isTrue()
        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.NO)
    }

    @Test
    fun `a difference that turns to the other side once the weekday is off, but is not proven there, may be the weekday`() {
        val (w, o) = mostSaturdays(freeSaturday = 1.3)

        val corrected = ChanceRule.withoutWeekday(w + o)
        assertThat(corrected.take(w.size).map { it.z }.average()).isLessThan(corrected.drop(w.size).map { it.z }.average())
        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.ON_FIXED_DAYS)
    }

    @Test
    fun `chance alone does not count`() {
        val (w, o) = split({ it.toEpochDay() % 4 == 0L }) { d, with -> if (with) listOf(4.0, -3.0)[(d.toEpochDay() / 4 % 2).toInt()] else 0.0 }

        assertThat(ChanceRule.judge(w, o, up = true)).isEqualTo(Counts.NO)
        assertThat(ChanceRule.judge(emptyList(), o, up = true)).isEqualTo(Counts.NO)
    }

    @Test
    fun `the counting metrics keep their order, say which may be the weekday, and leave out what the card shows as less than half`() {
        val moving = split({ it.toEpochDay() % 4 == 0L }) { _, with -> if (with) 1.0 else 0.0 }
        val tuesdays = split({ it.dayOfWeek == DayOfWeek.TUESDAY }) { _, with -> if (with) 1.0 else 0.0 }
        val shown = mapOf("small" to 0.44, "tuesdays" to 1.0, "none" to 1.0, "moving" to 0.46)
        fun side(m: String, with: Boolean): List<Reading> = when (m) {
            "tuesdays" -> if (with) tuesdays.first else tuesdays.second
            "none" -> if (with) moving.second.take(20) else moving.second.drop(20)
            else -> if (with) moving.first else moving.second
        }

        val counting = ChanceRule.counting(shown.keys.toList(), { shown.getValue(it) }, { side(it, true) }, { side(it, false) })

        assertThat(counting.entries.map { it.key to it.value }).containsExactly("tuesdays" to Counts.ON_FIXED_DAYS, "moving" to Counts.YES)
    }

    @Test
    fun `without the weekday every weekday has the same mean, and the mean of all stays`() {
        val all = readings(halfYear) { it.dayOfWeek.value.toDouble() }

        val corrected = ChanceRule.withoutWeekday(all)

        assertThat(corrected.map { it.date }).isEqualTo(all.map { it.date })
        for ((day, same) in corrected.groupBy { it.date.dayOfWeek }) {
            assertThat(same.map { it.z }.average()).describedAs("$day").isCloseTo(all.map { it.z }.average(), org.assertj.core.data.Offset.offset(1e-9))
        }
    }

    // ---- one group against zero (ADR 0034 section 19.10) ----

    @Test
    fun `a mean of one group is away from zero from five values and past the bar for that few`() {
        val values = listOf(-6.0, -7.0, -9.0, -7.0, -8.0)

        assertThat(PatternChance.awayFromZero(values)).isTrue()
        assertThat(PatternChance.awayFromZero(values.take(4))).describedAs("four").isFalse()
        assertThat(PatternChance.awayFromZero(List(5) { -6.0 })).describedAs("no spread").isFalse()
        // mean 1, sd 0.5, so |mean| / se = 2 sqrt(5) = 4.5 with 4 degrees of freedom (T 7.17) and 6.9 at eleven degrees with 12 values (T about 4)
        assertThat(PatternChance.awayFromZero(listOf(0.5, 0.75, 1.0, 1.25, 1.5).map { 1 + (it - 1) * 1.265 })).isFalse()
        assertThat(PatternChance.awayFromZero(List(12) { if (it % 2 == 0) 0.52 else 1.48 })).isTrue()
    }
}
