package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.CheckinHarness
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.noSpots
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.spotWord
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.CheckinHarness.top
import dev.opencoach.mobile.ui.screens.plan.PLAN_CHIP_TAG
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5: the check-in card on Vandaag in each of its states, as the native shell hosts the page (the tab bar and the bar
 * are SwiftUI). Light and dark; the first view and the failed save also at the largest text size (AX5), the first view also in English.
 * A snapshot proves only that the state renders: what each state says and does is `CheckinCardUiTest`'s. Synthetic fixtures of :shared.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*CheckinCardSnapshotTest'`; PNGs in ui/build/snapshots/today-checkin/<state>/.
 */
@OptIn(ExperimentalTestApi::class)
class CheckinCardSnapshotTest {
    private val put = "PUT /api/checkin/today"
    private val sync = "POST /api/sync"
    private val failed = """500 {"code":"INTERNAL"}"""
    private val ok = """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun shoot(
        state: String, status: String, routes: MutableMap<String, String> = mutableMapOf(), height: Int = 1300,
        lang: Lang = Lang.NL, ax5: Boolean = false, steps: ComposeUiTest.() -> Unit = {},
    ) {
        for (dark in listOf(false, true)) {
            if (ax5 && dark) continue
            if (lang == Lang.EN && dark) continue
            val name = (if (lang == Lang.EN) "iphone-en" else if (ax5) "iphone-ax5" else "iphone") + (if (dark) "-dark" else "-light")
            runDesktopComposeUiTest(393, height) {
                // The routes map is live and changes during the steps, so each render gets its own copy of the starting routes.
                val r = routes.toMutableMap()
                setContent { CheckinHarness.Today(status, r, mutableListOf(), lang = lang, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null, withFunctions = "/api/functions" in r) }
                ready()
                steps()
                waitForIdle()
                save(state, name)
            }
        }
    }

    private fun ComposeUiTest.save(state: String, name: String) {
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-checkin/$state/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 2_000, "$state/$name rendered")
    }

    /**
     * The card that was collapsed ("Meegenomen"), opened with "Wijzig", a slow "Oké", the card away (another tab) and back in a new visit: the
     * status still says all is answered, and the save then fails. The card stands open, Moe is selected and the line names Oké.
     */
    @Test
    fun `a save that failed after the card was away leaves the card open with the failed line`() {
        val answered = edit(CheckinHarness.energy(noSpots(read("status")), 2), listOf("verdict", "checkin", "done"), JsonPrimitive(true))
        for (dark in listOf(false, true)) runDesktopComposeUiTest(393, 852) {
            val routes = mutableMapOf(put to ok)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            var shown by androidx.compose.runtime.mutableStateOf(true)
            setContent { CheckinHarness.Today(answered, routes, mutableListOf(), dark = dark, gates = mapOf("/api/checkin/today" to gate), shown = { shown }) }
            val wijzig = hasText("Wijzig") and hasClickAction()
            waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(wijzig).onFirst().performClick()
            ready()
            tap(energyWord("Oké"))
            waitForIdle()
            shown = false
            waitForIdle()
            shown = true
            ready()
            routes[put] = failed
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
            waitForIdle()
            save("failed-after-return", if (dark) "iphone-dark" else "iphone-light")
        }
    }

    private fun ComposeUiTest.tapEnergy(word: String, then: String?) {
        tap(energyWord(word))
        if (then != null) waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.startsWith(then) == true }
    }

    @Test
    fun `first view with the five words and the spots link`() = shoot("first-view", read("status"), height = 852)

    @Test
    fun `first view on the long page`() = shoot("first-view-long", longHeadline())

    /** A careful day with two movers: the longest headline, the sign line and the reason line stand above the card. */
    private fun longHeadline(): String = BehindNormal.json(
        dev.opencoach.mobile.api.CallLevel.EASY,
        because = listOf(
            dev.opencoach.mobile.api.CallReason(dev.opencoach.mobile.api.CallReasonCode.SIGN_WORSE, metric = dev.opencoach.mobile.api.EffectMetric.HRV),
            dev.opencoach.mobile.api.CallReason(dev.opencoach.mobile.api.CallReasonCode.SIGN_WORSE, metric = dev.opencoach.mobile.api.EffectMetric.RESTING_HR),
        ),
    )

    @Test
    fun `after a tap the word is selected and the line says Opgeslagen`() =
        shoot("after-tap", read("status"), mutableMapOf(put to ok)) { tapEnergy("Oké", "Opgeslagen") }

    @Test
    fun `the spots opened under the status line`() = shoot("spots-opened", read("status"), height = 1700) {
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + "gastrocnemius-right").isNotEmpty() }
    }

    @Test
    fun `a failed save is back at the stored answer with the failed line and Opnieuw`() =
        shoot("failed-save", read("status"), mutableMapOf(put to failed)) { tapEnergy("Moe", "‘Moe’ is niet opgeslagen") }

    @Test
    fun `everything answered says Meegenomen`() =
        shoot("everything-answered", noSpots(read("status")), mutableMapOf(put to ok)) { tapEnergy("Moe", "Meegenomen") }

    @Test
    fun `in the evening the journal row stands above the hairline`() =
        shoot("evening", edit(read("status"), listOf("phase"), JsonPrimitive("EVENING")))

    @Test
    fun `a failed refresh says so in front of the age`() = shoot("refresh-failed", read("status"), mutableMapOf(sync to failed), height = 852) {
        onAllNodes(hasContentDescription("Bijgewerkt", substring = true) and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Ophalen lukte niet", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `two sessions have the hairline between them and only the basketball has the basketball`() {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        val today = w.getValue("acceptedToday").jsonArray.map { it.jsonObject }
        val yoga = JsonObject(today.first() + mapOf(
            "id" to JsonPrimitive(82), "kind" to JsonPrimitive("YOGA"), "title" to JsonPrimitive("Yoga"), "intensity" to JsonPrimitive("EASY"),
            "start" to JsonPrimitive("08:00"), "minutes" to JsonPrimitive(30), "fixed" to JsonPrimitive(false),
        ))
        val week = JsonObject(w + ("acceptedToday" to JsonArray(listOf(yoga) + today))).toString()
        shoot("two-sessions", read("status"), mutableMapOf("/api/week" to week)) {
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(PLAN_CHIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
            onAllNodes(hasTestTag(TodayTags.PLAN_SEP)).onFirst().performScrollTo()
        }
    }

    @Test
    fun `at the largest text size the first view has the words under the title`() = shoot("first-view", read("status"), height = 5200, ax5 = true)

    @Test
    fun `at the largest text size after a tap the word is selected and the line says Opgeslagen`() =
        shoot("after-tap", read("status"), mutableMapOf(put to ok), height = 5200, ax5 = true) { tapEnergy("Oké", "Opgeslagen") }

    @Test
    fun `at the largest text size a failed save keeps the track and the line`() =
        shoot("failed-save", read("status"), mutableMapOf(put to failed), height = 5200, ax5 = true) { tapEnergy("Moe", "‘Moe’ is niet opgeslagen") }

    /** #211: no answer from the server names the cause, beside the spots link and at the largest text size. */
    @Test
    fun `a save without a connection names the cause`() =
        shoot("failed-offline", read("status"), mutableMapOf(put to "NETWORK")) { tapEnergy("Moe", "‘Moe’ is niet opgeslagen: geen verbinding") }

    @Test
    fun `a save without a connection on the narrowest iPhone`() = runDesktopComposeUiTest(375, 1300) {
        setContent { CheckinHarness.Today(read("status"), mutableMapOf(put to "NETWORK"), mutableListOf()) }
        ready()
        tapEnergy("Moe", "‘Moe’ is niet opgeslagen: geen verbinding")
        waitForIdle()
        save("failed-offline", "iphone-se-light")
    }

    @Test
    fun `at the largest text size a save without a connection names the cause`() =
        shoot("failed-offline", read("status"), mutableMapOf(put to "NETWORK"), height = 5200, ax5 = true) { tapEnergy("Moe", "‘Moe’ is niet opgeslagen: geen verbinding") }

    @Test
    fun `the first view in English`() = shoot("first-view", read("status"), lang = Lang.EN)

    @Test
    fun `after a tap in English the word is selected and the line says Opgeslagen`() =
        shoot("after-tap", read("status"), mutableMapOf(put to ok), lang = Lang.EN) { tapEnergy("Empty", "Saved") }

    @Test
    fun `a spot answered Slechter is selected under its heading`() {
        val followUp = "PUT /api/body/today/gastrocnemius-right/follow-up"
        val stored = """{"date":"2026-11-22","partId":"gastrocnemius-right","answer":"WORSE","updatedAt":"2026-11-22T07:00:00Z"}"""
        shoot("spot-worse", read("status"), mutableMapOf(followUp to stored), height = 1700) {
            onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + "gastrocnemius-right").isNotEmpty() }
            tap(spotWord("gastrocnemius-right", "Slechter"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + "gastrocnemius-right")?.startsWith("Opgeslagen") == true }
        }
    }

    @Test
    fun `a failed spot save names the word under its heading`() {
        val followUp = "PUT /api/body/today/gastrocnemius-right/follow-up"
        shoot("spot-failed", read("status"), mutableMapOf(followUp to failed), height = 1700) {
            onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + "gastrocnemius-right").isNotEmpty() }
            tap(spotWord("gastrocnemius-right", "Slechter"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + "gastrocnemius-right")?.contains("niet opgeslagen") == true }
        }
    }

    @Test
    fun `a CHECKIN call asks in the headline and has the five words`() =
        // Garmin mode NONE (the served functions): the card belongs directly under the headline, before Eten, Gewicht and the plan.
        shoot("checkin-call", noSpots(read("adr33-status-checkin-none")), mutableMapOf("/api/functions" to read("adr33-functions-none")), height = 1300) {
            // The served functions arrive after the status: wait for the card to stand above whatever else is on the page, never beyond 10 s.
            val others = listOf(TodayTags.FOOD, TodayTags.WEIGHT, TodayTags.PLAN)
            waitUntil(timeoutMillis = 10_000) {
                tagged(TodayTags.PROMPT).isNotEmpty() && others.all { tag -> tagged(tag).isEmpty() || top(TodayTags.PROMPT) < top(tag) }
            }
            for (tag in others) if (tagged(tag).isNotEmpty()) assertTrue(top(TodayTags.PROMPT) < top(tag), "the card is above $tag in mode NONE")
        }

    @Test
    fun `in the evening with the energy stored the card says Opgeslagen`() =
        shoot("evening-answered", edit(edit(read("status"), listOf("phase"), JsonPrimitive("EVENING")), listOf("verdict", "checkin", "energy"), JsonPrimitive(3)))

    // ---- BL-233: a held answer is always on screen (light; default size and AX5) ----

    /** The name-only row: "Weg" was stored for the knee, the server dropped it from the open spots, and a change failed. */
    private fun nameOnlyFailed(ax5: Boolean) = runDesktopComposeUiTest(393, if (ax5) 4200 else 1500) {
        val kneePut = "PUT /api/body/today/knee-left/follow-up"
        val routes = mutableMapOf(kneePut to failed)
        val answered = CheckinHarness.statusWith(emptyList(), mapOf("knee-left" to "GONE"), energy = 3, done = true)
        setContent { CheckinHarness.Today(answered, routes, mutableListOf(), a11y = if (ax5) PlatformA11y.Ax5 else null) }
        val wijzig = hasText("Wijzig") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(wijzig).onFirst().performClick()
        ready()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + "knee-left").isNotEmpty() }
        tap(spotWord("knee-left", "Slechter"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + "knee-left")?.contains("niet opgeslagen") == true }
        waitForIdle()
        save("name-only-failed", if (ax5) "iphone-ax5-light" else "iphone-light")
    }

    @Test
    fun `a spot the status no longer lists has a name only row with its failed line`() = nameOnlyFailed(ax5 = false)

    @Test
    fun `at the largest text size the name only row keeps its failed line`() = nameOnlyFailed(ax5 = true)

    private fun spotPageFailed(ax5: Boolean) = runDesktopComposeUiTest(393, if (ax5) 6000 else 2400) {
        val ankle = "gastrocnemius-right"
        val routes = mutableMapOf("PUT /api/body/today/$ankle/follow-up" to failed)
        var host: dev.opencoach.mobile.ui.AppHost? = null
        setContent {
            dev.opencoach.mobile.ui.PageHost(routes, mutableListOf(), emptyMap(), { host = it }, a11y = if (ax5) PlatformA11y.Ax5 else null) { h ->
                dev.opencoach.mobile.ui.screens.journal.SpotPage(h.stores.today, ankle, {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.journal.SpotTags.QUESTION).isNotEmpty() }
        host?.stores?.today?.answerSpot(ankle, dev.opencoach.mobile.api.BodyAnswer.WORSE)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("niet opgeslagen", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        save("spot-page-failed", if (ax5) "iphone-ax5-light" else "iphone-light")
    }

    @Test
    fun `the spot page shows the failed line with Opnieuw`() = spotPageFailed(ax5 = false)

    @Test
    fun `at the largest text size the spot page shows the failed line`() = spotPageFailed(ax5 = true)

    private fun bodyPageFailed(ax5: Boolean) = runDesktopComposeUiTest(393, if (ax5) 6000 else 2400) {
        val knee = "knee-left"
        val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
        val routes = mutableMapOf("/api/home" to edit(read("home"), listOf("body", "followUps"), followUps), "PUT /api/body/today/$knee/follow-up" to failed)
        var host: dev.opencoach.mobile.ui.AppHost? = null
        setContent {
            dev.opencoach.mobile.ui.PageHost(routes, mutableListOf(), emptyMap(), { host = it }, a11y = if (ax5) PlatformA11y.Ax5 else null) { h ->
                dev.opencoach.mobile.ui.screens.journal.BodyPage(h.stores.bodyLog, {}, {})
            }
        }
        val tag = dev.opencoach.mobile.ui.screens.journal.BodyTags.FOLLOW + knee
        waitUntil(timeoutMillis = 10_000) { tagged(tag).isNotEmpty() && host?.stores?.today?.status?.state?.value is dev.opencoach.mobile.state.LoadState.Data }
        onAllNodes(hasText("Slechter") and androidx.compose.ui.test.hasAnyAncestor(hasTestTag(tag)) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(dev.opencoach.mobile.ui.screens.journal.BodyTags.FOLLOW_LINE + knee)?.contains("niet opgeslagen") == true }
        waitForIdle()
        save("body-page-failed", if (ax5) "iphone-ax5-light" else "iphone-light")
    }

    @Test
    fun `the body page shows the failed line under its question`() = bodyPageFailed(ax5 = false)

    @Test
    fun `at the largest text size the body page shows the failed line`() = bodyPageFailed(ax5 = true)

    // ---- BL-260, BL-046: the two sore-spot pages with their question, no failure (light and dark; default size and AX5) ----

    @Test
    fun `at the largest text size the spot page on the iPhone SE`() = spotPageOpen(ax5 = true, dark = false, width = 375, name = "se-ax5-light")

    private fun spotPageOpen(ax5: Boolean, dark: Boolean, width: Int = 393, name: String? = null) = runDesktopComposeUiTest(width, if (ax5) 6000 else 2400) {
        val ankle = "gastrocnemius-right"
        setContent {
            dev.opencoach.mobile.ui.PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h ->
                dev.opencoach.mobile.ui.screens.journal.SpotPage(h.stores.today, ankle, {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.journal.SpotTags.ANSWERS).isNotEmpty() }
        waitForIdle()
        save("spot-page", name ?: ((if (ax5) "iphone-ax5" else "iphone") + (if (dark) "-dark" else "-light")))
    }

    private fun bodyPageOpen(ax5: Boolean, dark: Boolean) = runDesktopComposeUiTest(393, if (ax5) 6000 else 2400) {
        val knee = "knee-left"
        val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
        val routes = mutableMapOf("/api/home" to edit(read("home"), listOf("body", "followUps"), followUps))
        setContent {
            dev.opencoach.mobile.ui.PageHost(routes, mutableListOf(), emptyMap(), {}, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h ->
                dev.opencoach.mobile.ui.screens.journal.BodyPage(h.stores.bodyLog, {}, {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.journal.BodyTags.ANSWERS + knee).isNotEmpty() }
        waitForIdle()
        save("body-page", (if (ax5) "iphone-ax5" else "iphone") + (if (dark) "-dark" else "-light"))
    }

    @Test
    fun `the spot page with its question in light and dark`() { spotPageOpen(ax5 = false, dark = false); spotPageOpen(ax5 = false, dark = true) }

    @Test
    fun `at the largest text size the spot page with its question in light and dark`() { spotPageOpen(ax5 = true, dark = false); spotPageOpen(ax5 = true, dark = true) }

    @Test
    fun `the body page with a question in light and dark`() { bodyPageOpen(ax5 = false, dark = false); bodyPageOpen(ax5 = false, dark = true) }

    @Test
    fun `at the largest text size the body page with a question in light and dark`() { bodyPageOpen(ax5 = true, dark = false); bodyPageOpen(ax5 = true, dark = true) }

    @Test
    fun `at the largest text size the failed save and the first view stand on the real page`() =
        shoot("failed-save-en", read("status"), mutableMapOf(put to failed), height = 5200, lang = Lang.EN, ax5 = true) { tapEnergy("Tired", "‘Tired’ was not saved") }
}
