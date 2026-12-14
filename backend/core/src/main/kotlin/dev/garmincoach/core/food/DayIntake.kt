package dev.garmincoach.core.food

import java.math.BigDecimal
import java.math.RoundingMode

/** The nutrition columns of one stored entry as the day-intake rule needs them. */
data class IntakeEntry(
    val source: FoodSource,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val hidden: Boolean,
    val invalid: Boolean,
    val alcoholG: Double? = null,
    val micros: Micros? = null,
    /** ADR 0042: the NOVA group only (the day share needs no source); null = unknown. */
    val novaGroup: Int? = null,
) {
    /** A hidden or invalid entry is listed but never counted. */
    val counted: Boolean get() = !hidden && !invalid
}

/** Garmin's day totals (`garmin_food_day`); null = Garmin did not report it. */
data class GarminTotals(val kcal: Double?, val proteinG: Double?, val carbsG: Double?, val fatG: Double?)

enum class IntakeSource { GARMINCOACH, GARMIN, NONE }

/**
 * A day's intake. Macros are null when no counted entry (or Garmin total) knows them; [kcal] is 0 for [IntakeSource.NONE].
 * [micros] (ADR 0041) is the day's fibre, vitamins and minerals over the counting entries; null for [IntakeSource.GARMIN] and [IntakeSource.NONE].
 */
data class DayIntake(
    val source: IntakeSource,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val alcoholG: Double? = null,
    val micros: MicroDay? = null,
    /** ADR 0042: the ultra-processed share of the day's kcal; null for [IntakeSource.GARMIN] and [IntakeSource.NONE]. */
    val nova: NovaDay? = null,
)

/**
 * The day intake rule (ADR 0022 section 1), pure: a day's intake is the sum of its GarminCoach entries (every source but
 * GARMIN) when at least one counts; otherwise Garmin's day totals; never both, so there is no double counting when the
 * user logs in two places. Hidden and invalid entries do not count.
 *
 * Garmin's totals include every item Garmin knows, also those the user hid and those S1 rejected, so their values are
 * taken off the totals (never below 0). Without usable totals the counted GARMIN items are summed. A Garmin intake of
 * 0 kcal is no intake: [IntakeSource.NONE]. Macros are the sum of the entries that know them, so an entry with unknown
 * macros makes the macro total a lower bound (the kcal total is exact).
 */
object DayIntakeRule {
    fun of(entries: List<IntakeEntry>, garmin: GarminTotals?): DayIntake {
        val own = entries.filter { it.source != FoodSource.GARMIN && it.counted }
        if (own.isNotEmpty()) return sum(IntakeSource.GARMINCOACH, own)

        val items = entries.filter { it.source == FoodSource.GARMIN }
        val totals = garmin?.takeIf { it.kcal != null && it.kcal >= 0.0 }
        if (totals != null) {
            val dropped = items.filterNot { it.counted }
            fun minusDropped(total: Double?, of: (IntakeEntry) -> Double?): Double? =
                total?.let { (it - dropped.sumOf { e -> of(e) ?: 0.0 }).coerceAtLeast(0.0) }
            val kcal = checkNotNull(minusDropped(totals.kcal) { it.kcal })
            if (kcal <= 0.0) return NONE
            return DayIntake(
                IntakeSource.GARMIN,
                kcal,
                minusDropped(totals.proteinG) { it.proteinG },
                minusDropped(totals.carbsG) { it.carbsG },
                minusDropped(totals.fatG) { it.fatG },
            )
        }

        val visible = items.filter { it.counted }
        val total = sum(IntakeSource.GARMIN, visible)
        return if (visible.isEmpty() || total.kcal <= 0.0) NONE else total
    }

    private val NONE = DayIntake(IntakeSource.NONE, 0.0, null, null, null)

    private fun sum(source: IntakeSource, entries: List<IntakeEntry>) = DayIntake(
        source,
        entries.sumOf { it.kcal ?: 0.0 },
        known(entries) { it.proteinG },
        known(entries) { it.carbsG },
        known(entries) { it.fatG },
        // Alcohol (ADR 0022 F27.5): the sum of the known values; GARMIN items never carry it, so a Garmin day stays null.
        known(entries) { it.alcoholG },
        // ADR 0041 section 6: only a day of GarminCoach entries has micros; a Garmin day does not (V9).
        if (source == IntakeSource.GARMINCOACH) MicroDay.of(entries.map { it.micros }) else null,
        // ADR 0042 section 6: the same for the NOVA share.
        if (source == IntakeSource.GARMINCOACH) NovaDay.of(entries) else null,
    )

    private fun known(entries: List<IntakeEntry>, of: (IntakeEntry) -> Double?): Double? =
        entries.mapNotNull(of).takeIf { it.isNotEmpty() }?.sum()
}

/** How much of a day's kcal has a known NOVA group (ADR 0042 section 7): none, some of it, or every counted entry with kcal. */
enum class NovaDayState { NONE, PARTIAL, FULL }

/**
 * The day's ultra-processed share (ADR 0042 section 7, ruling N8): the kcal of NOVA group 4 over the counted kcal, whole percent,
 * round-half-up, clamped to 1..99 while strictly between 0 and the whole. [counted] = entries that count; [kcal] = their sum
 * (= the day's kcal); [knownKcal] = the sum of those with a known group; [upfKcal] = the sum of group 4 (sums to 1 decimal).
 * [percent] is null when [knownKcal] is 0; in [NovaDayState.PARTIAL] it is a LOWER bound. [knownPercent] = share of the kcal with a known group.
 */
data class NovaDay(
    val state: NovaDayState,
    val counted: Int,
    val kcal: Double,
    val knownKcal: Double,
    val upfKcal: Double,
    val percent: Int?,
    val knownPercent: Int,
) {
    companion object {
        private const val UPF_GROUP = 4
        private const val WHOLE = 100
        private const val KCAL_DECIMALS = 1

        /** [counted] = the counting entries of a GarminCoach day. */
        fun of(counted: List<IntakeEntry>): NovaDay {
            fun kcalOf(e: IntakeEntry) = BigDecimal.valueOf(e.kcal ?: 0.0)
            val total = counted.fold(BigDecimal.ZERO) { s, e -> s + kcalOf(e) }
            val known = counted.filter { it.novaGroup != null }
            val knownKcal = known.fold(BigDecimal.ZERO) { s, e -> s + kcalOf(e) }
            val upfKcal = known.filter { it.novaGroup == UPF_GROUP }.fold(BigDecimal.ZERO) { s, e -> s + kcalOf(e) }
            val state = when {
                knownKcal.signum() == 0 -> NovaDayState.NONE
                counted.all { it.novaGroup != null || kcalOf(it).signum() <= 0 } -> NovaDayState.FULL
                else -> NovaDayState.PARTIAL
            }
            return NovaDay(
                state, counted.size, total.oneDecimal(), knownKcal.oneDecimal(), upfKcal.oneDecimal(),
                percent = if (knownKcal.signum() == 0) null else share(upfKcal, total),
                knownPercent = if (knownKcal.signum() == 0) 0 else share(knownKcal, total),
            )
        }

        private fun BigDecimal.oneDecimal() = setScale(KCAL_DECIMALS, RoundingMode.HALF_UP).toDouble()

        /** 100 x [part] / [whole], half-up; 1..99 while [part] is strictly between 0 and [whole]. */
        private fun share(part: BigDecimal, whole: BigDecimal): Int {
            if (whole.signum() <= 0 || part.signum() <= 0) return 0
            if (part >= whole) return WHOLE
            val rounded = (part * BigDecimal(WHOLE)).divide(whole, 0, RoundingMode.HALF_UP).toInt()
            return rounded.coerceIn(1, WHOLE - 1)
        }
    }
}
