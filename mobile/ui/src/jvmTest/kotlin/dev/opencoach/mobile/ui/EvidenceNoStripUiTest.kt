package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightCard
import dev.opencoach.mobile.api.InsightHeadline
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.whatWorks
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.EffectModel
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.insights.EFFECT_GAUGE_TAG
import dev.opencoach.mobile.ui.screens.insights.EFFECT_META_TAG
import dev.opencoach.mobile.ui.screens.insights.EFFECT_STRIP_EXPLAIN_TAG
import dev.opencoach.mobile.ui.screens.insights.EFFECT_STRIP_TAG
import dev.opencoach.mobile.ui.screens.insights.EffectDetail
import dev.opencoach.mobile.ui.screens.insights.EffectRow
import dev.opencoach.mobile.ui.screens.insights.InsightsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #337 design findings (ADR 0008 amendment point 6): the evidence of a card that is not clear and whose mean lies outside the band draws no strip and no explanation of one;
 * the iPad ranking has the not clear cards in a block of their own; a not clear row has no gauge and its meta line is not set bold.
 */
@OptIn(ExperimentalTestApi::class)
class EvidenceNoStripUiTest {
    private val w = Lang.NL.whatWorks

    private fun insights() = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))

    private fun model(card: InsightCard) = checkNotNull(WhatWorksText.effect(card, 5, Lang.NL))

    /** The first card of the fixture that is not clear, its mean moved to [delta] (the headline's z stays). */
    private fun notClear(delta: Double): EffectModel {
        val card = insights().cards.first { it.strength != dev.opencoach.mobile.api.InsightStrength.CLEAR && it.headline != null }
        val h = checkNotNull(card.headline)
        return model(card.copy(headline = InsightHeadline(h.metric, delta, h.effectSd, null)))
    }

    private fun clear(): EffectModel =
        WhatWorksText.build(insights(), ApiJson.decodeFromString(Home.serializer(), read("home")).painPatterns, Lang.NL).ranked.first { it.clear }

    @Composable
    private fun Themed(regular: Boolean, content: @Composable () -> Unit) =
        GcTheme(regular = regular, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL, LocalRegular provides regular) { content() } }

    private fun textOf(node: androidx.compose.ui.semantics.SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

    /** Every text under the "Wat zie je?" block of the evidence, joined (the title included). */
    private fun androidx.compose.ui.test.ComposeUiTest.explained(): String =
        onAllNodes(hasAnyAncestor(hasTestTag(EFFECT_STRIP_EXPLAIN_TAG)) and hasText("", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().joinToString(" | ") { textOf(it) }

    @Test
    fun `the evidence of a not clear card with its mean outside the band draws no strip and says chance or the weekday instead of the strip`() = runDesktopComposeUiTest(393, 3000) {
        val e = notClear(7.2)
        assertFalse(e.showStrip, "the fixture card with the mean moved out of the band")
        setContent { Themed(false) { EffectDetail(e, Lang.NL, "Wat zie je?") } }
        assertEquals(0, onAllNodesWithTag(EFFECT_STRIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        val said = explained()
        assertTrue(said.contains("Dit verschil kan ook toeval zijn, of aan de dag van de week liggen."), said)
        assertFalse(said.contains("streep") || said.contains("baan"), said)
    }

    @Test
    fun `the evidence of a not clear card with its mean inside the band keeps the strip and its explanation`() = runDesktopComposeUiTest(393, 3000) {
        val e = notClear(0.1)
        assertTrue(e.showStrip)
        setContent { Themed(false) { EffectDetail(e, Lang.NL, "Wat zie je?") } }
        assertEquals(1, onAllNodesWithTag(EFFECT_STRIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        val said = explained()
        assertTrue(said.contains("dikke streep") && said.contains("baan"), said)
    }

    @Test
    fun `the evidence of a clear card keeps the strip and its explanation`() = runDesktopComposeUiTest(393, 3000) {
        val e = clear()
        setContent { Themed(false) { EffectDetail(e, Lang.NL, "Wat zie je?") } }
        assertEquals(1, onAllNodesWithTag(EFFECT_STRIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(explained().contains("dikke streep"))
    }

    @Test
    fun `an iPad row that is not clear draws no gauge and a clear row draws one`() = runDesktopComposeUiTest(700, 1200) {
        val off = notClear(0.1)
        val on = clear()
        setContent { Themed(true) { EffectRow(off, selected = false) {}; EffectRow(on, selected = false) {} } }
        assertEquals(1, onAllNodesWithTag(EFFECT_GAUGE_TAG, useUnmergedTree = true).fetchSemanticsNodes().size, "one gauge for the two rows: the clear one")
    }

    @Test
    fun `the meta line and the sentence of an iPad row stand under the gauge at the full width of the row`() = runDesktopComposeUiTest(700, 1200) {
        val on = clear().copy(fixedNote = "Dit valt bijna altijd op vaste dagen in de week. Het kan ook aan die dagen liggen.")
        setContent { Themed(true) { EffectRow(on, selected = false) {} } }
        val gauge = onNodeWithTag(EFFECT_GAUGE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val meta = onNodeWithTag(EFFECT_META_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val fixed = onNodeWithTag(dev.opencoach.mobile.ui.screens.insights.EFFECT_FIXED_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(fixed.top >= gauge.bottom - 1f, "the sentence stands under the gauge: ${fixed.top} against ${gauge.bottom}")
        assertTrue(meta.top >= fixed.bottom - 1f)
        assertTrue(fixed.right > gauge.left, "the sentence runs under the gauge, not in the left column: ${fixed.right} against ${gauge.left}")
        assertTrue(meta.right > gauge.left, "the meta line too")
    }

    @Composable
    private fun Env(content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        Themed(true) { content(host) }
    }

    @Test
    fun `the iPad ranking has the clear cards under its heading and the not clear ones in a block of their own and a tap on either selects`() = runDesktopComposeUiTest(1180, 2400) {
        setContent { Env { h -> InsightsScreen(h.stores.insights, h.stores.today, onSettings = {}) } }
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        val all = WhatWorksText.build(insights(), home.painPatterns, Lang.NL)
        val firstClear = all.clear.first()
        val firstNot = all.notClear.first()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(firstNot.rowSpoken)).fetchSemanticsNodes().isNotEmpty() }
        fun top(node: androidx.compose.ui.test.SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.top
        val ranking = top(onAllNodesWithText(w.rankingHeading).onFirst())
        val clearRow = top(onAllNodes(hasContentDescription(firstClear.rowSpoken)).onFirst())
        val notHeading = top(onAllNodesWithText(w.notClearHeading).onFirst())
        val notRow = top(onAllNodes(hasContentDescription(firstNot.rowSpoken)).onFirst())
        assertTrue(ranking < clearRow && clearRow < notHeading && notHeading < notRow, "$ranking $clearRow $notHeading $notRow")
        // a tap on a not clear row opens its evidence, and the clear row is not selected any more
        onAllNodes(hasContentDescription(firstNot.rowSpoken)).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(w.evidenceHeading(firstNot.name)).fetchSemanticsNodes().isNotEmpty() }
        fun selected(e: EffectModel) = onAllNodes(hasContentDescription(e.rowSpoken)).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)
        assertEquals(true, selected(firstNot))
        assertEquals(false, selected(firstClear))
    }
}
