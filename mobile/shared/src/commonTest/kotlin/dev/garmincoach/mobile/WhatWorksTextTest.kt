package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightGroup
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.InsightHeadline
import dev.garmincoach.mobile.api.InsightStrength
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.JournalCard
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.MetricEffect
import dev.garmincoach.mobile.api.OtherDays
import dev.garmincoach.mobile.api.PainPartPatterns
import dev.garmincoach.mobile.api.PainPattern
import dev.garmincoach.mobile.api.PainPatterns
import dev.garmincoach.mobile.api.PatternDirection
import dev.garmincoach.mobile.api.Valence
import dev.garmincoach.mobile.i18n.EffectKind
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.EffectFilter
import dev.garmincoach.mobile.text.WhatWorksText
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Wat werkt: what each card, progress row and body-log row says, from the stub's /api/insights and /api/home. */
class WhatWorksTextTest {
    private val insights = ApiJson.decodeFromString<InsightsResponse>(Fixtures.insights)
    private val home = ApiJson.decodeFromString<Home>(Fixtures.home)
    private val nl = WhatWorksText.build(insights, home.painPatterns, Lang.NL)

    private fun card(id: String) = nl.ranked.single { it.id == id }

    @Test
    fun `clear cards come first ranked by effect size and small ones follow`() {
        assertEquals(
            listOf("BACK_TO_BACK:basketball", "RECOVERY:running", "TYPE:basketball", "TYPE:yoga", "TYPE:strength_training", "BACK_TO_BACK:yoga"),
            nl.clear.map { it.id },
        )
        assertEquals(listOf("TYPE:running", "TIME_OF_DAY:strength_training", "RECOVERY:strength_training", "TYPE:cycling"), nl.small.map { it.id })
        assertTrue(nl.clear.all { it.clear } && nl.small.none { it.clear })
    }

    @Test
    fun `a clear card has the kind line the mark metric first real units N consistency and a neutral valence word`() {
        val b = card("TYPE:basketball")
        assertEquals(EffectKind.TRAINING, b.kind)
        assertEquals("Training · Basketbal", b.kindLine)
        assertEquals("HRV 7,2 ms lager", b.headline)
        assertEquals("de ochtend erna", b.whenWords)
        assertEquals("duidelijk", b.sizeWord)
        assertEquals("teken van belasting", b.valenceWord)
        assertEquals("8 keer", b.countText)
        assertEquals("6 van 8 lager", b.consistencyText)
        assertEquals("−7,2 ms", b.signedDelta)
        assertEquals("Na basketbal", b.name)

        val r = card("BACK_TO_BACK:basketball")
        assertEquals("Achter elkaar · Basketbal", r.kindLine)
        assertEquals("Basketbal twee dagen achter elkaar", r.name)
        assertEquals("Rusthartslag 3,4 bpm hoger", r.headline)
        assertEquals("5 van 6 hoger", r.consistencyText)
        assertEquals("+3,4 bpm", r.signedDelta)

        assertEquals("goed teken", card("TYPE:yoga").valenceWord)
    }

    @Test
    fun `a small card says klein and nog geen duidelijk effect and a time-of-day card counts both groups without consistency`() {
        val t = card("TIME_OF_DAY:strength_training")
        assertEquals("Tijdstip · Krachttraining 's avonds vs. 's ochtends", t.kindLine)
        assertEquals("klein", t.sizeWord)
        assertEquals("nog geen duidelijk effect", t.valenceWord)
        assertEquals("14 en 14 keer", t.countText)
        assertNull(t.consistencyText)
    }

    @Test
    fun `recovery cards carry when the metric came back`() {
        assertEquals("HRV is na 2 dagen weer normaal.", card("RECOVERY:running").note)
        assertEquals("Herstel · Hardlopen", card("RECOVERY:running").kindLine)
        assertEquals("Geen dip de dag erna.", card("RECOVERY:strength_training").note)
        assertTrue(card("RECOVERY:running").leftOut!!.startsWith("15 sessies weggelaten"))
    }

    @Test
    fun `the band is half the margin given back by delta over effectSd or half the fixed margin for a small effect`() {
        assertTrue(abs(card("BACK_TO_BACK:basketball").halfBand - 0.5 * 3.4 / 1.3) < 1e-9)
        assertEquals(1.5, card("TIME_OF_DAY:strength_training").halfBand) // HRV fixed margin 3 ms
        assertEquals(2.5, WhatWorksText.halfBand(EffectMetric.BODY_BATTERY_AT_WAKE, 2.0, 0.2))
        assertEquals(600.0, WhatWorksText.halfBand(EffectMetric.SLEEP_DURATION, 0.0, 0.0))
    }

    @Test
    fun `signed deltas use a true minus and the metric's unit`() {
        assertEquals("+13,5", WhatWorksText.signedDelta(EffectMetric.BODY_BATTERY_AT_WAKE, 13.5, Lang.NL))
        assertEquals("−5,7 ms", WhatWorksText.signedDelta(EffectMetric.HRV, -5.7, Lang.NL))
        assertEquals("+1.9 bpm", WhatWorksText.signedDelta(EffectMetric.RESTING_HR, 1.9, Lang.EN))
        assertTrue(WhatWorksText.signedDelta(EffectMetric.SLEEP_DURATION, -720.0, Lang.NL).startsWith("−12"))
    }

    @Test
    fun `cards waiting for data become progress rows most data first`() {
        assertEquals(listOf("TYPE:hiking", "JOURNAL:SPORTS_MASSAGE", "JOURNAL:SAUNA"), nl.waiting.map { it.id })
        val hike = nl.waiting.first()
        assertEquals("Hiken", hike.name)
        assertEquals("Training", hike.kindWord)
        assertEquals("3 van 5", hike.countText)
        assertEquals(3, hike.have)
        assertEquals(5, hike.of)
        assertEquals("Dagboek", nl.waiting[1].kindWord)
    }

    @Test
    fun `the filter chips keep workouts journal or time of day`() {
        assertEquals(listOf("TIME_OF_DAY:strength_training"), nl.filtered(EffectFilter.TIME_OF_DAY).ranked.map { it.id })
        assertTrue(nl.filtered(EffectFilter.JOURNAL).ranked.isEmpty())
        assertEquals(listOf("JOURNAL:SPORTS_MASSAGE", "JOURNAL:SAUNA"), nl.filtered(EffectFilter.JOURNAL).waiting.map { it.id })
        assertTrue(nl.filtered(EffectFilter.WORKOUTS).ranked.none { it.kind == EffectKind.TIME_OF_DAY })
        assertEquals(nl, nl.filtered(EffectFilter.ALL))
    }

    private val alcohol = JournalCard(
        id = "JOURNAL:ALCOHOL", item = JournalItem.ALCOHOL, status = DataStatus.OK, strength = InsightStrength.CLEAR, sampleSize = 9,
        headline = InsightHeadline(EffectMetric.HRV, -7.4, -1.1, Valence.WORSE),
        groups = listOf(
            InsightGroup(InsightGroupKey.WITH, dayCount = 9, effects = listOf(MetricEffect(EffectMetric.HRV, 9, -6.9, -1.0, 8))),
            InsightGroup(InsightGroupKey.WITHOUT, dayCount = 61, effects = listOf(MetricEffect(EffectMetric.HRV, 61, 0.5, 0.1, 33))),
        ),
    )

    @Test
    fun `a clear journal card reads like the mock and ranks among the session cards`() {
        val e = WhatWorksText.effect(alcohol, Lang.NL)!!
        assertEquals("Dagboek · Alcohol", e.kindLine)
        assertEquals("Na alcohol", e.name)
        assertEquals("HRV 7,4 ms lager", e.headline)
        assertEquals("9 keer", e.countText)
        assertEquals("8 van 9 lager", e.consistencyText)
        assertEquals(EffectFilter.JOURNAL, e.filter)
        assertTrue(e.a11y.contains("milliseconden") && !e.a11y.contains(" ms"), e.a11y)

        val merged = WhatWorksText.build(insights.copy(journal = insights.journal.copy(cards = listOf(alcohol))), null, Lang.NL)
        assertEquals(listOf("BACK_TO_BACK:basketball", "RECOVERY:running", "JOURNAL:ALCOHOL"), merged.clear.take(3).map { it.id })
        assertNull(merged.body)
    }

    @Test
    fun `a same-day journal metric says die dag instead of de ochtend erna`() {
        val stress = alcohol.copy(headline = InsightHeadline(EffectMetric.DAY_STRESS, 4.0, 1.0, Valence.WORSE))
        assertEquals("die dag", WhatWorksText.effect(stress, Lang.NL)!!.whenWords)
        assertEquals("that day", WhatWorksText.effect(stress, Lang.EN)!!.whenWords)
    }

    @Test
    fun `English mirrors the words`() {
        val en = WhatWorksText.build(insights, null, Lang.EN).ranked.single { it.id == "TYPE:basketball" }
        assertEquals("Workout · Basketball", en.kindLine)
        assertEquals("clear", en.sizeWord)
        assertEquals("sign of strain", en.valenceWord)
        assertEquals("8 times", en.countText)
        assertEquals("6 of 8 lower", en.consistencyText)
    }

    @Test
    fun `the body log lists patterns with a direction and the rest as progress`() {
        val body = nl.body!!
        assertTrue(body.rows.isEmpty())
        assertEquals(2, body.waiting.size)
        assertTrue(body.waiting.all { it.name.endsWith("na basketbal") || it.name.endsWith("na hardlopen") }, body.waiting.toString())
        assertEquals("1 van 5", body.waiting.first().countText)

        val worse = PainPattern(typeKey = "running", status = DataStatus.OK, direction = PatternDirection.WORSE, n = 6, worse = 5, same = 1, otherDays = OtherDays())
        val quiet = worse.copy(typeKey = "cycling", direction = PatternDirection.NO_PATTERN)
        val log = WhatWorksText.bodyLog(PainPatterns(5, listOf(PainPartPatterns("knee-left", patterns = listOf(worse, quiet)))), Lang.NL)
        assertEquals(1, log.rows.size)
        assertTrue(log.rows.single().text.endsWith("slechter de dag na hardlopen"), log.rows.single().text)
        assertEquals("5 van 6", log.rows.single().tally)
        assertEquals(1, log.quiet)
    }
}
