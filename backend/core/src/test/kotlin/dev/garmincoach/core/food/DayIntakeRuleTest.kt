package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The day intake rule of ADR 0022 section 1: GarminCoach entries, else Garmin's day totals, never both; hidden never counts. */
class DayIntakeRuleTest {
    private fun entry(
        source: FoodSource,
        kcal: Double?,
        protein: Double? = null,
        hidden: Boolean = false,
        invalid: Boolean = false,
        alcohol: Double? = null,
    ) = IntakeEntry(source, kcal, protein, null, null, hidden, invalid, alcohol)

    private val garminDay = GarminTotals(kcal = 2000.0, proteinG = 100.0, carbsG = 200.0, fatG = 70.0)

    @Test
    fun `GarminCoach entries win over Garmin day totals and are never added to them`() {
        val intake = DayIntakeRule.of(
            listOf(entry(FoodSource.QUICK, 400.0, protein = 20.0), entry(FoodSource.OFF, 150.0), entry(FoodSource.GARMIN, 1450.0)),
            garminDay,
        )

        assertThat(intake.source).isEqualTo(IntakeSource.GARMINCOACH)
        assertThat(intake.kcal).isEqualTo(550.0)
        assertThat(intake.proteinG).isEqualTo(20.0)
        assertThat(intake.carbsG).isNull()
    }

    @Test
    fun `alcohol is summed and stays null without any`() {
        val beers = DayIntakeRule.of(
            listOf(
                entry(FoodSource.ESTIMATE, 215.0, alcohol = 19.7), entry(FoodSource.OFF, 130.0, alcohol = 11.7), entry(FoodSource.QUICK, 400.0),
                entry(FoodSource.ESTIMATE, 215.0, alcohol = 19.7, hidden = true),
            ),
            garminDay,
        )
        assertThat(beers.alcoholG).isEqualTo(31.4) // the counted entries that know it; a hidden one and one without do not add

        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.QUICK, 400.0)), garminDay).alcoholG).isNull()
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, 2000.0)), garminDay).alcoholG).isNull()
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, 600.0), entry(FoodSource.GARMIN, 700.0)), null).alcoholG).isNull()
        assertThat(DayIntakeRule.of(emptyList(), null).alcoholG).isNull()
    }

    @Test
    fun `without GarminCoach entries the Garmin day totals are the intake`() {
        val intake = DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, 2000.0)), garminDay)

        assertThat(intake).isEqualTo(DayIntake(IntakeSource.GARMIN, 2000.0, 100.0, 200.0, 70.0))
    }

    @Test
    fun `a hidden or invalid GarminCoach entry does not count, so Garmin takes over`() {
        val intake = DayIntakeRule.of(listOf(entry(FoodSource.QUICK, 400.0, hidden = true), entry(FoodSource.ESTIMATE, 9000.0, invalid = true, hidden = true)), garminDay)

        assertThat(intake.source).isEqualTo(IntakeSource.GARMIN)
        assertThat(intake.kcal).isEqualTo(2000.0)
    }

    @Test
    fun `hidden Garmin items are taken off the Garmin totals, and never below zero`() {
        val items = listOf(entry(FoodSource.GARMIN, 600.0, protein = 30.0, hidden = true), entry(FoodSource.GARMIN, 1400.0, protein = 70.0))

        val intake = DayIntakeRule.of(items, garminDay)

        assertThat(intake.source).isEqualTo(IntakeSource.GARMIN)
        assertThat(intake.kcal).isEqualTo(1400.0)
        assertThat(intake.proteinG).isEqualTo(70.0)
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, 5000.0, hidden = true)), garminDay).source).describedAs("totals minus more than they hold").isEqualTo(IntakeSource.NONE)
    }

    @Test
    fun `an invalid Garmin item is taken off the totals too, an invalid one without kcal changes nothing`() {
        val items = listOf(entry(FoodSource.GARMIN, 9000.0, hidden = true, invalid = true), entry(FoodSource.GARMIN, null, hidden = true, invalid = true))

        assertThat(DayIntakeRule.of(items, GarminTotals(9500.0, null, null, null)).kcal).isEqualTo(500.0)
    }

    @Test
    fun `without usable totals the visible Garmin items are summed, hidden ones excluded`() {
        val items = listOf(entry(FoodSource.GARMIN, 300.0, protein = 10.0), entry(FoodSource.GARMIN, 200.0, protein = 5.0, hidden = true))

        listOf(null, GarminTotals(null, null, null, null), GarminTotals(-5.0, null, null, null)).forEach { totals ->
            val intake = DayIntakeRule.of(items, totals)
            assertThat(intake).describedAs("$totals").isEqualTo(DayIntake(IntakeSource.GARMIN, 300.0, 10.0, null, null))
        }
    }

    @Test
    fun `a day with nothing logged anywhere has no intake`() {
        assertThat(DayIntakeRule.of(emptyList(), null).source).isEqualTo(IntakeSource.NONE)
        assertThat(DayIntakeRule.of(emptyList(), GarminTotals(0.0, 0.0, 0.0, 0.0)).source).describedAs("Garmin 0 kcal").isEqualTo(IntakeSource.NONE)
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, 100.0, hidden = true)), null).source).isEqualTo(IntakeSource.NONE)
    }

    @Test
    fun `a counted GarminCoach entry of 0 kcal is still the intake of the day`() {
        val intake = DayIntakeRule.of(listOf(entry(FoodSource.QUICK, 0.0)), garminDay)

        assertThat(intake.source).isEqualTo(IntakeSource.GARMINCOACH)
        assertThat(intake.kcal).isZero()
    }

    // ------------------------------------------------------------------------------------------------ ADR 0042 section 7: the day's UPF share

    private fun nova(kcal: Double?, group: Int?, source: FoodSource = FoodSource.ESTIMATE, hidden: Boolean = false, invalid: Boolean = false) =
        IntakeEntry(source, kcal, null, null, null, hidden, invalid, novaGroup = group)

    private fun novaOf(vararg entries: IntakeEntry, garmin: GarminTotals? = garminDay) = DayIntakeRule.of(entries.toList(), garmin).nova

    @Test
    fun `the partial reference day is 24 percent at least, with 86 percent of the kcal known`() {
        val day = novaOf(nova(92.0, 1, FoodSource.OFF), nova(139.0, 4), nova(260.0, 1), nova(80.0, null, FoodSource.QUICK))

        assertThat(day).isEqualTo(NovaDay(NovaDayState.PARTIAL, 4, 571.0, 491.0, 139.0, 24, 86))
    }

    @Test
    fun `the full reference day is 35 percent with every kcal known`() {
        val day = novaOf(nova(139.0, 4), nova(260.0, 1))

        assertThat(day).isEqualTo(NovaDay(NovaDayState.FULL, 2, 399.0, 399.0, 139.0, 35, 100))
    }

    @Test
    fun `half way rounds up, a little UPF never reads 0 and a not quite complete day never reads 100`() {
        assertThat(novaOf(nova(1.0, 4), nova(7.0, 1))?.percent).describedAs("1 / 8 = 12.5").isEqualTo(13)
        assertThat(novaOf(nova(2.0, 4), nova(481.0, 1))?.percent).describedAs("2 / 483 = 0.41").isEqualTo(1)
        assertThat(novaOf(nova(481.0, 4), nova(2.0, 1))?.percent).describedAs("481 / 483 = 99.59").isEqualTo(99)
        val almost = novaOf(nova(482.0, 4), nova(1.0, null))
        assertThat(almost?.state).isEqualTo(NovaDayState.PARTIAL)
        assertThat(almost?.knownPercent).describedAs("482 / 483 = 99.79").isEqualTo(99)
        assertThat(almost?.percent).isEqualTo(99)
    }

    @Test
    fun `all UPF is 100 and no UPF is 0 and both are exact, never clamped`() {
        assertThat(novaOf(nova(300.0, 4), nova(100.0, 4))).matches { it?.percent == 100 && it.knownPercent == 100 && it.state == NovaDayState.FULL }
        assertThat(novaOf(nova(300.0, 1), nova(100.0, 2))).matches { it?.percent == 0 && it.upfKcal == 0.0 && it.state == NovaDayState.FULL }
    }

    @Test
    fun `no known group is NONE with percent null and known percent 0`() {
        val day = novaOf(nova(300.0, null), nova(100.0, null, FoodSource.QUICK))

        assertThat(day).isEqualTo(NovaDay(NovaDayState.NONE, 2, 400.0, 0.0, 0.0, null, 0))
    }

    @Test
    fun `a hidden or invalid entry is listed but never counted, and its group moves nothing`() {
        val day = novaOf(nova(100.0, 1), nova(900.0, 4, hidden = true), nova(900.0, 4, invalid = true), nova(900.0, null, hidden = true, invalid = true))

        assertThat(day).isEqualTo(NovaDay(NovaDayState.FULL, 1, 100.0, 100.0, 0.0, 0, 100))
    }

    @Test
    fun `a 0 kcal entry moves nothing whatever its group, and a 0 kcal entry without a group does not make the day partial`() {
        val cola = novaOf(nova(200.0, 1), nova(0.0, 4))
        assertThat(cola).matches { it?.percent == 0 && it.upfKcal == 0.0 && it.counted == 2 }

        val water = novaOf(nova(200.0, 4), nova(0.0, null), nova(null, null))
        assertThat(water).matches { it?.state == NovaDayState.FULL && it.percent == 100 }
    }

    @Test
    fun `a 0 kcal entry alone is NONE even with a group`() {
        assertThat(novaOf(nova(0.0, 4))).matches { it?.state == NovaDayState.NONE && it.percent == null && it.knownPercent == 0 }
    }

    @Test
    fun `a Garmin day and a day without intake have no NOVA block`() {
        assertThat(DayIntakeRule.of(listOf(nova(2000.0, 4, FoodSource.GARMIN)), garminDay).nova).isNull()
        assertThat(DayIntakeRule.of(emptyList(), null).nova).isNull()
        assertThat(DayIntakeRule.of(listOf(nova(500.0, 4, hidden = true)), garminDay).nova).describedAs("Garmin takes over").isNull()
    }

    @Test
    fun `a GARMIN item next to GarminCoach entries is not part of the share`() {
        val day = novaOf(nova(100.0, 4), nova(5000.0, 1, FoodSource.GARMIN))

        assertThat(day).isEqualTo(NovaDay(NovaDayState.FULL, 1, 100.0, 100.0, 100.0, 100, 100))
    }
}
