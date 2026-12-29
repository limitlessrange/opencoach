package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0033 O5 (design D94): every step of the onboarding flow, the sub-states of step 1, the week strip in every state of ADR section 4 and
 * Vandaag during the first sync, from the ADR's contract fixtures (`adr33-*.json`; a state the fixtures do not hold is the nearest fixture with
 * one field changed, named in [variant]). Default size and AX5, light (dark for two steps), on the iPhone and on the iPad (two columns from 900 pt).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*OnboardingSnapshot*'`; PNGs in ui/build/snapshots/onboarding/<state>/.
 */
class OnboardingSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    /** A fixture with one field changed (the contract's shape, another state). */
    private fun variant(name: String, from: String, to: String): String {
        val text = fx(name)
        check(text.contains(from)) { "$name has no `$from`" }
        return text.replace(from, to)
    }

    private val phone = listOf(Variant("iphone-light", 393, 1500), Variant("ax5-light", 393, 4800, ax5 = true))
    private val phoneDark = listOf(Variant("iphone-dark", 393, 1500, dark = true), Variant("ax5-dark", 393, 4800, dark = true, ax5 = true))
    private val ipad = listOf(Variant("ipad-light", 1180, 820), Variant("ipad-dark", 1180, 820, dark = true))
    private val ipadNarrow = listOf(Variant("ipad-portrait-light", 834, 1180))

    private fun onboardingAt(step: String): String = when (step) {
        "WELCOME" -> fx("adr33-onboarding-new")
        "GARMIN" -> fx("adr33-onboarding-step-garmin")
        "FUNCTIONS" -> fx("adr33-onboarding-functions")
        else -> fx("adr33-onboarding-step-coach")
    }

    private fun shoot(name: String, step: String, functions: String, vs: List<Variant>, extra: Map<String, String> = emptyMap(), lang: String = "nl") {
        val files = Snapshots.render(
            "onboarding/$name", "today", vs, auth = AuthState.Ready, lang = lang, today = "2026-12-05",
            routes = mapOf("/api/onboarding" to onboardingAt(step), "/api/functions" to functions) + extra,
        )
        assertTrue(files.all { it.length() > 8_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val allOn by lazy { fx("adr33-functions-all-on") }
    private val coachOff by lazy { fx("adr33-functions-all-on-coach-off") }
    private val integrationsOff by lazy { variant("plan-integrations", "\"enabled\": true }", "\"enabled\": false }") }
    // No model and the coach off: the integrations-off variant with one more field changed (A12: the no-model shot is the consent's own state).
    private val integrationsNoModel by lazy { integrationsOff.replace("\"available\": true", "\"available\": false") }

    // A11: the strip of steps 2-3 and Vandaag shows the learning state (180 planned days), the state a person sees most.
    private val backfill by lazy { fx("adr33-sync-status-backfill-progress-learning") }

    // A11: the coach profile as a person who has not chosen a direction yet (the contract's `plan-profile` with `weightDirection` null).
    private val noDirection by lazy { mapOf("/api/coach/profile" to variant("plan-profile", "\"weightPaceKgPerWeek\": 0.5, \"weightDirection\": \"LOSE\"", "\"weightPaceKgPerWeek\": null, \"weightDirection\": null")) }

    // ---- Welkom, Stap 1 ----

    @Test
    fun `Welkom`() {
        shoot("welcome", "WELCOME", allOn, phone + phoneDark.take(1) + ipad.take(1) + ipadNarrow, mapOf("/api/onboarding" to fx("adr33-onboarding-new")))
    }

    @Test
    fun `Stap 1 asks whether there is a Garmin`() =
        shoot("garmin-ask", "GARMIN", fx("adr33-functions-pending-unanswered"), phone + ipad.take(1))

    @Test
    fun `Stap 1 asks for the key`() = shoot("garmin-key", "GARMIN", fx("adr33-functions-pending"), phone + phoneDark.take(1) + ipad.take(1))

    @Test
    fun `Stap 1 without a Garmin`() = shoot("garmin-none", "GARMIN", fx("adr33-functions-none"), phone + ipad.take(1))

    @Test
    fun `Stap 1 connected`() = shoot("garmin-connected", "GARMIN", allOn, phone + ipad.take(1))

    // ---- Stap 2 ----

    @Test
    fun `Stap 2 with everything on`() = shoot("functions", "FUNCTIONS", allOn, phone + phoneDark + ipad + ipadNarrow, mapOf("/api/onboarding" to fx("adr33-onboarding-functions"), "/api/sync/status" to backfill) + noDirection)

    @Test
    fun `Stap 2 with Eten off`() = shoot("functions-eten-off", "FUNCTIONS", fx("adr33-functions-found"), phone.take(1) + ipad.take(1), mapOf("/api/sync/status" to backfill))

    @Test
    fun `Stap 2 without a Garmin`() = shoot("functions-none", "FUNCTIONS", fx("adr33-functions-none"), phone.take(1) + ipad.take(1))

    // ---- Stap 3 ----

    @Test
    fun `Stap 3 asks for consent`() = shoot("coach-consent", "COACH", coachOff, phone + phoneDark.take(1) + ipad.take(1), mapOf("/api/integrations" to integrationsOff, "/api/sync/status" to backfill))

    @Test
    fun `Stap 3 without a model`() = shoot("coach-no-model", "COACH", coachOff, phone + ipad.take(1), mapOf("/api/integrations" to integrationsNoModel))

    @Test
    fun `Stap 3 after a resume with the coach on`() = shoot("coach-on", "COACH", allOn, phone + ipad.take(1))

    /** #331: the steps of the first setup at the largest text size on the narrowest phone. */
    @Test
    fun `the steps at the largest text size on a narrow phone`() {
        val narrow = listOf(Variant("320-ax5", 320, 7000, ax5 = true))
        shoot("welcome", "WELCOME", allOn, narrow)
        shoot("garmin-ask", "GARMIN", fx("adr33-functions-pending-unanswered"), narrow)
        shoot("garmin-key", "GARMIN", fx("adr33-functions-pending"), narrow)
        shoot("garmin-none", "GARMIN", fx("adr33-functions-none"), narrow)
        shoot("garmin-connected", "GARMIN", allOn, narrow)
        shoot("functions", "FUNCTIONS", allOn, narrow, mapOf("/api/sync/status" to backfill) + noDirection)
        shoot("coach-consent", "COACH", coachOff, narrow, mapOf("/api/integrations" to integrationsOff, "/api/sync/status" to backfill))
    }

    // ---- the week strip in each state of section 4 (step 2) ----

    private fun status(name: String): String = fx("adr33-sync-status-backfill-$name")

    private fun strip(name: String, sync: String, functions: String = allOn) =
        shoot("strip/$name", "FUNCTIONS", functions, phone.take(2), mapOf("/api/sync/status" to sync))

    @Test
    fun `The strip without a key`() = strip("no-key", backfill, fx("adr33-functions-pending"))

    @Test
    fun `The strip at the start`() = strip("start", status("progress-start"))

    @Test
    fun `The strip while learning`() = strip("learning", status("progress-learning"))

    @Test
    fun `The strip when the normal is known`() = strip("known", status("progress-known"))

    @Test
    fun `The strip while the rest comes in`() = strip("rest", status("rest"))

    @Test
    fun `The strip when all is in`() = strip("done", status("done"))

    @Test
    fun `The strip when all is in but short`() = strip("short", status("short"))

    @Test
    fun `The strip when all is in but one day short`() = strip("short-one", status("short-one"))

    @Test
    fun `The strip when the sync failed`() = strip("failed", status("failed"))

    // ---- Vandaag during the first sync ----

    private fun today(name: String, sync: String, vs: List<Variant>, functions: String = allOn) {
        val files = Snapshots.render(
            "onboarding/today/$name", "today", vs, auth = AuthState.Ready, today = "2026-12-05", status = "adr33-status-first-sync",
            routes = mapOf(
                "/api/onboarding" to fx("adr33-onboarding-done"), "/api/functions" to functions, "/api/sync/status" to sync,
                "/api/home" to fx("adr33-home-first-sync"),
            ),
        )
        assertTrue(files.all { it.length() > 8_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val todayPhone = listOf(Variant("iphone-light", 393, 1500), Variant("ax5-light", 393, 4200, ax5 = true), Variant("iphone-dark", 393, 1500, dark = true))

    @Test
    fun `Vandaag during the first sync`() = today("first-sync", backfill, todayPhone + ipad.take(1))

    @Test
    fun `Vandaag with the coach waiting`() = today("coach-reading", backfill, todayPhone.take(1), allOn)

    // ADR 0048 R22: nothing fetched yet and the sync not running: the waiting strip with Nu ophalen (default size, dark and the largest text size).
    @Test
    fun `Vandaag before the first fetch with the sync idle`() =
        today("waiting", fx("adr33-sync-status-backfill-progress-start").replace("\"active\" : true", "\"active\" : false"), todayPhone)

    @Test
    fun `Vandaag with a failed first sync`() = today("failed", status("failed"), todayPhone.take(1))

    // ---- English ----

    @Test
    fun `Stap 2 in English`() = shoot("functions-en", "FUNCTIONS", allOn, phone.take(1), mapOf("/api/sync/status" to backfill), lang = "en")
}
