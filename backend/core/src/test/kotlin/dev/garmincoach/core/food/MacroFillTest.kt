package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.random.Random

/**
 * ADR 0022 F32.4 and F32.7: [MacroFill], the pure split of a known kcal over empty macros. The property test's oracle works in
 * integer tenths (tenth-grams, tenth-kcal) and never calls the code under test.
 */
class MacroFillTest {
    private fun entry(
        kcal: Double? = 215.0, protein: Double? = null, carbs: Double? = null, fat: Double? = null, alcohol: Double? = null,
        source: FoodSource = FoodSource.QUICK, name: String = "Bier", amount: Double = 1.0, unit: FoodUnit = FoodUnit.SERVING,
        hidden: Boolean = false, invalid: Boolean = false,
    ) = FoodEntry(
        1, LocalDate.of(2026, 12, 6), FoodSlot.SNACK, source, name, amount, unit, kcal, protein, carbs, fat, null, null, null, hidden, invalid,
        alcoholG = alcohol,
    )

    private fun item(protein: Double?, carbs: Double?, fat: Double?, alcohol: Double? = null, kcal: Double = 100.0) =
        EstimatedItem("Bier", 1.0, FoodUnit.SERVING, kcal, protein, carbs, fat, alcoholG = alcohol)

    private fun estimate(vararg items: EstimatedItem, dropped: Int = 0) = FoodEstimate(items.toList(), dropped)

    // ------------------------------------------------------------------------------------------------ the rule

    @Test
    fun `a beer of 215 kcal with protein, carbs and alcohol from the coach is split to fit 215`() {
        // The coach explains 316 kcal (12 + 108 + 0 + 196); the known 215 is the truth, so every value is scaled by 215 / 316.
        val filled = MacroFill.fill(entry(), estimate(item(3.0, 27.0, 0.0, 28.0, kcal = 316.0)))

        assertThat(filled).isEqualTo(MacroFilled(2.0, 18.4, 0.0, 19.1, listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT, MacroField.ALCOHOL)))
        // 4*2.0 + 4*18.4 + 9*0.0 + 7*19.1 = 215.3: within S1's tolerance of the known 215
        assertThat(NutritionValidator.validate(NutritionCandidate("Bier", 1.0, FoodUnit.SERVING, 215.0, 2.0, 18.4, 0.0, 19.1))).isNull()
    }

    @Test
    fun `an estimate that explains less than half or more than twice the known kcal is refused`() {
        // 570 kcal explained for a known 215: s = 0.377
        assertThat(MacroFill.fill(entry(), estimate(item(20.0, 100.0, 10.0)))).isNull()
        // 57 kcal explained for a known 215: s = 3.77
        assertThat(MacroFill.fill(entry(), estimate(item(2.0, 10.0, 1.0)))).isNull()
        // exactly on the band: s = 0.5 (430 kcal explained) and s = 2 (107.5 kcal explained) both count; 9.25 rounds half up
        assertThat(MacroFill.fill(entry(), estimate(item(18.5, 80.0, 4.0)))).isEqualTo(MacroFilled(9.3, 40.0, 2.0, null, listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT)))
        assertThat(MacroFill.fill(entry(), estimate(item(4.0, 15.0, 3.5)))).isEqualTo(MacroFilled(8.0, 30.0, 7.0, null, listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT)))
    }

    @Test
    fun `a partial fill never exceeds the kcal`() {
        // the coach does not know the carbs: protein and fat are taken as estimated, only while the energy fits kcal + max(20, 15%) = 345
        val onBound = MacroFill.fill(entry(kcal = 300.0), estimate(item(79.5, null, 3.0)))
        assertThat(onBound).isEqualTo(MacroFilled(79.5, null, 3.0, null, listOf(MacroField.PROTEIN, MacroField.FAT)))
        assertThat(MacroFill.fill(entry(kcal = 300.0), estimate(item(79.75, null, 3.0)))).isNull() // 346 kcal
        assertThat(MacroFill.fill(entry(kcal = 300.0), estimate(item(100.0, null, 30.0)))).isNull()
    }

    @Test
    fun `a known macro is never changed`() {
        val filled = MacroFill.fill(entry(kcal = 400.0, protein = 10.0), estimate(item(99.0, 40.0, 10.0, kcal = 400.0)))

        // 40 kcal known, 250 kcal estimated for carbs and fat: s = 360 / 250 = 1.44
        assertThat(filled).isEqualTo(MacroFilled(10.0, 57.6, 14.4, null, listOf(MacroField.CARBS, MacroField.FAT)))
    }

    @Test
    fun `an estimate with a dropped item, no item or no macro it knows is refused`() {
        assertThat(MacroFill.fill(entry(), estimate(item(3.0, 27.0, 0.0), dropped = 1))).isNull()
        assertThat(MacroFill.fill(entry(), estimate())).isNull()
        assertThat(MacroFill.fill(entry(), estimate(item(null, null, null)))).isNull()
        // a macro is known only when every item knows it
        assertThat(MacroFill.fill(entry(kcal = 300.0), estimate(item(10.0, 20.0, 5.0), item(null, 20.0, 5.0)))).isEqualTo(MacroFilled(null, 40.0, 10.0, null, listOf(MacroField.CARBS, MacroField.FAT)))
    }

    @Test
    fun `all macros known after the fill with nothing to scale needs the kcal to agree with the zeros`() {
        // the coach says fat 0 and carbs 0: the entry's known protein explains 40 of 200 kcal, the other 160 are not explained
        assertThat(MacroFill.fill(entry(kcal = 200.0, protein = 10.0), estimate(item(null, 0.0, 0.0)))).isNull()
        assertThat(MacroFill.fill(entry(kcal = 45.0, protein = 10.0), estimate(item(null, 0.0, 0.0)))).isEqualTo(MacroFilled(10.0, 0.0, 0.0, null, listOf(MacroField.CARBS, MacroField.FAT)))
    }

    @Test
    fun `only QUICK and ESTIMATE entries that are counted and have an unknown macro are eligible`() {
        assertThat(MacroFill.eligible(entry())).isTrue()
        assertThat(MacroFill.eligible(entry(source = FoodSource.ESTIMATE, protein = 1.0, carbs = 2.0))).isTrue()
        for (source in listOf(FoodSource.OFF, FoodSource.OWN, FoodSource.PLANNED, FoodSource.MEALIE, FoodSource.GARMIN)) assertThat(MacroFill.eligible(entry(source = source))).isFalse()
        assertThat(MacroFill.eligible(entry(protein = 1.0, carbs = 2.0, fat = 3.0))).isFalse()
        assertThat(MacroFill.eligible(entry(hidden = true))).isFalse()
        assertThat(MacroFill.eligible(entry(invalid = true))).isFalse()
        assertThat(MacroFill.eligible(entry(name = " "))).isFalse()
        assertThat(MacroFill.eligible(entry(kcal = null))).isFalse()
    }

    @Test
    fun `a several-item estimate sums alcohol with a missing item as none`() {
        // alcohol 10 from the second item, none (null) from the first: the sum is 10; energy 275 for a known 300, s = 300 / 275
        val filled = MacroFill.fill(entry(kcal = 300.0), estimate(item(10.0, 20.0, 5.0, null), item(0.0, 10.0, 0.0, 10.0)))

        assertThat(filled).isEqualTo(MacroFilled(10.9, 32.7, 5.5, 10.9, listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT, MacroField.ALCOHOL)))
    }

    @Test
    fun `an ESTIMATE entry with a blank name is not eligible`() {
        assertThat(MacroFill.eligible(entry(source = FoodSource.ESTIMATE, name = "   "))).isFalse()
        assertThat(MacroFill.eligible(entry(source = FoodSource.ESTIMATE, name = ""))).isFalse()
        assertThat(MacroFill.eligible(entry(source = FoodSource.ESTIMATE, name = "Bier"))).isTrue()
    }

    @Test
    fun `the model text writes 330 ml, 150_5 g and 2 porties`() {
        fun text(amount: Double, unit: FoodUnit) = MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = amount, unit = unit), "nl")
        assertThat(text(330.0, FoodUnit.MILLILITRE)).isEqualTo("Bier, 330 ml")
        assertThat(text(150.5, FoodUnit.GRAM)).isEqualTo("Bier, 150.5 g")
        assertThat(text(2.0, FoodUnit.SERVING)).isEqualTo("Bier, 2 porties")
        // no trailing zero and no exponent
        assertThat(text(0.0001, FoodUnit.GRAM)).isEqualTo("Bier, 0.0001 g")
        assertThat(text(2500.0, FoodUnit.GRAM)).isEqualTo("Bier, 2500 g")
    }

    @Test
    fun `the text for the model is the name and amount, one serving for a quick entry`() {
        assertThat(MacroFill.describe(entry(amount = 1.0), "nl")).isEqualTo("Bier, 1 portie")
        assertThat(MacroFill.describe(entry(amount = 1.0), "en")).isEqualTo("Bier, 1 serving")
        assertThat(MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = 330.0, unit = FoodUnit.MILLILITRE), "nl")).isEqualTo("Bier, 330 ml")
        assertThat(MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = 150.5, unit = FoodUnit.GRAM), "nl")).isEqualTo("Bier, 150.5 g")
        assertThat(MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = 2.0, unit = FoodUnit.SERVING), "nl")).isEqualTo("Bier, 2 porties")
        assertThat(MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = 2.0, unit = FoodUnit.SERVING), "en")).isEqualTo("Bier, 2 servings")
        assertThat(MacroFill.describe(entry(source = FoodSource.ESTIMATE, amount = 1.0, unit = FoodUnit.SERVING), "en")).isEqualTo("Bier, 1 serving")
        // a QUICK entry's amount is a placeholder (F1.4): whatever it holds, one serving goes out
        assertThat(MacroFill.describe(entry(amount = 5.0, unit = FoodUnit.GRAM), "nl")).isEqualTo("Bier, 1 portie")
    }

    // ------------------------------------------------------------------------------------------------ the property

    /** Integer tenths: grams x 10 and kcal x 10. */
    private class Case(
        val kcal: Int,
        val own: Map<MacroField, Int?>,
        val items: List<Map<MacroField, Int?>>,
        val dropped: Int,
    )

    private fun factor(f: MacroField) = when (f) {
        MacroField.PROTEIN, MacroField.CARBS -> 4
        MacroField.FAT -> 9
        MacroField.ALCOHOL -> 7
    }

    private fun tenths(value: Double?): Int? = value?.let { Math.round(it * 10).toInt() }

    private fun macroOrNull(random: Random, nullShare: Double, max: Int): Int? = if (random.nextDouble() < nullShare) null else random.nextInt(max + 1)

    private fun generate(random: Random): Case {
        val kcal = if (random.nextInt(10) == 0) random.nextInt(2000, 3001) else random.nextInt(0, 800)
        val own = MacroField.entries.associateWith { macroOrNull(random, if (it == MacroField.ALCOHOL) 0.7 else 0.55, if (random.nextInt(8) == 0) 900 else 300) }
        val items = List(if (random.nextInt(25) == 0) 0 else random.nextInt(1, 4)) {
            MacroField.entries.associateWith { f -> if (f == MacroField.ALCOHOL) macroOrNull(random, 0.6, 350) else macroOrNull(random, 0.12, 600) }
        }
        return Case(kcal, own, items, if (random.nextInt(15) == 0) 1 else 0)
    }

    /** The expected result in tenths, or null = refused. Written from the ADR text with integers only. */
    private fun oracle(case: Case): Map<MacroField, Int?>? {
        val own = case.own
        if (own[MacroField.PROTEIN] != null && own[MacroField.CARBS] != null && own[MacroField.FAT] != null) return null // nothing unknown: not eligible
        if (case.items.isEmpty() || case.dropped > 0) return null
        val k10 = case.kcal * 10
        fun within(x: Int) = x <= 200 || 20L * x <= 3L * k10 // x <= max(20 kcal, 15% of kcal), in tenth-kcal

        val estimated: Map<MacroField, Int?> = MacroField.entries.associateWith { f ->
            if (f == MacroField.ALCOHOL) case.items.sumOf { it[f] ?: 0 }
            else if (case.items.any { it[f] == null }) null
            else case.items.sumOf { it.getValue(f) ?: 0 }
        }
        val targets = MacroField.entries.filter { f ->
            val e = estimated[f]
            own[f] == null && e != null && (f != MacroField.ALCOHOL || e > 0)
        }
        if (targets.isEmpty()) return null
        val ek = MacroField.entries.sumOf { f -> (own[f] ?: 0) * factor(f) }
        val ef = targets.sumOf { f -> (estimated[f] ?: 0) * factor(f) }
        val balanced = listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT).all { own[it] != null || it in targets }

        val filled = HashMap<MacroField, Int>()
        if (balanced) {
            val r = k10 - ek
            if (ef == 0) {
                if (!within(kotlin.math.abs(r))) return null
                targets.forEach { filled[it] = 0 }
            } else {
                if (2L * r < ef || r > 2L * ef) return null
                // round half up of value * r / ef
                targets.forEach { f -> filled[f] = Math.floorDiv(2L * (estimated[f] ?: 0) * r + ef, 2L * ef).toInt() }
            }
        } else {
            val over = ek + ef - k10
            if (over > 0 && !within(over)) return null
            targets.forEach { f -> filled[f] = estimated[f] ?: 0 }
        }

        val result = MacroField.entries.associateWith { own[it] ?: filled[it] }
        // S1 (entered) on the result, in integers: alcohol against kcal, the balance when all three macros are known
        val alcohol = result[MacroField.ALCOHOL]
        if (alcohol != null && alcohol * 7 > k10 && !within(alcohol * 7 - k10)) return null
        val p = result[MacroField.PROTEIN]
        val c = result[MacroField.CARBS]
        val f = result[MacroField.FAT]
        if (p != null && c != null && f != null) {
            val energy = 4 * p + 4 * c + 9 * f + 7 * (alcohol ?: 0)
            if (!within(kotlin.math.abs(energy - k10))) return null
        }
        return result
    }

    @Test
    fun `for any eligible entry and estimate the result is refused or leaves every known field and fills only null fields within S1`() {
        val random = Random(32)
        var accepted = 0
        var refused = 0
        val cases = 5000
        repeat(cases) {
            val case = generate(random)
            val entry = entry(
                kcal = case.kcal.toDouble(), protein = case.own[MacroField.PROTEIN]?.let { it / 10.0 }, carbs = case.own[MacroField.CARBS]?.let { it / 10.0 },
                fat = case.own[MacroField.FAT]?.let { it / 10.0 }, alcohol = case.own[MacroField.ALCOHOL]?.let { it / 10.0 }, source = if (random.nextBoolean()) FoodSource.QUICK else FoodSource.ESTIMATE,
            )
            val items = case.items.map { m ->
                item(m[MacroField.PROTEIN]?.let { it / 10.0 }, m[MacroField.CARBS]?.let { it / 10.0 }, m[MacroField.FAT]?.let { it / 10.0 }, m[MacroField.ALCOHOL]?.let { it / 10.0 })
            }

            val actual = MacroFill.fill(entry, FoodEstimate(items, case.dropped))
            val expected = oracle(case)

            if (expected == null) {
                assertThat(actual).`as`("case $it $case refused").isNull()
                refused++
            } else {
                accepted++
                assertThat(actual).`as`("case $it accepted").isNotNull()
                val result = checkNotNull(actual)
                assertThat(MacroField.entries.associateWith { f -> tenths(valueOf(result, f)) }).`as`("case $it values").isEqualTo(expected)
                // (a) and (b): known fields unchanged, only null fields set, and `filled` is exactly those, in order
                val ownTenths = case.own
                assertThat(result.filled).isEqualTo(MacroField.entries.filter { f -> ownTenths[f] == null && valueOf(result, f) != null })
                for (f in MacroField.entries) if (ownTenths[f] != null) assertThat(tenths(valueOf(result, f))).isEqualTo(ownTenths[f])
                // (c) the filled entry passes S1 as ENTERED
                val s1 = NutritionValidator.validate(NutritionCandidate(entry.name, entry.amount, entry.unit, entry.kcal, result.proteinG, result.carbsG, result.fatG, result.alcoholG))
                assertThat(s1).`as`("case $it S1").isNull()
            }
        }
        assertThat(cases).isGreaterThanOrEqualTo(1000)
        // not vacuous: both outcomes are well represented
        assertThat(accepted).isGreaterThan(400)
        assertThat(refused).isGreaterThan(400)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F34: an item of a fixed meal

    private fun candidate(kcal: Double? = 105.0, protein: Double? = null, carbs: Double? = null, fat: Double? = null, alcohol: Double? = null, name: String? = "Banaan") =
        NutritionCandidate(name, 1.0, FoodUnit.SERVING, kcal, protein, carbs, fat, alcohol)

    @Test
    fun `an item with a name, a kcal and an unknown protein, carbs or fat is eligible, alcohol alone is not`() {
        assertThat(MacroFill.eligible(candidate())).isTrue()
        assertThat(MacroFill.eligible(candidate(protein = 1.0, carbs = 2.0))).isTrue()
        assertThat(MacroFill.eligible(candidate(carbs = 2.0, fat = 1.0))).isTrue()
        assertThat(MacroFill.eligible(candidate(protein = 1.0, carbs = 2.0, fat = 3.0))).isFalse()
        // a null alcohol alone never makes an item eligible
        assertThat(MacroFill.eligible(candidate(protein = 1.0, carbs = 2.0, fat = 3.0, alcohol = null))).isFalse()
        assertThat(MacroFill.eligible(candidate(protein = 1.0, carbs = 2.0, fat = 3.0, alcohol = 5.0))).isFalse()
        assertThat(MacroFill.eligible(candidate(name = " "))).isFalse()
        assertThat(MacroFill.eligible(candidate(name = null))).isFalse()
        assertThat(MacroFill.eligible(candidate(kcal = null))).isFalse()
    }

    @Test
    fun `an item fill equals the fill of an ESTIMATE entry with the same nutrition`() {
        val random = Random(34)
        var accepted = 0
        val cases = 2000
        repeat(cases) {
            val case = generate(random)
            val own = case.own
            val entry = entry(
                kcal = case.kcal.toDouble(), protein = own[MacroField.PROTEIN]?.let { it / 10.0 }, carbs = own[MacroField.CARBS]?.let { it / 10.0 },
                fat = own[MacroField.FAT]?.let { it / 10.0 }, alcohol = own[MacroField.ALCOHOL]?.let { it / 10.0 }, source = FoodSource.ESTIMATE,
            )
            val item = NutritionCandidate(entry.name, entry.amount, entry.unit, entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.alcoholG)
            val estimate = FoodEstimate(
                case.items.map { m -> item(m[MacroField.PROTEIN]?.let { it / 10.0 }, m[MacroField.CARBS]?.let { it / 10.0 }, m[MacroField.FAT]?.let { it / 10.0 }, m[MacroField.ALCOHOL]?.let { it / 10.0 }) },
                case.dropped,
            )

            val actual = MacroFill.fill(item, estimate)

            assertThat(actual).`as`("case $it equals the entry fill").isEqualTo(MacroFill.fill(entry, estimate))
            // and the independent oracle of the entry property, over the item
            val expected = oracle(case)
            if (expected == null) assertThat(actual).`as`("case $it refused").isNull()
            else {
                accepted++
                assertThat(MacroField.entries.associateWith { f -> tenths(valueOf(checkNotNull(actual), f)) }).`as`("case $it values").isEqualTo(expected)
            }
        }
        assertThat(cases).isGreaterThanOrEqualTo(1000)
        assertThat(accepted).isGreaterThan(200)
    }

    @Test
    fun `the model text of an item writes its own amount`() {
        fun text(amount: Double, unit: FoodUnit, language: String = "nl", name: String = "Havermout") = MacroFill.describe(NutritionCandidate(name, amount, unit, 100.0, null, null, null), language)
        assertThat(text(60.0, FoodUnit.GRAM)).isEqualTo("Havermout, 60 g")
        assertThat(text(250.0, FoodUnit.MILLILITRE, name = "Melk")).isEqualTo("Melk, 250 ml")
        assertThat(text(1.0, FoodUnit.SERVING, name = "Banaan")).isEqualTo("Banaan, 1 portie")
        assertThat(text(2.0, FoodUnit.SERVING, name = "Banaan")).isEqualTo("Banaan, 2 porties")
        assertThat(text(1.0, FoodUnit.SERVING, "en", "Banaan")).isEqualTo("Banaan, 1 serving")
        assertThat(text(2.0, FoodUnit.SERVING, "en", "Banaan")).isEqualTo("Banaan, 2 servings")
        assertThat(text(1.5, FoodUnit.SERVING, "en", "Banaan")).isEqualTo("Banaan, 1.5 servings")
    }

    private fun valueOf(r: MacroFilled, f: MacroField) = when (f) {
        MacroField.PROTEIN -> r.proteinG
        MacroField.CARBS -> r.carbsG
        MacroField.FAT -> r.fatG
        MacroField.ALCOHOL -> r.alcoholG
    }
}
