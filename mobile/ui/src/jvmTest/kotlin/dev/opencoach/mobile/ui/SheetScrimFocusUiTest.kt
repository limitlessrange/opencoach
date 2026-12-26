package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.GcFocusRing
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.EnergySheet
import dev.opencoach.mobile.ui.screens.energy.SHEET_SCRIM_TAG
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #217 S2: the dimmed backdrop of an Energie sheet is no keyboard stop (no name, its ring would run round the screen); Annuleren still closes. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SheetScrimFocusUiTest {
    private class FixedInput(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    private fun androidx.compose.ui.test.ComposeUiTest.sheet(onClose: () -> Unit): () -> FocusManager {
        var manager: FocusManager? = null
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard), LocalLang provides Lang.NL) {
                    manager = LocalFocusManager.current
                    EnergySheet("Titel", "Annuleren", onClose, "sheet") { body() }
                }
            }
        }
        waitForIdle()
        return { checkNotNull(manager) }
    }

    @androidx.compose.runtime.Composable
    private fun ColumnScope.body() { Text("Inhoud", style = Gc.type.body, color = Gc.colors.ink) }

    @Test
    fun `the keyboard never stops on the backdrop of a sheet`() = runDesktopComposeUiTest(393, 700) {
        val manager = sheet { }
        repeat(8) {
            runOnIdle { manager().moveFocus(FocusDirection.Next) }
            waitForIdle()
            assertFalse(onNodeWithTag(SHEET_SCRIM_TAG).fetchSemanticsNode().config.contains(GcFocusRing), "step ${it + 1}: the backdrop has the focus")
        }
    }

    @Test
    fun `Annuleren still closes the sheet`() = runDesktopComposeUiTest(393, 700) {
        var closed = 0
        sheet { closed += 1 }
        onNodeWithTag(DayTags.SHEET_CLOSE).performClick()
        waitForIdle()
        assertEquals(1, closed)
        assertTrue(closed > 0)
    }
}
