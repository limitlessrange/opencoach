package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ruling §14b: the domain switch is one row at the usual size (less padding before it stacks); it stacks at an accessibility size. */
@OptIn(ExperimentalTestApi::class)
class SegmentedRowTest {
    private data class Seg(val top: Float, val height: Float)

    /** The three domain words as Herstel draws them, in a page [width] with its 20 pt gutters. */
    private fun segments(lang: Lang, width: Int, a11y: PlatformA11y? = null): List<Seg> {
        var found = emptyList<Seg>()
        runDesktopComposeUiTest(width, 1400) {
            val t = lang.v3
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    Box(Modifier.width((width - 40).dp)) {
                        Segmented(listOf(t.domainPerforming, t.domainRecovery, t.domainSleep), 1, {}, minHeight = 32.dp, hug = true, startWhenStacked = true)
                    }
                }
            }
            waitForIdle()
            found = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes()
                .map { Seg(it.boundsInRoot.top, it.boundsInRoot.height) }
        }
        return found
    }

    @Test
    fun `English at 375 and Dutch at 320 are one row of 44 pt choices`() {
        listOf(Lang.EN to 375, Lang.NL to 320).forEach { (lang, width) ->
            val s = segments(lang, width)
            assertEquals(3, s.size)
            assertEquals(1, s.map { it.top }.distinct().size, "$lang $width: $s")
            assertTrue(s.all { it.height >= 44f }, "$lang $width: $s")
        }
    }

    @Test
    fun `an accessibility size still stacks the choices`() {
        val s = segments(Lang.NL, 320, PlatformA11y.Ax5)
        assertEquals(3, s.map { it.top }.distinct().size, "$s")
    }
}
