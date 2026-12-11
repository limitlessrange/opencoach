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
}
