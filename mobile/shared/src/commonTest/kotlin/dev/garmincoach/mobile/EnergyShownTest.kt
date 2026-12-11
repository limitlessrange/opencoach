package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CardStrength
import dev.garmincoach.mobile.api.EnergyDay
import dev.garmincoach.mobile.api.EnergyItem
import dev.garmincoach.mobile.api.EnergyPatterns
import dev.garmincoach.mobile.api.EnergyProgress
import dev.garmincoach.mobile.api.ItemKind
import dev.garmincoach.mobile.api.OutlookState
import dev.garmincoach.mobile.state.ActiveFunctions
import dev.garmincoach.mobile.text.EnergyShown
import dev.garmincoach.mobile.text.PROGRESS_CAP
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 E11b: what the Energie screens decide to show, as pure functions with content tests (the Composables only draw the answer):
 * CLEAR cards only (D15), one learning counter at a time (D17), at most five progress rows from one day.
 */
class EnergyShownTest {
    private val ok = ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr34EnergyPatternsOk)

    @Test
    fun `only CLEAR cards with a known sentence are shown`() {
        assertTrue(ok.cards.isNotEmpty())
        assertTrue(EnergyShown.visibleCards(ok).all { it.strength == CardStrength.CLEAR })
        val small = ok.cards.first().copy(strength = CardStrength.SMALL)
        val unknown = ok.cards.first().copy(strength = CardStrength.UNKNOWN)
        val mixed = ok.copy(cards = ok.cards + small + unknown)
        assertEquals(ok.cards.filter { it.strength == CardStrength.CLEAR }.size, EnergyShown.visibleCards(mixed).size, "a SMALL or unknown card is not drawn")
        assertEquals(0, EnergyShown.visibleCards(ok.copy(cards = listOf(small))).size)
        assertEquals(0, EnergyShown.visibleCards(ok.copy(cards = ok.cards.map { it.copy(status = "LEARNING") })).size, "only status OK")
    }

    @Test
    fun `an own item without a name is not drawn`() {
        val unnamed = ok.cards.first().copy(item = EnergyItem(ItemKind.OWN, null, 7, null))
        assertEquals(0, EnergyShown.visibleCards(ok.copy(cards = listOf(unnamed))).size)
        val row = EnergyProgress(EnergyItem(ItemKind.OWN, null, 7, " "), 3)
        assertEquals(0, EnergyShown.progressRows(ok.copy(progress = listOf(row))).size)
    }

    @Test
    fun `seven progress rows give five and a row needs a day`() {
        val item = EnergyItem(ItemKind.CATEGORY, "VISIT")
        val seven = ok.copy(progress = (1..7).map { EnergyProgress(item, it) })
        assertEquals(PROGRESS_CAP, EnergyShown.progressRows(seven).size)
        assertEquals(5, PROGRESS_CAP)
        val none = ok.copy(progress = listOf(EnergyProgress(item, 0), EnergyProgress(item, 2)))
        assertEquals(listOf(2), EnergyShown.progressRows(none).map { it.sampleSize }, "a row with no day is not shown")
    }

    private val mixed = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)

    @Test
    fun `a learning usual band with a waiting outlook gives no outlook line`() {
        val usual = assertNotNull(mixed.usual)
        val outlook = assertNotNull(mixed.outlook)
        val learning = mixed.copy(usual = usual.copy(valid = false), outlook = outlook.copy(state = OutlookState.WAITING))
        assertNull(EnergyShown.outlookShown(learning, yesterday = false), "one learning counter at a time")
        val learning2 = mixed.copy(usual = usual.copy(valid = false), outlook = outlook.copy(state = OutlookState.LEARNING))
        assertNull(EnergyShown.outlookShown(learning2, yesterday = false))
    }

    @Test
    fun `a ready outlook shows with a learning usual band and a quiet one shows with a valid band`() {
        val usual = assertNotNull(mixed.usual)
        val outlook = assertNotNull(mixed.outlook)
        assertNotNull(EnergyShown.outlookShown(mixed.copy(usual = usual.copy(valid = false), outlook = outlook.copy(state = OutlookState.READY)), false))
        assertNotNull(EnergyShown.outlookShown(mixed.copy(usual = usual.copy(valid = true), outlook = outlook.copy(state = OutlookState.WAITING)), false))
    }

    @Test
    fun `yesterday has no outlook line`() {
        assertNotNull(EnergyShown.outlookShown(mixed, yesterday = false))
        assertNull(EnergyShown.outlookShown(mixed, yesterday = true))
        assertNull(EnergyShown.outlookShown(mixed.copy(outlook = null), yesterday = false))
    }

    @Test
    fun `the three Energie routes are hidden while Energie is off and open while it is on`() {
        val off = ActiveFunctions.ALL_ON.copy(energy = false)
        val on = ActiveFunctions.ALL_ON.copy(energy = true)
        for (route in listOf("energy", "energy-yesterday:2026-12-06", "energy-patterns")) {
            assertTrue(off.hides(route), "$route is hidden with Energie off")
            assertFalse(on.hides(route), "$route opens with Energie on")
        }
    }
}
