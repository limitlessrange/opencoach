package dev.opencoach.app.web

import dev.opencoach.app.auth.ClientType
import dev.opencoach.app.push.PushRelay
import dev.opencoach.app.push.VapidKeyStore
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.CallerSession
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.InvalidFeelException
import dev.opencoach.core.notify.InvalidNotificationSettingsException
import dev.opencoach.core.notify.InvalidSubscriptionException
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.notify.NotificationSettings
import dev.opencoach.core.notify.PauseUntil
import dev.opencoach.core.notify.PushTypes
import dev.opencoach.core.notify.Subscription
import dev.opencoach.core.notify.WeighCadence
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalTime

/** Push is off on this server: the VAPID key cannot be made or read (the secrets key or the key file). Fixed text. */
class PushUnavailableException : RuntimeException("Push notifications are not available on this server")

/**
 * ADR 0031 section 6: the notification settings, the pause, the devices and the VAPID key. Through the unchanged `/api`
 * Host/Origin/JSON filter and the login session. A device's endpoint and keys are never returned or logged.
 */
@RestController
@RequestMapping("/api/notifications")
class NotificationController(private val service: NotificationService, private val vapid: VapidKeyStore, private val relay: PushRelay) {

    /** ADR 0050 P6: where the iPhone app subscribes. `{relay: null}` = this server sends no notifications to the app. 404 = an older server. */
    @GetMapping("/app-push")
    fun appPush(): AppPushResponse = AppPushResponse(relay.address)

    @GetMapping("/vapid-key")
    fun vapidKey(): VapidKeyResponse = VapidKeyResponse((vapid.keys() ?: throw PushUnavailableException()).publicKeyBase64Url)

    @GetMapping("/settings")
    fun settings(http: HttpServletRequest): NotificationSettingsResponse = respond(http.userId(), service.settings(http.userId()))

    /** The settings response with what the page does not show (`hidden`) and whether a reminder reaches a device (`reachesDevice`), ADR 0035 section 11.7. */
    private fun respond(userId: UserId, settings: NotificationSettings) = settings.toResponse(service.hidden(userId), service.reachesDevice(userId, settings))

    /**
     * ADR 0035 section 11.7: the answer to "an evening reminder?". Writes only its own column, also for a person without a settings row; no consent
     * check (a preference, not a health answer). 400 INVALID_PARAMETER when the body is not an object, 400 INVALID_NOTIFICATION_SETTINGS `field: on`
     * when `on` is absent, null or not a boolean.
     */
    @PutMapping("/day-check")
    fun saveDayCheck(@RequestBody(required = false) body: Any?, http: HttpServletRequest): NotificationSettingsResponse {
        val on = bodyObject(body)["on"] as? Boolean ?: throw InvalidNotificationSettingsException("on")
        return respond(http.userId(), service.saveDayCheck(http.userId(), on))
    }

    /**
     * A1: every value is required; `types.weighIn` is ignored (the cadence decides) and so is `pausedUntil` (A3.5: a pause changes
     * only through POST /pause, so a stale screen cannot lift one). A6: `weighDays` is the coach profile's and read-only here; the
     * retired `weighDay` (F25.3) of an older client is ignored like any unknown field.
     */
    @PutMapping("/settings")
    fun saveSettings(@RequestBody body: NotificationSettingsBody, http: HttpServletRequest): NotificationSettingsResponse {
        fun <T> required(value: T?, field: String): T = value ?: throw InvalidNotificationSettingsException(field)
        val types = required(body.types, "types")
        val settings = NotificationSettings(
            enabled = required(body.enabled, "enabled"),
            types = PushTypes(
                workout = required(types.workout, "types.workout"),
                weighIn = false,
                bodyCheck = required(types.bodyCheck, "types.bodyCheck"),
                garmin = required(types.garmin, "types.garmin"),
                week = required(types.week, "types.week"),
                // The two below are passed to the service as SENT (null = absent); the one upsert decides, so nothing is read here (a yes given
                // in between cannot be written over).
                energyLow = types.energyLow ?: true,
                dayCheck = types.dayCheck,
            ),
            weighCadence = WeighCadence.entries.firstOrNull { it.name == body.weighCadence } ?: throw InvalidNotificationSettingsException("weighCadence"),
            quietFrom = time(body.quietFrom, "quietFrom"),
            quietTo = time(body.quietTo, "quietTo"),
            dailyCap = required(body.dailyCap, "dailyCap"),
            details = required(body.details, "details"),
            pausedUntil = null,
            language = required(body.language, "language"),
        )
        // ADR 0034 section 7.1 and ADR 0035 section 11.7: absent = unchanged; a dayCheck false never turns NULL (never asked) into an answer.
        return respond(http.userId(), service.saveSettings(http.userId(), settings, energyLow = types.energyLow, dayCheck = types.dayCheck))
    }

    @PostMapping("/pause")
    fun pause(@RequestBody body: PauseBody, http: HttpServletRequest): NotificationSettingsResponse {
        val until = when (body.until) {
            null -> null
            "morning" -> PauseUntil.MORNING
            "7d" -> PauseUntil.SEVEN_DAYS
            else -> throw InvalidNotificationSettingsException("until")
        }
        return respond(http.userId(), service.pause(http.userId(), until))
    }

    @GetMapping("/devices")
    fun devices(http: HttpServletRequest): List<PushDeviceResponse> = service.devices(http.userId()).map { it.toResponse() }

    /**
     * Subscribe; the same endpoint again updates the device (idempotent). The web origin of the request is kept as the VAPID `sub` fallback.
     * ADR 0050 P5: the login session comes from the authenticated request, never from the body.
     */
    @PostMapping("/devices")
    fun subscribe(@RequestBody body: SubscribeBody, http: HttpServletRequest): PushDeviceResponse {
        val keys = body.keys ?: throw InvalidSubscriptionException("keys")
        val subscription = Subscription(
            endpoint = body.endpoint ?: throw InvalidSubscriptionException("endpoint"),
            p256dh = keys.p256dh ?: throw InvalidSubscriptionException("keys.p256dh"),
            auth = keys.auth ?: throw InvalidSubscriptionException("keys.auth"),
            label = body.label,
            language = body.language,
            origin = http.getHeader("Origin")?.trim()?.trimEnd('/')?.takeIf { WEB_ORIGIN.matches(it) },
            session = SessionRequests.session(http)?.let { CallerSession(it.sessionId, it.client == ClientType.APP) },
        )
        return service.subscribe(http.userId(), subscription).toResponse()
    }

    @PatchMapping("/devices/{id}")
    fun updateDevice(@PathVariable id: String, @RequestBody body: DevicePatchBody, http: HttpServletRequest): PushDeviceResponse =
        service.updateDevice(http.userId(), deviceId(id), body.enabled, body.label).toResponse()

    @DeleteMapping("/devices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteDevice(@PathVariable id: String, http: HttpServletRequest) {
        service.deleteDevice(http.userId(), deviceId(id))
    }

    /** Sends now: ignores quiet hours, the pause and the cap; no ledger row. */
    @PostMapping("/devices/{id}/test")
    fun test(@PathVariable id: String, http: HttpServletRequest): TestPushResponse = service.testDevice(http.userId(), deviceId(id)).toResponse()

    private fun deviceId(id: String): Long = id.toLongOrNull()?.takeIf { it > 0 } ?: throw InvalidParameterException("id must be a positive number")

    private fun time(text: String?, field: String): LocalTime {
        if (text == null || !HH_MM.matches(text)) throw InvalidNotificationSettingsException(field)
        return LocalTime.parse(text)
    }

    private companion object {
        val HH_MM = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
        val WEB_ORIGIN = Regex("https?://[^/\\s]{1,280}")
    }
}

/** ADR 0031 section 6 (rulings L5): the per-workout feel. Another user's activity id is exactly an unknown id (404). */
@RestController
@RequestMapping("/api/workouts/{activityId}/feel")
class WorkoutFeelController(private val service: NotificationService) {

    @PutMapping
    fun save(@PathVariable activityId: String, @RequestBody body: FeelBody, http: HttpServletRequest): FeelResponse {
        val feel = Feel.entries.firstOrNull { it.name == body.feel } ?: throw InvalidFeelException("feel")
        return service.saveFeel(http.userId(), id(activityId), feel, body.note, body.noteSent).toResponse()
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable activityId: String, http: HttpServletRequest) {
        service.deleteFeel(http.userId(), id(activityId))
    }

    private fun id(text: String): Long = text.toLongOrNull() ?: throw InvalidParameterException("id must be a number")
}
