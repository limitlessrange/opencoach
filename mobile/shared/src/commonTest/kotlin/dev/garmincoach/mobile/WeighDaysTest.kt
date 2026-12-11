package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.PlanDay
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeighInState
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.WeighText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Weigh days (ADR 0022 F25, design D80): the contract decoded leniently and the text rules of the picker and the Week line. */
class WeighDaysTest {
    @Test
    fun `the week fixture carries planned and done on its weigh days and null elsewhere`() {
        val w = ApiJson.decodeFromString(WeekResponse.serializer(), Fixtures.planWeekWeigh)
        assertEquals(
            listOf(WeighInState.PLANNED, WeighInState.DONE, null, null, WeighInState.PLANNED, null, null),
            w.days.map { it.weighIn },
        )
    }

    @Test
    fun `a week from an older server has no weigh-in on any day`() {
        val w = ApiJson.decodeFromString(WeekResponse.serializer(), Fixtures.planWeekAccepted)
        assertEquals(true, w.days.all { it.weighIn == null })
    }

    @Test
    fun `an unknown weigh-in code decodes to UNKNOWN and still draws a planned line`() {
        val d = ApiJson.decodeFromString(PlanDay.serializer(), """{"date":"2026-12-02","weighIn":"SKIPPED"}""")
        assertEquals(WeighInState.UNKNOWN, d.weighIn)
        assertEquals("Wegen", WeighText.weekLine(d.weighIn, Lang.NL)?.label)
        assertEquals("'s ochtends", WeighText.weekLine(d.weighIn, Lang.NL)?.rest)
    }

    @Test
    fun `the profile carries its weigh days and an older server has none`() {
        assertEquals(listOf(1, 2, 5), ApiJson.decodeFromString(CoachProfile.serializer(), Fixtures.planProfileWeigh).weighDays)
        assertEquals(emptyList(), ApiJson.decodeFromString(CoachProfile.serializer(), Fixtures.planProfile).weighDays)
    }

    @Test
    fun `toggling a day keeps the days sorted and each once`() {
        assertEquals(listOf(1, 3, 5), WeighText.toggle(listOf(5, 1), 3))
        assertEquals(listOf(1, 5), WeighText.toggle(listOf(1, 3, 5), 3))
        assertEquals(emptyList(), WeighText.toggle(listOf(4), 4))
        assertEquals(listOf(1, 5), WeighText.normalize(listOf(5, 1, 1, 9, 0)))
    }

    @Test
    fun `the value is the short names capitalised or none or every day`() {
        assertEquals("Ma, wo, vr", WeighText.value(listOf(1, 3, 5), Lang.NL))
        assertEquals("Mon, Wed, Fri", WeighText.value(listOf(5, 3, 1), Lang.EN))
        assertEquals("Geen vaste dagen", WeighText.value(emptyList(), Lang.NL))
        assertEquals("No set days", WeighText.value(emptyList(), Lang.EN))
        assertEquals("Elke dag", WeighText.value((1..7).toList(), Lang.NL))
        assertEquals("Every day", WeighText.value((1..7).toList(), Lang.EN))
    }

    @Test
    fun `the cells are capitalised and the toggles speak the long weekday`() {
        assertEquals(listOf("Ma", "Di", "Wo", "Do", "Vr", "Za", "Zo"), (1..7).map { WeighText.cell(it, Lang.NL) })
        assertEquals(listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag"), (1..7).map { WeighText.longName(it, Lang.NL) })
        assertEquals("Sunday", WeighText.longName(7, Lang.EN))
    }

    @Test
    fun `the Week line is Wegen with the morning when planned and a tick when done`() {
        assertNull(WeighText.weekLine(null, Lang.NL), "an unplanned day has no line")
        val planned = WeighText.weekLine(WeighInState.PLANNED, Lang.NL)
        assertEquals("Wegen", planned?.label)
        assertEquals("'s ochtends", planned?.rest)
        assertEquals("Wegen · 's ochtends", planned?.spoken)
        val done = WeighText.weekLine(WeighInState.DONE, Lang.NL)
        assertEquals("✓${WeighText.NBSP}gewogen", done?.rest, "the tick and its word never part")
        assertEquals("Wegen: gewogen", done?.spoken, "a screen reader says gewogen, not vinkje")
        assertEquals("Weigh-in", WeighText.weekLine(WeighInState.DONE, Lang.EN)?.label)
        assertEquals("in the morning", WeighText.weekLine(WeighInState.PLANNED, Lang.EN)?.rest)
        assertEquals("Weigh-in: done", WeighText.weekLine(WeighInState.DONE, Lang.EN)?.spoken)
    }

    @Test
    fun `a missed past day reads exactly like a planned one`() {
        // The server keeps a missed day PLANNED (ADR 0022 F25.2); the line has no miss word, colour or count.
        val missed = WeighText.weekLine(WeighInState.PLANNED, Lang.NL)
        assertEquals("Wegen" + WeighText.SEP + "'s ochtends", missed?.label + WeighText.SEP + missed?.rest)
    }
}
