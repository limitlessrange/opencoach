package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachCost
import dev.opencoach.mobile.api.CoachNextPrice
import dev.opencoach.mobile.api.CostBasis
import dev.opencoach.mobile.api.CostState
import dev.opencoach.mobile.api.PriceSource
import dev.opencoach.mobile.format.formatDayMonthYear
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.cost
import dev.opencoach.mobile.text.CostText
import dev.opencoach.mobile.text.PriceParse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0043 section 7 and C18: what the cost lines say in each state, and what the price fields accept. Pure functions, the words from the generated dictionary. */
class CostTextTest {
    private val measured = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.adr43ConnectionMeasured)
    private val base: CoachCost = checkNotNull(measured.cost)
    private val nl = Lang.NL.cost
    private val en = Lang.EN.cost
    private val prices = "Prijzen van 13 december 2026, 1 dollar = 0,92 euro."

    private fun view(c: CoachCost, lang: Lang = Lang.NL, hint: Boolean = true) = checkNotNull(CostText.view(c, lang, hint))

    @Test
    fun `an amount measured over 18 days says the days and the prices and is spoken without the approximately sign`() {
        val v = view(base)
        assertEquals("≈ € 0,87 per maand", v.amount)
        assertEquals("Ongeveer 0,87 euro per maand", v.spoken)
        assertEquals(listOf("Gemeten over 18 dagen van je gebruik, omgerekend naar een maand.", prices), v.notes)
    }

    @Test
    fun `one measured day has its own sentence and the early note and fewer than 7 days keep the early note`() {
        assertEquals(listOf(nl["model.cost.measuredNoteOne"], nl["model.cost.measuredEarly"], prices), view(base.copy(days = 1)).notes)
        assertEquals(listOf(nl.fill("model.cost.measuredNote", "days" to "6"), nl["model.cost.measuredEarly"], prices), view(base.copy(days = 6)).notes)
        assertEquals(listOf(nl.fill("model.cost.measuredNote", "days" to "7"), prices), view(base.copy(days = 7)).notes, "7 days: no early note")
    }

    @Test
    fun `an estimate says so and names whose price it used`() {
        val estimate = base.copy(basis = CostBasis.ESTIMATE, days = null, calls = null)
        assertEquals(listOf(nl["model.cost.estimateNote"], prices), view(estimate).notes, "the table price says nothing about its source")
        assertEquals(listOf(nl["model.cost.estimateNote"], nl["model.cost.userPrice"], prices), view(estimate.copy(priceSource = PriceSource.USER)).notes)
        assertEquals(listOf(nl["model.cost.estimateNote"], nl["model.cost.envPrice"], prices), view(estimate.copy(priceSource = PriceSource.ENV)).notes)
    }

    @Test
    fun `a known price rise stands right after the prices line with the date and the later amount`() {
        val rise = base.copy(nextPrice = CoachNextPrice("2027-01-01", 5.34))
        val line = "Vanaf 1 januari 2027 wordt dit model duurder: dan ongeveer € 5,34 per maand."
        assertEquals(listOf(prices, line), view(rise).notes.takeLast(2))
        assertEquals(
            "This model gets more expensive on 1 January 2027: about €5.34 a month from then on.",
            view(rise, Lang.EN).notes.last(),
        )
        assertEquals(line, view(rise, hint = false).notes.last(), "the form's live estimate says it too")
    }

    @Test
    fun `only a later amount that is higher is said`() {
        fun said(now: Double, later: Double) = view(base.copy(eurPerMonth = now, nextPrice = CoachNextPrice("2027-01-01", later))).notes.last() != prices
        assertEquals(false, said(0.87, 0.87), "the same amount")
        assertEquals(false, said(0.87, 0.40), "a lower price is no rise")
        assertEquals(false, said(0.0, 0.0), "below a cent now and then")
        assertEquals(true, said(0.0, 0.02), "below a cent now, two cents then")
        assertEquals(true, said(0.87, 0.88))
    }

    @Test
    fun `an amount of zero reads as less than a cent and is not spoken separately`() {
        val v = view(base.copy(eurPerMonth = 0.0))
        assertEquals(nl["model.cost.belowCent"], v.amount)
        assertNull(v.spoken)
    }

    @Test
    fun `a local model is free says why and shows no price line`() {
        val local = base.copy(state = CostState.LOCAL, eurPerMonth = 0.0, days = 10, priceSource = null, inputUsdPerMillion = null, outputUsdPerMillion = null)
        val v = view(local)
        assertEquals("€ 0 per maand", v.amount)
        assertNull(v.spoken)
        assertEquals(listOf(nl["model.cost.local"], nl.fill("model.cost.measuredNote", "days" to "10")), v.notes)
    }

    @Test
    fun `an unknown price has no amount and points at the form only where it is allowed to`() {
        val unknown = base.copy(basis = CostBasis.ESTIMATE, state = CostState.UNKNOWN_PRICE, eurPerMonth = null, days = null, calls = null, priceSource = null)
        assertEquals(nl["model.cost.unknown"], view(unknown).amount)
        assertEquals(listOf(nl["model.cost.unknownHint"]), view(unknown, hint = true).notes)
        assertEquals(emptyList(), view(unknown, hint = false).notes, "the form's own estimate never points at the form (C18)")
        assertNull(view(unknown).spoken)
    }

    @Test
    fun `a basis or state the app does not know shows no row`() {
        assertNull(CostText.view(base.copy(state = CostState.UNKNOWN), Lang.NL, true))
        assertNull(CostText.view(base.copy(basis = CostBasis.UNKNOWN), Lang.NL, true))
    }

    @Test
    fun `English uses the decimal point the long date and its own words`() {
        val v = view(base, Lang.EN)
        assertEquals("≈ €0.87 a month", v.amount)
        assertEquals("About 0.87 euros a month", v.spoken)
        assertEquals(en.fill("model.cost.prices", "date" to "13 December 2026", "rate" to "0.92"), v.notes.last())
        assertEquals("13 december 2026", formatDayMonthYear("2026-12-13", Lang.NL))
        assertEquals("1 January 2027", formatDayMonthYear("2027-01-01", Lang.EN))
    }

    @Test
    fun `prices parse with a comma or a point and both or neither`() {
        assertEquals(PriceParse.Ok(null, null), CostText.parsePrices("", " "))
        assertEquals(PriceParse.Ok(0.35, 2.8), CostText.parsePrices("0,35", "2.8"))
        assertEquals(PriceParse.Ok(0.0, 1000.0), CostText.parsePrices("0", "1000"), "the bounds are in")
        assertEquals(PriceParse.Ok(0.1234, 10.0), CostText.parsePrices(" 0.1234 ", "10"))
        assertEquals(PriceParse.Both, CostText.parsePrices("0,30", ""))
        assertEquals(PriceParse.Both, CostText.parsePrices("", "2,5"))
    }

    /** An Arabic-Indic digit (U+0660 + [n]): not an ASCII digit, so never a price (and never a crash in `toDouble()`). */
    private fun arabicDigit(n: Int) = Char(0x660 + n).toString()

    @Test
    fun `prices outside 0 to 1000 with more than 4 decimals or not a number are invalid`() {
        for (bad in listOf("1000,01", "1001", "-1", "0,12345", "abc", "1,2,3", "1e3", ",5", "5,", "0x10", arabicDigit(3), "1," + arabicDigit(5))) {
            assertEquals(PriceParse.Invalid, CostText.parsePrices(bad, "1"), "input $bad")
            assertEquals(PriceParse.Invalid, CostText.parsePrices("1", bad), "output $bad")
        }
    }

    @Test
    fun `a price is shown with the language separator at most 4 decimals and no trailing zeros`() {
        assertEquals("0,35", CostText.priceText(0.35, Lang.NL))
        assertEquals("0.35", CostText.priceText(0.35, Lang.EN))
        assertEquals("2,8", CostText.priceText(2.80, Lang.NL))
        assertEquals("10", CostText.priceText(10.0, Lang.NL))
        assertEquals("0", CostText.priceText(0.0, Lang.NL))
        assertEquals("0,1234", CostText.priceText(0.1234, Lang.NL))
        assertEquals("1000", CostText.priceText(1000.0, Lang.EN))
    }

    @Test
    fun `the placeholder is the table price of the picked model else the saved connection's while the model is unchanged`() {
        val live = base.copy(basis = CostBasis.ESTIMATE, inputUsdPerMillion = 0.25, outputUsdPerMillion = 1.50)
        assertEquals(0.25, CostText.placeholderCost(live, measured, "gemini-3.1-flash-lite")?.inputUsdPerMillion, "the live estimate wins")
        val saved = measured.copy(model = "gemini-3.5-flash-lite")
        assertEquals(0.30, CostText.placeholderCost(null, saved, " gemini-3.5-flash-lite ")?.inputUsdPerMillion, "the saved model, unchanged")
        assertNull(CostText.placeholderCost(null, saved, "gemini-3.1-flash-lite"), "another model: the saved price is not its price")
        assertNull(CostText.placeholderCost(live.copy(priceSource = PriceSource.USER), saved.copy(cost = base.copy(priceSource = PriceSource.USER)), "gemini-3.5-flash-lite"), "a user price is no placeholder")
        assertNull(CostText.placeholderCost(null, null, "x"))
    }
}
