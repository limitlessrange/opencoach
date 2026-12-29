package dev.opencoach.mobile.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonPrimitive

// Push notifications v1 (ADR 0031 section 6): the settings, the devices and the per-workout feel. The app edits the settings, lists the devices (the web's
// and its own, ADR 0050), registers this phone through the relay when the person turns notifications on, and answers "Hoe ging het?".
// Mirrors the ADR table; unknown enum values decode to UNKNOWN.

/** How often the weigh-in reminder comes (T2). `OFF` turns T2 off. */
@Serializable(with = WeighCadence.S::class)
enum class WeighCadence {
    WEEKLY, BIWEEKLY, OFF, UNKNOWN;
    object S : LenientEnumSerializer<WeighCadence>("WeighCadence", entries, UNKNOWN)
}

/** How a workout felt (the feel block, ADR 0031 section 6). */
@Serializable(with = Feel.S::class)
enum class Feel {
    GOOD, HARD, UNKNOWN;
    object S : LenientEnumSerializer<Feel>("Feel", entries, UNKNOWN)
}

/** The five types of PO doc section 2: T1 workout, T2 weighIn, T3 bodyCheck, T4 garmin, T5 week. */
@Serializable
data class NotificationTypes(
    val workout: Boolean = true,
    val weighIn: Boolean = true,
    val bodyCheck: Boolean = true,
    val garmin: Boolean = true,
    val week: Boolean = false,
    /** T6 (ADR 0034 section 7); absent (an older server) = on, the stored default; a PUT carries it back as read. */
    val energyLow: Boolean = true,
    /**
     * T7, the evening reminder of the daily check (ADR 0035 section 11.7): the server reads NULL (not asked) as false. Null here = an older server that
     * sends none: a PUT then leaves the key out, so it is what it is today. A PUT carries the value as read (`false` never turns a NULL into a no).
     */
    val dayCheck: Boolean? = null,
)

/** `GET/PUT /api/notifications/settings`; GET answers the effective values (defaults filled in). Times are "HH:mm", `pausedUntil` an instant. */
@Serializable
data class NotificationSettings(
    val enabled: Boolean = true,
    val types: NotificationTypes = NotificationTypes(),
    val weighCadence: WeighCadence = WeighCadence.WEEKLY,
    /**
     * GET only (ADR 0031 A6, ADR 0022 F25.3): the profile's weigh plan echoed, ISO weekdays 1-7, empty = no plan. It is edited in the
     * coach profile, never here, so a PUT leaves it out ([OpenCoachApi.putNotificationSettings]). `weighDay` is retired.
     */
    val weighDays: List<Int> = emptyList(),
    val quietFrom: String = "21:30",
    val quietTo: String = "07:00",
    val dailyCap: Int = 2,
    val details: Boolean = false,
    val pausedUntil: String? = null,
    val language: String? = null,
    /** GET only (ADR 0031 A1): WEEKLY for LOSE/GAIN, BIWEEKLY for HOLD or no direction; what to preselect when T2 is turned on from OFF. */
    val suggestedWeighCadence: WeighCadence? = null,
    /**
     * GET only (ADR 0033 section 9, 3.3): the `types` keys the Meldingen page does not show (an off function, or `workout`/`garmin` without a
     * key). Their stored values stay and a PUT still carries them; absent (an older server) = nothing hidden.
     */
    val hidden: List<String> = emptyList(),
    /** GET only (ADR 0035 section 11.7): "HH:mm" of the reminder; absent (an older server) = no row at Meldingen. A PUT leaves it out. */
    val dayCheckAt: String? = null,
    /** GET only (section 11.7): notifications are on and at least one device is enabled (a pause does not count); absent = unknown. A PUT leaves it out. */
    val reachesDevice: Boolean? = null,
)

/** A device id arrives as a number or a string; the app only hands it back in a path. */
object FlexIdSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("dev.opencoach.mobile.api.FlexId", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): String =
        (decoder as? JsonDecoder)?.decodeJsonElement()?.jsonPrimitive?.content ?: decoder.decodeString()
    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

/** One entry of `GET /api/notifications/devices` (never the endpoint or the keys). */
@Serializable
data class NotificationDevice(
    @Serializable(with = FlexIdSerializer::class) val id: String,
    val label: String,
    val enabled: Boolean = true,
    val createdAt: String? = null,
    val lastSuccessAt: String? = null,
    val lastFailureAt: String? = null,
)

/** `GET /api/notifications/app-push` (ADR 0050 P6): where this server's app notifications go (`https://push.opencoach.nl`); null = this server has them off. 404 = an older server. */
@Serializable
data class AppPushInfo(val relay: String? = null)

/** The keys of `POST /api/notifications/devices` (ADR 0050 P6): the device's public key and secret, base64url. */
@Serializable
data class SubscribeKeys(val p256dh: String, val auth: String) {
    override fun toString(): String = "SubscribeKeys(p256dh=***, auth=***)"
}

/** `POST /api/notifications/devices` (ADR 0050 P6): `{endpoint, keys: {p256dh, auth}, label, language}`; the answer is the device (as in the list). */
@Serializable
data class SubscribeInput(val endpoint: String, val keys: SubscribeKeys, val label: String, val language: String) {
    /** The endpoint holds the Apple token of this phone (`<relay>/v1/push/<token>`): never printed. */
    override fun toString(): String = "SubscribeInput(endpoint=***, keys=$keys, label=$label, language=$language)"
}

/** `POST /api/notifications/devices/{id}/test`: sent now, ignoring quiet hours and the cap; `status` and `reason` as the push service answered. */
@Serializable
data class NotificationTestResult(val ok: Boolean = false, val status: Int? = null, val reason: String? = null)

/** `POST /api/notifications/pause`: `morning` (the next end of quiet hours), `7d`, or null (resume). */
@Serializable
data class PauseInput(val until: String? = null)

/** `GET /api/workouts/{id}` `feel` and the answer of `PUT .../feel`. */
@Serializable
data class WorkoutFeel(val feel: Feel, val note: String? = null, val updatedAt: String? = null)

/** The longest note the server takes (ADR 0031 section 6). */
const val FEEL_NOTE_MAX = 200
