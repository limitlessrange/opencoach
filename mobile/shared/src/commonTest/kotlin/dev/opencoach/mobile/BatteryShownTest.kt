package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.EnergyConsentState
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyMetric
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.AnswerLook
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.text.CardKind
import dev.opencoach.mobile.text.CardVerb
import dev.opencoach.mobile.text.EnergyShown
import dev.opencoach.mobile.text.EnergyText
import dev.opencoach.mobile.text.StepSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0035 BT5: what the card and the step screens decide (pure functions), the contract decoding and the words lookups. Each rule has a content
 * check here; the Composables only draw the answer.
 */
class BatteryShownTest {
    private fun day(json: String): EnergyDay = ApiJson.decodeFromString(json)
    private fun batteries(json: String): Batteries = assertNotNull(day(json).batteries)
    private val new = batteries(Fixtures.adr35BatteryDayNew)
    private val partial = batteries(Fixtures.adr35BatteryDayPartial)
    private val complete = batteries(Fixtures.adr35BatteryDayComplete)
    private val past = batteries(Fixtures.adr35BatteryDayPast)

    // ---- the contract ----

    @Test
    fun `the day fixtures of ADR 0035 decode with the date's nine statements in order`() {
        for (b in listOf(new, partial, complete, past)) {
            assertEquals(9, b.items.size)
            assertEquals(listOf(BatteryPart.BODY, BatteryPart.FEELING, BatteryPart.MIND), b.items.map { it.battery }.distinct())
            assertEquals(listOf(true, false, false), b.items.take(3).map { it.anchor }, "the anchor first")
        }
        assertEquals(63, partial.scores.of(BatteryPart.BODY))
        assertNull(partial.scores.of(BatteryPart.FEELING))
        assertTrue(complete.complete)
        assertFalse(past.editable)
    }

    @Test
    fun `an old day has no batteries and its check`() {
        val d = day(Fixtures.adr35BatteryDayOldCheck)
        assertNull(d.batteries)
        assertEquals(4, d.check?.level)
    }

    @Test
    fun `a server without batteries and a batteries object that breaks the contract both read as no card`() {
        val noKey = Fixtures.adr35BatteryDayNew.replace("\"batteries\"", "\"batteriesX\"")
        assertNull(day(noKey).batteries)
        val broken = Fixtures.adr35BatteryDayNew.replaceFirst("\"answer\" : null", "\"answer\" : 7")
        assertTrue(broken != Fixtures.adr35BatteryDayNew)
        assertNull(day(broken).batteries, "an answer of 7 breaks the contract")
        assertEquals("OK", day(Fixtures.adr34EnergyDayOkFine).state.name, "the rest of the day still reads")
        val unknownPart = Fixtures.adr35BatteryDayNew.replaceFirst("\"battery\" : \"BODY\"", "\"battery\" : \"SOUL\"")
        assertNull(day(unknownPart).batteries)
        val noItems = Fixtures.adr35BatteryDayNew.replace(Regex("\"items\" : \\[.*?\\]\\s*,\\s*\"scores\"", RegexOption.DOT_MATCHES_ALL), "\"items\" : [ ], \"scores\"")
        assertNull(day(noItems).batteries)
    }

    @Test
    fun `the batteries of a day are redacted in a log line`() {
        assertEquals("Batteries(redacted)", new.toString())
    }

    @Test
    fun `the patterns fixture carries the six new metrics and decodes them`() {
        val p = ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr35BatteryPatternsOk)
        assertEquals(listOf(EnergyMetric.MIND_SAME, EnergyMetric.FATIGUE_NEXT, EnergyMetric.BODY_NEXT), p.cards.map { it.headline.metric })
        assertEquals(
            listOf("BODY_NEXT", "FEELING_NEXT", "MIND_NEXT", "BB_WAKE_NEXT", "OVER_LIMIT_NEXT", "FATIGUE_NEXT", "LOWEST_SAME", "BODY_SAME", "FEELING_SAME", "MIND_SAME", "FATIGUE_SAME", "UNKNOWN"),
            EnergyMetric.entries.map { it.name },
            "ADR 0035 section 6.1 order",
        )
        assertEquals(3, EnergyShown.visibleCards(p).size, "all three are CLEAR and known")
    }

    // ---- the card ----

    @Test
    fun `the three card kinds follow the stored answers`() {
        assertEquals(CardKind.NEW, BatteryShown.kind(new))
        assertEquals(CardKind.PARTIAL, BatteryShown.kind(partial))
        assertEquals(CardKind.COMPLETE, BatteryShown.kind(complete))
        assertEquals(CardKind.PARTIAL, BatteryShown.kind(new.copy(overLimit = true, answered = 1)), "an over-limit answer alone is partial")
    }

    @Test
    fun `a new card offers Beginnen at the first screen and nothing else`() {
        val plan = assertNotNull(BatteryShown.card(new, null, false, false))
        assertTrue(plan.heading && plan.intro && plan.explain)
        assertFalse(plan.progress || plan.rows)
        assertEquals(CardVerb.START, plan.verb)
        assertEquals(0, plan.verbStart)
    }

    @Test
    fun `a partial card shows the count and Verder opens at the first open statement`() {
        val plan = assertNotNull(BatteryShown.card(partial, null, false, false))
        assertTrue(plan.progress)
        assertFalse(plan.intro || plan.rows)
        assertEquals(CardVerb.RESUME, plan.verb)
        assertEquals(2, plan.verbStart, "BODY_STRENGTH and BODY_AFTER_BREAK are stored, BODY_PAIN is open")
        assertEquals("3 van 10 ingevuld", BatteryShown.count(Lang.NL, partial))
        assertEquals(listOf(true, true, false, true, false, false, false, false, false, false), BatteryShown.tally(partial), "the tenth square is the over-limit answer")
        assertEquals(true, BatteryShown.tally(partial.copy(overLimit = false)).last(), "an answered Nee also fills the square")
    }

    @Test
    fun `with every statement stored the first open screen is the question or the first and Aanpassen opens screen 1`() {
        val allNine = complete.copy(items = complete.items.map { it.copy(answer = 1) }, overLimit = null)
        assertEquals(9, BatteryShown.firstOpen(allNine), "only the question is open")
        assertEquals(0, BatteryShown.firstOpen(allNine.copy(overLimit = false)), "all stored: the first screen")
        assertEquals(0, assertNotNull(BatteryShown.card(complete, null, false, false)).verbStart)
    }

    @Test
    fun `a complete card shows three rows and Aanpassen`() {
        val plan = assertNotNull(BatteryShown.card(complete, null, false, false))
        assertTrue(plan.rows)
        assertEquals(CardVerb.CHANGE, plan.verb)
        assertEquals(true, plan.overLimit, "the over-limit line when answered")
        val rows = BatteryShown.rows(Lang.NL, complete)
        assertEquals(listOf("Lichaam", "Gevoel", "Hoofd"), rows.map { it.name })
        assertEquals(listOf(88, 42, 92), rows.map { it.score })
        assertEquals("Lichaam: 88 van 100", rows[0].spoken)
        assertEquals("Body: 88 of 100", BatteryShown.rows(Lang.EN, complete)[0].spoken)
    }

    @Test
    fun `a part with too few answers says so in words and draws no zero`() {
        val rows = BatteryShown.rows(Lang.NL, partial)
        assertEquals(63, rows[0].score)
        assertNull(rows[1].score)
        assertEquals("Gevoel: te weinig antwoorden", rows[1].spoken)
        assertEquals("Te weinig antwoorden", Lang.NL.batteries["battery.score.none"])
    }

    @Test
    fun `the card says nine sentences and one question as the server sends them`() {
        val served = batteries(Fixtures.adr35BatteryAskNew)
        assertEquals(9, served.items.size)
        assertTrue(Lang.NL.batteries["battery.card.intro"].startsWith("Negen korte zinnen en één vraag."))
        assertTrue(Lang.EN.batteries["battery.card.intro"].startsWith("Nine short sentences and one question."))
    }

    @Test
    fun `the app counts the list it is served and nothing assumes nine`() {
        val served = new.copy(items = new.items.take(3), total = 4)
        assertEquals("0 van 4 ingevuld", BatteryShown.count(Lang.NL, served))
        assertEquals(4, BatteryShown.tally(served).size)
        assertEquals(3, BatteryShown.lastStep(served))
        val last = BatteryShown.screen(Lang.NL, served, 3, false)
        assertTrue(last.tenth, "the limit question is the last screen, whatever its number")
        assertEquals("Vraag 4 van 4", BatteryShown.progress(Lang.NL, last))
    }

    @Test
    fun `a day that cannot be changed shows the rows without a verb`() {
        val plan = assertNotNull(BatteryShown.card(past, null, false, false))
        assertTrue(plan.rows)
        assertNull(plan.verb, "a past date: no button")
        assertFalse(plan.alert)
    }

    @Test
    fun `a date error keeps the rows and says so and offers no verb`() {
        val plan = assertNotNull(BatteryShown.card(partial, null, false, dateError = true))
        assertTrue(plan.alert && plan.rows)
        assertNull(plan.verb)
        val bare = assertNotNull(BatteryShown.card(null, null, false, dateError = true))
        assertTrue(bare.heading && bare.alert, "the heading and the words stay (B8)")
        assertFalse(bare.rows)
    }

    @Test
    fun `an old day shows Moeheid and its note and no card`() {
        val d = day(Fixtures.adr35BatteryDayOldCheck)
        val plan = assertNotNull(BatteryShown.card(d.batteries, d.check, true, false))
        assertFalse(plan.heading, "no card heading for an old day")
        assertNull(plan.verb, "old rows are read-only")
        assertEquals(d.check, plan.old)
        assertEquals(true, plan.oldOverLimit)
        val line = assertNotNull(BatteryShown.oldLine(Lang.NL, 4))
        assertEquals("Moeheid: Erg moe", line.spoken)
        assertEquals("Moeheid: ", line.before)
        assertEquals("Erg moe", line.feeling)
        assertEquals("Toen vroeg de app hoe moe je was.", Lang.NL.batteries["battery.old.note"])
        assertNull(BatteryShown.oldLine(Lang.NL, 9), "a level with no word is never drawn as a number")
    }

    @Test
    fun `the deploy day shows the old answer under the new card and its over-limit line once`() {
        val d = day(Fixtures.adr35BatteryDayComplete)
        val check = day(Fixtures.adr35BatteryDayOldCheck).check
        assertEquals(true, check?.overLimit)
        val plan = assertNotNull(BatteryShown.card(d.batteries, check, false, false))
        assertTrue(plan.rows)
        assertEquals(check, plan.old)
        assertNull(plan.oldOverLimit, "the day's own over-limit line is the one line")
        val partialNoOver = assertNotNull(BatteryShown.card(partial.copy(overLimit = null), day(Fixtures.adr35BatteryDayOldCheck).check, false, false))
        assertEquals(true, partialNoOver.oldOverLimit, "the old row's line shows when the batteries have none")
    }

    @Test
    fun `no card for a day with neither batteries nor an old answer`() {
        assertNull(BatteryShown.card(null, null, false, false))
    }

    @Test
    fun `the card moves up from 16 00 until it is complete and never on yesterday`() {
        assertTrue(BatteryShown.cardUp(false, 16, partial))
        assertTrue(BatteryShown.cardUp(false, 23, new))
        assertFalse(BatteryShown.cardUp(false, 15, partial))
        assertFalse(BatteryShown.cardUp(false, 20, complete))
        assertFalse(BatteryShown.cardUp(true, 20, partial))
        assertFalse(BatteryShown.cardUp(false, 20, null))
    }

    // ---- the step screens ----

    @Test
    fun `a step screen has the part the statement five answers and the hint`() {
        val s = BatteryShown.screen(Lang.NL, new, 0, false)
        assertEquals(1, s.number)
        assertEquals(10, s.total)
        assertEquals("Lichaam", s.partName)
        assertEquals("Mijn lichaam had vandaag genoeg kracht voor wat ik deed.", s.statement)
        assertEquals(listOf("Klopt niet", "Klopt een beetje", "Klopt half", "Klopt grotendeels", "Klopt helemaal"), s.answers)
        assertEquals("Kies hoe goed deze zin klopt voor vandaag.", s.hint)
        assertEquals("Vraag 1 van 10", BatteryShown.progress(Lang.NL, s))
        assertEquals(StepSlot.HINT, BatteryShown.slot(s, false))
        assertEquals(StepSlot.FAILURE, BatteryShown.slot(s, true))
        assertFalse(s.next, "Sla over without a stored answer")
        assertTrue(BatteryShown.screen(Lang.NL, partial, 0, false).next, "Volgende with one")
    }

    @Test
    fun `the screens follow the served items and not the date's rotation`() {
        // 2026-12-07 is group B (BODY_AFTER_BREAK on screen 2); a server that serves group A shows BODY_WOKE_RESTED, and the app follows it
        val groupA = new.copy(items = new.items.mapIndexed { i, it -> if (i == 1) it.copy(key = "BODY_WOKE_RESTED") else it })
        assertEquals("Ik werd vanochtend uitgerust wakker.", BatteryShown.screen(Lang.NL, groupA, 1, false).statement)
        assertEquals("Na een pauze voelde mijn lichaam weer uitgerust.", BatteryShown.screen(Lang.NL, new, 1, false).statement)
    }

    @Test
    fun `yesterday uses the yesterday statements and hint and question`() {
        val s = BatteryShown.screen(Lang.NL, new, 1, true)
        assertEquals("Na een pauze voelde mijn lichaam weer uitgerust.", s.statement, "this one has the same words both days")
        assertEquals("Ik voelde me gisteren rustig vanbinnen.", BatteryShown.screen(Lang.NL, new, 3, true).statement)
        assertEquals("Ik voelde me vandaag rustig vanbinnen.", BatteryShown.screen(Lang.NL, new, 3, false).statement)
        assertEquals("Kies hoe goed deze zin klopt voor gisteren.", s.hint)
        assertEquals(Lang.NL.energy["energy.check.overLimitYesterday"], BatteryShown.screen(Lang.NL, new, 9, true).statement)
        assertEquals(Lang.NL.energy["energy.check.overLimit"], BatteryShown.screen(Lang.NL, new, 9, false).statement)
    }

    @Test
    fun `the tenth screen is the limit question with Ja and Nee and no part and no hint`() {
        val s = BatteryShown.screen(Lang.NL, new, 9, false)
        assertTrue(s.tenth)
        assertNull(s.part)
        assertEquals(10, s.number)
        assertEquals(listOf(Lang.NL.energy["energy.check.yes"], Lang.NL.energy["energy.check.no"]), s.answers)
        assertEquals(StepSlot.NONE, BatteryShown.slot(s, false))
        assertEquals(StepSlot.FAILURE, BatteryShown.slot(s, true), "a failure still shows on the tenth screen")
        assertNull(BatteryShown.stored(new, 9))
        assertEquals(0, BatteryShown.stored(new.copy(overLimit = true), 9), "Ja is index 0")
        assertEquals(1, BatteryShown.stored(new.copy(overLimit = false), 9))
        assertEquals(true, BatteryShown.patch(new, 9, 0)?.overLimit)
        assertEquals(false, BatteryShown.patch(new, 9, 1)?.overLimit)
    }

    @Test
    fun `a tap sends only that statement`() {
        val patch = assertNotNull(BatteryShown.patch(new, 2, 3))
        assertEquals(mapOf("BODY_PAIN" to 3), patch.answers)
        assertNull(patch.overLimit)
    }

    @Test
    fun `a statement with an unknown key has no words no answers and still skips`() {
        val odd = new.copy(items = new.items.mapIndexed { i, it -> if (i == 0) it.copy(key = "BODY_NEW_ONE") else it })
        val s = BatteryShown.screen(Lang.NL, odd, 0, false)
        assertNull(s.statement, "never the raw key")
        assertFalse(s.known)
        assertEquals(StepSlot.NONE, BatteryShown.slot(s, false))
        assertFalse(s.next, "Sla over moves on")
    }

    @Test
    fun `the focused progress line reads the cue then progress then part then statement`() {
        val s = BatteryShown.screen(Lang.NL, new, 3, false)
        assertEquals("Opgeslagen. Vraag 4 van 10. Gevoel. Ik voelde me vandaag rustig vanbinnen.", BatteryShown.spoken(Lang.NL, s, true))
        assertEquals("Vraag 4 van 10. Gevoel. Ik voelde me vandaag rustig vanbinnen.", BatteryShown.spoken(Lang.NL, s, false))
    }

    // ---- words ----

    @Test
    fun `every metric of the contract has a sentence for both valences in the energy or the batteries words`() {
        for (lang in Lang.entries) for (m in EnergyMetric.entries.filter { it != EnergyMetric.UNKNOWN }) for (v in listOf(Valence.WORSE, Valence.BETTER)) {
            val sentence = assertNotNull(BatteryShown.patternSentence(lang, m, v, "bezoek"), "$lang $m $v")
            assertTrue("bezoek" in sentence, "the item fills the sentence: $sentence")
        }
    }

    @Test
    fun `the pattern sentence takes the energy words first and then the batteries words`() {
        assertEquals(
            Lang.NL.energy.fill("energy.patterns.FATIGUE_NEXT.WORSE", "item" to "x"),
            BatteryShown.patternSentence(Lang.NL, EnergyMetric.FATIGUE_NEXT, Valence.WORSE, "x"),
            "an old metric keeps its 0034 words",
        )
        assertEquals("De dag na x vulde je bij Lichaam meestal lager in.", BatteryShown.patternSentence(Lang.NL, EnergyMetric.BODY_NEXT, Valence.WORSE, "x"))
        assertNull(BatteryShown.patternSentence(Lang.NL, EnergyMetric.UNKNOWN, Valence.WORSE, "x"))
    }

    @Test
    fun `the empty insights line is the batteries one`() {
        assertEquals("Nog geen samenhang te zien. Leg vast wat je doet en vul lichaam, gevoel en hoofd in.", Lang.NL.batteries["battery.patterns.empty"])
    }

    @Test
    fun `the consent what the wipe what and the no Garmin line are the batteries words`() {
        assertEquals("battery.consent.what", EnergyText.consentParts.single { it.first == "energy.consent.h.what" }.second)
        for (lang in Lang.entries) {
            for ((_, text) in EnergyText.consentParts) assertTrue(EnergyText.wordOf(lang, text).isNotBlank(), text)
            assertEquals(lang.batteries["battery.wipe.what"], EnergyText.wipeWhat(lang))
            assertEquals(lang.batteries["battery.noGarmin"], EnergyText.noGarmin(lang))
        }
    }

    @Test
    fun `the sheet says the terms changed whenever the consent is an earlier one`() {
        assertTrue(EnergyText.termsChanged(EnergyConsentState.OUTDATED, null))
        assertTrue(EnergyText.termsChanged(EnergyConsentState.UNKNOWN, "energie-1"), "an earlier version accepted")
        assertFalse(EnergyText.termsChanged(EnergyConsentState.NONE, null), "a first consent is not a change")
        assertFalse(EnergyText.termsChanged(EnergyConsentState.CURRENT, "energie-2"))
        assertEquals("energie-2", EnergyText.CONSENT_VERSION)
    }

    @Test
    fun `an answer on its way is not drawn as stored`() {
        assertEquals(AnswerLook.STORED, BatteryShown.look(stored = true, pending = false))
        assertEquals(AnswerLook.PENDING, BatteryShown.look(stored = false, pending = true))
        assertEquals(AnswerLook.PLAIN, BatteryShown.look(stored = false, pending = false))
        assertTrue(BatteryShown.showsCheck(AnswerLook.STORED))
        assertFalse(BatteryShown.showsCheck(AnswerLook.PENDING), "the check arrives with the save")
        assertFalse(BatteryShown.showsCheck(AnswerLook.PLAIN))
    }

    @Test
    fun `the largest type is the cap of AX3 and up and not Grote letters`() {
        assertFalse(BatteryShown.largestType(20f), "default")
        assertFalse(BatteryShown.largestType(28f), "Grote letters (the AX1 floor)")
        assertTrue(BatteryShown.largestType(36.8f), "the AX3 cap")
    }
}
