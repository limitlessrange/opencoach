package dev.opencoach.app.web

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSetter
import dev.opencoach.core.notify.ActivityFeel
import dev.opencoach.core.notify.DayCheckTime
import dev.opencoach.core.notify.NotificationSettings
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.TestResult
import java.time.Instant
import java.time.format.DateTimeFormatter

/** ADR 0031 section 6 (A1): web-only DTOs of the notification endpoints. The endpoint and the keys of a device are never in one. */
data class NotificationTypesResponse(val workout: Boolean, val weighIn: Boolean, val bodyCheck: Boolean, val garmin: Boolean, val week: Boolean, val energyLow: Boolean,
    /** ADR 0035 section 11.7: NULL (not asked) reads as false here. */
    val dayCheck: Boolean,
)

data class NotificationSettingsResponse(
    val enabled: Boolean,
    val types: NotificationTypesResponse,
    val weighCadence: String,
    val quietFrom: String,
    val quietTo: String,
    val dailyCap: Int,
    val details: Boolean,
    val pausedUntil: Instant?,
    val language: String,
    val suggestedWeighCadence: String,
    /** ADR 0031 A6, read-only: the coach profile's weigh days (ISO 1-7, sorted; `[]` = no plan). A PUT ignores it. */
    val weighDays: List<Int>,
    /** ADR 0033 section 9: the `types` keys the Meldingen page does not show (off function, or workout/garmin without a key). */
    val hidden: List<String>,
    /** ADR 0035 section 11.7: when the evening reminder T7 is due, "HH:mm" ([dev.opencoach.core.notify.DayCheckTime.remindAt] of the quiet hours). */
    val dayCheckAt: String,
    /** ADR 0035 section 11.7: notifications are on and at least one device is enabled; a pause does not count. */
    val reachesDevice: Boolean,
)

data class PushDeviceResponse(
    val id: Long,
    val label: String,
    val enabled: Boolean,
    val createdAt: Instant,
    val lastSuccessAt: Instant?,
    val lastFailureAt: Instant?,
)

data class TestPushResponse(val ok: Boolean, val status: Int?, val reason: String?)

data class VapidKeyResponse(val publicKey: String)

/** ADR 0050 P6: the push relay the iPhone app may subscribe at; null when this server has none. */
data class AppPushResponse(val relay: String?)

data class FeelResponse(val feel: String, val note: String?, val updatedAt: Instant)

// Request bodies: every member nullable and loosely typed, so that a missing or bad value is the endpoint's own 400 with a field.
data class NotificationTypesBody(val workout: Boolean?, val weighIn: Boolean?, val bodyCheck: Boolean?, val garmin: Boolean?, val week: Boolean?, val energyLow: Boolean? = null, val dayCheck: Boolean? = null)
data class NotificationSettingsBody(
    val enabled: Boolean?,
    val types: NotificationTypesBody?,
    val weighCadence: String?,
    val quietFrom: String?,
    val quietTo: String?,
    val dailyCap: Int?,
    val details: Boolean?,
    val pausedUntil: String?,
    val language: String?,
)

data class PauseBody(val until: String?)

data class SubscriptionKeysBody(val p256dh: String?, val auth: String?)

data class SubscribeBody(val endpoint: String?, val keys: SubscriptionKeysBody?, val label: String?, val language: String?)

data class DevicePatchBody(val enabled: Boolean?, val label: String?)

/**
 * A3.4: an ABSENT `note` (the service worker's actions send only `{feel}`) keeps the stored note; `null` or `""` clears it.
 * The setter records that the key was sent.
 */
data class FeelBody(val feel: String?) {
    var note: String? = null
        @JsonSetter("note") set(value) {
            field = value
            noteSent = true
        }

    @get:JsonIgnore
    var noteSent: Boolean = false
        private set
}

private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun NotificationSettings.toResponse(hidden: List<String>, reachesDevice: Boolean) = NotificationSettingsResponse(
    enabled = enabled,
    types = NotificationTypesResponse(types.workout, weighInOn, types.bodyCheck, types.garmin, types.week, types.energyLow, types.dayCheck == true),
    weighCadence = weighCadence.name,
    quietFrom = quietFrom.format(HH_MM),
    quietTo = quietTo.format(HH_MM),
    dailyCap = dailyCap,
    details = details,
    pausedUntil = pausedUntil,
    language = language,
    suggestedWeighCadence = suggestedWeighCadence.name,
    weighDays = weighDays.map { it.value }.sorted(),
    hidden = hidden,
    dayCheckAt = DayCheckTime.remindAt(quietFrom, quietTo).format(HH_MM),
    reachesDevice = reachesDevice,
)

fun PushDevice.toResponse() = PushDeviceResponse(id, label, enabled, createdAt, lastSuccessAt, lastFailureAt)

fun TestResult.toResponse() = TestPushResponse(ok, status, reason)

fun ActivityFeel.toResponse() = FeelResponse(feel.name, note, updatedAt)
