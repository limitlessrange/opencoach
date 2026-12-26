package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.StrengthSettingsDraft
import dev.opencoach.mobile.text.StrengthText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StrengthTextTest {
    private val overview = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)
    private val detail = ApiJson.decodeFromString<StrengthExerciseDetail>(Fixtures.adrStrengthExercise)

    @Test
    fun `the advice reads as the workout to update and the weights and the evidence`() {
        val m = StrengthText.advice(overview.advice.first(), Lang.NL)
        assertEquals("Werk ‘Kracht Blok 1 - Dag B’ bij", m.head)
        assertEquals("Dumbbell bench press 18 → 20 kg", m.change)
        assertEquals("3 × 12 gehaald · 21 nov", m.why)
        assertEquals("Volgende keer zwaarder", StrengthText.advice(overview.advice.last(), Lang.NL).head)
    }

    @Test
    fun `the Vandaag line names the first advice and counts the others`() {
        assertEquals("Dumbbell bench press 18 → 20 kg en 1 ander voorstel", StrengthText.todayPreview(overview, Lang.NL))
        assertNull(StrengthText.todayPreview(overview.copy(advice = emptyList()), Lang.NL))
    }

    /** ADR 0048 R24 (#56): the Kracht door on Trainingen counts the advice that is not a HOLD, as the page's lede does. */
    @Test
    fun `the Trainingen door counts the advice that is not a hold`() {
        assertEquals("2 voorstellen open", StrengthText.doorPreview(overview, Lang.NL))
        assertEquals("2 suggestions open", StrengthText.doorPreview(overview, Lang.EN))
        val hold = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold).advice.first()
        assertEquals("2 voorstellen open", StrengthText.doorPreview(overview.copy(advice = overview.advice + hold), Lang.NL), "a hold beside two others is not counted")
        assertEquals("1 voorstel open", StrengthText.doorPreview(overview.copy(advice = overview.advice.take(1) + hold), Lang.NL))
    }

    @Test
    fun `the Trainingen door with only holds says no suggestion open`() {
        val holds = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold)
        assertEquals(true, holds.advice.isNotEmpty() && holds.advice.all { it.kind == dev.opencoach.mobile.api.AdviceKind.HOLD })
        assertEquals("Geen voorstel open", StrengthText.doorPreview(holds, Lang.NL))
        assertEquals("No suggestion open", StrengthText.doorPreview(holds, Lang.EN))
        assertEquals("Geen voorstel open", StrengthText.doorPreview(overview.copy(advice = emptyList()), Lang.NL))
        assertNull(StrengthText.doorPreview(overview.copy(advice = emptyList(), exercises = emptyList()), Lang.NL))
        assertNull(StrengthText.doorPreview(null, Lang.NL))
    }

    @Test
    fun `the Trainingen door and the Kracht lede show the same number`() {
        val hold = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold).advice.first()
        val mixed = overview.copy(advice = overview.advice + hold)
        assertEquals("2 voorstellen open", StrengthText.doorPreview(mixed, Lang.NL))
        assertEquals("2 oefeningen kunnen zwaarder.", StrengthText.lede(mixed, Lang.NL)?.first)
    }

    @Test
    fun `the page leads with the answer in the same words as the web`() {
        assertEquals("2 oefeningen kunnen zwaarder." to " Pas 1 workout aan in Garmin Connect.", StrengthText.lede(overview, Lang.NL))
        assertEquals("Je gewichten kloppen met je laatste trainingen." to "", StrengthText.lede(overview.copy(advice = emptyList()), Lang.NL))
        assertNull(StrengthText.lede(overview.copy(advice = emptyList(), exercises = emptyList()), Lang.NL))
        assertEquals(true, StrengthText.plannedSame(detail))
    }

    @Test
    fun `no chart below three sessions`() {
        assertNotNull(StrengthText.topChart(detail))
        assertNull(StrengthText.topChart(detail.copy(sessions = detail.sessions.take(2))))
        assertNull(StrengthText.volumeChart(detail.copy(sessions = detail.sessions.take(2))))
    }

    @Test
    fun `weights show without trailing zeros`() {
        assertEquals("18", StrengthText.kg(18.0, Lang.NL))
        assertEquals("17,5", StrengthText.kg(17.5, Lang.NL))
        assertEquals("17.25", StrengthText.kg(17.25, Lang.EN))
    }

    @Test
    fun `the settings draft never leaves the ADR bounds`() {
        var d = StrengthSettingsDraft(8, 12, 3, 2.0)
        repeat(60) { d = d.repHighUp() }
        assertEquals(50, d.repHigh)
        repeat(60) { d = d.repLowUp() }
        assertEquals(50, d.repLow)
        repeat(60) { d = d.repHighDown() }
        assertEquals(50, d.repHigh)
        repeat(60) { d = d.repLowDown() }
        assertEquals(1, d.repLow)
        repeat(20) { d = d.setsUp() }
        assertEquals(10, d.sets)
        repeat(20) { d = d.setsDown() }
        assertEquals(1, d.sets)
        repeat(100) { d = d.stepUp() }
        assertEquals(20.0, d.stepKg)
        repeat(100) { d = d.stepDown() }
        assertEquals(0.25, d.stepKg)
    }
}
