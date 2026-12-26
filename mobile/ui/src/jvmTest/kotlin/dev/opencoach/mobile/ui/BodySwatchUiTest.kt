package dev.opencoach.mobile.ui

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.text.MapSwatchSize
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A licht, a matig and an ernstig spot (part to severity). */
internal val THREE_SPOTS = listOf("knee-left" to "MILD", "knee-right" to "MODERATE", "lower-back" to "BAD")

/** The ADR home answer with [THREE_SPOTS] open. */
internal fun threeSpotHome(): String = edit(
    read("home"), listOf("body", "open"),
    JsonArray(THREE_SPOTS.map { (p, s) -> Json.parseToJsonElement("""{"part":"$p","kind":"PAIN","severity":"$s","since":"2026-11-22","lastEntryDate":"2026-11-22","trend":null,"source":"USER","flags":[],"onsetAfter":[]}""") }),
)

/**
 * Design v5 p1-app-rulings #79: the key and the list "Gemarkeerd" of Lichaam draw a swatch (a rounded square painted as the map paints a marked
 * part), 16 at the default size and 0.9 x the font size of its word at large text. What the three look like is `paintMarked`'s (the figure's
 * own painting, shared); these prove the swatches are there, their size, and that licht, matig and ernstig are three different paintings.
 * Synthetic fixture of :shared (the ADR home answer with three open spots).
 */
@OptIn(ExperimentalTestApi::class)
class BodySwatchUiTest {
    private val parts = THREE_SPOTS

    private fun home(): String = threeSpotHome()

    private fun run(ax5: Boolean, dark: Boolean = false, body: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, if (ax5) 8000 else 2400) {
        val routes = mutableMapOf("/api/home" to home())
        setContent {
            PageHost(routes, mutableListOf(), emptyMap(), {}, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> BodyPage(h.stores.bodyLog, {}, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.SWATCH + "list." + parts.last().first).isNotEmpty() && tagged(BodyTags.SWATCH + 2).isNotEmpty() }
        waitForIdle()
        body()
    }

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    /** The font size, in dp, of the word under [tag]. */
    private fun ComposeUiTest.fontDp(tag: String): Float {
        val l = onAllNodes(hasAnyAncestor(hasTestTag(tag)) and hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstNotNullOf { it.layout() }
        return with(l.layoutInput.density) { l.layoutInput.style.fontSize.toDp().value }
    }

    private fun ComposeUiTest.swatchDp(tag: String): Float = tagged(tag).first().boundsInRoot.width / tagged(tag).first().layoutInfo.density.density

    private fun ComposeUiTest.dark(tag: String, fx: Float, fy: Float): Boolean {
        val px = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().captureToImage().toPixelMap()
        val c = px[(px.width * fx).toInt(), (px.height * fy).toInt()]
        return (c.red + c.green + c.blue) / 3f < 0.35f
    }

    @Test
    fun `the key and the list have a swatch of 16 at the default size`() = run(ax5 = false) {
        (0..2).forEach { assertEquals(16f, swatchDp(BodyTags.SWATCH + it), 0.6f, "key entry $it") }
        parts.forEach { (p, _) -> assertEquals(16f, swatchDp(BodyTags.SWATCH + "list." + p), 0.6f, "list row $p") }
    }

    @Test
    fun `at AX5 the swatch is 0 point 9 times the font size of its word`() = run(ax5 = true) {
        val key = MapSwatchSize.dp(fontDp(BodyTags.LEGEND + 0), largeText = true)
        assertTrue(key > 16f, "larger than the default: $key")
        (0..2).forEach { assertEquals(key, swatchDp(BodyTags.SWATCH + it), 0.6f, "key entry $it") }
    }

    @Test
    fun `licht is an outline with no fill matig has stripes and ernstig is full`() = run(ax5 = false) {
        // The middle of the square: licht = the page (light), ernstig = ink; matig has both in a row of pixels (stripes).
        assertTrue(!dark(BodyTags.SWATCH + 0, 0.5f, 0.5f), "licht: no fill in the middle")
        assertTrue(dark(BodyTags.SWATCH + 2, 0.5f, 0.5f), "ernstig: full ink in the middle")
        val px = onAllNodesWithTag(BodyTags.SWATCH + 1, useUnmergedTree = true).onFirst().captureToImage().toPixelMap()
        val y = px.height / 2
        val row = (px.width / 4 until px.width * 3 / 4).map { x -> val c = px[x, y]; (c.red + c.green + c.blue) / 3f < 0.35f }
        assertTrue(row.any { it } && row.any { !it }, "matig: stripes of ink and of the panel across the middle: $row")
    }
}
