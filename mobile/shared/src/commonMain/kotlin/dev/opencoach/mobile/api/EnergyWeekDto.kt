package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirror of ADR 0034 section 23.5, `GET /api/energy/week?end=<date>` ("Terugkijken"). Same rules as EnergyDayDto.kt: unknown fields are ignored, an unknown code
// decodes to UNKNOWN (each enum names the safe reading), nullable = the API may send null. The client keeps no arithmetic: it draws what is served.
// Health data: the toString of every class that holds it is redacted.

/** `CONSENT_MISSING` (only `state`) or `OK`. UNKNOWN is an invalid answer: the page says it could not load. */
@Serializable(with = WeekState.S::class)
enum class WeekState { OK, CONSENT_MISSING, UNKNOWN; object S : LenientEnumSerializer<WeekState>("WeekState", entries, UNKNOWN) }

/** `FULL` (it has a lowest), `PART` (a line, no lowest), `NONE`. UNKNOWN (a kind of a newer server) is its own case: what is served is drawn, nothing is said of the day, and it counts as measured only with a point or a lowest. */
@Serializable(with = DayMeasured.S::class)
enum class DayMeasured { FULL, PART, NONE, UNKNOWN; object S : LenientEnumSerializer<DayMeasured>("DayMeasured", entries, UNKNOWN) }

/** The four series of the twelve weeks, in this order. UNKNOWN: a picture of a newer server, which is left out. */
@Serializable(with = WeekKey.S::class)
enum class WeekKey { BODY, FEELING, MIND, LOWEST, UNKNOWN; object S : LenientEnumSerializer<WeekKey>("WeekKey", entries, UNKNOWN) }

/** A thing done on a day: exactly one of the two categories is set; no id, nothing on this page can be opened. */
@Serializable
data class WeekMoment(val category: EnergyCategory? = null, val ownCategory: Int? = null, val at: String, val minutes: Int? = null) {
    override fun toString(): String = "WeekMoment(redacted)"
}

/** One of the seven days. [start] and [end] are the local midnights of the day as instants: a day of 23 or 25 hours is right without counting. */
@Serializable
data class LookbackDay(
    val date: String,
    val start: String,
    val end: String,
    val measured: DayMeasured = DayMeasured.NONE,
    val lowest: EnergyLowest? = null,
    val curve: EnergyCurve = EnergyCurve(null, emptyList(), null),
    val moments: List<WeekMoment> = emptyList(),
    /** Null when no part has a score; each key null too. */
    val scores: BatteryScores? = null,
    val overLimit: Boolean? = null,
) {
    override fun toString(): String = "LookbackDay(redacted)"
}

@Serializable
data class WeekValue(val date: String, val value: Int)

/** One of the four small pictures: the days with a value, and the mean of each block (null below 5 days). */
@Serializable
data class WeekSeries(val key: WeekKey, val days: List<WeekValue> = emptyList(), val averages: List<Int?> = emptyList()) {
    override fun toString(): String = "WeekSeries(redacted)"
}

/** The twelve weeks: [blocks] holds the first date of each block of 28 days. */
@Serializable
data class WeekWeeks(val from: String, val to: String, val blocks: List<String> = emptyList(), val series: List<WeekSeries> = emptyList()) {
    override fun toString(): String = "WeekWeeks(redacted)"
}

@Serializable
data class EnergyWeek(
    val state: WeekState,
    val from: String? = null,
    val to: String? = null,
    val earlier: String? = null,
    val later: String? = null,
    val threshold: Int = 25,
    val days: List<LookbackDay> = emptyList(),
    val ownCategories: List<EnergyOwnRef> = emptyList(),
    val weeks: WeekWeeks? = null,
) {
    override fun toString(): String = "EnergyWeek(redacted)"
}
