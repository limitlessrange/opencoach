package dev.garmincoach.core.food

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
) {
    /** A hidden or invalid entry is listed but never counted. */
    val counted: Boolean get() = !hidden && !invalid
}

/** Garmin's day totals (`garmin_food_day`); null = Garmin did not report it. */
data class GarminTotals(val kcal: Double?, val proteinG: Double?, val carbsG: Double?, val fatG: Double?)

enum class IntakeSource { GARMINCOACH, GARMIN, NONE }

/** A day's intake. Macros are null when no counted entry (or Garmin total) knows them; [kcal] is 0 for [IntakeSource.NONE]. */
data class DayIntake(val source: IntakeSource, val kcal: Double, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double? = null)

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
    )

    private fun known(entries: List<IntakeEntry>, of: (IntakeEntry) -> Double?): Double? =
        entries.mapNotNull(of).takeIf { it.isNotEmpty() }?.sum()
}
