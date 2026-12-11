package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.random.Random

/** ADR 0022 F23 (design D77 section 4): the 7-day line is decided by the server, only after an over-target day, never on fewer than 4 complete days. */
class WeekBalanceTest {
    private val today = LocalDate.parse("2026-12-02")

    /** [eaten] by days back from today (0 = today); [target] every day unless a day is in [noTarget]; days in [partial] are marked not fully logged. */
    private fun balance(
        date: LocalDate,
        eaten: Map<Int, Double>,
        target: Int = 2000,
        noTarget: Set<Int> = emptySet(),
        partial: Set<Int> = emptySet(),
    ): WeekBalance? {
        val days = (0..13).associate { back ->
            val d = today.minusDays(back.toLong())
            d to DayFacts(d, 2600.0, 1700.0, eaten[back], back in partial)
        }
        val targets = (0..13).associate { back -> today.minusDays(back.toLong()) to if (back in noTarget) null else target }
        return WeekBalance.of(date, today, days, targets)
    }

    private val week = (0..6).associateWith { 2000.0 }

    @Test
    fun `an over-target day with a full week shows the total over the 7 days ending that day`() {
        // today 2190 (190 over), the six days before 2000: the sum is +190 over seven counted days.
        val b = balance(today, week + (0 to 2190.0))

        assertThat(b).isEqualTo(WeekBalance(190, 7, today))
    }

    @Test
    fun `the total is negative when the week was under, and the line still shows (facts both ways)`() {
        // today 2190 (+190), the other six days 1700 (-300 each): -1610 -> rounded to 10.
        val b = checkNotNull(balance(today, (0..6).associateWith { 1700.0 } + (0 to 2190.0)))

        assertThat(b.kcal).isEqualTo(-1610)
        assertThat(b.countedDays).isEqualTo(7)
    }

    @Test
    fun `the total is rounded to 10`() {
        val b = checkNotNull(balance(today, week + (0 to 2203.0)))

        assertThat(b.kcal).isEqualTo(200)
    }

    @Test
    fun `rounding is symmetric - halves go away from zero, so 105 and -105 are 110 and -110, 95 and -95 are 100 and -100`() {
        fun total(today0: Double, firstFive: Double, last: Double) =
            checkNotNull(balance(today, (0..4).associateWith { firstFive } + (5 to last) + (6 to firstFive) + (0 to today0))).kcal

        assertThat(checkNotNull(balance(today, week + (0 to 2105.0))).kcal).isEqualTo(110)
        assertThat(checkNotNull(balance(today, week + (0 to 2095.0))).kcal).isEqualTo(100)
        // today +200, five days -50, one day -55 (sum -105) / -45 (sum -95)
        assertThat(total(2200.0, 1950.0, 1945.0)).isEqualTo(-110)
        assertThat(total(2200.0, 1950.0, 1955.0)).isEqualTo(-100)
    }

    @Test
    fun `a day on its target or under it, with no over day yesterday, shows no line`() {
        assertThat(balance(today, week)).isNull() // exactly on the target
        assertThat(balance(today, week + (0 to 1500.0))).isNull()
        assertThat(balance(today.minusDays(3), week + (3 to 1800.0))).isNull()
    }

    @Test
    fun `an over day in the past shows the week ending that day`() {
        val date = today.minusDays(2)
        val b = checkNotNull(balance(date, (2..8).associateWith { 2000.0 } + (2 to 2240.0)))

        assertThat(b.through).isEqualTo(date)
        assertThat(b.kcal).isEqualTo(240)
        assertThat(b.countedDays).isEqualTo(7)
    }

    @Test
    fun `the morning after an over day today shows the week ending yesterday`() {
        // yesterday 2300 (+300), today not over (nothing eaten yet), the five days before 2000.
        val b = balance(today, (1..7).associateWith { 2000.0 } + (1 to 2300.0))

        assertThat(b).isEqualTo(WeekBalance(300, 7, today.minusDays(1)))
    }

    @Test
    fun `the morning after needs yesterday to be over, and a day before yesterday is not enough`() {
        assertThat(balance(today, (1..7).associateWith { 2000.0 } + (2 to 2300.0))).isNull()
    }

    @Test
    fun `a past day after an over day shows nothing, only today carries the morning after`() {
        val date = today.minusDays(1)
        // the day before it was over, it was not
        assertThat(balance(date, (1..8).associateWith { 2000.0 } + (2 to 2300.0))).isNull()
    }

    @Test
    fun `an over today wins over the morning after, the window ends today`() {
        val b = checkNotNull(balance(today, week + (1 to 2300.0) + (0 to 2400.0)))

        assertThat(b.through).isEqualTo(today)
    }

    @Test
    fun `fewer than 4 complete days hide the line, exactly 4 show it with the count`() {
        // today over and complete; the days 1..6 are not fully logged except the ones kept.
        val three = balance(today, week + (0 to 2190.0), partial = setOf(1, 2, 3, 4))
        val four = balance(today, week + (0 to 2190.0), partial = setOf(1, 2, 3))

        assertThat(three).isNull() // today + days 5, 6 = 3
        assertThat(four).isEqualTo(WeekBalance(190, 4, today))
    }

    @Test
    fun `a day without a stored target is not counted`() {
        val b = checkNotNull(balance(today, week + (0 to 2190.0), noTarget = setOf(5, 6)))

        assertThat(b.countedDays).isEqualTo(5)
        assertThat(b.kcal).isEqualTo(190)
        assertThat(balance(today, week + (0 to 2190.0), noTarget = setOf(3, 4, 5, 6))).isNull()
    }

    @Test
    fun `a day with almost nothing logged is not complete and not counted`() {
        // 600 kcal of 2600 burned is below the completeness rule (the day was not fully logged).
        val b = checkNotNull(balance(today, week + (0 to 2190.0) + (3 to 600.0)))

        assertThat(b.countedDays).isEqualTo(6)
        assertThat(b.kcal).isEqualTo(190)
    }

    @Test
    fun `a day without any entry counts as 0 eaten for the over rule and never as over`() {
        assertThat(balance(today, emptyMap())).isNull()
    }

    @Test
    fun `a date after today never has a line`() {
        assertThat(balance(today.plusDays(1), week + (0 to 2190.0))).isNull()
    }

    @Test
    fun `property - the total is the rounded sum over the counted days and the line exists only after an over day`() {
        val r = Random(1202)
        var shown = 0
        var hidden = 0
        repeat(5_000) {
            val eaten = (0..13).associateWith { 1200.0 + r.nextDouble() * 1800.0 }
            val partial = (0..13).filter { r.nextInt(4) == 0 }.toSet()
            val back = r.nextInt(0, 6)
            val date = today.minusDays(back.toLong())
            val b = balance(date, eaten, partial = partial)

            val over = eaten.getValue(back) > 2000.0
            val morningAfter = back == 0 && !over && eaten.getValue(1) > 2000.0
            val through = if (over) back else if (morningAfter) 1 else null
            if (through == null) {
                assertThat(b).isNull()
                hidden++
            } else {
                val counted = (through until through + 7).filter { it !in partial && eaten.getValue(it) >= 0.5 * 2600.0 }
                if (counted.size < 4) {
                    assertThat(b).isNull()
                } else {
                    val sum = counted.sumOf { eaten.getValue(it) - 2000.0 }
                    val shownBalance = checkNotNull(b)
                    assertThat(shownBalance.countedDays).isEqualTo(counted.size)
                    assertThat(shownBalance.through).isEqualTo(today.minusDays(through.toLong()))
                    assertThat(shownBalance.kcal.toDouble()).isBetween(sum - 5.0, sum + 5.0)
                    assertThat(shownBalance.kcal % 10).isZero()
                    shown++
                }
            }
        }
        assertThat(shown).isGreaterThan(300)
        assertThat(hidden).isGreaterThan(300)
    }
}
