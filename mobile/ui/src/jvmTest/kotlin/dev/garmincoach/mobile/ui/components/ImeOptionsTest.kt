package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.platform.GcImeOptions
import dev.garmincoach.mobile.ui.platform.withGcIme
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The owner's iPhone (Apple Intelligence on) showed the Writing Tools button and no keyboard: every text field now carries the platform
 * IME options (iOS: Writing Tools off). A JVM test cannot show the iOS keyboard or Writing Tools (the JVM options are null); it proves
 * that no field of the app is left without the options, that the field's own traits survive them, and that a tap on a focused field
 * already asks Compose's keyboard controller once (so no extra "re-show" helper is needed). Synthetic. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class ImeOptionsTest {
    private class CountingKeyboard : SoftwareKeyboardController {
        var shown = 0
        override fun show() { shown++ }
        override fun hide() {}
    }

    @Test
    fun `the platform options keep every trait the field set`() {
        val base = fieldKeyboard(Secret.None, KeyboardType.Email, KeyboardCapitalization.Sentences, ImeAction.Done, multi = false)
        val with = base.withGcIme()
        assertEquals(GcImeOptions, with.platformImeOptions)
        assertEquals(KeyboardType.Email, with.keyboardType)
        assertEquals(ImeAction.Done, with.imeAction)
        assertEquals(KeyboardCapitalization.Sentences, with.capitalization)
        assertEquals(base.autoCorrectEnabled, with.autoCorrectEnabled)
    }

    @Test
    fun `every keyboardOptions of the app goes through withGcIme`() {
        val root = File("src/commonMain/kotlin")
        assertTrue(root.isDirectory, "run from the mobile-ui project dir, was ${File(".").absolutePath}")
        val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" && !it.name.startsWith("ImeOptions") }.toList()
        var sites = 0
        val missing = sources.mapNotNull { f ->
            val text = f.readText()
            val asked = Regex("""keyboardOptions\s*=""").findAll(text).count()
            val wrapped = Regex("""withGcIme\(\)""").findAll(text).count()
            sites += asked
            if (asked > wrapped) "${f.name}: $asked keyboardOptions, $wrapped withGcIme" else null
        }
        assertTrue(sites >= 6, "found only $sites keyboardOptions sites; the scan is wrong")
        assertEquals(emptyList(), missing)
    }

    @Test
    fun `a tap on a focused field asks the keyboard once and typing works`() {
        val keyboard = CountingKeyboard()
        val flow = MutableStateFlow("")
        runDesktopComposeUiTest(400, 300) {
            setContent {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    GcTheme(darkOverride = false) {
                        Box(Modifier.fillMaxSize().padding(20.dp)) { GcTextField("Naam", flow, { flow.value = it }) }
                    }
                }
            }
            waitForIdle()
            val field = onNodeWithContentDescription("Naam")
            field.performClick()
            waitForIdle()
            assertEquals(0, keyboard.shown, "the first tap gives focus")
            field.performClick()
            waitForIdle()
            assertEquals(1, keyboard.shown, "a tap while focused asks once")
            field.performTextInput("kip")
            waitForIdle()
            assertEquals("kip", flow.value)
        }
    }
}
