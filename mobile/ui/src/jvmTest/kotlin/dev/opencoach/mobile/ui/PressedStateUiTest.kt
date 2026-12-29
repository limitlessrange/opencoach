package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The pressed state (`docs/design/v5/system.md` section 2.5, v4 D11): capsules shrink to 0.97, rows take the next surface. */
@OptIn(ExperimentalTestApi::class)
class PressedStateUiTest {
    private class Palette {
        var bg = Color.Unspecified
        var surface = Color.Unspecified
        var surface2 = Color.Unspecified
    }

    private fun ComposeUiTest.screen(reduceMotion: Boolean, palette: Palette) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y(reduceMotion = reduceMotion)) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    palette.bg = Gc.colors.bg
                    palette.surface = Gc.colors.surface
                    palette.surface2 = Gc.colors.surface2
                    Column(Modifier.fillMaxSize().background(Gc.colors.bg)) {
                        GcButton("Opslaan", {}, Modifier.width(300.dp).testTag("button"), kind = ActionKind.Primary, fill = true)
                        Box(Modifier.size(300.dp, 60.dp).testTag("bare").gcClickable(role = Role.Button) {})
                        Panel(padding = false) { Box(Modifier.size(300.dp, 60.dp).testTag("row").gcClickable(role = Role.Button) {}) }
                    }
                }
            }
        }
        waitForIdle()
    }

    /** The colour 1 px inside the part's left edge, half way down, where the part [tag] stood before the press. */
    private fun ComposeUiTest.edge(tag: String, pressed: Boolean): Color {
        val bounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        if (pressed) onNodeWithTag(tag).performTouchInput { down(center) }
        mainClock.advanceTimeBy(200)
        waitForIdle()
        val color = onRoot().captureToImage().toPixelMap()[bounds.left.toInt() + 1, bounds.center.y.toInt()]
        if (pressed) onNodeWithTag(tag).performTouchInput { up() }
        waitForIdle()
        return color
    }

    @Test
    fun `a capsule button shrinks while the finger is down`() = runDesktopComposeUiTest(393, 400) {
        val p = Palette()
        screen(reduceMotion = false, p)
        assertNotEquals(p.bg, edge("button", pressed = false))
        assertEquals(p.bg, edge("button", pressed = true), "at 0.97 the button no longer reaches its old edge")
    }

    @Test
    fun `a capsule button keeps its size under reduce motion`() = runDesktopComposeUiTest(393, 400) {
        val p = Palette()
        screen(reduceMotion = true, p)
        assertNotEquals(p.bg, edge("button", pressed = true))
    }

    @Test
    fun `a pressed row takes surface on the page and surface2 on a panel`() = runDesktopComposeUiTest(393, 400) {
        val p = Palette()
        screen(reduceMotion = false, p)
        assertEquals(p.bg, edge("bare", pressed = false))
        assertEquals(p.surface, edge("bare", pressed = true))
        assertEquals(p.surface, edge("row", pressed = false))
        assertEquals(p.surface2, edge("row", pressed = true))
    }
}
