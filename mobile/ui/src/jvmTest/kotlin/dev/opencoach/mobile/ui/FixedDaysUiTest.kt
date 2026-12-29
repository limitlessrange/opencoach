package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.EffectModel
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.insights.EFFECT_FIXED_TAG
import dev.opencoach.mobile.ui.screens.insights.EFFECT_META_TAG
import dev.opencoach.mobile.ui.screens.insights.EffectCard
import dev.opencoach.mobile.ui.screens.insights.EffectDetail
import dev.opencoach.mobile.ui.screens.insights.EffectRow
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #337 (ADR 0008 amendment 2026-12-28 point 5): the sentence of a clear card on fixed weekdays stands on every form of the card. */
@OptIn(ExperimentalTestApi::class)
class FixedDaysUiTest {
    private val sentence = "Dit valt bijna altijd op vaste dagen in de week. Het kan ook aan die dagen liggen."

    private fun cards(fixed: Boolean): List<EffectModel> {
        val raw = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))
        val answer = raw.copy(cards = raw.cards.map { it.copy(fixedDays = fixed) })
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        return WhatWorksText.build(answer, home.painPatterns, Lang.NL).ranked
    }

    @Composable
    private fun Themed(ax5: Boolean, content: @Composable () -> Unit) =
        GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) { CompositionLocalProvider(LocalLang provides Lang.NL) { content() } }

    private fun tops(ax5: Boolean, form: String): Pair<Float, Float> {
        var pair = 0f to 0f
        runDesktopComposeUiTest(if (form == "row") 700 else 393, 6000) {
            val card = cards(true).first { it.clear }
            setContent { Themed(ax5) { when (form) { "card" -> EffectCard(card, Lang.NL) {}; "row" -> EffectRow(card, selected = false) {}; else -> EffectDetail(card, Lang.NL, "Wat zie je?") } } }
            // the card and the row clear their children for VoiceOver, so the drawn text is looked at in the unmerged tree
            val fixed = onNodeWithTag(EFFECT_FIXED_TAG, useUnmergedTree = true).fetchSemanticsNode()
            assertEquals(sentence, fixed.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
            pair = fixed.boundsInRoot.top to onNodeWithTag(EFFECT_META_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        }
        return pair
    }

    @Test
    fun `the sentence stands above the meta line on the card the row and the detail at the default size and at AX5`() {
        for (ax5 in listOf(false, true)) for (form in listOf("card", "row", "detail")) {
            val (fixed, meta) = tops(ax5, form)
            assertTrue(fixed < meta, "$form ax5=$ax5: the sentence ($fixed) stands under the finding and above the meta line ($meta)")
        }
    }

    @Test
    fun `a card of a clear effect with the flag reads the sentence after its finding`() = runDesktopComposeUiTest(393, 2000) {
        val card = cards(true).first { it.clear }
        setContent { Themed(false) { EffectCard(card, Lang.NL) {} } }
        val spoken = card.cardSpoken
        assertTrue(onAllNodes(hasContentDescription(spoken)).fetchSemanticsNodes().isNotEmpty(), "the card's own description is the spoken text")
        assertTrue(spoken.contains(sentence.trimEnd('.')), spoken)
        assertTrue(spoken.indexOf(sentence.trimEnd('.')) > spoken.indexOf(card.headline.take(6)), "after the finding: $spoken")
    }

    @Test
    fun `a card without the flag and a card that is not clear draw no sentence`() = runDesktopComposeUiTest(393, 6000) {
        val plain = cards(false).first { it.clear }
        val notClear = cards(true).first { !it.clear }
        setContent { Themed(false) { EffectCard(plain, Lang.NL) {}; EffectCard(notClear, Lang.NL) {}; EffectDetail(notClear, Lang.NL, "Wat zie je?") } }
        assertEquals(0, onAllNodesWithTag(EFFECT_FIXED_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
