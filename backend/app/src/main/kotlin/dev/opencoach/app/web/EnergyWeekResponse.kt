package dev.opencoach.app.web

import dev.opencoach.core.energy.EnergyWeek
import dev.opencoach.core.energy.EnergyWeekResult
import java.time.Instant

/**
 * `GET /api/energy/week` (ADR 0034 section 23). `CONSENT_MISSING` carries only the state. Every value comes from the core ([EnergyWeek.of]); this only
 * formats. Health data (section 2.4): [toString] of every class here prints no value.
 */
sealed interface EnergyWeekResponse

data class EnergyWeekConsentMissingResponse(val state: String) : EnergyWeekResponse {
    override fun toString(): String = "EnergyWeekConsentMissingResponse(redacted)"
}

/** One moment of a day of the page: exactly one of [category] and [ownCategory] is set. */
data class EnergyWeekMomentResponse(val category: String?, val ownCategory: Long?, val at: Instant, val minutes: Int?) {
    override fun toString(): String = "EnergyWeekMomentResponse(redacted)"
}

data class EnergyWeekDayResponse(
    val date: String,
    val start: Instant,
    val end: Instant,
    val measured: String,
    val lowest: EnergyLowestResponse?,
    val curve: EnergyCurveResponse,
    val moments: List<EnergyWeekMomentResponse>,
    /** The three parts in order, each nullable; null when no part has a score. */
    val scores: Map<String, Int?>?,
    val overLimit: Boolean?,
) {
    override fun toString(): String = "EnergyWeekDayResponse(redacted)"
}

data class EnergyWeekValueResponse(val date: String, val value: Int) {
    override fun toString(): String = "EnergyWeekValueResponse(redacted)"
}

data class EnergyWeekSeriesResponse(val key: String, val days: List<EnergyWeekValueResponse>, val averages: List<Int?>) {
    override fun toString(): String = "EnergyWeekSeriesResponse(redacted)"
}

data class EnergyWeekWeeksResponse(val from: String, val to: String, val blocks: List<String>, val series: List<EnergyWeekSeriesResponse>) {
    override fun toString(): String = "EnergyWeekWeeksResponse(redacted)"
}

data class EnergyWeekOkResponse(
    val state: String,
    val from: String,
    val to: String,
    val earlier: String?,
    val later: String?,
    val threshold: Int,
    val days: List<EnergyWeekDayResponse>,
    val ownCategories: List<EnergyDayOwnCategoryResponse>,
    val weeks: EnergyWeekWeeksResponse,
) : EnergyWeekResponse {
    override fun toString(): String = "EnergyWeekOkResponse(redacted)"
}

fun EnergyWeekResult.toResponse(): EnergyWeekResponse = when (this) {
    EnergyWeekResult.ConsentMissing -> EnergyWeekConsentMissingResponse("CONSENT_MISSING")
    is EnergyWeekResult.Ok -> EnergyWeekOkResponse(
        state = "OK",
        from = week.from.toString(),
        to = week.to.toString(),
        earlier = week.earlier?.toString(),
        later = week.later?.toString(),
        threshold = week.threshold,
        days = week.days.map { d ->
            EnergyWeekDayResponse(
                date = d.date.toString(),
                start = d.start,
                end = d.end,
                measured = d.measured.name,
                lowest = d.lowest?.let { EnergyLowestResponse(it.level, it.at) },
                curve = EnergyCurveResponse(d.line.source?.name, d.line.firstOwnAt, d.line.points.map { EnergyCurvePointResponse(it.at, it.level) }),
                moments = d.moments.map { EnergyWeekMomentResponse(it.category?.name, it.ownCategory, it.at, it.minutes) },
                scores = d.scores?.mapKeys { it.key.name },
                overLimit = d.overLimit,
            )
        },
        ownCategories = week.ownCategories.map { EnergyDayOwnCategoryResponse(it.id, it.name, it.icon.name, it.archived) },
        weeks = EnergyWeekWeeksResponse(
            from = week.weeks.from.toString(),
            to = week.weeks.to.toString(),
            blocks = week.weeks.blocks.map { it.toString() },
            series = week.weeks.series.map { s ->
                EnergyWeekSeriesResponse(s.key.name, s.days.map { EnergyWeekValueResponse(it.date.toString(), it.value) }, s.averages)
            },
        ),
    )
}
