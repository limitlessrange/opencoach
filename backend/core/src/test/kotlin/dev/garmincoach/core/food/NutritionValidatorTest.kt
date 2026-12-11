package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.random.Random

/**
 * S1 (ADR 0022 section 2). The property test has its own oracle: ADR text transcribed to exact decimal arithmetic on
 * values generated as tenths, with no call into the validator's helpers or constants. Named cases below pin the edges.
 */
class NutritionValidatorTest {
    private fun candidate(
        name: String? = "Brood",
        amount: Double? = 70.0,
        unit: FoodUnit = FoodUnit.GRAM,
        kcal: Double? = 170.0,
        protein: Double? = 7.0,
        carbs: Double? = 28.0,
        fat: Double? = 2.0,
        alcohol: Double? = null,
    ) = NutritionCandidate(name, amount, unit, kcal, protein, carbs, fat, alcohol)

    private fun field(c: NutritionCandidate) = NutritionValidator.validate(c)?.field

    // --- the oracle (ADR 0022 section 2, in the test's own words) ---

    /** A value in tenths, so BigDecimal sees exactly what the Double prints as. */
    private class Tenths(val tenths: Int?) {
        val double: Double? get() = tenths?.let { it / 10.0 }
        val exact: BigDecimal? get() = tenths?.let { BigDecimal(it).movePointLeft(1) }
    }

    private class Case(
        val name: String?, val amount: Tenths, val unit: FoodUnit, val kcal: Tenths, val protein: Tenths, val carbs: Tenths, val fat: Tenths,
        val alcohol: Tenths = Tenths(null),
    ) {
        fun candidate() = NutritionCandidate(name, amount.double, unit, kcal.double, protein.double, carbs.double, fat.double, alcohol.double)

        /** The energy of the macros and the alcohol (4/4/9/7), alcohol unknown counted as 0; null when a macro is unknown. */
        fun macroEnergy(): BigDecimal? {
            val p = protein.exact
            val c = carbs.exact
            val f = fat.exact
            if (p == null || c == null || f == null) return null
            return BigDecimal(4) * p + BigDecimal(4) * c + BigDecimal(9) * f + BigDecimal(7) * (alcohol.exact ?: BigDecimal.ZERO)
        }

        /** The wire name of the first rule the ADR text violates, in the order it lists them, or null when valid. */
        fun oracleField(): String? {
            val n = name.orEmpty()
            if (n.codePointCount(0, n.length) > 120) return "name"
            if (n.any { it.code < 0x20 || it.code in 0x7F..0x9F }) return "name"
            val limit = if (unit == FoodUnit.SERVING) BigDecimal(20) else BigDecimal(3000)
            val a = checkNotNull(amount.exact)
            if (a <= BigDecimal.ZERO || a > limit) return "amount"
            val k = checkNotNull(kcal.exact)
            if (k < BigDecimal.ZERO || k > BigDecimal(3000)) return "kcal"
            val macros = listOf(protein.exact, carbs.exact, fat.exact)
            for ((label, v) in listOf("protein", "carbs", "fat").zip(macros)) if (v != null && v < BigDecimal.ZERO) return label
            val allowed = maxOf(BigDecimal(20), k.multiply(BigDecimal("0.15")))
            alcohol.exact?.let { al ->
                if (al < BigDecimal.ZERO) return "alcohol"
                if (BigDecimal(7) * al > k + allowed) return "alcohol"
            }
            val energy = macroEnergy()
            if (energy != null && (energy - k).abs() > allowed) return "macros"
            return null
        }
    }

    private fun randomCase(random: Random): Case {
        fun tenths(low: Int, high: Int, unknownOneIn: Int = 0) =
            Tenths(if (unknownOneIn > 0 && random.nextInt(unknownOneIn) == 0) null else random.nextInt(low, high))
        val unit = FoodUnit.entries[random.nextInt(FoodUnit.entries.size)]
        val kcal = random.nextInt(-100, 32_000)
        // About half of the cases are built to be near the energy balance: macros that add up to kcal, then nudged.
        val balanced = random.nextBoolean()
        val protein = random.nextInt(0, 800)
        val carbs = random.nextInt(0, 800)
        // All three in tenths: fat tenths = (kcal tenths - 4 * protein tenths - 4 * carbs tenths) / 9, then nudged around the tolerance.
        val fatFromRest = ((kcal - 4 * protein - 4 * carbs) / 9).coerceAtLeast(0)
        val nudge = random.nextInt(-40, 40)
        val name = when (random.nextInt(8)) {
            0 -> "x".repeat(random.nextInt(115, 126))
            1 -> "tab\there"
            2 -> "line\nbreak"
            3 -> "\u0085next-line"
            4 -> null
            else -> "Volkoren brood"
        }
        return Case(
            name = name,
            amount = tenths(-50, 32_000),
            unit = unit,
            kcal = Tenths(kcal),
            protein = if (balanced) Tenths(protein) else tenths(-30, 900, unknownOneIn = 4),
            carbs = if (balanced) Tenths(carbs) else tenths(-30, 900, unknownOneIn = 4),
            fat = if (balanced) Tenths(fatFromRest + nudge) else tenths(-30, 900, unknownOneIn = 4),
            // Alcohol is unknown in half of the cases; otherwise from slightly negative up to 60 g, so both its own rule and the balance bite.
            alcohol = if (random.nextBoolean()) Tenths(null) else tenths(-30, 600),
        )
    }

    @Test
    fun `property, over random entries with edge values the validator accepts exactly what the independent oracle accepts`() {
        var valid = 0
        var invalid = 0
        for (seed in 0 until 20_000) {
            val case = randomCase(Random(seed))
            val violation = NutritionValidator.validate(case.candidate())
            assertThat(violation?.field?.wire).describedAs("seed $seed: ${case.candidate()} -> $violation").isEqualTo(case.oracleField())
            if (violation == null) valid++ else invalid++
        }
        // Non-vacuity: both outcomes are common, so the oracle is not agreeing about one trivial answer.
        assertThat(valid).isGreaterThan(1_000)
        assertThat(invalid).isGreaterThan(1_000)
    }

    @Test
    fun `property, converted source nutrition is the oracle's verdict except that a macros-only failure is kept with unknown macros (ADR 0022 F6)`() {
        var kept = 0
        var rejected = 0
        for (seed in 0 until 20_000) {
            val case = randomCase(Random(seed))
            val expected = case.oracleField()
            val verdict = NutritionValidator.check(case.candidate(), NutritionOrigin.CONVERTED)
            val describe = "seed $seed: ${case.candidate()} -> $verdict"
            assertThat(verdict.violation?.field?.wire).describedAs(describe).isEqualTo(expected.takeIf { it != "macros" })
            assertThat(verdict.macrosUnknown).describedAs(describe).isEqualTo(expected == "macros")
            if (expected == "macros") kept++ else if (expected != null) rejected++
        }
        assertThat(kept).isGreaterThan(500)
        assertThat(rejected).isGreaterThan(1_000)
    }

    @Test
    fun `a 330 ml beer of 142 kcal with 1,65 g protein, 11,9 g carbs and no fat is kept as converted with unknown macros and rejected as entered`() {
        val beer = candidate(name = "Pils", amount = 330.0, unit = FoodUnit.MILLILITRE, kcal = 142.0, protein = 1.65, carbs = 11.9, fat = 0.0)
        assertThat(NutritionValidator.check(beer, NutritionOrigin.CONVERTED)).isEqualTo(NutritionVerdict(null, macrosUnknown = true))
        assertThat(NutritionValidator.check(beer, NutritionOrigin.ENTERED).violation?.field).isEqualTo(NutritionField.MACROS)
    }

    // ADR 0022 F27.8: a 500 ml 5 % pils is kcal 215, protein 2.5, carbs 18, fat 0 and 19.7 g alcohol (4*2.5 + 4*18 + 7*19.7 = 219.9).
    private val pils = candidate(name = "Pils", amount = 500.0, unit = FoodUnit.MILLILITRE, kcal = 215.0, protein = 2.5, carbs = 18.0, fat = 0.0, alcohol = 19.7)

    @Test
    fun `a pils with its alcohol balances`() {
        assertThat(NutritionValidator.validate(pils)).isNull()
        assertThat(NutritionValidator.check(pils, NutritionOrigin.ESTIMATED)).isEqualTo(NutritionVerdict(null))
    }

    @Test
    fun `a pils without alcohol is rejected when entered and kept kcal-only when estimated`() {
        val without = pils.copy(alcoholG = null)
        assertThat(NutritionValidator.validate(without)?.field).isEqualTo(NutritionField.MACROS)
        assertThat(NutritionValidator.check(without, NutritionOrigin.ESTIMATED)).isEqualTo(NutritionVerdict(null, macrosUnknown = true))
    }

    @Test
    fun `negative alcohol is refused`() {
        assertThat(NutritionValidator.validate(pils.copy(alcoholG = -0.1))?.field).isEqualTo(NutritionField.ALCOHOL)
        assertThat(NutritionValidator.validate(pils.copy(alcoholG = Double.NaN))?.field).isEqualTo(NutritionField.ALCOHOL)
    }

    @Test
    fun `more alcohol energy than kcal is refused`() {
        // 7 * 40 = 280 kcal against 215 + max(20, 32.25) = 247.25: refused as alcohol, before the balance is looked at.
        assertThat(NutritionValidator.validate(pils.copy(alcoholG = 40.0))?.field).isEqualTo(NutritionField.ALCOHOL)
        // The same alcohol on a drink with enough kcal passes its own rule: the line is kcal + tolerance (7 * 35 = 245 <= 247.25).
        assertThat(NutritionValidator.validate(pils.copy(alcoholG = 35.0, proteinG = null))).isNull()
    }

    @Test
    fun `an estimated drink whose kcal are above its macro energy is kept with unknown macros (ADR 0022 F16)`() {
        // Three half litres of a 5 % lager, as the model estimates it: the alcohol (about 60 g, 7 kcal/g) is in the kcal only.
        val beer = candidate(name = "Bud bier", amount = 1500.0, unit = FoodUnit.MILLILITRE, kcal = 615.0, protein = 6.0, carbs = 54.0, fat = 0.0)
        assertThat(NutritionValidator.check(beer, NutritionOrigin.ESTIMATED)).isEqualTo(NutritionVerdict(null, macrosUnknown = true))
        assertThat(NutritionValidator.check(beer, NutritionOrigin.ENTERED).violation?.field).isEqualTo(NutritionField.MACROS)
        // Every other rule still rejects an estimate.
        assertThat(NutritionValidator.check(beer.copy(kcal = 3500.0), NutritionOrigin.ESTIMATED).violation?.field).isEqualTo(NutritionField.KCAL)
        assertThat(NutritionValidator.check(beer.copy(amount = 4000.0), NutritionOrigin.ESTIMATED).violation?.field).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `an estimate whose macros carry more energy than its kcal stays rejected, unlike a converted product`() {
        val sweet = candidate(name = "Suikervrij snoep", amount = 40.0, kcal = 110.0, protein = 0.5, carbs = 36.0, fat = 0.2)
        assertThat(NutritionValidator.check(sweet, NutritionOrigin.ESTIMATED).violation?.field).isEqualTo(NutritionField.MACROS)
        assertThat(NutritionValidator.check(sweet, NutritionOrigin.CONVERTED).macrosUnknown).isTrue()
    }

    @Test
    fun `property, an estimate is the oracle's verdict except that kcal above the macro energy is kept with unknown macros`() {
        var kept = 0
        var rejected = 0
        for (seed in 0 until 20_000) {
            val case = randomCase(Random(seed))
            val candidate = case.candidate()
            val expected = case.oracleField()
            val energy = case.macroEnergy()
            val kcal = candidate.kcal
            val above = energy != null && kcal != null && BigDecimal.valueOf(kcal) > energy
            val keptAsUnknown = expected == "macros" && above
            val verdict = NutritionValidator.check(candidate, NutritionOrigin.ESTIMATED)
            val describe = "seed $seed: $candidate -> $verdict"
            assertThat(verdict.violation?.field?.wire).describedAs(describe).isEqualTo(expected.takeIf { !keptAsUnknown })
            assertThat(verdict.macrosUnknown).describedAs(describe).isEqualTo(keptAsUnknown)
            if (keptAsUnknown) kept++ else if (expected != null) rejected++
        }
        assertThat(kept).isGreaterThan(200)
        assertThat(rejected).isGreaterThan(1_000)
    }

    @Test
    fun `a polyol sweet whose kcal are far below its carbs is kept as converted, but any other rule still rejects it`() {
        val sweet = candidate(name = "Suikervrij snoep", amount = 40.0, kcal = 110.0, protein = 0.5, carbs = 36.0, fat = 0.2)
        assertThat(NutritionValidator.check(sweet, NutritionOrigin.CONVERTED)).isEqualTo(NutritionVerdict(null, macrosUnknown = true))
        assertThat(NutritionValidator.check(sweet.copy(kcal = 3500.0), NutritionOrigin.CONVERTED).violation?.field).isEqualTo(NutritionField.KCAL)
        assertThat(NutritionValidator.check(sweet.copy(amount = 0.0), NutritionOrigin.CONVERTED).violation?.field).isEqualTo(NutritionField.AMOUNT)
        assertThat(NutritionValidator.check(sweet.copy(fatG = -1.0), NutritionOrigin.CONVERTED).violation?.field).isEqualTo(NutritionField.FAT)
    }

    @Test
    fun `property, the energy balance boundary is exact, max(20, 15 percent) on both sides`() {
        // kcal 100: allowed 20, so 4p = 120 is exactly on the edge and 120.1 is out; kcal 1000: allowed 150.
        assertThat(field(candidate(kcal = 100.0, protein = 30.0, carbs = 0.0, fat = 0.0))).describedAs("gap 20").isNull()
        assertThat(field(candidate(kcal = 100.0, protein = 30.1, carbs = 0.0, fat = 0.0))).describedAs("gap 20.4").isEqualTo(NutritionField.MACROS)
        assertThat(field(candidate(kcal = 1000.0, protein = 287.5, carbs = 0.0, fat = 0.0))).describedAs("gap 150").isNull()
        assertThat(field(candidate(kcal = 1000.0, protein = 287.6, carbs = 0.0, fat = 0.0))).describedAs("gap 150.4").isEqualTo(NutritionField.MACROS)
        assertThat(field(candidate(kcal = 1000.0, protein = 212.5, carbs = 0.0, fat = 0.0))).describedAs("gap -150").isNull()
        assertThat(field(candidate(kcal = 1000.0, protein = 212.4, carbs = 0.0, fat = 0.0))).describedAs("gap -150.4").isEqualTo(NutritionField.MACROS)
    }

    @Test
    fun `a plain entry is valid and unknown macros skip the energy balance`() {
        assertThat(NutritionValidator.validate(candidate())).isNull()
        assertThat(NutritionValidator.validate(candidate(kcal = 3000.0, protein = null, carbs = 1.0, fat = 1.0))).isNull()
        assertThat(NutritionValidator.validate(candidate(kcal = 0.0, protein = null, carbs = null, fat = null))).isNull()
    }

    @Test
    fun `each rule names its field`() {
        assertThat(field(candidate(kcal = -0.1, protein = null))).isEqualTo(NutritionField.KCAL)
        assertThat(field(candidate(kcal = 3000.1, protein = null))).isEqualTo(NutritionField.KCAL)
        assertThat(field(candidate(kcal = null))).isEqualTo(NutritionField.KCAL)
        assertThat(field(candidate(kcal = Double.NaN))).isEqualTo(NutritionField.KCAL)
        assertThat(field(candidate(protein = -1.0))).isEqualTo(NutritionField.PROTEIN)
        assertThat(field(candidate(carbs = -1.0))).isEqualTo(NutritionField.CARBS)
        assertThat(field(candidate(fat = -1.0))).isEqualTo(NutritionField.FAT)
        assertThat(field(candidate(fat = Double.POSITIVE_INFINITY))).isEqualTo(NutritionField.FAT)
        assertThat(field(candidate(kcal = 100.0, protein = 50.0, carbs = 50.0, fat = 50.0))).isEqualTo(NutritionField.MACROS)
        assertThat(NutritionField.entries.map { it.wire }).containsExactlyInAnyOrder("name", "amount", "kcal", "protein", "carbs", "fat", "alcohol", "macros", "brand", "barcode") // brand and barcode only come from the own-product form (ADR 0022 F28.2), never from S1
        assertThat(field(candidate(amount = 0.0))).isEqualTo(NutritionField.AMOUNT)
        assertThat(field(candidate(amount = null))).isEqualTo(NutritionField.AMOUNT)
        assertThat(field(candidate(amount = 3000.1))).isEqualTo(NutritionField.AMOUNT)
        assertThat(field(candidate(amount = 3000.0))).isNull()
        assertThat(field(candidate(amount = 20.5, unit = FoodUnit.SERVING))).isEqualTo(NutritionField.AMOUNT)
        assertThat(field(candidate(amount = 20.0, unit = FoodUnit.SERVING))).isNull()
        assertThat(field(candidate(amount = 2500.0, unit = FoodUnit.MILLILITRE))).isNull()
        assertThat(field(candidate(name = "x".repeat(121)))).isEqualTo(NutritionField.NAME)
        assertThat(field(candidate(name = "x".repeat(120)))).isNull()
        assertThat(field(candidate(name = "a\u0000b"))).isEqualTo(NutritionField.NAME)
        assertThat(field(candidate(name = null))).isNull()
    }
}
