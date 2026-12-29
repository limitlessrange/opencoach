package dev.opencoach.mobile.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #233 (a): a turn of the screen puts the keyboard away. What iOS does with the keyboard's room cannot be seen on the JVM. */
@OptIn(ExperimentalTestApi::class)
class KeyboardTurnTest {
    @Test
    fun `a turn takes the focus off a text field and leaves a focused button alone`() = runDesktopComposeUiTest {
        var landscape by mutableStateOf(false)
        val text = TextFocus()
        val button = FocusRequester()
        setContent {
            GcTheme {
                CompositionLocalProvider(LocalTextFocus provides text) {
                    KeyboardAwayOnTurn(landscape, text)
                    Column {
                        Box(Modifier.testTag("field")) { GcTextField("Naam", "", {}) }
                        Box(Modifier.testTag("button").size(44.dp).focusRequester(button).focusable())
                    }
                }
            }
        }
        onNodeWithTag("button").assertExists()
        runOnIdle { button.requestFocus() }
        onNodeWithTag("button").assertIsFocused()
        landscape = true
        waitForIdle()
        onNodeWithTag("button").assertIsFocused()

        val field = onNodeWithTag("field").onChildren().filterToOne(androidx.compose.ui.test.hasSetTextAction())
        field.performClick()
        waitForIdle()
        field.assertIsFocused()
        landscape = false
        waitForIdle()
        field.assertIsNotFocused()
    }

    /** A field that does not report would keep its keyboard through a turn. */
    @Test
    fun `every text field of the app reports its focus`() {
        val sources = File("src/commonMain/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertTrue(sources.isNotEmpty())
        val fields = sources.sumOf { Regex("""\bBasicTextField\(""").findAll(it.readText()).count() }
        val reports = sources.sumOf { Regex("""\.textFocus\(\)""").findAll(it.readText().replace("fun Modifier.textFocus()", "")).count() }
        assertEquals(fields, reports)
    }
}
