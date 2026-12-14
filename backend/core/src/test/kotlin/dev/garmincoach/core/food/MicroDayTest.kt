package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The [micro] row of a day that must have a micros block. */
internal fun MicroDay?.nutrient(micro: Micro): MicroNutrientDay = checkNotNull(this) { "the day has no micros block" }.nutrients.single { it.micro == micro }

/** ADR 0041 sections 6 and 7: the day block of micronutrients and its place in [DayIntakeRule]. */
class MicroDayTest {
    private fun entry(source: FoodSource, micros: Micros?, hidden: Boolean = false, invalid: Boolean = false, kcal: Double = 100.0) =
        IntakeEntry(source, kcal, null, null, null, hidden, invalid, null, micros)

    private fun micros(vararg pairs: Pair<Micro, Double>) = Micros(mapOf(*pairs))

    private val garmin = GarminTotals(2000.0, 100.0, 200.0, 70.0)

    @Test
    fun `counted, withAny and known per nutrient, sums over the entries that know it`() {
        val day = DayIntakeRule.of(
            listOf(
                entry(FoodSource.ESTIMATE, micros(Micro.VITAMIN_C to 20.5, Micro.IRON to 2.0)),
                entry(FoodSource.OFF, micros(Micro.VITAMIN_C to 10.25)),
                entry(FoodSource.QUICK, null),
            ),
            garmin,
        ).micros

        assertThat(day).isNotNull
        assertThat(day?.counted).isEqualTo(3)
        assertThat(day?.withAny).isEqualTo(2)
        assertThat(day?.nutrients?.map { it.micro }).containsExactlyElementsOf(Micro.entries)
        assertThat(day.nutrient(Micro.VITAMIN_C)).matches { it.amount == 30.75 && it.known == 2 }
        assertThat(day.nutrient(Micro.IRON)).matches { it.amount == 2.0 && it.known == 1 }
        assertThat(day.nutrient(Micro.ZINC)).matches { it.amount == null && it.known == 0 && it.percent == null }
    }

    @Test
    fun `the amount has two decimals and a known zero is a known amount`() {
        val day = DayIntakeRule.of(
            listOf(entry(FoodSource.ESTIMATE, micros(Micro.VITAMIN_B2 to 0.123, Micro.SALT to 0.0)), entry(FoodSource.ESTIMATE, micros(Micro.VITAMIN_B2 to 0.1111))),
            null,
        ).micros

        assertThat(day.nutrient(Micro.VITAMIN_B2).amount).isEqualTo(0.23)
        assertThat(day.nutrient(Micro.SALT)).matches { it.amount == 0.0 && it.known == 1 && it.percent == 0 }
    }

    @Test
    fun `percent is the amount over the reference, whole, half rounded up`() {
        // 310 of 800 mg calcium = 38.75 %: 39
        val day = DayIntakeRule.of(listOf(entry(FoodSource.ESTIMATE, micros(Micro.CALCIUM to 310.0, Micro.SALT to 7.5, Micro.VITAMIN_C to 80.0))), null).micros

        assertThat(day.nutrient(Micro.CALCIUM).percent).isEqualTo(39)
        assertThat(day.nutrient(Micro.SALT)).matches { it.percent == 125 && it.kind == ReferenceKind.MAX && it.reference == 6.0 }
        assertThat(day.nutrient(Micro.VITAMIN_C).percent).isEqualTo(100)
    }

    @Test
    fun `a hidden or an invalid entry is not counted and adds nothing`() {
        val day = DayIntakeRule.of(
            listOf(
                entry(FoodSource.ESTIMATE, micros(Micro.IRON to 3.0)),
                entry(FoodSource.ESTIMATE, micros(Micro.IRON to 5.0), hidden = true),
                entry(FoodSource.ESTIMATE, micros(Micro.IRON to 7.0), invalid = true, hidden = true),
            ),
            null,
        ).micros

        assertThat(day?.counted).isEqualTo(1)
        assertThat(day.nutrient(Micro.IRON)).matches { it.amount == 3.0 && it.known == 1 }
    }

    @Test
    fun `an entry without any known micro counts but is not withAny, a day of such entries has none known`() {
        val day = DayIntakeRule.of(listOf(entry(FoodSource.QUICK, null), entry(FoodSource.MEALIE, null)), null).micros

        assertThat(day?.counted).isEqualTo(2)
        assertThat(day?.withAny).isZero()
        assertThat(day?.nutrients).allMatch { it.amount == null && it.known == 0 }
    }

    @Test
    fun `a Garmin day and a day without intake have no micros block`() {
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, null, kcal = 2000.0)), garmin).micros).isNull()
        assertThat(DayIntakeRule.of(listOf(entry(FoodSource.GARMIN, null, kcal = 600.0)), null).micros).isNull() // Garmin items summed, no totals
        assertThat(DayIntakeRule.of(emptyList(), null).micros).isNull()
        assertThat(DayIntakeRule.of(emptyList(), null).source).isEqualTo(IntakeSource.NONE)
    }

    @Test
    fun `micros never change the totals of the day`() {
        val with = DayIntakeRule.of(listOf(entry(FoodSource.ESTIMATE, micros(Micro.IRON to 3.0))), null)
        val without = DayIntakeRule.of(listOf(entry(FoodSource.ESTIMATE, null)), null)

        assertThat(with.copy(micros = null)).isEqualTo(without.copy(micros = null))
    }
}
