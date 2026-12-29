package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.InsightCard
import dev.opencoach.mobile.api.InsightGroup
import dev.opencoach.mobile.api.InsightGroupKey
import dev.opencoach.mobile.api.InsightHeadline
import dev.opencoach.mobile.api.InsightKind
import dev.opencoach.mobile.api.InsightStrength
import dev.opencoach.mobile.api.JournalCard
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.MetricEffect
import dev.opencoach.mobile.api.RecoveredBy
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.whatWorks
import dev.opencoach.mobile.text.InsightText
import dev.opencoach.mobile.text.JournalText
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.text.evidenceExplain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0008 amendment 2026-12-28 (#337): a card that is not clear claims nothing (no number, no direction, no count of how often it went one way, no size mark),
 * and a clear card on fixed days says that it may be those days, under the finding and read out right after it. Every kind, clear and small, both languages.
 */
class WhatWorksClearTest {
    private val fixedNl = "Dit valt bijna altijd op vaste dagen in de week. Het kan ook aan die dagen liggen."
    private val fixedEn = "This nearly always falls on fixed days of the week. It may also be those days."

    private fun effect(key: InsightGroupKey, n: Int = 8) = InsightGroup(key, sessionCount = n, effects = listOf(MetricEffect(EffectMetric.HRV, n, -7.2, -1.1, 6)))

    /** A session card of [kind] with one HRV headline; `SMALL` has no valence, as the server sends it. */
    private fun session(kind: InsightKind, strength: InsightStrength, fixedDays: Boolean = false, recoveredBy: RecoveredBy? = null): InsightCard {
        val groups = when (kind) {
            InsightKind.TYPE -> listOf(effect(InsightGroupKey.ALL))
            InsightKind.RECOVERY -> listOf(effect(InsightGroupKey.MORNING_1), effect(InsightGroupKey.MORNING_2))
            InsightKind.TIME_OF_DAY -> listOf(effect(InsightGroupKey.EVENING, 14), effect(InsightGroupKey.MORNING, 14))
            InsightKind.BACK_TO_BACK -> listOf(effect(InsightGroupKey.BACK_TO_BACK, 6), effect(InsightGroupKey.SINGLE, 20))
            InsightKind.UNKNOWN -> emptyList()
        }
        return InsightCard(
            id = "${kind.name}:basketball", kind = kind, typeKey = "basketball", status = DataStatus.OK, strength = strength, sampleSize = 8,
            headline = InsightHeadline(EffectMetric.HRV, -7.2, -1.1, if (strength == InsightStrength.CLEAR) Valence.WORSE else null),
            recoveredBy = recoveredBy, groups = groups, fixedDays = fixedDays,
        )
    }

    private val kinds = listOf(InsightKind.TYPE, InsightKind.RECOVERY, InsightKind.TIME_OF_DAY, InsightKind.BACK_TO_BACK)

    private fun model(card: InsightCard, lang: Lang) = checkNotNull(WhatWorksText.effect(card, 5, lang))

    @Test
    fun `a card that is not clear names no number and no direction in its headline or finding for every kind and both languages`() {
        for (lang in Lang.entries) for (kind in kinds) {
            val e = model(session(kind, InsightStrength.SMALL), lang)
            val where = "$kind $lang"
            assertFalse(e.clear, where)
            assertTrue(e.headline.none { it.isDigit() }, "$where: ${e.headline}")
            assertTrue(e.takeaway.none { it.isDigit() }, "$where: ${e.takeaway}")
            val directions = listOf("hoger", "lager", "higher", "lower")
            assertTrue(directions.none { e.headline.contains(it) || e.takeaway.contains(it) }, "$where: ${e.headline} / ${e.takeaway}")
            assertTrue(e.headline.contains("niet duidelijk anders") || e.headline.contains("not clearly different"), "$where: ${e.headline}")
        }
    }

    @Test
    fun `the finding of a time of day or back to back card that is not clear uses the words of the amendment`() {
        assertEquals("Basketbal 's avonds of 's ochtends: HRV niet duidelijk anders de volgende ochtend", model(session(InsightKind.TIME_OF_DAY, InsightStrength.SMALL), Lang.NL).takeaway)
        assertEquals("Twee basketbal-dagen achter elkaar: HRV niet duidelijk anders de volgende ochtend", model(session(InsightKind.BACK_TO_BACK, InsightStrength.SMALL), Lang.NL).takeaway)
        assertEquals("Basketball in the evening or the morning: HRV not clearly different the next morning", model(session(InsightKind.TIME_OF_DAY, InsightStrength.SMALL), Lang.EN).takeaway)
        assertEquals("Two Basketball days in a row: HRV not clearly different the next morning", model(session(InsightKind.BACK_TO_BACK, InsightStrength.SMALL), Lang.EN).takeaway)
        assertEquals("Na basketbal: HRV niet duidelijk anders de volgende ochtend", model(session(InsightKind.TYPE, InsightStrength.SMALL), Lang.NL).takeaway)
        assertEquals("Na basketbal: geen duidelijke dip de dag erna", model(session(InsightKind.RECOVERY, InsightStrength.SMALL, recoveredBy = RecoveredBy.MORNING_2), Lang.NL).takeaway)
        assertEquals("After Basketball: no clear dip the day after", model(session(InsightKind.RECOVERY, InsightStrength.SMALL), Lang.EN).takeaway)
    }

    @Test
    fun `a clear card keeps its change in numbers and its count`() {
        val clear = model(session(InsightKind.TYPE, InsightStrength.CLEAR), Lang.NL)
        assertEquals("HRV 7,2 ms lager", clear.headline)
        assertEquals("Na basketbal: HRV 7,2 ms lager de volgende ochtend", clear.takeaway)
        assertEquals("6 van 8 lager", clear.consistencyText)
        assertEquals("duidelijk", clear.sizeWord)
        assertEquals("teken van belasting", clear.valenceWord)
    }

    @Test
    fun `a card that is not clear says its size and valence as one phrase and shows no count of how often it went one way`() {
        for (kind in kinds) {
            val e = model(session(kind, InsightStrength.SMALL), Lang.NL)
            assertEquals("nog geen duidelijk effect", e.sizeWord, "$kind")
            assertNull(e.valenceWord, "$kind")
            assertNull(e.consistencyText, "$kind: a count in one direction stays behind the tap")
            assertTrue(e.metrics.isNotEmpty() && e.metrics.all { it.count.isNotEmpty() }, "$kind: the numbers behind the tap stay")
            assertEquals("no clear effect yet", model(session(kind, InsightStrength.SMALL), Lang.EN).sizeWord)
        }
    }

    @Test
    fun `the strip of the evidence is for a clear card or a not clear one whose mean lies inside the band`() {
        assertTrue(model(session(InsightKind.TYPE, InsightStrength.CLEAR), Lang.NL).showStrip)
        // delta 7.2 against a band of half 1.5 (HRV): outside it, so a strip would contradict "niet duidelijk"
        assertFalse(model(session(InsightKind.TYPE, InsightStrength.SMALL), Lang.NL).showStrip)
        val inside = session(InsightKind.TYPE, InsightStrength.SMALL).copy(headline = InsightHeadline(EffectMetric.HRV, -0.4, -0.1, null))
        assertTrue(model(inside, Lang.NL).showStrip)
    }

    @Test
    fun `the size word is bold only on a clear card`() {
        for (kind in kinds) {
            assertTrue(model(session(kind, InsightStrength.CLEAR), Lang.NL).sizeWordBold, "$kind")
            assertFalse(model(session(kind, InsightStrength.SMALL), Lang.NL).sizeWordBold, "$kind")
        }
    }

    @Test
    fun `the evidence of a card without a strip explains no strip and says chance or the weekday instead`() {
        val outside = model(session(InsightKind.TYPE, InsightStrength.SMALL), Lang.NL)
        val inside = model(session(InsightKind.TYPE, InsightStrength.SMALL).copy(headline = InsightHeadline(EffectMetric.HRV, -0.4, -0.1, null)), Lang.NL)
        val clear = model(session(InsightKind.TYPE, InsightStrength.CLEAR), Lang.NL)
        val nl = Lang.NL.whatWorks
        assertEquals("Dit verschil kan ook toeval zijn, of aan de dag van de week liggen.", nl.evidenceExplain(outside))
        assertEquals("This difference may also be chance, or the day of the week.", Lang.EN.whatWorks.evidenceExplain(model(session(InsightKind.TYPE, InsightStrength.SMALL), Lang.EN)))
        assertFalse(nl.evidenceExplain(outside).contains("streep") || nl.evidenceExplain(outside).contains("baan"))
        // with a strip the explanation of the strip stays
        assertEquals(nl.stripExplain(false), nl.evidenceExplain(inside))
        assertTrue(nl.evidenceExplain(inside).contains("dikke streep"))
        assertEquals(nl.stripExplain(true), nl.evidenceExplain(clear))
    }

    @Test
    fun `a clear card on fixed days carries the sentence for every kind and both languages`() {
        for (kind in kinds) {
            assertEquals(fixedNl, model(session(kind, InsightStrength.CLEAR, fixedDays = true), Lang.NL).fixedNote, "$kind")
            assertEquals(fixedEn, model(session(kind, InsightStrength.CLEAR, fixedDays = true), Lang.EN).fixedNote, "$kind")
            assertNull(model(session(kind, InsightStrength.CLEAR), Lang.NL).fixedNote, "$kind: not on fixed days")
        }
    }

    @Test
    fun `the flag counts only together with clear`() {
        for (kind in kinds) {
            val e = model(session(kind, InsightStrength.SMALL, fixedDays = true), Lang.NL)
            assertNull(e.fixedNote, "$kind")
            assertFalse(e.cardSpoken.contains("vaste dagen") || e.rowSpoken.contains("vaste dagen"), "$kind")
        }
        assertNull(InsightText.fixedDaysNote(session(InsightKind.TYPE, InsightStrength.SMALL, fixedDays = true), Lang.NL))
    }

    @Test
    fun `the sentence is read out right after the finding and before the size on the card and the row`() {
        val e = model(session(InsightKind.TYPE, InsightStrength.CLEAR, fixedDays = true), Lang.NL)
        assertEquals(
            "Training, Basketbal. HRV 7,2 milliseconden lager de ochtend erna. Dit valt bijna altijd op vaste dagen in de week. Het kan ook aan die dagen liggen. " +
                "duidelijk, teken van belasting. 8 keer. 6 van 8 lager.",
            e.cardSpoken,
        )
        assertEquals(e.cardSpoken, e.rowSpoken, "no note line on this kind: the row says the same")
        val en = model(session(InsightKind.TYPE, InsightStrength.CLEAR, fixedDays = true), Lang.EN)
        assertEquals(
            "Workout, Basketball. HRV 7.2 milliseconds lower the morning after. This nearly always falls on fixed days of the week. It may also be those days. " +
                "clear, sign of strain. 8 times. 6 of 8 lower.",
            en.cardSpoken,
        )
    }

    @Test
    fun `a recovery card says its note and then the sentence on the card and only the sentence on the row`() {
        val e = model(session(InsightKind.RECOVERY, InsightStrength.CLEAR, fixedDays = true, recoveredBy = RecoveredBy.MORNING_2), Lang.NL)
        assertTrue(e.cardSpoken.contains("HRV is na 2 dagen weer normaal. Dit valt bijna altijd op vaste dagen"), e.cardSpoken)
        assertTrue(e.rowSpoken.contains("de ochtend erna. Dit valt bijna altijd op vaste dagen") && !e.rowSpoken.contains("weer normaal"), e.rowSpoken)
    }

    @Test
    fun `a recovery card that is not clear shows no dip whatever the second morning says`() {
        val e = model(session(InsightKind.RECOVERY, InsightStrength.SMALL, recoveredBy = RecoveredBy.NOT_WITHIN_2), Lang.NL)
        assertEquals("Geen duidelijke dip de dag erna.", e.note)
        assertEquals("No clear dip the day after.", model(session(InsightKind.RECOVERY, InsightStrength.SMALL, recoveredBy = RecoveredBy.NOT_WITHIN_2), Lang.EN).note)
    }

    private fun journal(strength: InsightStrength, fixedDays: Boolean = false) = JournalCard(
        id = "JOURNAL:ALCOHOL", item = JournalItem.ALCOHOL, status = DataStatus.OK, strength = strength, sampleSize = 9,
        headline = InsightHeadline(EffectMetric.HRV, -7.4, -1.1, if (strength == InsightStrength.CLEAR) Valence.WORSE else null),
        groups = listOf(
            InsightGroup(InsightGroupKey.WITH, dayCount = 9, effects = listOf(MetricEffect(EffectMetric.HRV, 9, -6.9, -1.0, 8))),
            InsightGroup(InsightGroupKey.WITHOUT, dayCount = 61, effects = listOf(MetricEffect(EffectMetric.HRV, 61, 0.5, 0.1, 33))),
        ),
        fixedDays = fixedDays,
    )

    @Test
    fun `a journal card likewise clear on fixed days says so and small claims nothing`() {
        for (lang in Lang.entries) {
            val clear = checkNotNull(WhatWorksText.effect(journal(InsightStrength.CLEAR, fixedDays = true), lang))
            assertEquals(if (lang == Lang.NL) fixedNl else fixedEn, clear.fixedNote)
            assertNotNull(clear.consistencyText)
            val small = checkNotNull(WhatWorksText.effect(journal(InsightStrength.SMALL, fixedDays = true), lang))
            assertNull(small.fixedNote)
            assertNull(small.consistencyText)
            assertNull(small.valenceWord)
            assertTrue(small.headline.none { it.isDigit() }, small.headline)
        }
        assertEquals("Alcohol: nog geen duidelijk verschil", JournalText.finding(journal(InsightStrength.SMALL), Lang.NL))
        assertNull(JournalText.fixedDaysNote(journal(InsightStrength.SMALL, fixedDays = true), Lang.NL))
    }

    @Test
    fun `an answer without the field reads false`() {
        val json = """{"id":"TYPE:yoga","kind":"TYPE","typeKey":"yoga","status":"NOT_ENOUGH_DATA"}"""
        assertFalse(ApiJson.decodeFromString<InsightCard>(json).fixedDays)
        val withField = """{"id":"TYPE:yoga","kind":"TYPE","typeKey":"yoga","status":"OK","strength":"CLEAR","fixedDays":true}"""
        assertTrue(ApiJson.decodeFromString<InsightCard>(withField).fixedDays)
        val journalJson = """{"id":"JOURNAL:SAUNA","item":"SAUNA","status":"NOT_ENOUGH_DATA"}"""
        assertFalse(ApiJson.decodeFromString<JournalCard>(journalJson).fixedDays)
    }

    @Test
    fun `the heading of the not clear list is the one of the amendment`() {
        assertEquals("Niet duidelijk", Lang.NL.whatWorks.notClearHeading)
        assertEquals("Not clear", Lang.EN.whatWorks.notClearHeading)
    }
}
