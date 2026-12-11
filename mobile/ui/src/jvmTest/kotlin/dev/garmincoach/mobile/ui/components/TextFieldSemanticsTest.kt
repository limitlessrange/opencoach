package dev.garmincoach.mobile.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * What the GcTextField migration promised (step-A review): the AutoFill content type per [Secret] (an API key never reaches the
 * keychain), the password keyboard for every secret, the cap and the counter by code points, and the error as `error()` semantics and
 * a polite live region, shown together with the help line.
 */
@OptIn(ExperimentalTestApi::class)
class TextFieldSemanticsTest {
    private fun contentTypeOf(secret: Secret): ContentType? {
        var found: ContentType? = null
        runDesktopComposeUiTest(393, 400) {
            setContent { GcTheme(darkOverride = false) { GcTextField("Veld", "", {}, secret = secret) } }
            waitForIdle()
            found = onNodeWithContentDescription("Veld").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentType)
        }
        return found
    }

    @Test
    fun `an API key field asks for no AutoFill content type of its own`() {
        assertNull(fieldContentType(Secret.ApiKey, null))
        assertNull(fieldContentType(Secret.None, null))
        assertEquals(ContentType.Username, fieldContentType(Secret.None, ContentType.Username))
    }

    /**
     * Canary, not a wish: Compose 1.12 infers `ContentType.Password` from the password keyboard of EVERY secure field, so an API key
     * field carries it although [fieldContentType] adds none. Recorded as an open risk in the step C1 hand-back; when Compose stops
     * inferring it this test fails and the rule "an API key never reaches the keychain" can be asserted outright.
     */
    @Test
    fun `an API key field carries only the type Compose infers from secure entry`() =
        assertEquals(ContentType.Password, contentTypeOf(Secret.ApiKey))

    @Test
    fun `a password field offers the saved password`() = assertEquals(ContentType.Password, contentTypeOf(Secret.Password))

    @Test
    fun `a new password field asks the keychain for a new one`() = assertEquals(ContentType.NewPassword, contentTypeOf(Secret.NewPassword))

    @Test
    fun `a plain field has no content type unless the caller names one`() = assertNull(contentTypeOf(Secret.None))

    @Test
    fun `every secret gets the password keyboard whatever the caller asked`() {
        Secret.entries.filter { it != Secret.None }.forEach { s ->
            assertEquals(KeyboardType.Password, fieldKeyboard(s, KeyboardType.Email, KeyboardCapitalization.None, ImeAction.Done, multi = false).keyboardType, "$s")
        }
        assertEquals(KeyboardType.Decimal, fieldKeyboard(Secret.None, KeyboardType.Decimal, KeyboardCapitalization.None, ImeAction.Next, multi = false).keyboardType)
        // A text area keeps the return key for new lines.
        assertEquals(ImeAction.Default, fieldKeyboard(Secret.None, KeyboardType.Text, KeyboardCapitalization.None, ImeAction.Next, multi = true).imeAction)
    }

    @Test
    fun `a secret field is masked in the tree`() = runDesktopComposeUiTest(393, 400) {
        setContent { GcTheme(darkOverride = false) { GcTextField("Sleutel", "abc123", {}, secret = Secret.ApiKey) } }
        waitForIdle()
        val config = onNodeWithContentDescription("Sleutel").fetchSemanticsNode().config
        assertEquals(Unit, config.getOrNull(SemanticsProperties.Password), "a secret field is a password node")
    }

    @Test
    fun `the cap counts code points so an emoji is one character`() = runDesktopComposeUiTest(393, 400) {
        var text by mutableStateOf("")
        setContent { GcTheme(darkOverride = false) { GcTextField("Naam", text, { text = it }, maxLength = 3, counterFrom = 1) } }
        waitForIdle()
        onNodeWithContentDescription("Naam").performTextReplacement("😀😀😀😀")
        waitForIdle()
        assertEquals("😀😀😀", text)
        assertEquals("3 / 3", fieldCounter(text, 3, 1))
    }

    @Test
    fun `the counter counts code points and waits for its threshold`() {
        assertEquals("2 / 80", fieldCounter("😀a", 80, 1))
        assertNull(fieldCounter("abc", 80, 60))
        assertNull(fieldCounter("abc", null, 1))
    }

    @Test
    fun `an error is error semantics and a polite live region and the help stays under it`() = runDesktopComposeUiTest(393, 400) {
        setContent { GcTheme(darkOverride = false) { GcTextField("Wachtwoord", "kort", {}, error = "Te kort.", help = "Minstens 12 tekens.", secret = Secret.NewPassword) } }
        waitForIdle()
        assertEquals("Te kort.", onNodeWithContentDescription("Wachtwoord").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error))
        assertEquals(LiveRegionMode.Polite, onNodeWithText("Te kort.", useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
        onNodeWithText("Minstens 12 tekens.", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the search text starts at the field padding without a glyph`() {
        assertEquals(14f, searchStartPadding(glyph = false).value)
        assertEquals(4f, searchStartPadding(glyph = true).value)
    }
}
