package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness
import dev.opencoach.mobile.ui.CheckinHarness.HIP
import dev.opencoach.mobile.ui.CheckinHarness.threeSpots
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 "All sore spots in one tap" (BL-264): the row just opened, with all answers stored, with one not stored, light and
 * dark at 393 and at AX5, all on the page ground. A snapshot proves only that the state renders; what the row decides is `AllSpotsRowTest`
 * (shared) and `AllSpotsRowUiTest`. Run with `./gradlew :mobile-ui:snapshots --tests '*AllSpotsRowSnapshotTest'`; PNGs in
 * ui/build/snapshots/today-all-spots/.
 */
@OptIn(ExperimentalTestApi::class)
class AllSpotsRowSnapshotTest {
    private fun ok(part: String) = """{"date":"2026-11-22","partId":"$part","answer":"SAME","updatedAt":"2026-11-22T07:00:00Z"}"""
    private fun routes(failHip: Boolean = false) = listOf(CheckinHarness.ANKLE, CheckinHarness.KNEE, HIP).associate { p ->
        "PUT /api/body/today/$p/follow-up" to (if (failHip && p == HIP) """500 {"code":"INTERNAL"}""" else ok(p))
    }.toMutableMap()

    private fun ComposeUiTest.line() = textOf(TodayTags.CHECK_ALL_LINE)?.replace(Char(0xA0), ' ')

    private fun shoot(state: String, failHip: Boolean = false, tap: Boolean = false, wait: ComposeUiTest.() -> Boolean) {
        for (variant in listOf("light", "dark", "ax5")) {
            val ax5 = variant == "ax5"
            runDesktopComposeUiTest(393, if (ax5) 6000 else 2000) {
                setContent { CheckinHarness.Today(threeSpots(), routes(failHip), mutableListOf(), dark = variant == "dark", a11y = if (ax5) PlatformA11y.Ax5 else null) }
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && tagged(TodayTags.CHECK_SPOTS).isNotEmpty() }
                waitForIdle()
                onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ALL).isNotEmpty() }
                waitForIdle()
                if (tap) {
                    onAllNodes(hasText("Zelfde") and hasAnyAncestor(hasTestTag(TodayTags.CHECK_ALL_TRACK)) and hasClickAction()).onFirst().performClick()
                }
                waitUntil(timeoutMillis = 10_000) { wait() }
                waitForIdle()
                val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
                val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-all-spots/$state/$variant.png")
                if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
                assertTrue(file.exists() && file.length() > 2_000, "$state/$variant rendered")
            }
        }
    }

    @Test
    fun `the row just opened`() = shoot("opened") { line() == "Eén tik voor alle 3" }

    @Test
    fun `all stored`() = shoot("stored", tap = true) { line() == "Alle 3 opgeslagen" }

    @Test
    fun `one not stored`() = shoot("one-failed", failHip = true, tap = true) { line() == "Bij 1 plek niet opgeslagen" }
}
