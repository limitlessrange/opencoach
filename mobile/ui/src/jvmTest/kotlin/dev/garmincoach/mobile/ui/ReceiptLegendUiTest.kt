package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.DaysText
import dev.garmincoach.mobile.ui.screens.days.ReceiptSlots
import dev.garmincoach.mobile.ui.screens.days.ReceiptTags
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-2 §15.4: under the Cijfers slot bar the legend names every slot with its shape, its name and its value, one wrapping row; the bar
 * itself is decorative (no node of its own), and each legend item is ONE spoken sentence, in bar order.
 */
@OptIn(ExperimentalTestApi::class)
class ReceiptLegendUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val readiness = ApiJson.decodeFromString<DashboardDay>(File(fixtures, "dashboard.json").readText()).readiness

    private fun show(width: Int, a11y: PlatformA11y? = null, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 600) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    ReceiptSlots(DaysText.factorLines(readiness, Lang.NL), DaysText.legend(readiness, Lang.NL), androidx.compose.ui.Modifier)
                }
            }
        }
        waitForIdle()
        check()
    }

    @Test
    fun `the legend has one spoken item per slot in bar order`() = show(393) {
        val items = onAllNodesWithTag(ReceiptTags.LEGEND_ITEM, useUnmergedTree = true).fetchSemanticsNodes()
        val spoken = items.map { it.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty() }
        assertEquals(DaysText.legend(readiness, Lang.NL).map { it.spoken }, spoken)
        assertEquals(5, items.size)
    }

    @Test
    fun `the legend wraps to a second row at a narrow width and never cuts a name`() = show(320, PlatformA11y.Ax5) {
        val items = onAllNodesWithTag(ReceiptTags.LEGEND_ITEM, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(5, items.size)
        val rows = items.map { it.positionInRoot.y }.distinct()
        assertTrue(rows.size >= 2, "at AX5 on 320 pt the items wrap onto more rows: $rows")
        val legend = onAllNodesWithTag(ReceiptTags.LEGEND, useUnmergedTree = true).fetchSemanticsNodes().single()
        items.forEach { assertTrue(it.positionInRoot.x + it.size.width <= legend.positionInRoot.x + legend.size.width + 1f, "an item stays inside the legend row") }
    }
}
