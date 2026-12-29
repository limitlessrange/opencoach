package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CardStrength
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.LookAhead
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import dev.opencoach.mobile.api.EnergyItem
import dev.opencoach.mobile.api.EnergyLookback
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.EnergyProgress
import dev.opencoach.mobile.api.EnergyUnclear
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.api.ItemKind
import dev.opencoach.mobile.api.OutlookState
import dev.opencoach.mobile.state.ActiveFunctions
import dev.opencoach.mobile.text.EnergyShown
import dev.opencoach.mobile.text.PROGRESS_CAP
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

    // ---- ADR 0034 19.5/19.6 (#336): the lookback sentence and the "no clear difference yet" line ----

    private val unclear = ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr34EnergyPatternsUnclear)

    @Test
    fun `the lookback comes from the server else 8 weeks with the old days when absent or malformed`() {
        assertEquals(EnergyLookback(26, 59), EnergyShown.lookback(unclear))
        assertEquals(EnergyLookback(8, 30), EnergyShown.lookback(unclear.copy(lookback = null)))
        assertEquals(EnergyLookback(8, 30), EnergyShown.lookback(unclear.copy(lookback = EnergyLookback(0, 5))), "0 weeks is malformed")
        assertEquals(EnergyLookback(8, 30), EnergyShown.lookback(unclear.copy(lookback = EnergyLookback(4, -1))), "negative days are malformed")
        assertEquals(EnergyLookback(26, 59), EnergyShown.lookback(ok))
    }

    @Test
    fun `a malformed lookback reads as absent and a malformed unclear row is left out`() {
        fun decode(extra: String) = ApiJson.decodeFromString<EnergyPatterns>("""{"state":"OK","loggingDays":12,$extra}""")
        assertNull(decode(""""lookback":{"weeks":"x","loggingDays":3}""").lookback)
        assertNull(decode(""""lookback":{"weeks":26}""").lookback)
        assertNull(decode(""""lookback":[1]""").lookback)
        assertNull(decode(""""lookback":null""").lookback)
        assertEquals(EnergyLookback(26, 3), decode(""""lookback":{"weeks":26,"loggingDays":3}""").lookback)
        val rows = decode(""""unclear":[{"item":{"kind":"CATEGORY","code":"VISIT"}},{"item":"x"},{"nothing":1},{"item":{"kind":"CATEGORY","code":"NAP"}}]""").unclear
        assertEquals(listOf("VISIT", "NAP"), rows.map { it.item.code }, "the broken rows are gone, the others stay in order")
        assertEquals(emptyList(), decode(""""unclear":"x"""").unclear)
        assertEquals(emptyList(), decode("""  "cards":[]""").unclear)
    }

    @Test
    fun `the unclear labels are the card names in the order of the server`() {
        assertEquals(listOf("Boodschappen", "Hardlopen", "Dutje (Garmin)"), EnergyShown.unclearLabels(Lang.NL, unclear))
        assertEquals("Boodschappen, Hardlopen, Dutje (Garmin)", EnergyShown.unclearText(Lang.NL, unclear))
        assertEquals("Groceries, Hardlopen, Nap (Garmin)", EnergyShown.unclearText(Lang.EN, unclear))
    }

    @Test
    fun `an own item without a name is left out and an archived own item keeps its name`() {
        val nameless = unclear.unclear + EnergyUnclear(EnergyItem(ItemKind.OWN, null, 9, null)) + EnergyUnclear(EnergyItem(ItemKind.OWN, null, 8, "  ")) + EnergyUnclear(EnergyItem(ItemKind.UNKNOWN, "X"))
        assertEquals(listOf("Boodschappen", "Hardlopen", "Dutje (Garmin)"), EnergyShown.unclearLabels(Lang.NL, unclear.copy(unclear = nameless)))
        val archived = EnergyUnclear(EnergyItem(ItemKind.OWN, null, 5, "Oude sport"))
        assertEquals("Oude sport", EnergyShown.unclearText(Lang.NL, unclear.copy(unclear = listOf(archived))))
        assertNull(EnergyShown.unclearText(Lang.NL, unclear.copy(unclear = nameless.drop(3).take(2))), "only nameless items: no section")
        assertNull(EnergyShown.unclearText(Lang.NL, unclear.copy(unclear = emptyList())))
    }

    @Test
    fun `how stands under the last of the two sections drawn or nowhere`() {
        assertEquals(EnergyShown.HowUnder.PROGRESS, EnergyShown.howUnder(Lang.NL, unclear))
        assertEquals(EnergyShown.HowUnder.UNCLEAR, EnergyShown.howUnder(Lang.NL, unclear.copy(progress = emptyList())))
        assertEquals(EnergyShown.HowUnder.UNCLEAR, EnergyShown.howUnder(Lang.NL, unclear.copy(progress = listOf(EnergyProgress(EnergyItem(ItemKind.CATEGORY, "NAP"), 0)))), "a row with no day is not drawn")
        assertEquals(EnergyShown.HowUnder.PROGRESS, EnergyShown.howUnder(Lang.NL, unclear.copy(unclear = emptyList())))
        assertEquals(EnergyShown.HowUnder.NONE, EnergyShown.howUnder(Lang.NL, unclear.copy(unclear = emptyList(), progress = emptyList())))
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

    private val ahead = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayAhead)
    private val aheadSoon = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayAheadSoon)
    private val aheadWaiting = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayAheadWaiting)
    private val nbsp = Char(0xA0)

    @Test
    fun `the look-ahead sentence says the time or within an hour in both languages`() {
        assertEquals("Als je dag gaat zoals gewoonlijk, kom je rond 17:00 onder jouw grens.", EnergyShown.lookAheadText(Lang.NL, ahead, false, glue = false))
        assertEquals("If your day goes as usual, you'll drop below your limit around 17:00.", EnergyShown.lookAheadText(Lang.EN, ahead, false, glue = false))
        assertEquals("Als je dag gaat zoals gewoonlijk, kom je binnen een uur onder jouw grens.", EnergyShown.lookAheadText(Lang.NL, aheadSoon, false, glue = false))
        assertEquals("If your day goes as usual, you'll drop below your limit within an hour.", EnergyShown.lookAheadText(Lang.EN, aheadSoon, false, glue = false))
    }

    @Test
    fun `the drawn look-ahead sentence holds its time phrase together and the spoken one has plain spaces`() {
        assertEquals("Als je dag gaat zoals gewoonlijk, kom je rond${nbsp}17:00 onder jouw grens.", EnergyShown.lookAheadText(Lang.NL, ahead, false, glue = true))
        assertEquals("If your day goes as usual, you'll drop below your limit around${nbsp}17:00.", EnergyShown.lookAheadText(Lang.EN, ahead, false, glue = true))
        assertEquals("Als je dag gaat zoals gewoonlijk, kom je binnen${nbsp}een${nbsp}uur onder jouw grens.", EnergyShown.lookAheadText(Lang.NL, aheadSoon, false, glue = true))
        assertEquals("If your day goes as usual, you'll drop below your limit within${nbsp}an${nbsp}hour.", EnergyShown.lookAheadText(Lang.EN, aheadSoon, false, glue = true))
        assertFalse(assertNotNull(EnergyShown.lookAheadText(Lang.NL, ahead, false, glue = false)).contains(nbsp))
    }

    @Test
    fun `no look-ahead sentence for yesterday a stale reading another state or a day without it`() {
        assertNotNull(EnergyShown.lookAheadText(Lang.NL, ahead, false, true))
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead, true, true), "Gisteren")
        val now = assertNotNull(ahead.now)
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(now = now.copy(stale = true)), false, true), "stale")
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(now = now.copy(level = ahead.threshold)), false, true), "at the limit")
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(now = null), false, true), "no reading")
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(state = EnergyState.NO_DATA_YET), false, true))
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(state = EnergyState.UNKNOWN), false, true))
        assertNull(EnergyShown.lookAheadText(Lang.NL, ahead.copy(lookAhead = null), false, true), "nothing to say")
        assertFalse(EnergyShown.lookAheadShown(ahead.copy(lookAhead = null), false))
        assertTrue(EnergyShown.lookAheadShown(ahead, false))
    }

    @Test
    fun `a learning or waiting outlook row stays away while the sentence is there and a ready one stays`() {
        assertNull(EnergyShown.outlookShown(aheadWaiting, yesterday = false), "WAITING with the sentence")
        assertNotNull(EnergyShown.outlookShown(aheadWaiting.copy(lookAhead = null), yesterday = false), "WAITING without it stays")
        val learning = aheadWaiting.copy(outlook = assertNotNull(aheadWaiting.outlook).copy(state = OutlookState.LEARNING))
        assertNull(EnergyShown.outlookShown(learning, yesterday = false), "LEARNING with the sentence")
        assertNotNull(EnergyShown.outlookShown(learning.copy(lookAhead = null), yesterday = false))
        assertNotNull(EnergyShown.outlookShown(ahead, yesterday = false), "READY stays")
        assertNotNull(EnergyShown.outlookShown(aheadSoon, yesterday = false))
    }

    @Test
    fun `a day without the key or with a broken look-ahead still decodes and says nothing`() {
        val fine = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkFine)
        assertNull(fine.lookAhead)
        val base = ApiJson.parseToJsonElement(Fixtures.adr34EnergyDayAhead).jsonObject
        fun withValue(v: kotlinx.serialization.json.JsonElement?): EnergyDay =
            ApiJson.decodeFromJsonElement(EnergyDay.serializer(), JsonObject(base.filterKeys { it != "lookAhead" } + (if (v == null) emptyMap() else mapOf("lookAhead" to v))))
        assertNull(withValue(null).lookAhead, "an older server")
        assertNull(withValue(JsonNull).lookAhead)
        assertNull(withValue(JsonPrimitive("17:00")).lookAhead, "not an object")
        assertNull(withValue(JsonObject(mapOf("at" to JsonPrimitive(1700)))).lookAhead, "a number")
        assertNull(withValue(JsonObject(mapOf("at" to JsonPrimitive("soon")))).lookAhead, "not a clock time")
        assertNull(withValue(JsonObject(emptyMap())).lookAhead, "no at")
        assertEquals(LookAhead(null), withValue(JsonObject(mapOf("at" to JsonNull))).lookAhead, "within the hour")
        assertEquals(LookAhead("16:30"), withValue(JsonObject(mapOf("at" to JsonPrimitive("16:30")))).lookAhead)
        assertEquals("EnergyDay(redacted)", withValue(null).toString())
        assertEquals("LookAhead(redacted)", LookAhead("16:30").toString())
    }

    @Test
    fun `the four Energie routes are hidden while Energie is off and open while it is on`() {
        val off = ActiveFunctions.ALL_ON.copy(energy = false)
        val on = ActiveFunctions.ALL_ON.copy(energy = true)
        for (route in listOf("energy", "energy-yesterday:2026-12-06", "energy-patterns", "energy-week")) {
            assertTrue(off.hides(route), "$route is hidden with Energie off")
            assertFalse(on.hides(route), "$route opens with Energie on")
        }
    }
}
