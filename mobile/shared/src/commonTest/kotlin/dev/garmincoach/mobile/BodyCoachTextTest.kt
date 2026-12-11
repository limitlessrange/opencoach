package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.AdviceKind
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.BodySuggestions
import dev.garmincoach.mobile.api.ExerciseDetail
import dev.garmincoach.mobile.api.StrengthOverview
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.BodyCoachText
import dev.garmincoach.mobile.text.StrengthText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BodyCoachTextTest {
    private val s = ApiJson.decodeFromString<BodySuggestions>(Fixtures.adrBodySuggestions)
    private val hold = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrBodyStrengthHold)

    private fun spot(part: String, lang: Lang = Lang.NL) = BodyCoachText.spot(s.spots.first { it.part == part }, s.held, lang)

    @Test
    fun `a stretch spot reads mode line then rows`() {
        val m = spot("lower-back") ?: error("no model")
        assertEquals("Wat helpt", m.heading)
        assertEquals("Rek en beweeg dit gebied", m.modeLine)
        assertNull(m.physioLine)
        assertEquals(listOf("Hug Knees To Chest", "Pyramid", "Standing Pelvic Tilt"), m.rows.map { it.name })
        assertEquals(listOf("Rekken", "Rekken", "Losmaken"), m.rows.map { it.roleWord })
        assertEquals(listOf(true, false, false), m.rows.map { it.doneToday })
        assertNull(m.strongerHeading)
        // The held weight belongs to the knee spot (P9), not to the lower back.
        assertNull(m.held)
    }

    @Test
    fun `the knee spot carries the held weights as one row that opens Kracht`() {
        val m = spot("knee-left") ?: error("no model")
        assertEquals("Kracht: voor nu niet zwaarder", m.held?.head)
        assertEquals("Romanian deadlift 30\u00A0kg", m.held?.items)
        assertEquals("Strength: no heavier for now", (spot("knee-left", Lang.EN) ?: error("no model")).held?.head)
        val two = s.held + s.held.single().copy(adviceId = "HOLD:SQUAT.GOBLET_SQUAT:1", exerciseKey = "SQUAT.GOBLET_SQUAT", stayKg = 16.0)
        val both = BodyCoachText.spot(s.spots.first { it.part == "knee-left" }, two, Lang.NL) ?: error("no model")
        assertEquals("Romanian deadlift 30\u00A0kg · Goblet squat 16\u00A0kg", both.held?.items)
        assertEquals("Linkerknie", BodyCoachText.bodyRows(s, Lang.NL).first { it.part == "knee-left" }.label)
    }

    @Test
    fun `a recurring spot adds the Sterker maken list with the strength rows only`() {
        val m = spot("middle-trapezius-left") ?: error("no model")
        assertEquals(listOf("Upper Back Stretch", "Spinal Stretch", "Middle Back Stretch"), m.rows.map { it.name })
        assertEquals("Sterker maken", m.strongerHeading)
        assertEquals(listOf("Dumbbell Incline Row", "Seated Cable Rows"), m.strengthRows.map { it.name })
        assertEquals(listOf("Kracht", "Kracht"), m.strengthRows.map { it.roleWord })
        assertNull(m.held)
    }

    @Test
    fun `a gentle spot with physio shows both lines and its rows`() {
        val m = spot("knee-left") ?: error("no model")
        assertEquals("Rustig bewegen, niets forceren", m.modeLine)
        assertEquals("Laat het nakijken als het blijft", m.physioLine)
        assertEquals(2, m.rows.size)
    }

    @Test
    fun `a resting spot is only the two lines`() {
        val m = spot("gastrocnemius-right") ?: error("no model")
        assertEquals("Laat dit rusten", m.modeLine)
        assertEquals("Laat het nakijken als het blijft", m.physioLine)
        assertTrue(m.rows.isEmpty() && m.strengthRows.isEmpty() && m.held == null)
        assertNull(m.strongerHeading)
    }

    @Test
    fun `a resting spot still shows its held weight line`() {
        val rest = s.spots.first { it.part == "gastrocnemius-right" }
        val held = s.held.single().copy(part = "gastrocnemius-right")
        val m = BodyCoachText.spot(rest, listOf(held), Lang.NL) ?: error("no model")
        assertEquals("Romanian deadlift 30\u00A0kg", m.held?.items)
        assertTrue(m.rows.isEmpty())
    }

    @Test
    fun `the English spot uses the English words`() {
        val m = spot("knee-left", Lang.EN) ?: error("no model")
        assertEquals("Move gently, don't force it", m.modeLine)
        assertEquals("What helps", m.heading)
        assertEquals(listOf("Stretch", "Stretch"), m.rows.map { it.roleWord })
    }

    @Test
    fun `Voor je lichaam has one row per spot with the body part label and mode plus count on line 2`() {
        val rows = BodyCoachText.bodyRows(s, Lang.NL)
        assertEquals(5, rows.size)
        assertEquals("lower-back", rows.first().part)
        assertEquals("Onderrug", rows.first().label)
        assertEquals(listOf("Rek en beweeg", "Rek en beweeg", "Rek en beweeg", "Rustig bewegen", "Laat rusten"), rows.map { it.modeWord })
        assertEquals("Rek en beweeg · 3 oefeningen", rows.first().detail)
        assertEquals("Laat rusten", rows.last().detail) // REST: nothing to count
        assertEquals("Onderrug, Rek en beweeg · 3 oefeningen", rows.first().spoken)
    }

    @Test
    fun `a HOLD advice reads as stay at the weight and the part is sensitive`() {
        val m = StrengthText.advice(hold.advice[1], Lang.NL)
        assertEquals("Romanian deadlift", m.head)
        assertEquals("Blijf op 30 kg: onderrug is gevoelig", m.change)
        assertEquals("Laatst 3 × 12 met 30 kg · 21 nov", m.why)
        assertEquals("Stay at 30 kg: lower back is sensitive", StrengthText.advice(hold.advice[1], Lang.EN).change)
        assertEquals("Blijf op 16 kg: onderrug is gevoelig", StrengthText.advice(hold.advice[2], Lang.NL).change)
    }

    @Test
    fun `a held weight is not counted as can go heavier`() {
        assertEquals("1 oefening kan zwaarder." to " Pas 1 workout aan in Garmin Connect.", StrengthText.lede(hold, Lang.NL))
        val onlyHold = hold.copy(advice = hold.advice.filter { it.kind == AdviceKind.HOLD }.take(1))
        assertEquals("Voor nu geen zwaarder gewicht." to "", StrengthText.lede(onlyHold, Lang.NL))
        assertEquals("Dumbbell bench press 18 → 20 kg en 2 andere voorstellen", StrengthText.todayPreview(hold, Lang.NL))
        assertEquals("Romanian deadlift: blijf op 30 kg", StrengthText.todayPreview(onlyHold, Lang.NL))
    }

    @Test
    fun `the exercise page uses the steps of the UI language plain muscles and the humanised Garmin name`() {
        val d = ApiJson.decodeFromString<ExerciseDetail>(Fixtures.adrBodyExercise)
        val nl = BodyCoachText.exercise(d, Lang.NL)
        assertEquals("Seated Floor Hamstring Stretch", nl.title)
        assertEquals("Rekken", nl.roleWord)
        assertTrue(nl.steps.first().startsWith("Ga op een mat zitten"))
        assertEquals("Hamstrings · ook kuiten", nl.muscles)
        // null = "not stated" upstream (Hamstring Stretch needs a strap): no line, never "Zonder materiaal".
        assertNull(nl.equipment)
        assertNull(BodyCoachText.exercise(d, Lang.EN).equipment)
        assertNull(nl.garmin)
        val en = BodyCoachText.exercise(d, Lang.EN)
        assertTrue(en.steps.first().startsWith("Sit on a mat"))
        assertEquals("Hamstrings · also calves", en.muscles)

        val withGarmin = d.copy(garmin = "WARM_UP.STANDING_HAMSTRING_STRETCH", equipment = "body only")
        val m = BodyCoachText.exercise(withGarmin, Lang.NL)
        assertEquals("In Garmin", m.garminHeading)
        assertEquals("Standing hamstring stretch", m.garmin)
        assertEquals("Eigen gewicht", m.equipment)
        assertEquals("Zie de stappen", BodyCoachText.exercise(d.copy(equipment = "other"), Lang.NL).equipment)
        // An unknown muscle or equipment value never shows as a raw code.
        val odd = BodyCoachText.exercise(d.copy(primaryMuscles = listOf("rotator cuff"), equipment = "TRX_BAND"), Lang.NL)
        assertEquals("Rotator cuff · ook kuiten", odd.muscles)
        assertEquals("Trx band", odd.equipment)
    }
}
