package dev.garmincoach.core.weight

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.GarminConnectedException
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.ManualWeights
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** 400 WEIGHT_INVALID (ADR 0033 section 9): [field] is `kg` or `date`. The message is fixed text, never the value. */
class InvalidManualWeightException(val field: String) : RuntimeException("The weigh-in has a value that is out of range")

/**
 * ADR 0033 section 5.3: the person's own weigh-ins. [enter] is closed while a key is stored (409 [GarminConnectedException]); [delete] always
 * works. Never writes `weight_entry`, never reaches Garmin. "Today" is judged in [zone] with the injected [clock].
 */
class ManualWeightService(
    private val manual: ManualWeights,
    private val modes: GarminModes,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /**
     * Check order after the shape (the caller parsed the date and the number): the mode (409), then the ranges (400 `date`, then `kg`).
     * The date is in [today - 31, today]; kg 30.0-300.0 with at most one decimal. A second entry for the date replaces the first.
     */
    fun enter(userId: UserId, date: LocalDate, kg: BigDecimal) {
        if (modes.mode(userId) == GarminMode.CONNECTED) throw GarminConnectedException()
        val today = LocalDate.now(clock.withZone(zone))
        if (date.isAfter(today) || date.isBefore(today.minusDays(MAX_AGE_DAYS))) throw InvalidManualWeightException("date")
        val oneDecimal = kg.stripTrailingZeros().scale() <= 1
        if (!oneDecimal || kg < MIN_KG || kg > MAX_KG) throw InvalidManualWeightException("kg")
        manual.upsert(userId, ManualWeighIn(date, kg.toDouble(), clock.instant()))
    }

    /** Removes the weigh-in of [date], whatever the mode and however old; a no-op without one. */
    fun delete(userId: UserId, date: LocalDate) = manual.delete(userId, date)

    companion object {
        const val MAX_AGE_DAYS = 31L
        private val MIN_KG = BigDecimal("30.0")
        private val MAX_KG = BigDecimal("300.0")
    }
}
