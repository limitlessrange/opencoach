package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.CheckinHarness
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 (BL-263, BL-261, BL-295): the spot page just after "Slechter", after "Weg", failed and refused; the body page with one
 * answered and one open question, and failed; the card with a spot of day 1 and an older one. Light and dark at 393 wide, default size and the
 * largest text size (AX5, as tall as the content). A snapshot proves only that the state renders: what each says is `AskedTableUiTest`'s and
 * `KeptQuestionUiTest`'s. Run with `./gradlew :mobile-ui:snapshots --tests '*AskedPagesSnapshotTest'`; PNGs in ui/build/snapshots/asked-pages/<state>/.
 */
@OptIn(ExperimentalTestApi::class)
class AskedPagesSnapshotTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val back = "lower-back"
    private val anklePut = "PUT /api/body/today/$ankle/follow-up"
    private val kneePut = "PUT /api/body/today/$knee/follow-up"
    private fun stored(part: String, answer: String) = """{"date":"2026-11-22","partId":"$part","answer":"$answer","updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun ComposeUiTest.save(state: String, name: String) {
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "asked-pages/$state/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 2_000, "$state/$name rendered")
    }

    private fun variants(body: (dark: Boolean, ax5: Boolean, name: String) -> Unit) {
        body(false, false, "iphone-light"); body(true, false, "iphone-dark"); body(false, true, "iphone-ax5-light"); body(true, true, "iphone-ax5-dark")
    }

    private fun spotShot(state: String, word: String, put: String, waitFor: ComposeUiTest.() -> Boolean, routes: Map<String, String> = emptyMap()) = variants { dark, ax5, name ->
        runDesktopComposeUiTest(393, if (ax5) 6000 else 2400) {
            val r = (mapOf(anklePut to put) + routes).toMutableMap()
            setContent {
                PageHost(r, mutableListOf(), emptyMap(), {}, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> SpotPage(h.stores.today, ankle, {}) }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() }
            onAllNodes(hasText(word) and hasAnyAncestor(hasTestTag(SpotTags.QUESTION)) and hasClickAction()).onFirst().performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { waitFor() }
            waitForIdle()
            save(state, name)
        }
    }

    @Test
    fun `the spot page just after Slechter`() = spotShot("spot-after-slechter", "Slechter", stored(ankle, "WORSE"), { textOf(SpotTags.LINE)?.contains("Opgeslagen") == true })

    @Test
    fun `the spot page just after Weg`() = spotShot("spot-after-weg", "Weg", stored(ankle, "GONE"), { textOf(SpotTags.LINE)?.contains("Opgeslagen") == true })

    /** After "Weg" the page read again: the spot is no longer open, today's answer is stored; the question stays, head and curve are gone. */
    @Test
    fun `the spot page after Weg when the page read again`() = spotShot(
        "spot-after-weg-closed", "Weg", stored(ankle, "GONE"),
        { textOf(SpotTags.LINE)?.contains("Opgeslagen") == true && tagged(SpotTags.EYEBROW_MARK).isEmpty() },
        routes = mapOf(
            "/api/status" to CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3),
            "/api/healing/$ankle" to closedHealing(),
        ),
    )

    /** The real shape of a spot closed by "Weg" today: its episode is the newest of `past` (since 2026-11-19, until today), the older ones follow (the ADR fixture's). */
    private fun closedHealing(): String = edit(
        read("adr-healing-no-episode").replace("knee-right", ankle), listOf("past"),
        JsonArray(
            listOf(
                """{"since":"2026-11-19","until":"2026-11-22","days":4,"kind":"STIFF","closedBy":"GONE"}""",
                """{"since":"2026-09-23","until":"2026-09-28","days":6,"kind":"STIFF","closedBy":"GONE"}""",
                """{"since":"2026-09-03","until":"2026-09-07","days":5,"kind":"STIFF","closedBy":"GONE"}""",
            ).map { Json.parseToJsonElement(it) },
        ),
    )

    /** A closed spot without earlier times: the head does not point to them. */
    @Test
    fun `the spot page after Weg when the page read again and no earlier times`() = spotShot(
        "spot-after-weg-closed-no-past", "Weg", stored(ankle, "GONE"),
        { textOf(SpotTags.LINE)?.contains("Opgeslagen") == true && tagged(SpotTags.EYEBROW_MARK).isEmpty() },
        routes = mapOf(
            "/api/status" to CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3),
            "/api/healing/$ankle" to read("adr-healing-no-episode").replace("knee-right", ankle),
        ),
    )

    @Test
    fun `the spot page when the save failed`() = spotShot("spot-failed", "Slechter", "500 {\"code\":\"BOOM\"}", { textOf(SpotTags.LINE)?.contains("niet opgeslagen") == true })

    @Test
    fun `the spot page when the save was refused for good`() =
        spotShot("spot-refused", "Slechter", "409 {\"code\":\"NO_FOLLOW_UP\"}", { textOf(SpotTags.LINE)?.contains("niet meer open") == true })

    private val followUps = JsonArray(
        listOf(
            Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}"""),
            Json.parseToJsonElement("""{"part":"$back","last":{"date":"2026-11-20","kind":"STIFF","severity":"MILD"},"since":"2026-11-20"}"""),
        ),
    )

    private fun bodyShot(state: String, put: String, waitFor: ComposeUiTest.() -> Boolean) = variants { dark, ax5, name ->
        runDesktopComposeUiTest(393, if (ax5) 7000 else 2800) {
            val r = mutableMapOf("/api/home" to edit(read("home"), listOf("body", "followUps"), followUps), kneePut to put)
            var host: AppHost? = null
            setContent {
                PageHost(r, mutableListOf(), emptyMap(), { host = it }, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> BodyPage(h.stores.bodyLog, {}, {}) }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() && host?.stores?.today?.status?.state?.value is dev.opencoach.mobile.state.LoadState.Data }
            onAllNodes(hasText("Zelfde") and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee)) and hasClickAction()).onFirst().performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { waitFor() }
            waitForIdle()
            save(state, name)
        }
    }

    @Test
    fun `the body page with one answered and one open question`() =
        bodyShot("body-answered-and-open", stored(knee, "SAME")) { textOf(BodyTags.FOLLOW_LINE + knee)?.contains("Opgeslagen") == true }

    @Test
    fun `the body page when the save failed`() =
        bodyShot("body-failed", "500 {\"code\":\"BOOM\"}") { textOf(BodyTags.FOLLOW_LINE + knee)?.contains("niet opgeslagen") == true }

    @Test
    fun `the card with a spot of day 1 and an older spot`() = variants { dark, ax5, name ->
        runDesktopComposeUiTest(393, if (ax5) 6000 else 1300) {
            // The ADR fixture of the morning: the left calf began today (day 1, not asked), the lower back yesterday, the right calf on the 19th.
            setContent { CheckinHarness.Today(read("adr-t4-morning-healing"), mutableMapOf(), mutableListOf(), dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) }
            ready()
            save("card-day-1-and-older", name)
        }
    }
}
