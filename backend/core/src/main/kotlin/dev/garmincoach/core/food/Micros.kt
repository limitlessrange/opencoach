package dev.garmincoach.core.food

import java.math.BigDecimal
import java.math.RoundingMode

/** The unit of a [Micro]. [wire] is ASCII (`ug`); [label] is what a person reads (`µg`). */
enum class MicroUnit(val wire: String, val label: String) {
    G("g", "g"),
    MG("mg", "mg"),
    UG("ug", "µg"),
}

/** GOAL = more is the aim (a lower bound never proves a shortfall); MAX = a ceiling (salt). */
enum class ReferenceKind { GOAL, MAX }

/**
 * The fibre, vitamins and minerals of ADR 0041 section 1. Declaration order = display order; [wire] is the id on every wire;
 * [max] is the plausibility bound for ONE item (a value above it is unknown, never an error).
 */
enum class Micro(val wire: String, val unit: MicroUnit, val reference: Double, val kind: ReferenceKind, val max: Double) {
    FIBRE("fibre", MicroUnit.G, 30.0, ReferenceKind.GOAL, 100.0),
    VITAMIN_A("vitaminA", MicroUnit.UG, 800.0, ReferenceKind.GOAL, 30000.0),
    VITAMIN_B1("vitaminB1", MicroUnit.MG, 1.1, ReferenceKind.GOAL, 50.0),
    VITAMIN_B2("vitaminB2", MicroUnit.MG, 1.4, ReferenceKind.GOAL, 50.0),
    VITAMIN_B3("vitaminB3", MicroUnit.MG, 16.0, ReferenceKind.GOAL, 200.0),
    VITAMIN_B6("vitaminB6", MicroUnit.MG, 1.4, ReferenceKind.GOAL, 50.0),
    VITAMIN_B9("vitaminB9", MicroUnit.UG, 200.0, ReferenceKind.GOAL, 5000.0),
    VITAMIN_B12("vitaminB12", MicroUnit.UG, 2.5, ReferenceKind.GOAL, 500.0),
    VITAMIN_C("vitaminC", MicroUnit.MG, 80.0, ReferenceKind.GOAL, 3000.0),
    VITAMIN_D("vitaminD", MicroUnit.UG, 5.0, ReferenceKind.GOAL, 250.0),
    VITAMIN_E("vitaminE", MicroUnit.MG, 12.0, ReferenceKind.GOAL, 300.0),
    VITAMIN_K("vitaminK", MicroUnit.UG, 75.0, ReferenceKind.GOAL, 3000.0),
    CALCIUM("calcium", MicroUnit.MG, 800.0, ReferenceKind.GOAL, 5000.0),
    IRON("iron", MicroUnit.MG, 14.0, ReferenceKind.GOAL, 100.0),
    MAGNESIUM("magnesium", MicroUnit.MG, 375.0, ReferenceKind.GOAL, 2000.0),
    PHOSPHORUS("phosphorus", MicroUnit.MG, 700.0, ReferenceKind.GOAL, 5000.0),
    POTASSIUM("potassium", MicroUnit.MG, 2000.0, ReferenceKind.GOAL, 10000.0),
    ZINC("zinc", MicroUnit.MG, 10.0, ReferenceKind.GOAL, 100.0),
    IODINE("iodine", MicroUnit.UG, 150.0, ReferenceKind.GOAL, 5000.0),
    SELENIUM("selenium", MicroUnit.UG, 55.0, ReferenceKind.GOAL, 2000.0),
    SALT("salt", MicroUnit.G, 6.0, ReferenceKind.MAX, 50.0),
    ;

    companion object {
        private val byWire = entries.associateBy { it.wire }

        fun ofWire(wire: String?): Micro? = wire?.let { byWire[it] }
    }
}

/**
 * The KNOWN micronutrient values of one entry, item or product amount. A missing key is unknown, never 0; a known 0 is a real 0.
 * "None known" is `null` where a [Micros] is optional, never an empty instance (the constructor refuses one).
 */
data class Micros(val values: Map<Micro, Double>) {
    init {
        require(values.isNotEmpty()) { "Micros holds known values only; none known is null" }
    }

    /** Every value times [ratio] (unrounded). */
    fun scaled(ratio: Double): Micros = Micros(values.mapValues { it.value * ratio })

    /** The union; a nutrient both know is summed. */
    operator fun plus(other: Micros): Micros = Micros((values.keys + other.values.keys).associateWith { (values[it] ?: 0.0) + (other.values[it] ?: 0.0) })

    /** This with [other]'s values winning per nutrient (the model fills the gaps, ADR 0041 V7). */
    fun overriddenBy(other: Micros?): Micros = if (other == null) this else Micros(values + other.values)

    /** Rounded to [DECIMALS] decimals, like every stored value. */
    fun rounded(): Micros = Micros(values.mapValues { BigDecimal.valueOf(it.value).setScale(DECIMALS, RoundingMode.HALF_UP).toDouble() })

    /** `{wire id: value}` in display order: the JSON form of an entry, an item and a REST body. */
    fun wire(): Map<String, Double> = Micro.entries.mapNotNull { m -> values[m]?.let { m.wire to it } }.toMap()

    companion object {
        const val DECIMALS = 3

        /** The known values of [values], or null when it holds none. */
        fun orNull(values: Map<Micro, Double>): Micros? = values.takeIf { it.isNotEmpty() }?.let(::Micros)
    }
}

/** [Micros.scaled] for an optional value; null stays null, and a ratio that is not a finite non-negative number clears. */
fun Micros?.scaledBy(ratio: Double): Micros? = if (this == null || !ratio.isFinite() || ratio < 0.0) null else scaled(ratio)

/** The ONE entry for every source of micronutrients (ADR 0041 section 2): pure, never rejects an item, only drops a nutrient. */
object MicroBounds {
    /**
     * [raw] as (wire id, value) pairs. An unknown id is ignored; for a duplicate id the FIRST pair decides; a value must be a finite
     * number with `0 <= v <= Micro.max`, else that one nutrient is unknown. Null = none known.
     */
    fun clean(raw: Iterable<Pair<String, Any?>>): Micros? {
        val out = LinkedHashMap<Micro, Double>()
        val seen = HashSet<Micro>()
        for ((id, value) in raw) {
            val micro = Micro.ofWire(id) ?: continue
            if (!seen.add(micro)) continue
            val number = (value as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 && it <= micro.max } ?: continue
            out[micro] = number
        }
        return Micros.orNull(out)
    }

    fun clean(raw: Map<String, Any?>): Micros? = clean(raw.entries.map { it.key to it.value })

    /** An already typed [micros] (a stored or client value) held to the same bounds again. */
    fun limit(micros: Micros?): Micros? = micros?.let { m -> clean(m.values.map { (k, v) -> k.wire to v }) }
}

/** One nutrient of a day (ADR 0041 section 6). [amount] is the sum of the known values (2 decimals), null when [known] is 0. */
data class MicroNutrientDay(val micro: Micro, val amount: Double?, val known: Int) {
    val reference: Double get() = micro.reference
    val kind: ReferenceKind get() = micro.kind

    /** round-half-up(100 x amount / reference), whole; null with the amount. */
    val percent: Int? get() = amount?.let {
        BigDecimal.valueOf(it).multiply(HUNDRED).divide(BigDecimal.valueOf(micro.reference), SCALE, RoundingMode.HALF_UP).setScale(0, RoundingMode.HALF_UP).toInt()
    }

    private companion object {
        val HUNDRED: BigDecimal = BigDecimal(100)
        const val SCALE = 10
    }
}

/**
 * The micronutrients of a day: [counted] = entries that count, [withAny] = those with at least one known value; all nutrients in
 * display order. A nutrient with `known < counted` is a lower bound (ADR 0041 section 7).
 */
data class MicroDay(val counted: Int, val withAny: Int, val nutrients: List<MicroNutrientDay>) {
    companion object {
        private const val AMOUNT_DECIMALS = 2

        /** [counted] holds the micros of every counting entry, null for an entry that knows none. */
        fun of(counted: List<Micros?>): MicroDay = MicroDay(
            counted.size,
            counted.count { it != null },
            Micro.entries.map { micro ->
                val known = counted.mapNotNull { it?.values?.get(micro) }
                MicroNutrientDay(
                    micro,
                    known.takeIf { it.isNotEmpty() }?.let { list ->
                        list.fold(BigDecimal.ZERO) { sum, v -> sum + BigDecimal.valueOf(v) }.setScale(AMOUNT_DECIMALS, RoundingMode.HALF_UP).toDouble()
                    },
                    known.size,
                )
            },
        )
    }
}
