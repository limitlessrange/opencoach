package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.ui.screens.energy.LogGridSheet
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.MOMENT_TIME_LABEL_TAG
import dev.opencoach.mobile.ui.screens.energy.MOMENT_TIME_TAG
import dev.opencoach.mobile.ui.screens.energy.MomentSheet
import dev.opencoach.mobile.ui.screens.energy.OWN_NAME_LABEL_TAG
import dev.opencoach.mobile.ui.screens.energy.OwnCategorySheet
import dev.opencoach.mobile.ui.screens.energy.SHEET_TITLE_TAG
import dev.opencoach.mobile.ui.screens.energy.SHEET_VERB_TAG
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fix round C of #327 / #323, Energie's sheets: "Hoe laat?" in Energie's roles (C12) and the verb above the title of "Eigen activiteit" (C13). */
@OptIn(ExperimentalTestApi::class)
class LargeTextEnergyUiTest {
    private val ax5 = PlatformA11y.Ax5

    private fun SemanticsNode.layout(): TextLayoutResult? =
        mutableListOf<TextLayoutResult>().also { config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.firstOrNull()

    @Test
    fun `at AX5 the verb of Eigen activiteit stands on its own line above the title, both at the left, the title with the whole line`() {
        for (width in listOf(320, 393)) runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { OwnCategorySheet({ _, _ -> }, {}) }
                }
            }
            waitForIdle()
            val verb = tagged(SHEET_VERB_TAG).single()
            val title = tagged(SHEET_TITLE_TAG).single()
            assertTrue(title.positionInRoot.y >= verb.positionInRoot.y + verb.size.height - 1f, "$width: the title stands under the verb")
            assertEquals(verb.positionInRoot.x, title.positionInRoot.x, 1f, "$width: same left")
            // The sheet's own panel is 16+16 narrower than the window; the title has all of it, not what a verb beside it left over.
            assertTrue(title.size.width >= width - 2 * 24f - 1f, "$width: the title has the line's width: ${title.size.width}")
        }
    }

    @Test
    fun `the explanation under a setting of Energie is the footnote at AX5 and Energie's small role at the default size`() {
        for ((a11y, ax) in listOf(ax5 to true, null to false)) runDesktopComposeUiTest(393, 800) {
            var explain: androidx.compose.ui.text.TextStyle? = null
            var footnote: androidx.compose.ui.text.TextStyle? = null
            var small: androidx.compose.ui.text.TextStyle? = null
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    explain = dev.opencoach.mobile.ui.screens.settings.settingsExplainStyle()
                    footnote = dev.opencoach.mobile.ui.theme.Gc.type.footnote
                    small = dev.opencoach.mobile.ui.theme.ET.small
                }
            }
            waitForIdle()
            if (ax) assertEquals(footnote?.fontSize, explain?.fontSize, "AX5: the footnote")
            else assertEquals(small?.fontSize, explain?.fontSize, "default: Energie's small role, nothing moved")
            if (ax) assertTrue(explain!!.fontSize.value >= small!!.fontSize.value, "never smaller than Energie's small at AX5")
        }
    }

    /** D2: the name field of Eigen activiteit has the label role of "Hoe laat?" at AX5: Energie's text strong, the value in its text, at the field's edge. */
    @Test
    fun `at AX5 the name field of Eigen activiteit is in the roles of Hoe laat and its label stands at the field's edge`() {
        for (width in listOf(320, 393)) runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { OwnCategorySheet({ _, _ -> }, {}) }
                }
            }
            waitForIdle()
            val label = tagged(OWN_NAME_LABEL_TAG).single()
            val icon = onAllNodes(androidx.compose.ui.test.hasText(Lang.NL.energy["energy.own.icon"]), useUnmergedTree = true).fetchSemanticsNodes().first { it.layout() != null }
            assertEquals(icon.size.height, label.size.height, "$width: the name label is one line of the size of the icon label (Energie's text strong)")
            assertEquals(icon.positionInRoot.x, label.positionInRoot.x, 1f, "$width: the two labels of the sheet start on one edge")
            // D6: Material pads a field's help 16 in; with its label at the edge the help stood 16 right of "Naam".
            val help = onAllNodes(androidx.compose.ui.test.hasText(Lang.NL.energy["energy.own.nameHint"]), useUnmergedTree = true).fetchSemanticsNodes().first { it.layout() != null }
            assertEquals(label.positionInRoot.x, help.positionInRoot.x, 1f, "$width: the help under the field starts where its label starts")
        }
    }

    @Test
    fun `at the default size the verb stands beside the title`() {
        runDesktopComposeUiTest(393, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { OwnCategorySheet({ _, _ -> }, {}) }
                }
            }
            waitForIdle()
            val verb = tagged(DayTags.SHEET_CLOSE).single()
            val title = tagged(SHEET_TITLE_TAG).single()
            assertTrue(verb.positionInRoot.x > title.positionInRoot.x, "the verb is at the right of the title")
        }
    }

    /** At AX5 a button's label grows past the sheet's title: a plain verb in the body is drawn in the title's size, as the close verb. */
    @Test
    fun `at AX5 the verbs in a sheet's body are no larger than the sheet's title`() {
        val words = Lang.NL.energy
        val sheets = listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
            words["energy.delete"] to { MomentSheet("Moment", null, "2026-12-01", { _, _ -> }, {}, {}) },
            words["energy.settingsDoor"] to { LogGridSheet(EnergyCategories(ownMax = 0), false, {}, {}, {}) },
        )
        for ((verb, sheet) in sheets) for (width in listOf(320, 393)) runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { sheet() }
                }
            }
            waitForIdle()
            val title = tagged(SHEET_TITLE_TAG).single().layout()!!.layoutInput.style.fontSize
            val drawn = onAllNodes(androidx.compose.ui.test.hasText(verb), useUnmergedTree = true).fetchSemanticsNodes().first { it.layout() != null }.layout()!!
            assertEquals(title, drawn.layoutInput.style.fontSize, "$width: \"$verb\" in the title's size")
        }
    }

    @Test
    fun `at AX5 Hoe laat and its value are in Energie's own roles and the label stands at the field's edge`() {
        for (width in listOf(320, 393)) runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { MomentSheet("Moment", null, "2026-12-01", { _, _ -> }, null, {}) }
                }
            }
            waitForIdle()
            val label = tagged(MOMENT_TIME_LABEL_TAG).single()
            val field = tagged(MOMENT_TIME_TAG).single()
            assertEquals(field.positionInRoot.x, label.positionInRoot.x, 1f, "$width: no indent: the label's left is the field's left")
            // Label and typed value (its placeholder here) are the same Energie text role, strong and plain: one line height. In the app's subhead and
            // body they are two sizes, and the label stands smaller than the value under it.
            val value = tagged(dev.opencoach.mobile.ui.components.placeholderTag("14:45")).single()
            assertEquals(value.size.height.toFloat(), label.size.height.toFloat(), 1f, "$width: the label is as high as the value under it (one text role)")
        }
    }
}
