package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.today.WEEK_KEY_TAG
import dev.opencoach.mobile.ui.screens.today.WeekPage
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0048 R23 (#55): the week page explains "+" and "-" only when a row carries one. */
@OptIn(ExperimentalTestApi::class)
class WeekKeyUiTest {
    private fun show(fixture: String, ax5: Boolean = false, body: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 2400) {
        val status = ApiJson.decodeFromString<Status>(read(fixture))
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax5) dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { WeekPage(status, {}, {}, {}) }
            }
        }
        waitForIdle()
        body()
    }

    @Test
    fun `A week page without any mark has no key line`() = show("adr20-status-stable") {
        assertFalse(tagged(WEEK_KEY_TAG).isNotEmpty(), "no row has a mark: nothing to explain")
    }

    @Test
    fun `A week page with a mark shows the key line`() = show("adr20-status-watch") {
        val text = onNodeWithTag(WEEK_KEY_TAG, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
        assertEquals("+ in je voordeel · \u2212 in je nadeel", text)
        assertTrue(tagged(WEEK_KEY_TAG).isNotEmpty())
    }

    @Test
    fun `A week page without any mark has no key line at the largest text size`() = show("adr20-status-stable", ax5 = true) {
        assertFalse(tagged(WEEK_KEY_TAG).isNotEmpty())
    }
}
