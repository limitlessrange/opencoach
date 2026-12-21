package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.Piece
import dev.opencoach.mobile.text.ReasonLine
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.TodayFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The fold ladder of Vandaag (v5 system.md section 13.4) as pure rules: which step takes what. The screen draws what these say, so each
 * row of the table is one assertion here and the screen's tests only prove the drawing follows them.
 */
class TodayFitTest {
    private val status = ApiJson.decodeFromString<Status>(Fixtures.status)

    @Test
    fun `a short screen starts with only the stair and the headline in the hero and the last step is compact`() {
        assertEquals(4, TodayFit.SHORT_START)
        assertEquals(5, TodayFit.LAST)
        assertFalse(TodayFit.compact(4))
        assertTrue(TodayFit.compact(5))
    }

    @Test
    fun `a short screen at an accessibility text size starts at step 0 and a short one at the normal size at its own step`() {
        assertEquals(TodayFit.SHORT_START, TodayFit.start(short = true, accessibilitySize = false))
        assertEquals(0, TodayFit.start(short = true, accessibilitySize = true))
        assertEquals(0, TodayFit.start(short = false, accessibilitySize = false))
        assertEquals(0, TodayFit.start(short = false, accessibilitySize = true))
    }

    @Test
    fun `two columns keep the reason line in the hero at every step also on a low window`() {
        val v = StatusText.today(status, Lang.NL).verdict.copy(heroReason = ReasonLine(listOf(Piece("Door lagere HRV")), null, null))
        assertTrue(TodayFit.heroKeepsReason(v, TodayFit.SHORT_START, wide = true))
        assertTrue(TodayFit.heroKeepsReason(v, TodayFit.LAST, wide = true))
        assertFalse(TodayFit.heroKeepsReason(v, TodayFit.SHORT_START, wide = false))
        assertFalse(TodayFit.heroKeepsReason(v.copy(heroReason = null), 0, wide = true), "nothing to keep")
    }

    @Test
    fun `the trims come at step 1 and the charts and the wide gaps go at step 2`() {
        assertFalse(TodayFit.trimmed(0))
        assertTrue(TodayFit.trimmed(1))
        assertEquals(12, TodayFit.heroGap(0))
        assertEquals(4, TodayFit.heroGap(1))
        assertTrue(TodayFit.charts(1))
        assertFalse(TodayFit.charts(2))
        assertEquals(listOf(12, 12, 8, 8, 8, 4), (0..5).map { TodayFit.gap(it) })
    }

    @Test
    fun `the hero gives up its reason line at step 3 and the advice last at step 4`() {
        assertFalse(TodayFit.reasonLeavesHero(2))
        assertTrue(TodayFit.reasonLeavesHero(3))
        assertTrue(TodayFit.deckInHero(3))
        assertFalse(TodayFit.deckInHero(4))
    }

    @Test
    fun `the hero keeps its reason line only while there is one and the step is below 3`() {
        val noLine = StatusText.today(status, Lang.NL).verdict.copy(heroReason = null)
        val v = noLine.copy(heroReason = ReasonLine(listOf(Piece("Door lagere HRV")), null, null))
        assertNotNull(v.heroReason)
        assertTrue(TodayFit.heroKeepsReason(v, 0))
        assertTrue(TodayFit.heroKeepsReason(v, 2))
        assertFalse(TodayFit.heroKeepsReason(v, 3))
        assertFalse(TodayFit.heroKeepsReason(v, 5))
        assertFalse(TodayFit.heroKeepsReason(noLine, 0))
        assertNull(noLine.heroReason)
    }
}
