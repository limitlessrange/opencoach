package dev.opencoach.app.config

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.isValidBootstrapPassword
import dev.opencoach.app.auth.normalizeUsername
import dev.opencoach.app.settings.CoachProperties
import dev.opencoach.app.settings.FeedbackProperties
import dev.opencoach.app.settings.GarminProperties

/**
 * ADR 0044 section 5.1 D2: with demo mode on, start fails with one fixed message naming the first unmet condition, so the
 * demo can never run against real Garmin data, a paid model or GitHub. The messages hold no configured value.
 */
class DemoStartGuard(
    private val auth: AuthProperties,
    private val coach: CoachProperties,
    private val feedback: FeedbackProperties,
    private val garmin: GarminProperties,
) {
    fun check() {
        check(auth.enabled) { "Demo mode needs OPENCOACH_AUTH_ENABLED=true" }
        check(normalizeUsername(auth.username) != null && isValidBootstrapPassword(auth.password)) { "Demo mode needs a valid OPENCOACH_AUTH_USERNAME and OPENCOACH_AUTH_PASSWORD (the account it announces)" }
        check(coach.provider == "fake") { "Demo mode needs OPENCOACH_COACH_PROVIDER=fake (no paid model)" }
        check(feedback.token == null) { "Demo mode needs OPENCOACH_FEEDBACK_GITHUB_TOKEN to be unset (no GitHub)" }
        val host = garmin.baseUrl.host?.lowercase()?.trimEnd('.')
        check(host == null || !(host == GARMIN_DOMAIN || host.endsWith(".$GARMIN_DOMAIN"))) {
            "Demo mode needs OPENCOACH_GARMIN_BASEURL to point at the stub, not at Garmin"
        }
    }

    private companion object {
        const val GARMIN_DOMAIN = "garmin.com"
    }
}
