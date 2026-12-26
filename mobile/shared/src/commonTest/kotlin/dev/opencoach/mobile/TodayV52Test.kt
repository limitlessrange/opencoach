package dev.opencoach.mobile

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodTarget
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.text.EmptyPages
import dev.opencoach.mobile.api.SleepNight
import dev.opencoach.mobile.api.SleepStress
import dev.opencoach.mobile.api.StressSoFar
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CoachOffText
import dev.opencoach.mobile.text.HealLine
import dev.opencoach.mobile.text.HealingLineModel
import dev.opencoach.mobile.text.LoadChartScale
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.NoteEyebrow
import dev.opencoach.mobile.text.SegmentLayout
import dev.opencoach.mobile.text.SleepRow
import dev.opencoach.mobile.text.SleepRows
import dev.opencoach.mobile.text.TileScale
import dev.opencoach.mobile.text.TodayBlock
import dev.opencoach.mobile.text.TodayLayout
import dev.opencoach.mobile.text.TodayTier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** V5-2 decisions of the app, one pure function each (docs/design/v5/system.md §13-§15). */
class TodayV52Test {
    private val h = TodayBlock.HERO
    private val tiles = TodayBlock.TILES
    private val plan = TodayBlock.PLAN
    private val check = TodayBlock.CHECKIN
    private val note = TodayBlock.NOTE
    private val why = TodayBlock.WHY
    private val body = TodayBlock.BODY
    private val doors = TodayBlock.DOORS

    @Test
    fun `with a LOSE or GAIN goal the tiles sit directly under the hero and before the plan`() {
        assertEquals(listOf(h, tiles, plan, check, note, why, body, doors), TodayLayout.column(goalOrder = true, checkinFirst = false))
    }

    @Test
    fun `without a goal the plan comes before the tiles and the hero is still first`() {
        assertEquals(listOf(h, plan, tiles, check, note, why, body, doors), TodayLayout.column(goalOrder = false, checkinFirst = false))
    }

    @Test
    fun `a call from the check-in alone puts Even checken right under the hero in both orders`() {
        assertEquals(listOf(h, check, tiles, plan, note, why, body, doors), TodayLayout.column(goalOrder = true, checkinFirst = true))
        assertEquals(listOf(h, check, plan, tiles, note, why, body, doors), TodayLayout.column(goalOrder = false, checkinFirst = true))
    }

    @Test
    fun `wide has hero why plan and check-in on the left and note tiles body and doors on the right`() {
        assertEquals(listOf(h, why, plan, check) to listOf(note, tiles, body, doors), TodayLayout.wide(checkinFirst = false))
        assertEquals(listOf(h, check, why, plan) to listOf(note, tiles, body, doors), TodayLayout.wide(checkinFirst = true))
    }

    @Test
    fun `on wide the whole left column is spoken before the right one and the note leads the right`() {
        val spoken = TodayLayout.spoken(TodayTier.WIDE, goalOrder = true, checkinFirst = false)
        assertEquals(listOf(h, why, plan, check, note, tiles, body, doors), spoken)
        assertEquals(TodayLayout.column(true, false), TodayLayout.spoken(TodayTier.PHONE, true, false))
    }

    @Test
    fun `the content column decides the tier and an iPad in portrait stays one column`() {
        assertEquals(TodayTier.PHONE, TodayLayout.tier(370f))
        assertEquals(TodayTier.COLUMN, TodayLayout.tier(754f))
        assertEquals(TodayTier.WIDE, TodayLayout.tier(860f))
        assertEquals(TodayTier.COLUMN, TodayLayout.tier(859f))
        assertEquals(TodayTier.WIDE, TodayLayout.tier(1100f))
    }

    @Test
    fun `a pair of tiles shows the smaller scale and never goes under 70 percent`() {
        assertEquals(0.84f, TileScale.displayed(own = 1f, other = 0.84f))
        assertEquals(0.84f, TileScale.displayed(own = 0.84f, other = 1f))
        assertEquals(1f, TileScale.displayed(own = 1f, other = null))
        assertEquals(0.7f, TileScale.displayed(own = 0.5f, other = 0.6f))
        assertEquals(0.92f, TileScale.stepDown(1f))
        assertEquals(0.7f, TileScale.stepDown(0.72f))
        assertEquals(0.7f, TileScale.next(0.7f, wraps = true))
        assertEquals(0.84f, TileScale.next(0.92f, wraps = true))
        assertEquals(0.92f, TileScale.next(0.92f, wraps = false))
    }

    @Test
    fun `the note eyebrow adds the local time of writtenAt and stays plain without one`() {
        val withTime = NoteEyebrow.text("Van je coach", "2026-12-01T06:40:00Z")
        assertTrue(Regex("""Van je coach · \d{2}:\d{2}""").matches(withTime), withTime)
        assertEquals("Van je coach", NoteEyebrow.text("Van je coach", null))
        assertEquals("Van je coach", NoteEyebrow.text("Van je coach", "not a time"))
    }

    @Test
    fun `the coach-off rows follow ADR 0021 and drop the week row without Weekplan`() {
        assertEquals(
            listOf("schrijft hij elke ochtend een korte noot op Vandaag", "beantwoordt hij je vragen en neemt hij je check-in mee in je advies", "stelt hij je week voor"),
            CoachOffText.rows(true, Lang.NL),
        )
        assertEquals(listOf("writes a short note on Today every morning", "answers your questions and takes your check-in into your advice"), CoachOffText.rows(false, Lang.EN))
    }

    @Test
    fun `the Slaap rows show the score and the stress only when they exist`() {
        assertEquals(listOf(SleepRow.SLEEP), SleepRows.shown(SleepStress()))
        assertEquals(listOf(SleepRow.SLEEP, SleepRow.SCORE), SleepRows.shown(SleepStress(night = SleepNight(score = 81.0))))
        assertEquals(
            listOf(SleepRow.SLEEP, SleepRow.SCORE, SleepRow.STRESS),
            SleepRows.shown(SleepStress(night = SleepNight(score = 81.0), stress = StressSoFar(avgSoFar = 24.0))),
        )
        assertEquals(listOf(SleepRow.SLEEP, SleepRow.STRESS), SleepRows.shown(SleepStress(stress = StressSoFar(avgSoFar = 24.0))))
    }

    @Test
    fun `segments wrap to a second row when the labels do not fit one`() {
        // Four labels 100 + 100 + 100 + 100 with 4 gaps of 4 need 412: a room of 360 splits them 3 + 1 in order.
        assertEquals(listOf(listOf(0, 1, 2, 3)), SegmentLayout.rows(listOf(100f, 100f, 100f, 100f), 412f, 4f))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3)), SegmentLayout.rows(listOf(100f, 100f, 100f, 100f), 360f, 4f))
        // A label wider than the room is alone on its row, never cut.
        assertEquals(listOf(listOf(0), listOf(1)), SegmentLayout.rows(listOf(300f, 40f), 200f, 4f))
    }

    @Test
    fun `spare width is shared equally so every segment keeps its label width`() {
        val w = SegmentLayout.weights(listOf(60f, 120f, 80f), room = 300f, gap = 4f)
        assertEquals(292f, w.sum(), 0.001f)
        assertEquals(listOf(60f, 120f, 80f).map { it + 32f / 3 }, w)
        assertEquals(listOf(60f, 120f), SegmentLayout.weights(listOf(60f, 120f), room = 100f, gap = 4f))
    }

    @Test
    fun `Eten is empty only without intake target and entries`() {
        assertTrue(EmptyPages.foodEmpty(FoodDay(date = "2026-12-08")))
        assertFalse(EmptyPages.foodEmpty(FoodDay(date = "2026-12-08", target = FoodTarget(kcal = 2200.0))))
        assertFalse(EmptyPages.foodEmpty(FoodDay(date = "2026-12-08", intakeSource = IntakeSource.GARMIN)))
    }

    @Test
    fun `Gewicht is empty without a latest weight and then the band holds a link only when entry is possible`() {
        assertTrue(EmptyPages.weightEmpty(WeightResponse()))
        assertFalse(EmptyPages.weightEmpty(WeightResponse(latestKg = 81.2)))
        assertTrue(EmptyPages.weightLink(canEnter = true))
        assertFalse(EmptyPages.weightLink(canEnter = false))
    }

    @Test
    fun `the eyebrow shows only where the page has no title and the docked page has no band Primary`() {
        assertTrue(EmptyPages.eyebrow(pageHasTitle = false))
        assertFalse(EmptyPages.eyebrow(pageHasTitle = true))
        assertTrue(EmptyPages.foodPrimaryInBand(docked = false))
        assertFalse(EmptyPages.foodPrimaryInBand(docked = true))
    }

    @Test
    fun `a tile that only fits at the shared scale does not adopt it as its own`() {
        // The neighbour draws 0.84; this tile fits there, so its own scale stays at 100 %.
        assertEquals(1f, TileScale.ownAfter(1f, 0.84f, wraps = false))
        // It wraps at 0.84: one more step down, its own now.
        assertEquals(TileScale.stepDown(0.84f), TileScale.ownAfter(1f, 0.84f, wraps = true))
        // It never goes up by itself and never below the floor.
        assertEquals(0.76f, TileScale.ownAfter(0.76f, 0.76f, wraps = false))
        assertEquals(TileScale.FLOOR, TileScale.ownAfter(TileScale.FLOOR, TileScale.FLOOR, wraps = true))
        // Gewicht stepped to 0.84; Eten fit, so its own is 1; the pair draws the smaller; Gewicht's value shortens and resets to 1: both 100 %.
        val gewicht = TileScale.ownAfter(1f, 1f, wraps = true)
        val eten = TileScale.ownAfter(1f, TileScale.displayed(1f, gewicht), wraps = false)
        assertEquals(gewicht, TileScale.displayed(eten, gewicht))
        assertEquals(1f, TileScale.displayed(eten, 1f))
    }

    @Test
    fun `the load chart puts the first and last bar inside the plot and every day at one x`() {
        val plot = 300f
        val days = 28
        val bw = LoadChartScale.barWidth(plot, days)
        assertEquals(5.357f, bw, 0.001f)
        assertEquals(bw / 2 + 4f, LoadChartScale.x(0, days, plot), 0.001f)
        assertEquals(plot - bw / 2 - 4f, LoadChartScale.x(days - 1, days, plot), 0.001f)
        assertTrue(LoadChartScale.x(0, days, plot) - bw / 2 >= 0f && LoadChartScale.x(days - 1, days, plot) + bw / 2 <= plot)
        // Equal steps, and a week gets the 8 pt bar cap.
        assertEquals(LoadChartScale.x(1, days, plot) - LoadChartScale.x(0, days, plot), LoadChartScale.x(20, days, plot) - LoadChartScale.x(19, days, plot), 0.001f)
        assertEquals(8f, LoadChartScale.barWidth(plot, 7), 0.001f)
    }

    @Test
    fun `the now cap sits on the last day even when its bar is still empty`() {
        assertEquals(6, LoadChartScale.nowCapDay(7))
        assertEquals(27, LoadChartScale.nowCapDay(28))
        assertEquals(0, LoadChartScale.nowCapDay(1))
        assertEquals(null, LoadChartScale.nowCapDay(0))
    }

    @Test
    fun `the Slaap page writes every duration as hours and minutes the way the headline does`() {
        val nb = Char(0xA0)
        assertEquals("6${nb}u${nb}21", SleepRows.duration(381, Lang.NL))
        assertEquals("6${nb}h${nb}21", SleepRows.duration(381, Lang.EN))
        assertEquals("—", SleepRows.duration(null, Lang.NL))
        assertFalse(SleepRows.duration(381, Lang.NL).contains(":"), "never 6:21")
    }

    @Test
    fun `a hugging control is as wide as its labels and never wider than its room`() {
        assertEquals(108f, SegmentLayout.hugWidth(listOf(40f, 60f), 4f, 500f), 0.001f)
        assertEquals(90f, SegmentLayout.hugWidth(listOf(40f, 60f), 4f, 90f), 0.001f)
    }

    @Test
    fun `a tile's shape follows its label and its sub-line never outgrows the value`() {
        assertEquals(10.5f, TileScale.markSize(15f), 0.001f)
        assertEquals(28f, TileScale.markSize(40f), 0.001f)
        // The footnote at 13 stays; at an accessibility size it is held to 0.7 of the value's size.
        assertEquals(13f, TileScale.lineSize(13f, 26f), 0.001f)
        assertEquals(0.7f * 34f, TileScale.lineSize(41f, 34f), 0.001f)
        assertTrue(TileScale.lineSize(60f, 34f) < 34f)
        // Stacked tiles (an accessibility size) draw the footnote itself: 44 stays 44 although the value is 34 (C18).
        assertEquals(44f, TileScale.lineSize(44f, 34f, stacked = true), 0.001f)
        assertEquals(0.7f * 34f, TileScale.lineSize(44f, 34f, stacked = false), 0.001f)
    }

    // ---- BL-210: large text moves the check-in card (v5 §13.1, §14); BL-265: Je lijf only with an open spot ----
    private val next = TodayBlock.NEXT

    @Test
    fun `at large text the check-in card stands right under the hero in goal order and the next-step card keeps its place after the plan`() {
        assertEquals(listOf(h, check, tiles, plan, next, note, why, body, doors), TodayLayout.column(goalOrder = true, checkinFirst = false, large = true))
    }

    @Test
    fun `at large text the check-in card stands right under the hero in day order and the next-step card keeps its place after the tiles`() {
        assertEquals(listOf(h, check, plan, tiles, next, note, why, body, doors), TodayLayout.column(goalOrder = false, checkinFirst = false, large = true))
    }

    @Test
    fun `without large text the orders are the ones of before and the next-step card stays inside the check-in slot`() {
        assertEquals(listOf(h, tiles, plan, check, note, why, body, doors), TodayLayout.column(goalOrder = true, checkinFirst = false, large = false))
        assertEquals(listOf(h, plan, tiles, check, note, why, body, doors), TodayLayout.column(goalOrder = false, checkinFirst = false, large = false))
        assertFalse(next in TodayLayout.column(goalOrder = true, checkinFirst = false, large = false))
        assertTrue(TodayLayout.nextInCheckin(TodayLayout.column(goalOrder = true, checkinFirst = false)))
        assertFalse(TodayLayout.nextInCheckin(TodayLayout.column(goalOrder = true, checkinFirst = false, large = true)))
    }

    @Test
    fun `without a Garmin large text changes nothing because the check-in is under the hero already and keeps the next-step card`() {
        for (goal in listOf(true, false)) {
            assertEquals(TodayLayout.column(goal, checkinFirst = true, large = false), TodayLayout.column(goal, checkinFirst = true, large = true))
            assertTrue(TodayLayout.nextInCheckin(TodayLayout.column(goal, checkinFirst = true, large = true)))
        }
        assertEquals(TodayLayout.wide(checkinFirst = true, large = false), TodayLayout.wide(checkinFirst = true, large = true))
    }

    @Test
    fun `wide at large text has hero Even checken why plan and the next-step card on the left and the right column does not change`() {
        assertEquals(listOf(h, check, why, plan, next) to listOf(note, tiles, body, doors), TodayLayout.wide(checkinFirst = false, large = true))
        assertEquals(TodayLayout.wide(checkinFirst = false).second, TodayLayout.wide(checkinFirst = false, large = true).second)
        assertEquals(listOf(h, why, plan, check) to listOf(note, tiles, body, doors), TodayLayout.wide(checkinFirst = false, large = false))
    }

    @Test
    fun `the spoken order follows the visual one at large text on the phone and on wide`() {
        assertEquals(TodayLayout.column(true, false, large = true), TodayLayout.spoken(TodayTier.PHONE, true, false, large = true))
        assertEquals(TodayLayout.column(false, false, large = true), TodayLayout.spoken(TodayTier.COLUMN, false, false, large = true))
        assertEquals(listOf(h, check, why, plan, next, note, tiles, body, doors), TodayLayout.spoken(TodayTier.WIDE, goalOrder = true, checkinFirst = false, large = true))
    }

    private val lines = listOf(
        HealLine("knee-left", Mark.MILD, "Linkerknie", "stijf", "dag 2", null, "", emptyList(), "Linkerknie"),
    )

    @Test
    fun `Je lijf exists only with an open spot`() {
        assertFalse(TodayLayout.bodyShown(HealingLineModel(emptyList(), null, null)))
        assertTrue(TodayLayout.bodyShown(HealingLineModel(lines, null, null)))
    }
}
