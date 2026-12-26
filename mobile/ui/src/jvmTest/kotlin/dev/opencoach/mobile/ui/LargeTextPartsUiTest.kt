package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.BodyRowModel
import dev.opencoach.mobile.text.EffectFilter
import dev.opencoach.mobile.text.ProgressModel
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.components.KEY_LABEL_TAG
import dev.opencoach.mobile.ui.components.KEY_ROW_TAG
import dev.opencoach.mobile.ui.components.METRIC_MARK_TAG
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.screens.insights.BODY_TALLY_TAG
import dev.opencoach.mobile.ui.screens.insights.BODY_TEXT_TAG
import dev.opencoach.mobile.ui.screens.insights.BodyRow
import dev.opencoach.mobile.ui.screens.insights.EFFECT_META_TAG
import dev.opencoach.mobile.ui.screens.insights.EffectMeta
import dev.opencoach.mobile.ui.screens.insights.PROGRESS_NAME_TAG
import dev.opencoach.mobile.ui.screens.insights.PROGRESS_TALLY_TAG
import dev.opencoach.mobile.ui.screens.insights.ProgressRow
import dev.opencoach.mobile.ui.screens.workouts.DataTable
import dev.opencoach.mobile.ui.screens.workouts.TABLE_NAME_TAG
import dev.opencoach.mobile.ui.screens.workouts.TABLE_PART_TAG
import dev.opencoach.mobile.ui.screens.workouts.TableRow
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.components.Metric
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fix round C of #327 / #323, parts that stand under each other: no dot between them (C14), a tally under its text (C15), and a metric mark at the
 * FIRST line of its label (C20: the key of "Wat zie je?" and the row of a table).
 */
@OptIn(ExperimentalTestApi::class)
class LargeTextPartsUiTest {
    private val ax5 = PlatformA11y.Ax5

    private fun run(width: Int, a11y: PlatformA11y?, body: @Composable () -> Unit, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 6000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { Column { body() } }
                }
            }
            waitForIdle()
            check()
        }

    private fun SemanticsNode.top() = positionInRoot.y
    private fun SemanticsNode.bottom() = positionInRoot.y + size.height
    private fun SemanticsNode.left() = positionInRoot.x

    private fun card() = WhatWorksText.build(
        ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights")),
        ApiJson.decodeFromString(Home.serializer(), read("home")).painPatterns, Lang.NL,
    ).ranked.first { it.clear }

    // ---- C14: no dot between parts under each other ----

    @Test
    fun `at AX5 the meta line of an effect has its parts under each other, no dot, and says the same line`() {
        val e = card()
        for (w in listOf(320, 393)) {
            run(w, ax5, { EffectMeta(e) }) {
                val meta = tagged(EFFECT_META_TAG).single()
                val spoken = meta.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
                assertEquals((listOf(e.sizeWord, e.valenceWord, e.countText) + listOfNotNull(e.consistencyText)).joinToString(" · "), spoken, "$w: spoken as one line")
                // Drawn: one Text per part, each BELOW the one before it (its top at or under the bottom of the one above) and all on one left edge.
                // (Review nit 12: a height above 10 per part passed with the parts side by side too.)
                val parts = listOfNotNull(e.sizeWord, e.valenceWord, e.countText, e.consistencyText)
                val drawn = meta.children.filter { it.config.getOrNull(SemanticsProperties.Text) != null }
                assertEquals(parts.size, drawn.size, "$w: one text per part")
                assertEquals(parts, drawn.map { it.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { t -> t.text } }, "$w: the parts in their order")
                drawn.zipWithNext().forEach { (above, below) ->
                    assertTrue(below.top() >= above.bottom() - 0.5f, "$w: a part stands under the part above it (${below.top()} vs ${above.bottom()})")
                    assertEquals(above.left(), below.left(), 0.5f, "$w: one left edge")
                }
            }
            run(w, ax5, { EffectMeta(e) }) {
                // No drawn text starts with a dot: the merged-off tree lists the Texts of the column.
                val drawn = onAllNodesWithTagTexts()
                assertFalse(drawn.any { it.trimStart().startsWith("·") }, "$w: no part has a dot ($drawn)")
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagTexts(): List<String> =
        tagged(EFFECT_META_TAG).flatMap { n -> n.children.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } } }

    @Test
    fun `at AX5 the parts of a table row stand under the name, with no dot, the mark at the name's first line`() {
        for (w in listOf(320, 393)) run(
            w, ax5,
            {
                DataTable(
                    headers = listOf("Maat", "Voor", "Ochtend 1", "Verschil", "Ochtend 2"), weights = listOf(1.9f, 0.9f, 1.1f, 1f, 1.1f),
                    rows = listOf(TableRow(listOf("Rusthartslag in de nacht", "58", "60", "+2", "59"), mark = Metric.RHR)),
                )
            },
        ) {
            val parts = tagged(TABLE_PART_TAG)
            assertEquals(4, parts.size, "$w: one Text per cell, under each other")
            val sorted = parts.sortedBy { it.top() }
            sorted.zipWithNext().forEach { (a, b) -> assertTrue(b.top() >= a.bottom() - 1f, "$w: parts do not share a line") }
            parts.forEach { p ->
                val text = p.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
                assertTrue(text.isNotEmpty() && !text.contains('\u00B7'), "$w: no dot in a part of the table: '$text'")
            }
            val name = tagged(TABLE_NAME_TAG).single()
            assertTrue(sorted.first().top() >= name.bottom() - 1f, "$w: the parts stand under the name")
            val mark = tagged(METRIC_MARK_TAG).single()
            // The mark is level with the name's first line (its text is two or three lines at AX5): its middle is inside the first line, not mid-height.
            val firstLine = name.size.height / 3f
            assertTrue(mark.top() + mark.size.height / 2f <= name.top() + firstLine + 4f, "$w: the mark stands at the first line of the name")
            assertTrue(mark.top() - name.top() >= 3f, "$w: and level with the middle of that line, not at the top of the box (${mark.top() - name.top()})")
        }
    }

    // ---- C20: the key of "Wat zie je?" ----

    @Test
    fun `at AX5 the keys of Wat zie je stand under each other with the mark at the first line of the label`() {
        val key = listOf(Metric.RHR to "Rusthartslag in de nacht, omhoog is meer belasting", Metric.HRV to "Hartslagvariatie van de nacht en wat dat zegt")
        for (w in listOf(320, 393)) run(w, ax5, { WatZieJe("Wat zie je?", "Tekst.", key = key) }) {
            val rows = tagged(KEY_ROW_TAG).sortedBy { it.top() }
            assertEquals(2, rows.size, "$w: two keys")
            assertTrue(rows[1].top() >= rows[0].bottom() - 1f, "$w: the keys are under each other")
            val marks = tagged(METRIC_MARK_TAG).sortedBy { it.top() }
            val labels = tagged(KEY_LABEL_TAG).sortedBy { it.top() }
            assertEquals(2, marks.size)
            marks.zip(labels).forEach { (m, l) ->
                assertTrue(l.size.height > m.size.height * 1.5f, "$w: the label wraps to several lines (${l.size.height})")
                assertTrue(m.top() + m.size.height / 2f <= l.top() + l.size.height / 3f + 4f, "$w: the mark is at the label's first line")
                // And centred on that line, not stuck to the top of the box: the text's first line is taller than the mark.
                assertTrue(m.top() - l.top() >= 3f, "$w: the mark is level with the middle of the first line (${m.top() - l.top()})")
            }
        }
    }

    // ---- C15: the tally under the text ----

    @Test
    fun `at AX5 the tally of a body row and of a progress row stands under its text on the same left`() {
        val body = BodyRowModel("b", EffectFilter.ALL, "Linkerknie slechter de dag na basketbal", 4, 5, "4 van 5")
        val progress = ProgressModel("p", EffectFilter.ALL, "Koude douche of ijsbad", "Dagboek", 3, 5, "3 van 5", "x")
        for (w in listOf(320, 393)) run(w, ax5, { BodyRow(body); ProgressRow(progress) }) {
            for ((text, tally) in listOf(BODY_TEXT_TAG to BODY_TALLY_TAG, PROGRESS_NAME_TAG to PROGRESS_TALLY_TAG)) {
                val t = tagged(text).single()
                val n = tagged(tally).single()
                assertTrue(n.top() >= t.bottom() - 1f, "$w: $tally under $text")
                assertEquals(t.left(), n.left(), 1f, "$w: $tally has its text's left")
                assertTrue(t.size.width >= w - 2 * 16f - 8f, "$w: the text has the line's width (${t.size.width})")
            }
        }
    }

    @Test
    fun `at the default size the tally stands beside the text`() {
        val body = BodyRowModel("b", EffectFilter.ALL, "Linkerknie slechter de dag na basketbal", 4, 5, "4 van 5")
        run(393, null, { BodyRow(body) }) {
            val t = tagged(BODY_TEXT_TAG).single()
            val n = tagged(BODY_TALLY_TAG).single()
            assertTrue(n.left() > t.left() + t.size.width - 1f, "the tally is at the end of the line")
        }
    }
}
