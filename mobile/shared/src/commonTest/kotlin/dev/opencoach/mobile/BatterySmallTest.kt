package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.BatteryExercise
import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.ExerciseState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.text.BatterySmall
import dev.opencoach.mobile.text.Small
import dev.opencoach.mobile.text.SmallAct
import dev.opencoach.mobile.text.SmallActState
import dev.opencoach.mobile.text.SmallFocusTarget
import dev.opencoach.mobile.text.SmallPlan
import dev.opencoach.mobile.text.SmallSeen
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0035 section 12.5 (what is served) and 12.12 (the table): the contract fixtures decode, an unknown part, state or number is no block, and the pure plan of the block. */
class BatterySmallTest {
    private fun day(json: String) = ApiJson.decodeFromString(EnergyDay.serializer(), json)
    private fun batteries(json: String): Batteries = checkNotNull(day(json).batteries)
    private fun withExercise(json: String, exercise: String): String {
        val obj = ApiJson.parseToJsonElement(json).jsonObject
        val b = obj.getValue("batteries").jsonObject
        return JsonObject(obj + ("batteries" to JsonObject(b + ("exercise" to ApiJson.parseToJsonElement(exercise))))).toString()
    }

    private val offered = batteries(Fixtures.adr35BatteryExerciseOffered)

    // ---- the contract ----

    @Test
    fun `the fixtures of the server decode to the exercise they say`() {
        assertEquals(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.OFFERED), offered.exercise)
        assertEquals(BatteryExercise(BatteryPart.BODY, 2, ExerciseState.OPENED), batteries(Fixtures.adr35BatteryExerciseOpened).exercise)
        assertEquals(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.NOT_NOW), batteries(Fixtures.adr35BatteryExerciseNotNow).exercise)
        assertEquals(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.NEVER), batteries(Fixtures.adr35BatteryExerciseNever).exercise)
        assertEquals(BatteryExercise(BatteryPart.FEELING, 1, ExerciseState.OFFERED), batteries(Fixtures.adr35BatteryExerciseTwo).exercise)
        val put = ApiJson.decodeFromString(Batteries.serializer(), Fixtures.adr35BatteryExercisePut200)
        assertEquals(BatteryExercise(BatteryPart.BODY, 2, ExerciseState.OPENED), put.exercise)
        assertTrue(put.valid)
    }

    @Test
    fun `a server without exercise has none and an exercise the app cannot draw is none and never a failed day`() {
        assertNull(batteries(Fixtures.adr35BatteryDayComplete).exercise, "an old server")
        val unknown = listOf(
            """{"part":"SOUL","number":1,"state":"OFFERED"}""",
            """{"part":"BODY","number":1,"state":"DONE"}""",
            """{"part":"BODY","number":0,"state":"OFFERED"}""",
            """{"part":"BODY","number":5,"state":"OFFERED"}""",
            """{"part":"BODY","state":"OFFERED"}""",
            """"BODY"""",
            "null",
        )
        for (raw in unknown) {
            val d = day(withExercise(Fixtures.adr35BatteryExerciseOffered, raw))
            assertNull(d.batteries?.exercise, raw)
            assertEquals(25, d.batteries?.scores?.body, "$raw: the day and its card stay")
        }
    }

    @Test
    fun `the exercise says nothing in its text form`() {
        val text = offered.exercise.toString()
        assertFalse(text.contains("BODY") || text.contains("OFFERED"), text)
        assertFalse(SmallSeen("2026-12-07", BatteryPart.BODY, ExerciseState.OFFERED).toString().contains("BODY"))
    }

    // ---- what the card may show ----

    @Test
    fun `nothing is served for Gisteren a partial card a card that is not editable or a server without it`() {
        assertEquals(offered.exercise, BatterySmall.served(offered, yesterday = false))
        assertNull(BatterySmall.served(offered, yesterday = true), "Gisteren")
        assertNull(BatterySmall.served(offered.copy(complete = false), yesterday = false), "a partial card")
        assertNull(BatterySmall.served(offered.copy(editable = false), yesterday = false), "a day that cannot be changed")
        assertNull(BatterySmall.served(batteries(Fixtures.adr35BatteryDayComplete), yesterday = false), "an old server")
        assertNull(BatterySmall.served(null, yesterday = false), "consent gone: no batteries")
        assertNull(BatterySmall.plan(offered.exercise, Small(), dateError = true), "a date error shows the rows and no verb")
    }

    @Test
    fun `the plan of an offer draws the row and Niet nu until it is opened in this visit`() {
        val closed = BatterySmall.plan(offered.exercise, Small(), false)
        assertEquals(SmallPlan.Offer(BatteryPart.BODY, 1, open = false, showNotNow = true, busy = false, failed = null), closed)
        val open = BatterySmall.plan(offered.exercise, Small(open = true, opened = true), false)
        assertEquals(SmallPlan.Offer(BatteryPart.BODY, 1, open = true, showNotNow = false, busy = false, failed = null), open)
        val reclosed = BatterySmall.plan(offered.exercise, Small(open = false, opened = true), false)
        assertEquals(false, (reclosed as SmallPlan.Offer).showNotNow, "closed after opening: only lead and row")
        val state = batteries(Fixtures.adr35BatteryExerciseOpened).exercise
        assertEquals(false, (BatterySmall.plan(state, Small(), false) as SmallPlan.Offer).showNotNow, "the state OPENED: only lead and row")
        assertEquals(2, (BatterySmall.plan(state, Small(), false) as SmallPlan.Offer).number)
        assertEquals(3, (BatterySmall.plan(state, Small(number = 3), false) as SmallPlan.Offer).number, "the person's own number wins over the served one")
    }

    @Test
    fun `the plan of the lines and of busy and failed`() {
        val notNow = batteries(Fixtures.adr35BatteryExerciseNotNow).exercise
        val never = batteries(Fixtures.adr35BatteryExerciseNever).exercise
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), BatterySmall.plan(notNow, Small(), false))
        assertEquals(SmallPlan.Line(ExerciseState.NEVER, busy = false, failed = null), BatterySmall.plan(never, Small(), false))
        assertTrue(BatterySmall.plan(notNow, Small(act = SmallActState.Busy(SmallAct.NEVER, 1)), false)!!.busy)
        assertEquals(SmallAct.UNDO, BatterySmall.plan(never, Small(act = SmallActState.Failed(SmallAct.UNDO, 1)), false)!!.failed)
        assertNull(BatterySmall.plan(never, Small(act = SmallActState.Failed(SmallAct.NOT_NOW, 1)), false)!!.failed, "a failure stays only while the verb of its act is drawn")
        assertNull(BatterySmall.plan(offered.exercise, Small(open = true, opened = true, act = SmallActState.Failed(SmallAct.NOT_NOW, 1)), false)!!.failed)
    }

    @Test
    fun `which verb is drawn in which state`() {
        val closed = Small()
        assertTrue(BatterySmall.actDrawn(SmallAct.NOT_NOW, ExerciseState.OFFERED, closed))
        assertFalse(BatterySmall.actDrawn(SmallAct.NOT_NOW, ExerciseState.OPENED, closed))
        assertFalse(BatterySmall.actDrawn(SmallAct.NOT_NOW, ExerciseState.OFFERED, Small(open = true, opened = true)))
        assertFalse(BatterySmall.actDrawn(SmallAct.NOT_NOW, ExerciseState.NOT_NOW, closed))
        assertTrue(BatterySmall.actDrawn(SmallAct.NEVER, ExerciseState.NOT_NOW, closed))
        assertFalse(BatterySmall.actDrawn(SmallAct.NEVER, ExerciseState.NEVER, closed))
        assertTrue(BatterySmall.actDrawn(SmallAct.UNDO, ExerciseState.NOT_NOW, closed))
        assertTrue(BatterySmall.actDrawn(SmallAct.UNDO, ExerciseState.NEVER, closed))
        assertFalse(BatterySmall.actDrawn(SmallAct.UNDO, ExerciseState.OFFERED, closed))
    }

    @Test
    fun `the explanation has its last sentence only with the block and not beside the NEVER line`() {
        val offer = BatterySmall.plan(offered.exercise, Small(), false)
        val notNow = BatterySmall.plan(batteries(Fixtures.adr35BatteryExerciseNotNow).exercise, Small(), false)
        val never = BatterySmall.plan(batteries(Fixtures.adr35BatteryExerciseNever).exercise, Small(), false)
        assertTrue(BatterySmall.explains(offer))
        assertTrue(BatterySmall.explains(notNow))
        assertFalse(BatterySmall.explains(never))
        assertFalse(BatterySmall.explains(null))
        assertTrue(BatterySmall.remindWaits(never), "the question waits beside every state of the block")
        assertFalse(BatterySmall.remindWaits(null))
    }

    @Test
    fun `what a new day does to what is held`() {
        val body = SmallSeen("2026-12-07", BatteryPart.BODY, ExerciseState.OFFERED)
        val open = Small(open = true, number = 3, opened = true)
        assertEquals(open, BatterySmall.reconcile(open, body, body.copy(state = ExerciseState.OPENED)), "the same part, another state, OPENED: stays open")
        assertEquals(Small(), BatterySmall.reconcile(open, body, body.copy(state = ExerciseState.NOT_NOW)))
        assertEquals(Small(), BatterySmall.reconcile(open, body, body.copy(state = ExerciseState.NEVER)))
        assertEquals(Small(), BatterySmall.reconcile(open, body, body.copy(part = BatteryPart.FEELING)), "another part")
        assertEquals(Small(), BatterySmall.reconcile(open, body, body.copy(date = "2026-12-08")), "another date")
        assertEquals(Small(), BatterySmall.reconcile(open, body, null), "left out")
        assertEquals(Small(), BatterySmall.reconcile(open, null, body), "it appears")
        val failed = Small(act = SmallActState.Failed(SmallAct.NOT_NOW, 4))
        assertEquals(Small(), BatterySmall.reconcile(failed, body, body.copy(state = ExerciseState.OPENED)), "Niet nu is not drawn in OPENED: its failure goes")
    }

    @Test
    fun `the next number goes round after 4 and every title time and text of the twelve has words`() {
        assertEquals(listOf(2, 3, 4, 1), (1..4).map { BatterySmall.next(it) })
        for (lang in Lang.entries) {
            val w = lang.batteries
            for (part in listOf(BatteryPart.BODY, BatteryPart.FEELING, BatteryPart.MIND)) for (n in 1..4) for (piece in listOf("title", "time", "text")) {
                assertTrue(w.has(BatterySmall.key(part, n, piece)), "$lang $part $n $piece")
            }
        }
    }

    @Test
    fun `focus after a said answer goes to the line of the state served and else to the row`() {
        assertEquals(SmallFocusTarget.Line, BatterySmall.focusAfter(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.NOT_NOW)))
        assertEquals(SmallFocusTarget.Line, BatterySmall.focusAfter(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.NEVER)))
        assertEquals(SmallFocusTarget.Row, BatterySmall.focusAfter(BatteryExercise(BatteryPart.BODY, 1, ExerciseState.OFFERED)))
        assertEquals(SmallFocusTarget.Row, BatterySmall.focusAfter(BatteryExercise(BatteryPart.BODY, 2, ExerciseState.OPENED)))
        assertEquals(ExerciseState.NOT_NOW, BatterySmall.stateOf(SmallAct.NOT_NOW))
        assertEquals(ExerciseState.NEVER, BatterySmall.stateOf(SmallAct.NEVER))
        assertEquals(ExerciseState.OFFERED, BatterySmall.stateOf(SmallAct.UNDO))
    }
}
