package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CallReason
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.FactorRange
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightStrength
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.RangeSource
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.BodyParts
import dev.garmincoach.mobile.text.CallText
import dev.garmincoach.mobile.text.InsightText
import dev.garmincoach.mobile.text.JournalText
import dev.garmincoach.mobile.text.RangeText
import dev.garmincoach.mobile.text.TrendText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sentences are the web's (frontend/lib/i18n): same keys, same wording, both languages. */
class TextsTest {
    private val home = ApiJson.decodeFromString<Home>(Fixtures.home)

    @Test
    fun `the call of the stub reads as the web reads it in Dutch and English`() {
        assertEquals("Beweeg vandaag, maar hou het rustig.", CallText.line(home.call, Lang.NL))
        assertEquals("Rustige dag", CallText.short(home.call, Lang.NL))
        assertEquals(
            listOf("Je linkerknie doet pijn (sinds vandaag)", "HRV was 25 ms lager dan normaal (41 tegenover 66)", "Gereedheid is matig (57)"),
            CallText.reasons(home.call, home.date, Lang.NL),
        )
        assertEquals("Move today, but keep it easy.", CallText.line(home.call, Lang.EN))
        assertEquals(
            listOf("Your left knee hurts (since today)", "HRV was 25 ms below your usual (41 against 66)", "Readiness is moderate (57)"),
            CallText.reasons(home.call, home.date, Lang.EN),
        )
    }

    @Test
    fun `an older complaint says still and names the weekday`() {
        val r = CallReason(CallReasonCode.COMPLAINT, part = "lower-back", kind = dev.garmincoach.mobile.api.BodyKind.STIFF,
            severity = dev.garmincoach.mobile.api.BodySeverity.MILD, since = "2026-11-20", trend = dev.garmincoach.mobile.api.BodyAnswer.WORSE)
        assertEquals("Je onderrug is nog een beetje stijf, en het is erger geworden (sinds vr)", CallText.reason(r, null, "2026-11-22", Lang.NL))
        assertEquals("Your lower back is still a little stiff, and it got worse (since Fri)", CallText.reason(r, null, "2026-11-22", Lang.EN))
    }

    @Test
    fun `sleep duration reasons use hours and minutes`() {
        val r = CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.SLEEP_DURATION, value = 22860.0, usual = 26905.7, delta = -4045.7)
        assertEquals("Je sliep 1 u 07 min te kort (6:21 tegenover je normale 7:28)", CallText.reason(r, null, null, Lang.NL))
    }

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
        assertEquals("Duidelijk effect", InsightText.effectWord(backToBack, Lang.NL))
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
