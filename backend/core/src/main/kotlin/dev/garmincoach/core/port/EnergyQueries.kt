package dev.garmincoach.core.port

import dev.garmincoach.core.energy.CurvePoint
import dev.garmincoach.core.energy.EnergyMoment
import dev.garmincoach.core.energy.FatigueCheck
import dev.garmincoach.core.energy.GarminEnergyEvent
import dev.garmincoach.core.energy.OwnCategory
import dev.garmincoach.core.energy.StoredBatteryDay
import dev.garmincoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/**
 * Reads of the Energie day view (ADR 0034 section 6.2). SQL only in the adapter; every statement names `user_id`. The arithmetic is in
 * `EnergyDayService`. Nothing here logs a value.
 */
interface EnergyQueries {
    /** Body Battery report points with `from <= ts < to`, ascending (Garmin's own timestamps). */
    fun reportPoints(userId: UserId, from: Instant, to: Instant): List<CurvePoint>

    /** Our own samples (`daily_progress` rows with a `body_battery_latest`; `at` = `observed_at`) of the dates `[from, to]`, ascending. Not range-checked. */
    fun ownSamples(userId: UserId, from: LocalDate, to: LocalDate): List<CurvePoint>

    /** The person's moments with this local date, by time then id. */
    fun moments(userId: UserId, date: LocalDate): List<EnergyMoment>

    /** Every own category a moment of [date] uses, archived ones included, by id. */
    fun ownCategoriesUsedOn(userId: UserId, date: LocalDate): List<OwnCategory>

    /** Garmin's `body_battery_event` rows of [date] of the types ACTIVITY, NAP and RECOVERY, by start. */
    fun garminEvents(userId: UserId, date: LocalDate): List<GarminEnergyEvent>

    /** The fatigue check of [date], or null. */
    fun check(userId: UserId, date: LocalDate): FatigueCheck?

    /** ADR 0035 section 5.3: the day row of [date] with its answers, or null when the date has no day row. */
    fun batteryDay(userId: UserId, date: LocalDate): StoredBatteryDay?

    /** Batch E9 (section 10), one read for many days: the person's moments with a local date in `[from, to]`, by time then id. */
    fun momentsBetween(userId: UserId, from: LocalDate, to: LocalDate): List<EnergyMoment>

    /** Batch E9: EVERY own category of the person, archived ones included, by id. */
    fun allOwnCategories(userId: UserId): List<OwnCategory>

    /** Batch E9: the fatigue checks with a date in `[from, to]`, by date. */
    fun checksBetween(userId: UserId, from: LocalDate, to: LocalDate): List<FatigueCheck>

    /** ADR 0035 section 6 (BT3), one read for many days: the day rows with their answers for dates in `[from, to]`. */
    fun batteryDaysBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, StoredBatteryDay>

    /** Batch E9 (ADR 0034 D15, ADR 0035 section 6.2): the first logging day ever, the earliest local date of a moment, a fatigue check or a battery day; null without any. */
    fun firstLoggingDay(userId: UserId): LocalDate?
}
