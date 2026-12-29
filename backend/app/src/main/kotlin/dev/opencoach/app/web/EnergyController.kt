package dev.opencoach.app.web

import dev.opencoach.core.energy.DisplayPatch
import dev.opencoach.core.energy.DisplayService
import dev.opencoach.core.energy.DisplayView
import dev.opencoach.core.energy.EnergySettingsPatch
import dev.opencoach.core.energy.EnergySettingsService
import dev.opencoach.core.energy.EnergyWipeService
import dev.opencoach.core.energy.Patch
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** The body as a JSON object; anything else is the shape 400 (INVALID_PARAMETER) of ADR 0034 section 9. Unknown fields are ignored. */
internal fun bodyObject(body: Any?): Map<*, *> = body as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")

/** A field the client did not send is [Patch.Absent]; one of the wrong type is [Patch.Malformed] (judged after the consent check, in core). */
private fun <T> Map<*, *>.patch(key: String, convert: (Any?) -> Patch<T>): Patch<T> = if (containsKey(key)) convert(this[key]) else Patch.Absent

private fun asBoolean(value: Any?): Patch<Boolean> = (value as? Boolean)?.let { Patch.Value(it) } ?: Patch.Malformed

/** `null` is a value here: it clears the answer. */
private fun asNullableBoolean(value: Any?): Patch<Boolean?> = if (value == null) Patch.Value(null) else asBoolean(value)

private fun asInt(value: Any?): Patch<Int> = when (value) {
    is Int -> Patch.Value(value)
    is Long -> value.toInt().takeIf { it.toLong() == value }?.let { Patch.Value(it) } ?: Patch.Malformed
    else -> Patch.Malformed
}

private fun asString(value: Any?): Patch<String> = (value as? String)?.let { Patch.Value(it) } ?: Patch.Malformed

/**
 * ADR 0034 sections 1.3, 1.5 and 9: the large text and the start screen of the CURRENT user. Every 200 sets the `gc-display` cookie
 * ([DisplayCookie]) so the web shell can render without a flash.
 */
@RestController
@RequestMapping("/api/display")
class DisplayController(private val service: DisplayService) {

    @GetMapping
    fun view(request: HttpServletRequest, response: HttpServletResponse): DisplayResponse = answer(service.view(request.userId()), response)

    /**
     * Check order: body shape (400 INVALID_PARAMETER), `startScreen` ENERGY while Energie is off (409 ENERGY_OFF), the fields (400 DISPLAY_INVALID
     * with `field`), then the write. An absent key keeps the stored value.
     */
    @PutMapping
    fun save(@RequestBody(required = false) body: Any?, request: HttpServletRequest, response: HttpServletResponse): DisplayResponse {
        val json = bodyObject(body)
        val patch = DisplayPatch(
            json.patch("largeText", ::asBoolean), json.patch("startScreen", ::asString),
            json.patch("colourMode", ::asString), json.patch("accent", ::asString),
        )
        return answer(service.save(request.userId(), patch), response)
    }

    private fun answer(view: DisplayView, response: HttpServletResponse): DisplayResponse {
        response.addHeader(HttpHeaders.SET_COOKIE, DisplayCookie.header(view))
        return view.toResponse()
    }
}

/**
 * ADR 0034 sections 2 and 9: the consent, the settings (medication answer, threshold) and the wipe of the CURRENT user. Through the unchanged `/api`
 * filter and the login session. Nothing here logs a request or a value (section 2.4). Writes of the settings need the current consent (409
 * ENERGY_CONSENT_REQUIRED) before any field is judged.
 */
@RestController
@RequestMapping("/api/energy")
class EnergyController(
    private val settings: EnergySettingsService,
    private val wipe: EnergyWipeService,
    private val display: DisplayService,
) {

    @GetMapping("/consent")
    fun consent(request: HttpServletRequest): ConsentResponse = settings.consent(request.userId()).toResponse()

    /** Idempotent. 400 CONSENT_VERSION_MISMATCH for another version than the current one; a missing or non-text `version` is INVALID_PARAMETER. */
    @PostMapping("/consent")
    fun accept(@RequestBody(required = false) body: Any?, request: HttpServletRequest): ConsentResponse {
        val version = bodyObject(body)["version"] as? String ?: throw InvalidParameterException("version must be text")
        return settings.acceptConsent(request.userId(), version).toResponse()
    }

    @GetMapping("/settings")
    fun readSettings(request: HttpServletRequest): EnergySettingsResponse = settings.settings(request.userId()).toResponse()

    /** An absent key keeps the stored value; `"heartRateMedication": null` clears it. 409 before 400 ENERGY_SETTINGS_INVALID (with `field`). */
    @PutMapping("/settings")
    fun saveSettings(@RequestBody(required = false) body: Any?, request: HttpServletRequest): EnergySettingsResponse {
        val json = bodyObject(body)
        val patch = EnergySettingsPatch(
            json.patch("heartRateMedication", ::asNullableBoolean), json.patch("threshold", ::asInt), json.patch("questions", ::asBoolean),
            json.patch("exercises", ::asBoolean),
        )
        return settings.save(request.userId(), patch).toResponse()
    }

    /**
     * "Wis mijn energiegegevens": one transaction, 204 also when nothing is stored (ADR 0034 section 2.3). Energie is then off, so the effective start
     * screen may have changed: the `gc-display` cookie is refreshed.
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun erase(request: HttpServletRequest, response: HttpServletResponse) {
        val userId = request.userId()
        wipe.wipe(userId)
        response.addHeader(HttpHeaders.SET_COOKIE, DisplayCookie.header(display.view(userId)))
    }
}
