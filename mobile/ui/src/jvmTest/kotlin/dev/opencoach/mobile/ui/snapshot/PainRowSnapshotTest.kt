package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.statusWith
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.4 and 13.5: "Er doet iets pijn" in the check-in card, and at large text the card directly under the advice. First
 * view with two spots due, the two opened, the evening, a night still pending; each light and dark, at the default size and at AX5, on the
 * iPhone SE (375) and at 393; the iPad landscape light only. A snapshot proves only that the state renders; the order and the places are
 * `PainRowUiTest`'s. Run with `./gradlew :mobile-ui:snapshots --tests '*PainRowSnapshotTest'`; PNGs in ui/build/snapshots/today-pain-row/.
 */
@OptIn(ExperimentalTestApi::class)
class PainRowSnapshotTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"

    private class Size(val name: String, val width: Int, val height: Int, val regular: Boolean = false, val lightOnly: Boolean = false)

    private val sizes = listOf(
        Size("se", 375, 1400), Size("393", 393, 1400), Size("ipad", 1180, 820, regular = true, lightOnly = true),
    )

    private fun shoot(state: String, status: String, ax5Too: Boolean = true, ax5Screens: Int = 2, steps: ComposeUiTest.() -> Unit = {}) {
        for (size in sizes) for (dark in listOf(false, true)) for (ax5 in listOf(false, true)) {
            if (size.lightOnly && dark) continue
            if (ax5 && (!ax5Too || size.regular)) continue
            val name = "${size.name}${if (ax5) "-ax5" else ""}-${if (dark) "dark" else "light"}"
            runDesktopComposeUiTest(size.width, if (ax5) size.height * ax5Screens else size.height) {
                setContent {
                    CheckinHarness.Today(status, mutableMapOf(), mutableListOf(), dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null, regular = size.regular)
                }
                // The collapsed card has no five words, so the wait is the card and its pain row.
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(TodayTags.SPOT_NEW).isNotEmpty() }
                waitForIdle()
                steps()
                waitForIdle()
                val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
                val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-pain-row/$state/$name.png")
                if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
                assertTrue(file.exists() && file.length() > 2_000, "$state/$name rendered")
            }
        }
    }

    @Test
    fun `first view with two spots due`() = shoot("first-view", statusWith(listOf(ankle, knee)))

    @Test
    fun `the two spots opened`() = shoot("two-opened", statusWith(listOf(ankle, knee)), ax5Screens = 4) {
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
    }

    @Test
    fun `the spots answered`() = shoot("answered", statusWith(listOf(ankle, knee), mapOf(ankle to "SAME", knee to "BETTER"), energy = 3, done = true))

    @Test
    fun `reported today and the evening`() = shoot("evening", read("status-evening"))

    @Test
    fun `the check-in call answered`() = shoot("checkin-call-answered", read("adr33-status-checkin-energy4"))

    @Test
    fun `a night still pending`() = shoot("night-pending", read("adr-t2-night-pending"), ax5Too = false)
}
