package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.FactorKey
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.screens.days.DayDetail
import dev.opencoach.mobile.ui.screens.days.nightTag
import dev.opencoach.mobile.ui.screens.journal.SpotAddPage
import dev.opencoach.mobile.ui.screens.journal.SpotAddTags
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The pictures of states a screen only reaches after a tap or a scroll of its own: the 14 nights of a day at 320, the "Er doet iets pijn" sheet
 * after the region picker (#166) and the line under a failed save on Instellingen, Coach (#329). Run with
 * `./gradlew :mobile-ui:snapshots --tests '*TappedStates*'`; PNGs in ui/build/snapshots/{nights,spot-add-region,coach-save-failed}/.
 */
@OptIn(ExperimentalTestApi::class)
class TappedStatesSnapshotTest {
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")

    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.picture(screen: String, name: String) {
        Snapshots.fresh(File(outDir, screen))
        waitForIdle()
        val png = org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
        val file = File(outDir, "$screen/$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $screen/$name" }.bytes)
        assertTrue(file.length() > 5_000, "$screen/$name has content")
    }

    @Test
    fun `the nights of a day at 320 and the largest text size`() = runDesktopComposeUiTest(320, 9000) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h ->
                val scope = rememberCoroutineScope()
                val browser = remember { DaysBrowser(scope, h.stores.api) }
                LaunchedEffect(browser) { browser.start() }
                DayDetail(browser, null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(nightTag("name", FactorKey.BODY_BATTERY)) }
        picture("nights", "320-ax5")
    }

    @Test
    fun `the sore spot sheet after a region and after a part`() = runDesktopComposeUiTest(320, 6000) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h -> SpotAddPage(h.stores.bodyLog, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { has(SpotAddTags.REGIONS) }
        onAllNodes(hasAnyAncestor(hasTestTag(SpotAddTags.REGIONS)) and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { has(SpotAddTags.ZOOM) }
        picture("spot-add-region", "region-320-ax5")
        // The first chip inside the zoomed region that opens the editor (the others zoom out or to a neighbour).
        val chips = hasAnyAncestor(hasTestTag(SpotAddTags.ZOOM)) and hasClickAction()
        var index = onAllNodes(chips).fetchSemanticsNodes().size - 1
        while (!has(SpotAddTags.EDITOR) && index >= 0) {
            if (has(SpotAddTags.ZOOM)) onAllNodes(chips)[index].performClick()
            waitForIdle()
            index--
        }
        assertTrue(has(SpotAddTags.EDITOR), "a part was picked")
        picture("spot-add-region", "part-320-ax5")
    }

    private fun coachSaveFailed(width: Int, height: Int, a11y: PlatformA11y?, name: String) = runDesktopComposeUiTest(width, height) {
        lateinit var host: AppHost
        setContent {
            PageHost(mutableMapOf("PUT /api/coach/profile" to """500 {"code":"INTERNAL"}"""), mutableListOf(), emptyMap(), { host = it }, a11y = a11y) { h ->
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}, builder = h.stores.builder)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host.stores.coach.profile.state.value is LoadState.Data && host.stores.coach.integrations.state.value is LoadState.Data }
        runOnIdle { host.stores.coach.setEnabled(false) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Niet opgeslagen", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        picture("coach-save-failed", name)
    }

    @Test
    fun `the line under a failed save on the coach settings`() {
        coachSaveFailed(393, 3200, null, "393")
        coachSaveFailed(393, 9000, PlatformA11y.Ax5, "393-ax5")
    }
}
