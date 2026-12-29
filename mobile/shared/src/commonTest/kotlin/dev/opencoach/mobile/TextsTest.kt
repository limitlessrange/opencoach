package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FactorKey
import dev.opencoach.mobile.api.FactorRange
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightStrength
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.RangeSource
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.DashboardDay
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.InsightText
import dev.opencoach.mobile.text.JournalText
import dev.opencoach.mobile.text.RangeText
import dev.opencoach.mobile.text.TrendText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sentences are the web's (frontend/lib/i18n): same keys, same wording, both languages. */
class TextsTest {
    private val home = ApiJson.decodeFromString<Home>(Fixtures.home)

    @Test
    fun `the range line leaves out what the reasons already say`() {
        // The stub's HRV is named by a SIGN_WORSE reason and the rest is within: nothing new to say.
        assertNull(RangeText.line(home.ranges, home.call.reasons, Lang.NL))
        assertEquals("HRV lager dan normaal, slaap binnen je normaal, rusthartslag binnen je normaal", RangeText.line(home.ranges, emptyList(), Lang.NL))
        val warming = listOf(FactorRange(FactorKey.SLEEP, RangeStatus.WARMING_UP, nightsNeeded = 3), FactorRange(FactorKey.HRV, RangeStatus.WARMING_UP, nightsNeeded = 1))
        assertEquals("Je normaal heeft nog 3 dagen nodig", RangeText.line(warming, emptyList(), Lang.NL))
        assertEquals("boven het veilige bereik", RangeText.word(FactorRange(FactorKey.LOAD, RangeStatus.ABOVE, source = RangeSource.SAFE_RANGE), Lang.NL))
    }

    @Test
    fun `trends are directions in words`() {
        val day = ApiJson.decodeFromString<DashboardDay>(Fixtures.dashboard)
        val line = TrendText.line(day.trends.first(), Lang.NL)
        assertTrue(line!!.startsWith("Rusthartslag: dalend ("), line)
        assertTrue(TrendText.line(day.trends.first(), Lang.EN)!!.startsWith("Resting heart rate: falling ("))
    }

    @Test
    fun `body parts are named per side in both languages`() {
        assertEquals("Linkerknie", BodyParts.label("knee-left", Lang.NL))
        assertEquals("Left knee", BodyParts.label("knee-left", Lang.EN))
        assertEquals("linker bovenste kuit", BodyParts.phrase("gastrocnemius-left", Lang.NL))
        assertEquals("Rechter IT-band", BodyParts.label("it-band-right", Lang.NL))
        assertEquals("Right Achilles", BodyParts.label("achilles-right", Lang.EN))
        assertEquals("Onderrug", BodyParts.label("lower-back", Lang.NL))
        assertEquals("Elbow left", BodyParts.label("elbow-left", Lang.EN))
    }

    @Test
    fun `insight findings and effect words follow the web`() {
        val insights = ApiJson.decodeFromString<InsightsResponse>(Fixtures.insights)
        val backToBack = insights.cards.first { it.id == "BACK_TO_BACK:basketball" }
        assertEquals("Twee basketbal-dagen achter elkaar: rusthartslag 3,4 bpm hoger de volgende ochtend", InsightText.finding(backToBack, insights.minSessions, Lang.NL))
        assertEquals("Two Basketball days in a row: resting HR 3.4 bpm higher the next morning", InsightText.finding(backToBack, insights.minSessions, Lang.EN))
        val recovery = insights.cards.first { it.id == "RECOVERY:running" }
        assertTrue(InsightText.finding(recovery, 5, Lang.NL)!!.let { it.startsWith("Na hardlopen: ") && it.endsWith(" na 2 dagen weer normaal") })
        insights.journal.cards.forEach { card -> JournalText.finding(card, Lang.NL) }
    }

    @Test
    fun `an unclear type finding names its metric`() {
        val insights = ApiJson.decodeFromString<InsightsResponse>(Fixtures.insights)
        val clear = insights.cards.first { it.id == "TYPE:basketball" }
        val unclear = clear.copy(strength = InsightStrength.SMALL)
        assertEquals("Na basketbal: HRV niet duidelijk anders de volgende ochtend", InsightText.finding(unclear, insights.minSessions, Lang.NL))
        assertEquals("After Basketball: HRV not clearly different the next morning", InsightText.finding(unclear, insights.minSessions, Lang.EN))
        val sleep = unclear.copy(headline = unclear.headline?.copy(metric = EffectMetric.SLEEP_SCORE))
        assertEquals("Na basketbal: slaapscore niet duidelijk anders de volgende ochtend", InsightText.finding(sleep, insights.minSessions, Lang.NL))
    }
}
