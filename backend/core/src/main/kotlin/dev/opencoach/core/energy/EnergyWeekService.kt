package dev.opencoach.core.energy

import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** `GET /api/energy/week` (ADR 0034 section 23): without the current consent nothing else was read. */
sealed interface EnergyWeekResult {
    data object ConsentMissing : EnergyWeekResult

    class Ok(val week: EnergyWeek) : EnergyWeekResult {
        override fun toString(): String = "EnergyWeekResult.Ok(redacted)"
    }
}

/** `end` is not within today minus 92 days up to yesterday (400 INVALID_PARAMETER). Fixed text. */
class EnergyWeekEndException : RuntimeException("end must be within the last 93 days, up to yesterday")

/**
 * ADR 0034 section 23: the seven days and twelve weeks up to `end`. One `today` and one `now` per request, from the clock in the sync zone. `end` defaults to
 * yesterday and is judged before the consent. Without the current consent only the settings are read. Each read of [EnergyQueries] is made once over
 * `end - 83 ... end`; without a connected Garmin the measured half (line points, own samples) is not read. Nothing is written, logged or called on Garmin.
 */
class EnergyWeekService(
    private val settings: EnergySettingsRepository,
    private val modes: GarminModes,
    private val queries: EnergyQueries,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** @throws EnergyWeekEndException [end] is before today minus 92 days or after yesterday. */
    fun week(userId: UserId, end: LocalDate?): EnergyWeekResult {
        val today = LocalDate.ofInstant(clock.instant(), zone)
        val yesterday = today.minusDays(1)
        val last = end ?: yesterday
        if (last.isAfter(yesterday) || last.isBefore(today.minusDays(EnergyWeekRules.END_BACK_DAYS))) throw EnergyWeekEndException()

        val stored = settings.find(userId)
        if (stored == null || stored.consent != ConsentState.CURRENT) return EnergyWeekResult.ConsentMissing

        val first = last.minusDays(EnergyWeekRules.WEEK_DAYS - 1)
        val garmin = modes.mode(userId) == GarminMode.CONNECTED
        val report = if (garmin) queries.reportPoints(userId, first.atStartOfDay(zone).toInstant(), last.plusDays(1).atStartOfDay(zone).toInstant()) else emptyList()
        val own = if (garmin) queries.ownSamples(userId, first, last) else emptyList()
        return EnergyWeekResult.Ok(
            EnergyWeek.of(
                WeekInput(
                    end = last,
                    today = today,
                    zone = zone,
                    threshold = stored.threshold,
                    report = report,
                    own = own,
                    moments = queries.momentsBetween(userId, first, last),
                    checks = queries.checksBetween(userId, first, last),
                    batteryDays = queries.batteryDaysBetween(userId, first, last),
                    ownCategories = queries.allOwnCategories(userId),
                ),
            ),
        )
    }
}
