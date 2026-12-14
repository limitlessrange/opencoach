package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** ADR 0041 sections 1 and 2 and ruling V3: the one entry for every source of micronutrients. */
class MicroBoundsTest {
    @Test
    fun `the set is the 21 nutrients of the ADR in table order with their wire ids`() {
        assertThat(Micro.entries.map { it.wire }).containsExactly(
            "fibre", "vitaminA", "vitaminB1", "vitaminB2", "vitaminB3", "vitaminB6", "vitaminB9", "vitaminB12", "vitaminC", "vitaminD", "vitaminE", "vitaminK",
            "calcium", "iron", "magnesium", "phosphorus", "potassium", "zinc", "iodine", "selenium", "salt",
        )
        assertThat(Micro.entries.filter { it.kind == ReferenceKind.MAX }).containsExactly(Micro.SALT)
        assertThat(Micro.VITAMIN_D).matches { it.unit == MicroUnit.UG && it.reference == 5.0 && it.max == 250.0 }
        assertThat(MicroUnit.entries.map { it.wire }).containsExactly("g", "mg", "ug")
    }

    @Test
    fun `an unknown id is ignored and the known ones stay`() {
        val cleaned = MicroBounds.clean(mapOf("vitaminC" to BigDecimal("120"), "vitaminZ" to BigDecimal("5"), "sodium" to BigDecimal("1")))

        assertThat(cleaned).isEqualTo(Micros(mapOf(Micro.VITAMIN_C to 120.0)))
    }

    @Test
    fun `a duplicate id is decided by its first pair`() {
        assertThat(MicroBounds.clean(listOf("iron" to 3, "iron" to 9))).isEqualTo(Micros(mapOf(Micro.IRON to 3.0)))
        // the first pair is out of bound: the nutrient is unknown, the later pair does not rescue it
        assertThat(MicroBounds.clean(listOf("iron" to -1, "iron" to 9))).isNull()
    }

    @Test
    fun `a negative, not finite or non-numeric value makes only that nutrient unknown`() {
        val cleaned = MicroBounds.clean(
            listOf("calcium" to -5, "zinc" to Double.NaN, "iron" to Double.POSITIVE_INFINITY, "salt" to "0.2", "vitaminE" to null, "fibre" to 3.5),
        )

        assertThat(cleaned).isEqualTo(Micros(mapOf(Micro.FIBRE to 3.5)))
    }

    @Test
    fun `a value above the per-item maximum is unknown, the maximum itself is kept`() {
        val cleaned = MicroBounds.clean(listOf("vitaminC" to 3000.01, "vitaminD" to 250.0, "salt" to 50.1))

        assertThat(cleaned).isEqualTo(Micros(mapOf(Micro.VITAMIN_D to 250.0)))
    }

    @Test
    fun `zero is a real known value and is kept`() {
        val cleaned = MicroBounds.clean(mapOf("salt" to 0, "vitaminB12" to 0.0))

        assertThat(cleaned).isEqualTo(Micros(mapOf(Micro.SALT to 0.0, Micro.VITAMIN_B12 to 0.0)))
    }

    @Test
    fun `nothing known is null, never an empty object`() {
        assertThat(MicroBounds.clean(emptyMap())).isNull()
        assertThat(MicroBounds.clean(mapOf("nope" to 1, "iron" to 1000))).isNull()
        assertThat(MicroBounds.limit(null)).isNull()
        assertThatThrownBy { Micros(emptyMap()) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `limit holds an already typed value to the same bounds`() {
        val typed = Micros(mapOf(Micro.IRON to 5.0, Micro.ZINC to 500.0))

        assertThat(MicroBounds.limit(typed)).isEqualTo(Micros(mapOf(Micro.IRON to 5.0)))
    }

    @Test
    fun `scaling multiplies every value, a union sums per key, the wire form follows the table order`() {
        val a = Micros(mapOf(Micro.SALT to 1.0, Micro.FIBRE to 2.0))
        val b = Micros(mapOf(Micro.FIBRE to 3.0, Micro.IRON to 4.0))

        assertThat(a.scaled(1.5)).isEqualTo(Micros(mapOf(Micro.SALT to 1.5, Micro.FIBRE to 3.0)))
        assertThat(a + b).isEqualTo(Micros(mapOf(Micro.FIBRE to 5.0, Micro.IRON to 4.0, Micro.SALT to 1.0)))
        assertThat(a.wire().keys).containsExactly("fibre", "salt")
        assertThat(a.overriddenBy(b)).isEqualTo(Micros(mapOf(Micro.SALT to 1.0, Micro.FIBRE to 3.0, Micro.IRON to 4.0)))
    }
}
