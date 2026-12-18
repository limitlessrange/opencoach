package dev.opencoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0022 F37: the arithmetic of burned next to eaten, without the service. */
class BurnedAndEatenTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val today = monday

    private fun facts(date: LocalDate, total: Double? = 2600.0, bmr: Double? = 1700.0, intake: Double? = 2400.0, incomplete: Boolean = false) =
        DayFacts(date, total, bmr, intake, incomplete)

    private fun one(f: DayFacts, today: LocalDate = this.today, watch: Boolean = true) = BurnedAndEaten.days(listOf(f), today, watch).single()

    @Test
    fun `a hard training day eaten under half of its burn has a difference once it reaches half of the usual burn (ADR 0022 F38)`() {
        val hard = DayFacts(monday.minusDays(2), 4085.0, 1700.0, 1760.0, incomplete = false, usualBurnKcal = 2700.0)
        val withoutUsual = hard.copy(usualBurnKcal = null)
        val said = withoutUsual.copy(complete = true)

        assertThat(one(hard).balanceKcal).isEqualTo(1760 - 4085)
        assertThat(one(withoutUsual).balanceKcal).describedAs("no usual burn: the day's own total alone, as before").isNull()
        assertThat(one(said).balanceKcal).describedAs("the person said it is complete").isEqualTo(1760 - 4085)
    }

    @Test
    fun `yesterday has no difference until the watch uploaded today`() {
        val waiting = one(facts(monday.minusDays(1)), watch = false)
        val done = one(facts(monday.minusDays(1)), watch = true)

        assertThat(waiting.burned).isEqualTo(DayBurned(2600, 1700, 900)) // both numbers show, only the difference waits
        assertThat(waiting.balanceKcal).isNull()
        assertThat(done.balanceKcal).isEqualTo(-200)
    }

    @Test
    fun `a day before yesterday does not wait for the watch`() {
        assertThat(one(facts(monday.minusDays(2)), watch = false).balanceKcal).isEqualTo(-200)
        assertThat(one(facts(monday.minusDays(9)), watch = false).balanceKcal).isEqualTo(-200)
    }

    @Test
    fun `a complete day has the difference of the numbers shown`() {
        // 2400.4 shows as 2400, 2600.5 shows as 2601: the difference is of those two, -201, not of the raw -200.1.
        val day = one(facts(monday.minusDays(1), total = 2600.5, intake = 2400.4))

        assertThat(day.burned?.kcal).isEqualTo(2601)
        assertThat(day.balanceKcal).isEqualTo(2400 - 2601)
    }

    @Test
    fun `an incomplete day shows both and no difference`() {
        val flagged = one(facts(monday.minusDays(1), incomplete = true))
        val thin = one(facts(monday.minusDays(1), intake = 900.0))

        assertThat(flagged.burned?.kcal).isEqualTo(2600)
        assertThat(flagged.balanceKcal).isNull()
        assertThat(thin.burned?.kcal).isEqualTo(2600)
        assertThat(thin.balanceKcal).isNull()
    }

    @Test
    fun `today has no difference`() {
        val day = one(facts(today))

        assertThat(day.burned?.kcal).isEqualTo(2600)
        assertThat(day.balanceKcal).isNull()
    }

    @Test
    fun `a day without a Garmin value has no difference`() {
        val none = one(facts(monday.minusDays(1), total = null, intake = 2400.0))
        val zero = one(facts(monday.minusDays(1), total = 0.0, intake = 2400.0))

        assertThat(none).isEqualTo(DayBurnedAndEaten(monday.minusDays(1), null, null))
        assertThat(zero.burned).isNull()
        assertThat(zero.balanceKcal).isNull()
    }

    @Test
    fun `a day without intake has no difference`() {
        assertThat(one(facts(monday.minusDays(1), intake = null)).balanceKcal).isNull()
    }

    @Test
    fun `resting and active add up to burned`() {
        // 2600.5 -> 2601 and 1700.4 -> 1700: active is the difference of the rounded numbers (901), not a rounding of 900.1.
        val burned = checkNotNull(one(facts(monday.minusDays(1), total = 2600.5, bmr = 1700.4)).burned)

        assertThat(burned).isEqualTo(DayBurned(2601, 1700, 901))
        assertThat(burned.restingKcal!! + burned.activeKcal!!).isEqualTo(burned.kcal)
    }

    @Test
    fun `resting above burned leaves both out`() {
        val above = checkNotNull(one(facts(monday.minusDays(1), total = 1500.0, bmr = 1700.0)).burned)
        val unknown = checkNotNull(one(facts(monday.minusDays(1), bmr = null)).burned)
        val zero = checkNotNull(one(facts(monday.minusDays(1), bmr = 0.0)).burned)

        assertThat(above).isEqualTo(DayBurned(1500, null, null))
        assertThat(unknown).isEqualTo(DayBurned(2600, null, null))
        assertThat(zero).isEqualTo(DayBurned(2600, null, null))
    }

    /** Eight days Sunday 2026-11-22 .. Sunday 2026-11-29 plus the days of [balances] on the week of Monday [weekStart]. */
    private fun week(weekStart: LocalDate, balances: List<Int?>): List<DayBurnedAndEaten> =
        (0 until 7).map { DayBurnedAndEaten(weekStart.plusDays(it.toLong()), null, balances.getOrNull(it)) }

    @Test
    fun `three counted days give no mean`() {
        val weeks = BurnedAndEaten.weeks(week(monday.minusDays(7), listOf(-500, -500, -500, null, null, null, null)))

        assertThat(weeks).containsExactly(BalanceWeek(monday.minusDays(7), 3, null))
    }

    @Test
    fun `four counted days give a mean rounded to ten, half away from zero`() {
        val up = BurnedAndEaten.weeks(week(monday.minusDays(7), listOf(-100, -100, -100, -105, null, null, null)))
        val down = BurnedAndEaten.weeks(week(monday.minusDays(7), listOf(100, 100, 100, 110, 100, null, null)))
        val negative = BurnedAndEaten.weeks(week(monday.minusDays(7), listOf(-104, -104, -104, -108, null, null, null)))
        val positive = BurnedAndEaten.weeks(week(monday.minusDays(7), listOf(105, 105, 105, 105, null, null, null)))

        assertThat(up.single().meanBalanceKcal).isEqualTo(-100) // -101.25
        assertThat(down.single().meanBalanceKcal).isEqualTo(100) // 102
        assertThat(negative.single().meanBalanceKcal).isEqualTo(-110) // -105: half away from zero (roundToLong would give -100)
        assertThat(positive.single().meanBalanceKcal).isEqualTo(110) // 105
        assertThat(up.single().countedDays).isEqualTo(4)
    }

    @Test
    fun `a week that starts before the range is left out`() {
        // The range starts on a Wednesday: its first Monday is five days later, and the half week before it has no entry.
        val days = (0 until 12).map { DayBurnedAndEaten(monday.minusDays(12).plusDays(it.toLong()), null, -100) }

        val weeks = BurnedAndEaten.weeks(days)

        assertThat(days.first().date.dayOfWeek).isEqualTo(java.time.DayOfWeek.WEDNESDAY)
        assertThat(weeks.map { it.from }).containsExactly(monday.minusDays(7))
        assertThat(weeks.single().countedDays).isEqualTo(7)
    }

    @Test
    fun `the running week is listed with zero counted days and no mean`() {
        val days = week(monday.minusDays(7), listOf(-100, -100, -100, -100, -100, -100, -100)) + listOf(DayBurnedAndEaten(monday, null, null))

        assertThat(BurnedAndEaten.weeks(days)).containsExactly(
            BalanceWeek(monday.minusDays(7), 7, -100),
            BalanceWeek(monday, 0, null),
        )
    }
}
