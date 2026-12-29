package dev.opencoach.app.web

import dev.opencoach.core.energy.DisplayService
import dev.opencoach.core.onboarding.CompletedVia
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.FunctionsService
import dev.opencoach.core.onboarding.GarminAnswer
import dev.opencoach.core.onboarding.OnboardingService
import dev.opencoach.core.onboarding.OnboardingStep
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.DayOfWeek
import java.time.LocalDate
import org.springframework.http.HttpHeaders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The field of a JSON body as the client sent it; anything but an object is a 400 INVALID_PARAMETER (ADR 0033 section 9: unknown fields are ignored). */
private fun Any?.field(name: String): Any? = (this as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object"))[name]

/** ADR 0033 sections 2 and 9: the flow's server state of the CURRENT user. Through the unchanged `/api` filter and the login session. */
@RestController
@RequestMapping("/api/onboarding")
class OnboardingController(private val service: OnboardingService) {

    @GetMapping
    fun view(request: HttpServletRequest): OnboardingResponse = service.view(request.userId()).toResponse()

    @PutMapping
    fun saveStep(@RequestBody(required = false) body: Any?, request: HttpServletRequest): OnboardingResponse {
        val step = (body.field("step") as? String)?.let { name -> OnboardingStep.entries.firstOrNull { it.name == name } }
            ?: throw InvalidParameterException("step must be one of WELCOME, GARMIN, FUNCTIONS, COACH")
        return service.saveStep(request.userId(), step).toResponse()
    }

    @PostMapping("/finish")
    fun finish(@RequestBody(required = false) body: Any?, request: HttpServletRequest): OnboardingResponse {
        val via = (body.field("via") as? String)?.let { name -> listOf(CompletedVia.DONE, CompletedVia.LATER).firstOrNull { it.name == name } }
            ?: throw InvalidParameterException("via must be DONE or LATER")
        return service.finish(request.userId(), via).toResponse()
    }
}

/** ADR 0033 sections 3 and 9: the switches of the CURRENT user and the "Heb je een Garmin?" answer. */
@RestController
@RequestMapping("/api/functions")
class FunctionsController(private val service: FunctionsService, private val display: DisplayService) {

    @GetMapping
    fun view(request: HttpServletRequest): FunctionsResponse = service.view(request.userId()).toResponse()

    /**
     * Check order: path and body shape (400), then the write (`energy` on without the current consent: 409 ENERGY_CONSENT_REQUIRED, ADR 0034
     * section 9). `coach` is not a switch: its only way is the consent. Switching Energie changes the effective start screen, so that call
     * refreshes the `gc-display` cookie ([DisplayCookie]).
     */
    @PutMapping("/{name}")
    fun set(
        @PathVariable name: String,
        @RequestBody(required = false) body: Any?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ): FunctionsResponse {
        val function = FunctionName.entries.firstOrNull { it.name.lowercase() == name }
            ?: throw InvalidParameterException("The function must be one of week, food, weight, energy")
        val on = body.field("on") as? Boolean ?: throw InvalidParameterException("on must be true or false")
        val userId = request.userId()
        service.set(userId, function, on)
        if (function == FunctionName.ENERGY) response.addHeader(HttpHeaders.SET_COOKIE, DisplayCookie.header(display.view(userId)))
        return service.view(userId).toResponse()
    }

    /**
     * ADR 0051 section 6.1: the answer to "Hulp bij plannen". The only check is the body (400 `on` missing or not a boolean); nothing else refuses it
     * (in demo mode the filter answers 403 first). Yes while Weekplan is off turns Weekplan on too (H4).
     */
    @PutMapping("/planning")
    fun setPlanning(@RequestBody(required = false) body: Any?, request: HttpServletRequest): FunctionsResponse {
        val on = body.field("on") as? Boolean ?: throw InvalidParameterException("on must be true or false")
        val userId = request.userId()
        service.setPlanning(userId, on)
        return service.view(userId).toResponse()
    }

    /** ADR 0051 H8 and section 6.1: the question was on a screen in the weekend of `friday`. 400 unless a date that is a Friday; every other case is 200. */
    @PutMapping("/planning/asked")
    fun reportAsked(@RequestBody(required = false) body: Any?, request: HttpServletRequest): FunctionsResponse {
        val friday = (body.field("friday") as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { it.dayOfWeek == DayOfWeek.FRIDAY }
            ?: throw InvalidParameterException("friday must be a date that is a Friday")
        val userId = request.userId()
        service.reportAsked(userId, friday)
        return service.view(userId).toResponse()
    }

    /** Check order: body shape (400: no string `answer`), GARMIN_CONNECTED (409), then the value (400: not YES or NO). */
    @PutMapping("/garmin")
    fun setGarminAnswer(@RequestBody(required = false) body: Any?, request: HttpServletRequest): FunctionsResponse {
        val text = body.field("answer") as? String ?: throw InvalidParameterException("answer must be YES or NO")
        val userId = request.userId()
        service.requireNoKey(userId)
        val answer = GarminAnswer.entries.firstOrNull { it.name == text } ?: throw InvalidParameterException("answer must be YES or NO")
        service.setGarminAnswer(userId, answer)
        return service.view(userId).toResponse()
    }
}
