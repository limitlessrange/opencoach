package dev.opencoach.core.notify

import dev.opencoach.core.weight.WeightDirection
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * The push types of ADR 0031 section 1 (PO doc section 2) and T6 of ADR 0034 section 7. The declaration order IS the priority
 * (T6 > T4 > T1 > T3 > T2 > T5 > T7): the planner tries them in this order. [wire] is the settings key, the payload `type` and the
 * notification `tag` (inside the encrypted payload: a newer push of a type replaces the older one). Nothing about the type
 * leaves in clear text (A3.1): no `Topic` header, and one [TTL] for every push.
 */
enum class PushType(val wire: String) {
    /** T6 Lage energie (ADR 0034 section 7): first, it is the only push that loses its value within the hour. */
    ENERGY_LOW("energyLow"),

    /** T4 Garmin-koppeling. */
    GARMIN("garmin"),

    /** T1 Training binnengekomen. */
    WORKOUT("workout"),

    /** T3 Even checken (body spot). */
    BODY_CHECK("bodyCheck"),

    /** T2 Weegmoment. */
    WEIGH_IN("weighIn"),

    /** T5 Je week. */
    WEEK("week"),

    /** T7 the evening reminder of the day's check (ADR 0035 section 11.5, ADR 0031 section 14): last, and off until the person says yes. */
    DAY_CHECK("dayCheck"),
    ;

    companion object {
        /** ADR 0031 A3.1: the one TTL of every push (the test push included), so the push service cannot tell the types apart. */
        val TTL: Duration = Duration.ofHours(12)
    }
}

/**
 * ADR 0033 section 3.3: what the person's functions and key allow. Weekplan off holds T5, Gewicht off holds T2, no key (mode not
 * CONNECTED) holds T1 and T4. A held type keeps its stored switch and is found again when the function or key is back.
 */
data class NotificationScope(val week: Boolean, val weight: Boolean, val garmin: Boolean, val energy: Boolean) {
    fun allows(type: PushType): Boolean = when (type) {
        PushType.ENERGY_LOW, PushType.DAY_CHECK -> energy
        PushType.WEEK -> week
        PushType.WEIGH_IN -> weight
        PushType.WORKOUT, PushType.GARMIN -> garmin
        PushType.BODY_CHECK -> true
    }

    /** The keys of `types` (`NotificationResponse`) the Meldingen page does not show, in the fixed order of the response. */
    fun hidden(): List<String> = listOf(PushType.WORKOUT, PushType.WEIGH_IN, PushType.BODY_CHECK, PushType.GARMIN, PushType.WEEK, PushType.ENERGY_LOW, PushType.DAY_CHECK)
        .filter { !allows(it) }.map { it.wire }

    companion object {
        val ALL = NotificationScope(week = true, weight = true, garmin = true, energy = true)
    }
}

/** PO doc section 4: Elke week / Elke 2 weken / Uit. The gap N of T2 is 7 or 14 days. */
enum class WeighCadence(val days: Long) {
    WEEKLY(7),
    BIWEEKLY(14),
    OFF(0),
}

/**
 * The per-type switches (PO doc section 3 "Toggles"). [weighIn] is derived (ADR 0031 section 6 A1): `weighCadence != OFF`;
 * [NotificationSettings.validated] and the defaults set it, a client's value is ignored.
 */
data class PushTypes(
    val workout: Boolean,
    val weighIn: Boolean,
    val bodyCheck: Boolean,
    val garmin: Boolean,
    val week: Boolean,
    /** T6 (ADR 0034 section 7): the stored switch, default on; the person's Energie scope holds it separately. */
    val energyLow: Boolean = true,
    /**
     * T7 (ADR 0035 section 11.6): the stored answer to the question "an evening reminder?". null = NOT ASKED: never a reminder, and not the same as
     * no; only `true` is on.
     */
    val dayCheck: Boolean? = null,
) {
    fun isOn(type: PushType): Boolean = when (type) {
        PushType.DAY_CHECK -> dayCheck == true
        PushType.ENERGY_LOW -> energyLow
        PushType.GARMIN -> garmin
        PushType.WORKOUT -> workout
        PushType.BODY_CHECK -> bodyCheck
        PushType.WEIGH_IN -> weighIn
        PushType.WEEK -> week
    }
}

/**
 * The effective settings of one user (ADR 0031 section 6, PO doc section 4): what the planner obeys and what
 * `GET /api/notifications/settings` returns. [quietFrom] equal to [quietTo] = no quiet hours.
 */
data class NotificationSettings(
    val enabled: Boolean,
    val types: PushTypes,
    val weighCadence: WeighCadence,
    val quietFrom: LocalTime,
    val quietTo: LocalTime,
    val dailyCap: Int,
    val details: Boolean,
    val pausedUntil: Instant?,
    val language: String,
    /** Not a setting (A1): what the clients preselect when T2 is turned on from OFF; WEEKLY for LOSE/GAIN, BIWEEKLY otherwise. */
    val suggestedWeighCadence: WeighCadence = WeighCadence.WEEKLY,
    /**
     * Not a setting either (ADR 0031 A6, ADR 0022 F25): the coach profile's planned weigh days, echoed read-only; a save never
     * writes them. Non-empty while T2 is on = plan mode; empty = the cadence on any day (F25.3 retired the one weigh day).
     */
    val weighDays: Set<DayOfWeek> = emptySet(),
) {
    /** T2 is on exactly when the cadence is not OFF (A1: the cadence is the single source). */
    val weighInOn: Boolean get() = weighCadence != WeighCadence.OFF

    /** Checks the ranges and derives `types.weighIn` from the cadence. @throws InvalidNotificationSettingsException naming the field; fixed text. */
    fun validated(): NotificationSettings {
        if (dailyCap !in 1..MAX_CAP) throw InvalidNotificationSettingsException("dailyCap")
        if (language !in LANGUAGES) throw InvalidNotificationSettingsException("language")
        return copy(types = types.copy(weighIn = weighInOn))
    }

    companion object {
        const val MAX_CAP = 3
        val LANGUAGES = setOf("nl", "en")
    }
}

/** A settings value is out of range; [field] names it (the wire name). The message is fixed text. */
class InvalidNotificationSettingsException(val field: String) : RuntimeException("The notification settings have a value that is out of range")

/**
 * The stored row (V36 `notification_settings`). Every field is nullable: null = "the default" (ADR 0031 section 3: a
 * missing row means the defaults, and the T2 default is computed until the user saves). [weighCadence] is T2's only switch
 * (A1). V37 retired the weigh day (ADR 0022 F25.3): the weigh plan is the coach profile's `weighDays`.
 */
data class StoredNotificationSettings(
    val enabled: Boolean? = null,
    val workout: Boolean? = null,
    val bodyCheck: Boolean? = null,
    val garmin: Boolean? = null,
    val week: Boolean? = null,
    val weighCadence: WeighCadence? = null,
    val quietFrom: LocalTime? = null,
    val quietTo: LocalTime? = null,
    val dailyCap: Int? = null,
    val details: Boolean? = null,
    val pausedUntil: Instant? = null,
    val language: String? = null,
    /** V52 `type_energy_low`: null = the default, on. */
    val energyLow: Boolean? = null,
    /** V74 `type_day_check`: null = not asked (no reminder). */
    val dayCheck: Boolean? = null,
) {
    companion object {
        /** Every value of [settings], so that a save fixes them all (the computed T2 default included). */
        fun of(settings: NotificationSettings) = StoredNotificationSettings(
            enabled = settings.enabled,
            workout = settings.types.workout,
            bodyCheck = settings.types.bodyCheck,
            garmin = settings.types.garmin,
            week = settings.types.week,
            weighCadence = settings.weighCadence,
            quietFrom = settings.quietFrom,
            quietTo = settings.quietTo,
            dailyCap = settings.dailyCap,
            details = settings.details,
            pausedUntil = settings.pausedUntil,
            language = settings.language,
            energyLow = settings.types.energyLow,
            dayCheck = settings.types.dayCheck,
        )
    }
}

/**
 * ADR 0035 section 11.5: when T7 is due, as a pure function of the quiet hours that the settings response (`dayCheckAt`), the day response
 * (`askReminderAt`) and the planner all share. Wall-clock times: a DST change cannot move them.
 */
object DayCheckTime {
    /** The usual time. */
    val USUAL: LocalTime = LocalTime.of(20, 0)

    /** Never earlier than this, however early the quiet hours start. */
    val EARLIEST: LocalTime = LocalTime.of(17, 0)

    /** The reminder is due for this long from [remindAt]; held by a global rule it is tried again within it, then dropped. */
    val WINDOW: Duration = Duration.ofHours(2)

    private val PROBE: LocalTime = LocalTime.of(21, 0)
    private const val HOUR_SECONDS = 3600

    /**
     * 20:00; but when the quiet hours cover 21:00 ([NotificationPlanner.inQuietHours]) the earlier of 20:00 and one hour before they start on that same
     * day, never before 17:00. Quiet hours that start after 21:00, or at or after midnight without covering 21:00, leave 20:00.
     */
    fun remindAt(quietFrom: LocalTime, quietTo: LocalTime): LocalTime {
        if (!NotificationPlanner.inQuietHours(PROBE, quietFrom, quietTo)) return USUAL
        val oneHourBefore = quietFrom.toSecondOfDay() - HOUR_SECONDS // by seconds, so a start before 01:00 never wraps to the evening
        val seconds = oneHourBefore.coerceIn(EARLIEST.toSecondOfDay(), USUAL.toSecondOfDay())
        return LocalTime.ofSecondOfDay(seconds.toLong())
    }

    /** Whether [time] (the local wall clock) is in [remindAt, remindAt + 2 h) of the same local date. */
    fun inWindow(time: LocalTime, remindAt: LocalTime): Boolean = !time.isBefore(remindAt) && time.isBefore(remindAt.plus(WINDOW))
}

/** PO doc sections 2-4: the defaults of a user without a stored value. */
object NotificationDefaults {
    val QUIET_FROM: LocalTime = LocalTime.of(21, 30)
    val QUIET_TO: LocalTime = LocalTime.of(7, 0)
    const val DAILY_CAP = 2

    /** PO doc T2: on for LOSE or GAIN with a Garmin weigh-in in the last 90 days, else off. */
    const val WEIGH_IN_RECENT_DAYS = 90L

    /**
     * The effective settings: each stored value, else its default. T2 (its cadence, A1) defaults to the suggested cadence
     * (WEEKLY for LOSE/GAIN, N = 7) only for [direction] LOSE or GAIN with a weigh-in ([lastWeighIn]) in the last 90 days
     * before [today], else OFF; the suggestion for HOLD or no direction is BIWEEKLY (N = 14, ADR 0031 section 10 ruling 1).
     * The language defaults to the coach profile's ([profileLanguage]), else Dutch. [weighDays] are the profile's (F25), echoed.
     */
    fun suggestedCadence(direction: WeightDirection?): WeighCadence =
        if (direction == WeightDirection.LOSE || direction == WeightDirection.GAIN) WeighCadence.WEEKLY else WeighCadence.BIWEEKLY

    /** See [suggestedCadence]: the stored values with every default filled in. */
    fun effective(
        stored: StoredNotificationSettings?,
        direction: WeightDirection?,
        lastWeighIn: LocalDate?,
        today: LocalDate,
        profileLanguage: String?,
        weighDays: Set<DayOfWeek> = emptySet(),
    ): NotificationSettings {
        val s = stored ?: StoredNotificationSettings()
        val losesOrGains = direction == WeightDirection.LOSE || direction == WeightDirection.GAIN
        val recent = lastWeighIn != null && !lastWeighIn.isBefore(today.minusDays(WEIGH_IN_RECENT_DAYS))
        val suggested = suggestedCadence(direction)
        val cadence = s.weighCadence ?: if (losesOrGains && recent) suggested else WeighCadence.OFF
        return NotificationSettings(
            enabled = s.enabled ?: true,
            types = PushTypes(
                workout = s.workout ?: true,
                weighIn = cadence != WeighCadence.OFF,
                bodyCheck = s.bodyCheck ?: true,
                garmin = s.garmin ?: true,
                week = s.week ?: false,
                energyLow = s.energyLow ?: true,
                dayCheck = s.dayCheck,
            ),
            weighCadence = cadence,
            quietFrom = s.quietFrom ?: QUIET_FROM,
            quietTo = s.quietTo ?: QUIET_TO,
            dailyCap = s.dailyCap ?: DAILY_CAP,
            details = s.details ?: false,
            pausedUntil = s.pausedUntil,
            language = s.language ?: profileLanguage?.takeIf { it in NotificationSettings.LANGUAGES } ?: "nl",
            suggestedWeighCadence = suggested,
            weighDays = weighDays,
        )
    }
}

/** One ledger row (V36 `notification_sent`): a push to N devices is one row per subject; the rows of one push share [sentAt]. */
data class SentPush(val type: PushType, val subject: String, val sentAt: Instant, val localDate: LocalDate)

/** A notification action button (Chrome, Edge, Firefox, Android; iOS shows none). [action] is the id the service worker sees. */
data class PushAction(val action: String, val title: String)

/**
 * ADR 0031 section 6: the payload JSON `{type, title, body, url, tag, actions?, activityId?}`. Safe on a lock screen by
 * construction (section 5): only [PushWords] makes one.
 */
data class PushPayload(
    val type: String,
    val title: String,
    val body: String,
    val url: String,
    val tag: String,
    val actions: List<PushAction> = emptyList(),
    val activityId: Long? = null,
) {
    /** The body can name a level and a time (T6, ADR 0034 section 2.4): never in a log line or an exception message. */
    override fun toString(): String = "PushPayload(type=$type, redacted)"
}

/** What the planner decided: one push, and the ledger subjects it covers (T1: one per merged activity). */
data class PlannedPush(val type: PushType, val subjects: List<String>, val payload: PushPayload)

/** A per-workout feel (ADR 0031 section 6, rulings L5). */
enum class Feel { GOOD, HARD }

data class ActivityFeel(val feel: Feel, val note: String?, val updatedAt: Instant)

/** One web push subscription (V36 `push_subscription`). [origin] is the web origin it was made from (the VAPID `sub` fallback, rulings L3). */
data class PushDevice(
    val id: Long,
    val endpoint: String,
    val p256dh: String,
    val auth: String,
    val label: String,
    val origin: String?,
    val enabled: Boolean,
    val createdAt: Instant,
    val lastSuccessAt: Instant?,
    val lastFailureAt: Instant?,
)
