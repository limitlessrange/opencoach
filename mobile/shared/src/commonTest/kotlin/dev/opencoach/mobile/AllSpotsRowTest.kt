package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.AllSpotsRow
import dev.opencoach.mobile.text.CheckinLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 "All sore spots in one tap" (BL-264): when the row stands, who is one of "all", and one test per row of the state
 * table (what is selected in the row, which line it says). The screen has its own tests (`AllSpotsRowUiTest`).
 */
class AllSpotsRowTest {
    private val a = "knee-left"
    private val b = "calf-right"
    private val c = "hip-left"
    private val members = listOf(a, b, c)

    private fun w(x: BodyAnswer): CheckinAnswer = CheckinAnswer.Spot(x)
    private fun view(picked: Map<String, CheckinAnswer> = emptyMap(), tracks: Map<String, TrackState> = emptyMap()) = SaverView(picked, tracks, complete = false)
    private fun all(x: BodyAnswer, t: TrackState? = null) = members.associateWith { w(x) } to (if (t == null) emptyMap() else members.associateWith { t })

    // ---- when the row stands ----

    private fun stands(due: Int, shown: Int = due, held: Set<String> = emptySet(), done: Boolean = false, collapsed: Boolean = false) =
        AllSpotsRow.stands(due, shown, held, done, collapsed)

    @Test
    fun `the row stands for three due spots and not for two`() {
        assertTrue(stands(3))
        assertTrue(stands(5))
        assertFalse(stands(2))
        assertFalse(stands(1))
        assertFalse(stands(0))
    }

    @Test
    fun `the row is not there under Wijzig on an answered day`() {
        assertFalse(stands(due = 0, shown = 3, done = true))
        assertFalse(stands(due = 4, done = true))
    }

    @Test
    fun `a spot save held at the start counts every spot shown also one stored meanwhile`() {
        // Three spots tapped through the row, one stored and the re-read dropped it: nothing is due, two are held, the card shows three.
        assertTrue(stands(due = 0, shown = 3, held = setOf(a, b)))
        assertTrue(stands(due = 0, shown = 3, held = setOf(a, b, c)))
        assertFalse(stands(due = 0, shown = 2, held = setOf(a, b)))
    }

    @Test
    fun `a held spot save keeps the row under an opened answered card too`() {
        assertTrue(stands(due = 0, shown = 3, held = setOf(a), done = true))
    }

    @Test
    fun `a held energy save alone counts for nothing`() {
        assertFalse(stands(due = 2, shown = 4, held = setOf("energy")))
        assertTrue(stands(due = 3, shown = 3, held = setOf("energy")))
    }

    // ---- who is one of all ----

    @Test
    fun `all is every spot with its mark and day and no name-only row`() {
        assertEquals(listOf(a, c), AllSpotsRow.members(listOf(a to true, b to false, c to true), leftAll = emptySet()))
    }

    @Test
    fun `a spot refused before the last tap in the row is no longer one of all`() {
        assertEquals(listOf(a, c), AllSpotsRow.members(listOf(a to true, b to true, c to true), leftAll = setOf(b)))
    }

    @Test
    fun `the row leaves a refused spot only from its next tap`() {
        // Refused now, row not tapped since: still one of all (the line says "Bij 1 plek niet opgeslagen"); the next tap fixes who has left.
        val refusedNow = view(tracks = mapOf(b to TrackState.Refused(w(BodyAnswer.SAME))))
        assertEquals(setOf(b), AllSpotsRow.leavingAt(refusedNow))
        assertEquals(emptySet(), AllSpotsRow.leavingAt(view()))
    }

    // ---- the state table: one test per row ----

    @Test
    fun `table just opened nothing selected and one tap for all 3`() {
        val s = AllSpotsRow.state(members, view())
        assertNull(s.selected)
        assertEquals(CheckinLine.AllOnce(3), s.line)
    }

    @Test
    fun `table tap on Zelfde selects it at once and the line stays one tap for all 3 until every answer is in`() {
        val s = AllSpotsRow.state(members, view(picked = members.associateWith { w(BodyAnswer.SAME) }, tracks = members.associateWith { TrackState.Pending }))
        assertEquals(BodyAnswer.SAME, s.selected)
        assertEquals(CheckinLine.AllOnce(3), s.line)
        // Two are in, one still under way.
        val two = AllSpotsRow.state(members, view(picked = members.associateWith { w(BodyAnswer.SAME) }, tracks = mapOf(a to TrackState.Saved, b to TrackState.Saved, c to TrackState.Pending)))
        assertEquals(CheckinLine.AllOnce(3), two.line)
    }

    @Test
    fun `table all are stored says Alle 3 opgeslagen with Zelfde selected`() {
        val (picked, tracks) = all(BodyAnswer.SAME, TrackState.Saved)
        val s = AllSpotsRow.state(members, view(picked, tracks))
        assertEquals(BodyAnswer.SAME, s.selected)
        assertEquals(CheckinLine.AllSaved(3), s.line)
    }

    @Test
    fun `table one is not stored selects nothing and says Bij 1 plek niet opgeslagen`() {
        val picked = mapOf(a to w(BodyAnswer.SAME), b to w(BodyAnswer.SAME))
        val tracks = mapOf(a to TrackState.Saved, b to TrackState.Saved, c to TrackState.Failed(w(BodyAnswer.SAME), retrying = false))
        val s = AllSpotsRow.state(members, view(picked, tracks))
        assertNull(s.selected)
        assertEquals(CheckinLine.AllFailed(1), s.line)
    }

    @Test
    fun `the line waits for every save and says not stored only when none is under way`() {
        val word = w(BodyAnswer.SAME)
        val picked = members.associateWith { word }
        // a failed, b and c still under way: nothing is said yet.
        val waiting = AllSpotsRow.state(members, view(picked, mapOf(a to TrackState.Failed(word, retrying = false), b to TrackState.Pending, c to TrackState.Pending)))
        assertEquals(CheckinLine.AllOnce(3), waiting.line)
        // b lands, c still under way.
        val oneLeft = AllSpotsRow.state(members, view(picked, mapOf(a to TrackState.Failed(word, retrying = false), b to TrackState.Saved, c to TrackState.Pending)))
        assertEquals(CheckinLine.AllOnce(3), oneLeft.line)
        // b and c have landed: now it says how it went.
        val landed = AllSpotsRow.state(members, view(picked, mapOf(a to TrackState.Failed(word, retrying = false), b to TrackState.Saved, c to TrackState.Saved)))
        assertEquals(CheckinLine.AllFailed(1), landed.line)
    }

    @Test
    fun `a spot held in the visit joins all and the next tap in the row answers it`() {
        val d = "shin-left"
        // The held spot has its mark and day (the status lists it): four are one of all and the number goes up.
        val four = AllSpotsRow.members(listOf(a to true, b to true, c to true, d to true), leftAll = emptySet())
        assertEquals(listOf(a, b, c, d), four)
        assertEquals(CheckinLine.AllOnce(4), AllSpotsRow.state(four, view()).line)
        // d was answered Beter on its own page (still under way): a tap on Zelfde in the row answers it too.
        val own = view(picked = mapOf(d to w(BodyAnswer.BETTER)), tracks = mapOf(d to TrackState.Pending))
        assertEquals(four, AllSpotsRow.targets(four, own, BodyAnswer.SAME))
    }

    @Test
    fun `a failed save sounds one error vibration per tap in the row and one per save otherwise`() {
        val fromRow = setOf(a, b, c)
        // The three saves of one row tap fail one after the other: the first sounds, the others do not.
        assertTrue(AllSpotsRow.errorBuzz(emptySet(), setOf(a), fromRow, rowBuzzed = false))
        assertFalse(AllSpotsRow.errorBuzz(setOf(a), setOf(a, b), fromRow, rowBuzzed = true))
        assertFalse(AllSpotsRow.errorBuzz(setOf(a, b), setOf(a, b, c), fromRow, rowBuzzed = true))
        // A spot tapped by itself (not from the row) fails: its own vibration, also after the row's.
        assertTrue(AllSpotsRow.errorBuzz(setOf(a), setOf(a, "other"), fromRow, rowBuzzed = true))
        // Nothing new: nothing sounds.
        assertFalse(AllSpotsRow.errorBuzz(setOf(a), setOf(a), fromRow, rowBuzzed = false))
        // The next tap in the row (rowBuzzed reset) sounds once more.
        assertTrue(AllSpotsRow.errorBuzz(emptySet(), setOf(b), fromRow, rowBuzzed = false))
    }

    @Test
    fun `table none is stored says Bij 3 plekken niet opgeslagen`() {
        val tracks = members.associateWith { TrackState.Failed(w(BodyAnswer.SAME), retrying = false) }
        val s = AllSpotsRow.state(members, view(tracks = tracks))
        assertNull(s.selected)
        assertEquals(CheckinLine.AllFailed(3), s.line)
    }

    @Test
    fun `table then a word in the row again selects it and goes back to one tap for all 3`() {
        val picked = members.associateWith { w(BodyAnswer.BETTER) }
        val s = AllSpotsRow.state(members, view(picked, members.associateWith { TrackState.Pending }))
        assertEquals(BodyAnswer.BETTER, s.selected)
        assertEquals(CheckinLine.AllOnce(3), s.line)
    }

    @Test
    fun `table a spot that already had this word stored is not sent again`() {
        val v = view(
            picked = mapOf(a to w(BodyAnswer.SAME), b to w(BodyAnswer.WORSE), c to w(BodyAnswer.SAME)),
            tracks = mapOf(a to TrackState.Saved, b to TrackState.Saved, c to TrackState.Failed(w(BodyAnswer.SAME), retrying = false)),
        )
        // a already shows Zelfde stored: untouched; b has another answer: answered too; c failed: sent again (its failed line goes with the tap).
        assertEquals(listOf(b, c), AllSpotsRow.targets(members, v, BodyAnswer.SAME))
        // Under way with the same word: not sent twice.
        assertEquals(listOf(a, b, c), AllSpotsRow.targets(members, view(), BodyAnswer.SAME))
        assertEquals(listOf(b, c), AllSpotsRow.targets(members, view(picked = mapOf(a to w(BodyAnswer.SAME)), tracks = mapOf(a to TrackState.Pending)), BodyAnswer.SAME))
    }

    @Test
    fun `table Opnieuw under one spot selects the word as soon as that spot shows it and the line stays Bij 1 plek until it is in`() {
        // c failed, then Opnieuw: back to Pending with the word picked: the row shows the word, the line says one tap for all.
        val retrying = AllSpotsRow.state(
            members,
            view(
                members.associateWith { w(BodyAnswer.SAME) },
                mapOf(a to TrackState.Saved, b to TrackState.Saved, c to TrackState.Failed(w(BodyAnswer.SAME), retrying = true)),
            ),
        )
        assertEquals(BodyAnswer.SAME, retrying.selected)
        assertEquals(CheckinLine.AllFailed(1), retrying.line)
        val landed = AllSpotsRow.state(members, view(members.associateWith { w(BodyAnswer.SAME) }, members.associateWith { TrackState.Saved }))
        assertEquals(CheckinLine.AllSaved(3), landed.line)
    }

    @Test
    fun `table one spot changed by itself selects nothing and goes back to one tap for all 3`() {
        val picked = mapOf(a to w(BodyAnswer.SAME), b to w(BodyAnswer.WORSE), c to w(BodyAnswer.SAME))
        val s = AllSpotsRow.state(members, view(picked, members.associateWith { TrackState.Saved }))
        assertNull(s.selected)
        assertEquals(CheckinLine.AllOnce(3), s.line)
    }

    @Test
    fun `table three spots answered one by one with the same word select it and say Alle 3 opgeslagen`() {
        val (picked, tracks) = all(BodyAnswer.GONE, TrackState.Saved)
        val s = AllSpotsRow.state(members, view(picked, tracks))
        assertEquals(BodyAnswer.GONE, s.selected)
        assertEquals(CheckinLine.AllSaved(3), s.line)
    }

    @Test
    fun `table one is refused for good selects nothing and says Bij 1 plek niet opgeslagen`() {
        val picked = mapOf(a to w(BodyAnswer.SAME), c to w(BodyAnswer.SAME))
        val tracks = mapOf(a to TrackState.Saved, b to TrackState.Refused(w(BodyAnswer.SAME)), c to TrackState.Saved)
        val s = AllSpotsRow.state(members, view(picked, tracks))
        assertNull(s.selected)
        assertEquals(CheckinLine.AllFailed(1), s.line)
    }

    @Test
    fun `table from the next tap a refused spot is not one of all and the number goes down`() {
        val refused = view(
            picked = mapOf(a to w(BodyAnswer.SAME), c to w(BodyAnswer.SAME)),
            tracks = mapOf(a to TrackState.Saved, b to TrackState.Refused(w(BodyAnswer.SAME)), c to TrackState.Saved),
        )
        val left = AllSpotsRow.members(members.map { it to true }, leftAll = AllSpotsRow.leavingAt(refused))
        assertEquals(listOf(a, c), left)
        assertEquals(CheckinLine.AllOnce(2), AllSpotsRow.state(left, view(picked = mapOf(a to w(BodyAnswer.SAME)), tracks = mapOf(a to TrackState.Saved, b to TrackState.Refused(w(BodyAnswer.SAME))))).line)
        val done = AllSpotsRow.state(left, view(picked = mapOf(a to w(BodyAnswer.BETTER), c to w(BodyAnswer.BETTER)), tracks = mapOf(a to TrackState.Saved, c to TrackState.Saved, b to TrackState.Refused(w(BodyAnswer.SAME)))))
        assertEquals(CheckinLine.AllSaved(2), done.line)
        assertEquals(BodyAnswer.BETTER, done.selected)
    }

    @Test
    fun `table to a spot page and back keeps the row as the spots say`() {
        // The row holds no state of its own: the same view gives the same row.
        val (picked, tracks) = all(BodyAnswer.SAME, TrackState.Saved)
        val v = view(picked, tracks)
        assertEquals(AllSpotsRow.state(members, v), AllSpotsRow.state(members, v))
        assertEquals(CheckinLine.AllSaved(3), AllSpotsRow.state(members, v).line)
    }

    @Test
    fun `an answer stored in an earlier visit and not by the queue still counts as the word the spots show`() {
        // Selected is what the spots show; the line says Saved only when every spot's own line says it (Saved track).
        val s = AllSpotsRow.state(members, view(members.associateWith { w(BodyAnswer.SAME) }))
        assertEquals(BodyAnswer.SAME, s.selected)
        assertEquals(CheckinLine.AllOnce(3), s.line)
    }

    @Test
    fun `an empty row has no selection`() {
        assertNull(AllSpotsRow.state(emptyList(), view()).selected)
    }

    // ---- who stays silent ----

    @Test
    fun `a spot tapped from the row keeps its own line silent and a spot tapped by itself speaks`() {
        assertTrue(AllSpotsRow.silent(a, quiet = setOf(a, b)))
        assertFalse(AllSpotsRow.silent(c, quiet = setOf(a, b)))
    }

    @Test
    fun `the room of the line is that of the tallest of its four lines`() {
        assertEquals(listOf(CheckinLine.AllOnce(4), CheckinLine.AllSaved(4), CheckinLine.AllFailed(4), CheckinLine.AllFailed(1)), AllSpotsRow.reserve(4))
    }

    // ---- when it opens ----

    @Test
    fun `a row too low moves up to stand 8 above the tab bar`() {
        // viewport 800, tab bar 88: the row ends at 900 -> bottom limit 800 - 88 - 8 = 704, so 196 up.
        assertEquals(196f, AllSpotsRow.scrollDelta(rowTop = 700f, rowBottom = 900f, viewport = 800f, bottomClear = 88f, margin = 8f, titleToTop = false))
    }

    @Test
    fun `a row that already stands clear of the tab bar does not move`() {
        assertEquals(0f, AllSpotsRow.scrollDelta(rowTop = 300f, rowBottom = 500f, viewport = 800f, bottomClear = 88f, margin = 8f, titleToTop = false))
    }

    @Test
    fun `a row taller than the room never pushes its top out of the page`() {
        assertEquals(292f, AllSpotsRow.scrollDelta(rowTop = 300f, rowBottom = 1500f, viewport = 800f, bottomClear = 88f, margin = 8f, titleToTop = false))
    }

    @Test
    fun `at large text the title comes to the top`() {
        assertEquals(592f, AllSpotsRow.scrollDelta(rowTop = 600f, rowBottom = 2600f, viewport = 800f, bottomClear = 88f, margin = 8f, titleToTop = true))
    }
}
