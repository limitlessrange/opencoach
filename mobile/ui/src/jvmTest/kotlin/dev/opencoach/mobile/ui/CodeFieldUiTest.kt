package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import dev.opencoach.mobile.ui.components.CodeField
import dev.opencoach.mobile.ui.components.FieldLook
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0049 section 3.6 (#47): the code field asks iOS for the one-time code (a phone code) and for nothing at all for a recovery code. */
@OptIn(ExperimentalTestApi::class)
class CodeFieldUiTest {
    @Test
    fun `a phone code field asks for the one-time code and a recovery field for none`() = runDesktopComposeUiTest(393, 400) {
        var recovery by mutableStateOf(false)
        setContent { GcTheme(darkOverride = false) { CodeField("", {}, null, "Code", recovery = recovery, modifier = Modifier.testTag("code")) } }
        waitForIdle()
        assertEquals(ContentType.SmsOtpCode, onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentType))
        recovery = true
        waitForIdle()
        assertNull(onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentType))
    }

    @Test
    fun `the form look puts the label at the field edge and 6 above and the standard look 16 in and 4 above`() {
        for ((look, left, gap) in listOf(Triple(FieldLook.Form, 0f, 6f), Triple(FieldLook.Standard, 16f, 4f))) runDesktopComposeUiTest(393, 400) {
            setContent { GcTheme(darkOverride = false) { CodeField("", {}, null, "Code", modifier = Modifier.testTag("code"), look = look, labelTag = "code-label") } }
            waitForIdle()
            val label = onNodeWithTag("code-label", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val field = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
            assertEquals(left, label.left - field.left, 0.5f, "$look: label inset")
            assertEquals(gap, field.top - label.bottom, 0.5f, "$look: label gap")
        }
    }

    @Test
    fun `what is typed reaches the caller raw and the error is the field's own line`() = runDesktopComposeUiTest(393, 400) {
        var typed = ""
        var v by mutableStateOf("")
        setContent { GcTheme(darkOverride = false) { CodeField(v, { v = it; typed = it }, "Dat is niet de juiste code.", "Code") } }
        onNode(hasSetTextAction()).performTextInput("123 456")
        waitForIdle()
        assertEquals("123 456", typed)
        assertEquals("Dat is niet de juiste code.", onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error))
    }
}
