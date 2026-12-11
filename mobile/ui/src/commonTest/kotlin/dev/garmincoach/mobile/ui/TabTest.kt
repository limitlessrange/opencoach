package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.Domain
import dev.garmincoach.mobile.ui.screens.today.TodaySub
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TabTest {
    @Test
    fun `the tabs are the ADR 0024 five plus Energie and the bar order is set by visible`() {
        // ADR 0034 §1.2: Energie is a sixth entry; which tabs show, and in which order, is Tab.visible (six-tab rule).
        assertEquals(listOf("Vandaag", "Coach", "Eten", "Week", "Verloop", "Energie"), Tab.entries.map { it.label(Lang.NL) })
        assertEquals(listOf("Today", "Coach", "Food", "Week", "Over time", "Energy"), Tab.entries.map { it.label(Lang.EN) })
        assertEquals(listOf("today", "coach", "food", "week", "days", "energy"), Tab.entries.map { it.key })
    }

    @Test
    fun `Trainingen is a segment of Verloop and no tab`() {
        assertNull(Tab.parse("workouts"))
    }

    @Test
    fun `Eten is a tab and food parses to it`() {
        assertEquals(Tab.FOOD, Tab.parse("food"))
        assertEquals(Tab.WEEK, Tab.parse("week"))
    }

    @Test
    fun `Dagboek Wat werkt and Instellingen are pushed pages and never tabs but the chat is the Coach tab`() {
        assertNull(Tab.parse("journal"))
        assertNull(Tab.parse("body"))
        assertNull(Tab.parse("insights"))
        assertEquals(Tab.COACH, Tab.parse("coach"))
        assertNull(Tab.parse("settings"))
    }

    @Test
    fun `a Today sub-page round-trips through its start key`() {
        listOf("cijfers", "presteren", "herstel", "slaap", "heal:knee-left", "herstel:hrv", "herstel:rhr", "herstel:bb").forEach { key ->
            assertEquals(key, TodaySub.key(TodaySub.parse(key)))
        }
        assertEquals(TodaySub.Root, TodaySub.parse(null))
        assertEquals(TodaySub.Spot("knee-left"), TodaySub.parse("heal:knee-left"))
        // ADR 0014 S9a: the Herstel page opened at one card; a plain `herstel` keeps no focus; an unknown metric is no focus.
        assertEquals(TodaySub.DomainPage(Domain.RECOVERY, "rhr"), TodaySub.parse("herstel:rhr"))
        assertEquals(TodaySub.DomainPage(Domain.RECOVERY, null), TodaySub.parse("herstel"))
        assertEquals(TodaySub.DomainPage(Domain.RECOVERY, null), TodaySub.parse("herstel:xyz"))
    }

    @Test
    fun `a start tab is read from its key and anything else is ignored`() {
        assertEquals(Tab.DAYS, Tab.parse("days"))
        assertNull(Tab.parse("admin"))
        assertNull(Tab.parse(null))
    }
}
