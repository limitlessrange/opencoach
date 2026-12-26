package dev.opencoach.mobile

import dev.opencoach.mobile.api.AdviceReason
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AvailabilityStatus
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.PerformingWeek
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.api.WeekPush
import dev.opencoach.mobile.api.WeekSignal
import dev.opencoach.mobile.api.WeekVerdict
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CallText
import dev.opencoach.mobile.text.CijfersText
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.StrengthText
import dev.opencoach.mobile.text.VerloopText
import dev.opencoach.mobile.text.WeekKind
import dev.opencoach.mobile.text.WeekText
import dev.opencoach.mobile.text.WordWeight
import dev.opencoach.mobile.text.plain
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0020 "Fitter of voorzichtig": the backend's contract fixtures (docs/adr/0020-fixtures), words of section 7, NL and EN. */
class WeekTextTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private fun status(json: String) = ApiJson.decodeFromString<Status>(json)

    private val fitter = status(Fixtures.adr20StatusFitter)
    private val stable = status(Fixtures.adr20StatusStable)
    private val watch = status(Fixtures.adr20StatusWatch)
    private val early = status(Fixtures.adr20StatusEarlyWatch)
    private val new = status(Fixtures.adr20StatusNew)

    @Test
    fun `every 0020 and regenerated 0014 fixture decodes strictly with no unknown code`() {
        val all = listOf(
            Fixtures.adr20StatusFitter, Fixtures.adr20StatusStable, Fixtures.adr20StatusWatch, Fixtures.adr20StatusEarlyWatch, Fixtures.adr20StatusNew,
            Fixtures.adrT1GoodDay, Fixtures.adrT2NightMissing, Fixtures.adrT2NightPending, Fixtures.adrT3New, Fixtures.adrT4MorningHealing,
            Fixtures.adrT5Evening, Fixtures.adrT5EveningBusy, Fixtures.adrT6AfterSession, Fixtures.adrT7NoTraining, Fixtures.adrT8FeelHigher, Fixtures.adrT8FeelLower,
        )
        all.forEach { json ->
            val s = strict.decodeFromString<Status>(json)
            val week = assertNotNull(s.performing.week)
            assertEquals(6, week.evidence.size)
            assertTrue(week.evidence.none { it.signal == WeekSignal.UNKNOWN || it.push == WeekPush.UNKNOWN })
            assertTrue(week.verdict != WeekVerdict.UNKNOWN)
            assertTrue(week.early?.evidence?.let { it.size == 6 } ?: true)
            assertEquals(8, s.weeks.size)
            assertTrue(s.weeks.none { it.fitness == WeekVerdict.UNKNOWN })
            assertTrue(s.verdict.call.reasons.none { it.code == CallReasonCode.UNKNOWN })
        }
    }

    @Test
    fun `the strength hold fixture decodes with its own advice id and WEEK_CAREFUL`() {
        val o = strict.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold)
        assertTrue(o.advice.isNotEmpty())
        assertTrue(o.advice.all { it.reason == AdviceReason.WEEK_CAREFUL && it.part == null && it.id.startsWith("HOLD_WEEK:") })
    }

    @Test
    fun `unknown week codes decode to UNKNOWN and render nothing`() {
        val json = Fixtures.adr20StatusWatch.replace("\"verdict\" : \"WATCH\"", "\"verdict\" : \"CALM\"").replace("\"RESTING_HR\", \"LOAD\"", "\"SOMETHING\", \"LOAD\"")
        val s = ApiJson.decodeFromString<Status>(json)
        assertEquals(WeekVerdict.UNKNOWN, s.performing.week?.verdict)
        assertNull(WeekText.todayRow(s, Lang.NL))
        val reason = s.verdict.call.reasons.first { it.code == CallReasonCode.WEEK_CAREFUL }
        assertEquals("Pas deze week op jezelf (veel belasting)", WeekText.reasonLine(reason.copy(signals = listOf(WeekSignal.UNKNOWN, WeekSignal.LOAD)), Lang.NL))
    }

    // ---- The Today row (D27) ----

    @Test
    fun `Today row says the settled verdict as one line in NL`() {
        assertEquals("Je wordt fitter.", WeekText.todayRow(fitter, Lang.NL)?.text)
        assertEquals("Je conditie blijft op peil.", WeekText.todayRow(stable, Lang.NL)?.text)
        assertEquals("Pas deze week op jezelf.", WeekText.todayRow(watch, Lang.NL)?.text)
        assertEquals("Fitter of voorzichtig: Je wordt fitter.", WeekText.todayRow(fitter, Lang.NL)?.spoken)
    }

    @Test
    fun `Today row says the settled verdict as one line in EN`() {
        assertEquals("You're getting fitter.", WeekText.todayRow(fitter, Lang.EN)?.text)
        assertEquals("Your fitness is holding steady.", WeekText.todayRow(stable, Lang.EN)?.text)
        assertEquals("Take it easier this week.", WeekText.todayRow(watch, Lang.EN)?.text)
        assertEquals("Fitter or careful: Take it easier this week.", WeekText.todayRow(watch, Lang.EN)?.spoken)
    }

    @Test
    fun `an early warning replaces the settled sentence and is never stacked`() {
        assertEquals(WeekVerdict.STABLE, early.performing.week?.verdict)
        assertEquals("Je laatste 7 dagen: pas op jezelf.", WeekText.todayRow(early, Lang.NL)?.text)
        assertEquals("Your last 7 days: take it easier.", WeekText.todayRow(early, Lang.EN)?.text)
        assertEquals(WeekKind.EARLY, WeekText.sentence(early.performing.week, Lang.NL)?.kind)
    }

    @Test
    fun `Today row is hidden while Today is learning but the null lines exist for the page`() {
        assertTrue(new.learning.active)
        assertNull(WeekText.todayRow(new, Lang.NL))
        val s = WeekText.sentence(new.performing.week, Lang.NL)
        assertEquals(WeekKind.LEARNING, s?.kind)
        assertEquals("Weekoordeel: 0 van 56 dagen.", s?.head)
        assertEquals("Weekly verdict: 0 of 56 days.", WeekText.sentence(new.performing.week, Lang.EN)?.head)
        assertEquals("Het vergelijkt 4 weken met de 4 weken ervoor, dus het heeft 8 weken nodig.", s?.tail)
    }

    @Test
    fun `LEARNING shows progress and NO_DATA says too few readings`() {
        val learning = new.copy(learning = new.learning.copy(active = false))
        val progress = learning.performing.week?.copy(availability = learning.performing.week.availability.copy(have = 41))
        assertEquals("Weekoordeel: 41 van 56 dagen.", WeekText.sentence(progress, Lang.NL)?.head)
        val noData = learning.performing.week?.copy(availability = learning.performing.week.availability.copy(status = AvailabilityStatus.NO_DATA, have = null, need = null, unit = null))
        assertEquals("Weekoordeel: te weinig metingen.", WeekText.sentence(noData, Lang.NL)?.head)
        assertEquals("Weekly verdict: too few readings.", WeekText.sentence(noData, Lang.EN)?.head)
        assertEquals("Het oordeelt pas als minstens 3 van rusthartslag, HRV, belasting en herstelde ochtenden genoeg metingen hebben.", WeekText.sentence(noData, Lang.NL)?.tail)
        assertEquals("It only judges once at least 3 of resting heart rate, HRV, load and recovered mornings have enough readings.", WeekText.sentence(noData, Lang.EN)?.tail)
        assertEquals("Weekoordeel: te weinig metingen.", WeekText.todayRow(learning.copy(performing = learning.performing.copy(week = noData)), Lang.NL)?.text)
    }

    @Test
    fun `no week at all hides the row and the page`() {
        val none = fitter.copy(performing = fitter.performing.copy(week = null))
        assertNull(WeekText.todayRow(none, Lang.NL))
        assertNull(WeekText.page(none, Lang.NL))
        assertEquals("Je weekoordeel kon niet geladen worden.", WeekText.error(Lang.NL))
        assertEquals("Your weekly verdict could not be loaded.", WeekText.error(Lang.EN))
    }

    @Test
    fun `every Today row string fits 35 characters`() {
        listOf(fitter, stable, watch, early).forEach { s ->
            listOf(Lang.NL, Lang.EN).forEach { lang -> assertTrue((WeekText.todayRow(s, lang)?.text?.length ?: 0) <= 35, "${lang} ${WeekText.todayRow(s, lang)?.text}") }
        }
    }

    @Test
    fun `Today's Presteren line drops the VO2 tail`() {
        // A MORNING status with a vo2max direction (the 0020 fixtures are AFTER_SESSION and would make this vacuous).
        val morning = status(Fixtures.status).let { it.copy(performing = it.performing.copy(week = fitter.performing.week)) }
        val vo2 = assertNotNull(morning.performing.fitness.vo2max)
        assertNotNull(vo2.direction)
        val today = StatusText.today(morning, Lang.NL)
        assertFalse(today.answers[0].line.plain().contains("conditie"))
        assertTrue(StatusText.performing(morning, Lang.NL) { true }.line.plain().contains("conditie"))
        assertEquals("Je wordt fitter.", today.week?.text)
    }

    @Test
    fun `unknown verdict push and signal are lenient`() {
        val week = assertNotNull(fitter.performing.week)
        val unknownVerdict = fitter.copy(performing = fitter.performing.copy(week = week.copy(verdict = WeekVerdict.UNKNOWN, signals = listOf(WeekSignal.LOAD))))
        assertNull(WeekText.todayRow(unknownVerdict, Lang.NL))
        val page = assertNotNull(WeekText.page(unknownVerdict, Lang.NL))
        assertEquals("", page.head)
        assertEquals("", page.tail)
        assertEquals(6, page.evidence.size)
        assertEquals(8, page.weeks.size)
        val row = WeekText.evidenceRow(week.evidence[2].copy(push = WeekPush.UNKNOWN, valence = dev.opencoach.mobile.api.Valence.WORSE), Lang.NL)
        assertEquals("neutraal", row.push)
        assertEquals(WordWeight.MUTED, row.pushWeight)
        val skipped = unknownVerdict.copy(performing = unknownVerdict.performing.copy(week = week.copy(evidence = week.evidence + week.evidence[0].copy(signal = WeekSignal.UNKNOWN))))
        assertEquals(6, WeekText.page(skipped, Lang.NL)?.evidence?.size)
    }

    // ---- The page (D28) ----

    @Test
    fun `the fitter page names the signals and counts six rows`() {
        val p = assertNotNull(WeekText.page(fitter, Lang.NL))
        assertEquals("Je wordt fitter.", p.head)
        assertEquals("Vooral door hogere VO2 max en lagere rusthartslag.", p.tail)
        assertEquals("Vorige week · 16 – 22 nov", p.range)
        assertEquals(listOf("VO2 max", "Fitnessleeftijd", "Rusthartslag", "HRV", "Belasting", "Herstelde ochtenden"), p.evidence.map { it.name })
        assertEquals("van 52 naar 53,5 in 12 weken", p.evidence[0].text)
        assertEquals("+", p.evidence[0].mark)
        assertEquals("richting fitter", p.evidence[0].push)
        assertEquals("nog niet genoeg metingen", p.evidence[1].text)
        assertTrue(p.evidence[1].muted)
        assertNull(p.evidence[1].mark)
        assertNull(p.evidence[1].push)
        assertEquals("gemiddeld 52 bpm over 4 weken, de 4 weken ervoor 55,1", p.evidence[2].text)
        assertEquals("gemiddeld 57,8 ms over 4 weken, de 4 weken ervoor 51,6", p.evidence[3].text)
        assertEquals("0,48× je gemiddelde week, telt boven 1,3×", p.evidence[4].text)
        assertEquals("371 in 7 dagen, 777 in een gemiddelde week", p.evidence[4].detail)
        assertEquals("neutraal", p.evidence[4].push)
        assertEquals(WordWeight.MUTED, p.evidence[4].pushWeight)
        assertEquals("7 van 7 ochtenden hersteld", p.evidence[5].text)
        assertEquals("+ in je voordeel · − in je nadeel", p.key)
        assertEquals("De laatste 8 weken", p.weeksTitle)
        assertEquals("Wat meetelt", p.evidenceTitle)
        assertEquals("jij tegenover jezelf", p.evidenceSub)
    }

    @Test
    fun `the fitter page in EN`() {
        val p = assertNotNull(WeekText.page(fitter, Lang.EN))
        assertEquals("You're getting fitter.", p.head)
        assertEquals("Mostly because of higher VO2 max and lower resting heart rate.", p.tail)
        assertEquals("Last week · 16 – 22 Nov", p.range)
        assertEquals("from 52 to 53.5 in 12 weeks", p.evidence[0].text)
        assertEquals("not enough readings yet", p.evidence[1].text)
        assertEquals("52 bpm on average over 4 weeks, 55.1 the 4 weeks before", p.evidence[2].text)
        assertEquals("0.48× your average week, counts above 1.3×", p.evidence[4].text)
        assertEquals("371 in 7 days, 777 in an average week", p.evidence[4].detail)
        assertEquals("7 of 7 mornings recovered", p.evidence[5].text)
        assertEquals("+ in your favour · − against you", p.key)
        assertEquals("Fitter or careful", p.title)
        assertEquals("What counts", p.evidenceTitle)
        assertEquals("you against yourself", p.evidenceSub)
        assertEquals("The last 8 weeks", p.weeksTitle)
    }

    @Test
    fun `the stable page says the numbers point no clear way`() {
        val p = assertNotNull(WeekText.page(stable, Lang.NL))
        assertEquals("Je conditie blijft op peil.", p.head)
        assertEquals("Je cijfers wijzen niet duidelijk één kant op.", p.tail)
        assertEquals("Your numbers don't clearly point one way.", WeekText.page(stable, Lang.EN)?.tail)
        assertTrue(p.evidence.filter { !it.muted }.all { it.push == "neutraal" && it.mark == null })
    }

    @Test
    fun `the key of the marks shows only when a row has a mark`() {
        assertNull(assertNotNull(WeekText.page(stable, Lang.NL)).key, "no mark in any row: no key")
        assertNull(assertNotNull(WeekText.page(stable, Lang.EN)).key)
        assertEquals("+ in je voordeel · − in je nadeel", assertNotNull(WeekText.page(watch, Lang.NL)).key)
        assertEquals("+ in je voordeel · − in je nadeel", assertNotNull(WeekText.page(fitter, Lang.NL)).key)
    }

    @Test
    fun `the watch page marks what works against you and says why`() {
        val p = assertNotNull(WeekText.page(watch, Lang.NL))
        assertEquals("Pas deze week op jezelf.", p.head)
        assertEquals("Vooral door hogere rusthartslag en veel belasting.", p.tail)
        assertEquals("−", p.evidence[2].mark)
        assertEquals("richting voorzichtig", p.evidence[2].push)
        assertEquals("−", p.evidence[4].mark)
        assertEquals("1,41× je gemiddelde week, telt boven 1,3×", p.evidence[4].text)
        assertEquals("2 van 7 ochtenden hersteld", p.evidence[5].text)
        assertEquals("Rusthartslag: gemiddeld 59,3 bpm over 4 weken, de 4 weken ervoor 54,1. Richting voorzichtig.", p.evidence[2].spoken)
        assertEquals("Belasting: 1,41× je gemiddelde week, telt boven 1,3×, 1.490 in 7 dagen, 1.057 in een gemiddelde week. Richting voorzichtig.", p.evidence[4].spoken)
    }

    @Test
    fun `the early page shows the early evaluation and its own range`() {
        val p = assertNotNull(WeekText.page(early, Lang.NL))
        assertEquals("Je laatste 7 dagen: pas op jezelf.", p.head)
        assertEquals("Vooral door veel belasting en weinig herstelde ochtenden.", p.tail)
        assertEquals("Elke maandag komt het oordeel over de week ervoor. Is voorzichtigheid nodig, dan zie je dat ook midden in de week.", p.cadence)
        assertEquals("1 van 7 ochtenden hersteld", p.evidence[5].text)
        assertEquals("−", p.evidence[5].mark)
        assertEquals("Laatste 7 dagen · 23 – 29 nov", p.range)
        assertEquals("Last 7 days · 23 – 29 Nov", WeekText.page(early, Lang.EN)?.range)
        // early.evidence, not evidence: the early LOAD is 1.66 (W15: a strong LOAD row uses the plain row.LOAD words).
        assertEquals("1,66× je gemiddelde week, telt boven 1,3×", p.evidence[4].text)
        assertEquals("1.66× your average week, counts above 1.3×", WeekText.page(early, Lang.EN)?.evidence?.get(4)?.text)
        assertEquals("Fitnessleeftijd", p.evidence[1].name)
        assertEquals("34 jaar · vergelijken kan na 12 weken meten", p.evidence[1].text)
        assertEquals("34 years · comparison after 12 weeks of data", WeekText.page(early, Lang.EN)?.evidence?.get(1)?.text)
        assertEquals("−", p.evidence[4].mark)
        assertEquals("Fitness age: 34 years · comparison after 12 weeks of data. Not counted.", WeekText.page(early, Lang.EN)?.evidence?.get(1)?.spoken)
    }

    @Test
    fun `an unjudged row holds back fitter when its valence is worse`() {
        val base = assertNotNull(fitter.performing.week).evidence[0]
        val blocking = base.copy(direction = dev.opencoach.mobile.api.TrendDirection.DOWN, valence = dev.opencoach.mobile.api.Valence.WORSE, push = WeekPush.NONE, now = 46.1, then = 47.2)
        val row = WeekText.evidenceRow(blocking, Lang.NL)
        assertEquals("houdt fitter tegen", row.push)
        assertEquals("−", row.mark)
        assertEquals("holds back fitter", WeekText.evidenceRow(blocking, Lang.EN).push)
    }

    @Test
    fun `muted rows say what they have and what they lack`() {
        val vo2 = assertNotNull(fitter.performing.week).evidence[0]
        val nowOnly = vo2.copy(then = null, direction = null, valence = null, push = WeekPush.NONE, judged = false)
        assertEquals("53,5 · nog te weinig om te vergelijken", WeekText.evidenceRow(nowOnly, Lang.NL).text)
        assertEquals("53.5 · too little to compare yet", WeekText.evidenceRow(nowOnly, Lang.EN).text)
        val rhr = assertNotNull(fitter.performing.week).evidence[2].copy(then = null, direction = null, valence = null, push = WeekPush.NONE, judged = false)
        assertEquals("52 bpm · nog te weinig om te vergelijken", WeekText.evidenceRow(rhr, Lang.NL).text)
        val hrv = assertNotNull(fitter.performing.week).evidence[3].copy(then = null, direction = null, valence = null, push = WeekPush.NONE, judged = false)
        assertEquals("57,8 ms · nog te weinig om te vergelijken", WeekText.evidenceRow(hrv, Lang.NL).text)
        val rec = assertNotNull(fitter.performing.week).evidence[5].copy(now = 2.0, of = 3, judged = false)
        assertEquals("2 van 3 ochtenden hersteld · te weinig om te tellen", WeekText.evidenceRow(rec, Lang.NL).text)
        assertEquals("2 of 3 mornings recovered · too few to count", WeekText.evidenceRow(rec, Lang.EN).text)
        assertEquals("nog niet genoeg metingen", WeekText.evidenceRow(rec.copy(of = 0, now = 0.0), Lang.NL).text)
        assertEquals("telt niet mee", dev.opencoach.mobile.i18n.NlWeek.rowNotCounted)
        assertEquals("Rusthartslag: 52 bpm · nog te weinig om te vergelijken. Telt niet mee.", WeekText.evidenceRow(rhr, Lang.NL).spoken)
    }

    @Test
    fun `the last 8 weeks list the words newest first`() {
        val rows = WeekText.page(watch, Lang.NL)?.weeks.orEmpty()
        assertEquals(8, rows.size)
        assertEquals(listOf("Deze week", "Vorige week", "Week 46", "Week 45", "Week 44", "Week 43", "Week 42", "Week 41"), rows.map { it.label })
        assertEquals("loopt nog", rows[0].word)
        assertEquals(WordWeight.MUTED, rows[0].weight)
        assertEquals("voorzichtig", rows[1].word)
        assertEquals(WordWeight.STRONG, rows[1].weight)
        assertEquals("op peil", rows[7].word)
        assertEquals(WordWeight.REGULAR, rows[7].weight)
        assertEquals("Deze week, 23 – 29 nov: loopt nog", rows[0].spoken)
        val f = WeekText.page(fitter, Lang.NL)?.weeks.orEmpty()
        assertEquals("fitter", f[1].word)
        assertEquals("voorzichtig", f[2].word)
        assertEquals("op peil", f[3].word)
        val en = WeekText.page(early, Lang.EN)?.weeks.orEmpty()
        assertEquals("careful", en[0].word)
        assertEquals("steady", en[1].word)
    }

    // ---- Verloop (D29) ----

    @Test
    fun `Verloop shows the week word with a null current week as in progress and a null past week as a dash`() {
        val w = VerloopText.weeks(fitter, Lang.NL)
        assertEquals(listOf("loopt nog", "fitter", "voorzichtig", "op peil"), w.map { it.word.text })
        assertEquals(WordWeight.MUTED, w[0].word.weight)
        assertEquals(WordWeight.STRONG, w[1].word.weight)
        assertEquals("weekoordeel: fitter", w[1].word.spoken)
        assertEquals("weekoordeel: loopt nog", w[0].word.spoken)
        val past = fitter.copy(weeks = fitter.weeks.map { if (it.from == "2026-11-16") it.copy(fitness = null) else it })
        val dash = VerloopText.weeks(past, Lang.NL)[1].word
        assertEquals("—", dash.text)
        assertEquals("geen weekoordeel", dash.spoken)
        assertEquals("op peil", VerloopText.weeks(stable, Lang.NL)[1].word.text)
        assertEquals("steady", VerloopText.weeks(stable, Lang.EN)[1].word.text)
        assertEquals("careful", VerloopText.weeks(early, Lang.EN)[0].word.text)
        assertEquals("weekly verdict: careful", VerloopText.weeks(early, Lang.EN)[0].word.spoken)
        assertEquals("no weekly verdict", VerloopText.weeks(past, Lang.EN)[1].word.spoken)
        assertEquals("in progress", VerloopText.weeks(fitter, Lang.EN)[0].word.text)
        assertEquals("dezelfde drie antwoorden en je weekoordeel", dev.opencoach.mobile.i18n.NlV3.perWeekSub)
        assertEquals("the same three answers and your weekly verdict", dev.opencoach.mobile.i18n.EnV3.perWeekSub)
    }

    // ---- Call reasons, because, Kracht (D30) ----

    @Test
    fun `the week reasons read as lead plus signals in NL and EN`() {
        val careful = watch.verdict.call.reasons.first { it.code == CallReasonCode.WEEK_CAREFUL }
        assertEquals("Pas deze week op jezelf (hogere rusthartslag en veel belasting)", CallText.reason(careful, watch.verdict.call.level, watch.date, Lang.NL))
        assertEquals("Take it easier this week (higher resting heart rate and a lot of load)", CallText.reason(careful, watch.verdict.call.level, watch.date, Lang.EN))
        val earlyReason = early.verdict.call.reasons.first { it.code == CallReasonCode.WEEK_CAREFUL }
        assertTrue(earlyReason.early)
        assertEquals("Je laatste 7 dagen: pas op jezelf (veel belasting en weinig herstelde ochtenden)", CallText.reason(earlyReason, early.verdict.call.level, early.date, Lang.NL))
        assertEquals("Your last 7 days: take it easier (a lot of load and few recovered mornings)", CallText.reason(earlyReason, early.verdict.call.level, early.date, Lang.EN))
        val fit = fitter.verdict.call.reasons.first { it.code == CallReasonCode.WEEK_FITTER }
        assertEquals("Je wordt fitter (hogere VO2 max en lagere rusthartslag)", CallText.reason(fit, fitter.verdict.call.level, fitter.date, Lang.NL))
        assertEquals("You're getting fitter (higher VO2 max and lower resting heart rate)", CallText.reason(fit, fitter.verdict.call.level, fitter.date, Lang.EN))
        assertTrue(CallText.reasons(watch.verdict.call, watch.date, Lang.NL).any { it.startsWith("Pas deze week op jezelf") })
    }

    @Test
    fun `the because line names the week as a mover with the load mark`() {
        val settled = assertNotNull(StatusText.because(watch, Lang.NL))
        assertTrue(settled.plain().startsWith("Vooral door je laatste weken en "))
        assertEquals(Mark.LOAD, settled.first { it.mark != null }.mark)
        val earlyBecause = StatusText.because(early, Lang.NL)?.plain()
        assertTrue(earlyBecause?.endsWith(" en je laatste dagen.") == true)
        assertTrue(StatusText.because(early, Lang.EN)?.plain()?.contains(" and your last few days.") == true)
        assertTrue(StatusText.because(watch, Lang.EN)?.plain()?.contains("your recent weeks and ") == true)
    }

    @Test
    fun `WEEK_FITTER is never a mover`() {
        val fit = fitter.verdict.call.reasons.first { it.code == CallReasonCode.WEEK_FITTER }
        assertNull(StatusText.mover(fit, fitter, Lang.NL))
    }

    @Test
    fun `the week hold line reads as stay at the weight and watch yourself`() {
        val o = strict.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold)
        val rdl = o.advice.first { it.exerciseKey == "DEADLIFT.ROMANIAN_DEADLIFT" }
        val nl = StrengthText.advice(rdl, Lang.NL)
        assertEquals("Blijf op 30 kg: pas deze week op jezelf", nl.change)
        assertEquals("Stay at 30 kg: take it easier this week", StrengthText.advice(rdl, Lang.EN).change)
        assertEquals("HOLD_WEEK:DEADLIFT.ROMANIAN_DEADLIFT:${rdl.activityId}", nl.id)
        assertEquals("Romanian deadlift: blijf op 30 kg", StrengthText.todayPreview(StrengthOverview(advice = listOf(rdl)), Lang.NL))
    }

    @Test
    fun `a part hold keeps its own words`() {
        val o = strict.decodeFromString<StrengthOverview>(Fixtures.adrBodyStrengthHold)
        val part = o.advice.first { it.part != null }
        assertTrue(StrengthText.advice(part, Lang.NL).change.startsWith("Blijf op "))
        assertFalse(StrengthText.advice(part, Lang.NL).change.contains("pas deze week"))
    }

    @Test
    fun `Fitnessleeftijd is Garmin's name in Alle cijfers`() {
        assertEquals("Fitnessleeftijd", dev.opencoach.mobile.i18n.NlV3.fitnessAge)
        assertEquals("Fitness age", dev.opencoach.mobile.i18n.EnV3.fitnessAge)
    }

    @Test
    fun `the week sentence of a null week verdict is empty for an OK status`() {
        val week = PerformingWeek(verdict = null)
        assertNull(WeekText.sentence(week, Lang.NL))
    }

    // ---- W17: the Alle cijfers receipt ----

    @Test
    fun `the receipt counts only the reasons that bind the level and not the week`() {
        // early-watch: base GO, LOAD_HIGH caps at EASY, WEEK_CAREFUL caps at NORMAL, the call is EASY: one signal.
        val nl = assertNotNull(CijfersText.receipt(early, Lang.NL))
        assertTrue(nl.cap.endsWith(" Eén signaal maakt het Rustige dag."), nl.cap)
        val en = assertNotNull(CijfersText.receipt(early, Lang.EN))
        assertTrue(en.cap.endsWith(" One signal makes it Easy day."), en.cap)
    }

    @Test
    fun `the receipt ignores a limit that does not bind the final level`() {
        val call = early.verdict.call
        val extra = dev.opencoach.mobile.api.CallReason(CallReasonCode.ENERGY_LOW, dev.opencoach.mobile.api.ReasonEffect.LIMITS, cap = dev.opencoach.mobile.api.CallLevel.NORMAL)
        val s = early.copy(verdict = early.verdict.copy(call = call.copy(reasons = call.reasons + extra)))
        assertTrue(assertNotNull(CijfersText.receipt(s, Lang.NL)).cap.endsWith(" Eén signaal maakt het Rustige dag."))
    }

    @Test
    fun `the receipt names the weekly verdict when it alone binds the level`() {
        val call = early.verdict.call
        val onlyWeek = call.copy(
            level = dev.opencoach.mobile.api.CallLevel.NORMAL,
            reasons = call.reasons.filter { it.code == CallReasonCode.WEEK_CAREFUL || it.code == CallReasonCode.READINESS },
        )
        val s = early.copy(verdict = early.verdict.copy(call = onlyWeek, baseLevel = dev.opencoach.mobile.api.CallLevel.GO))
        val nl = assertNotNull(CijfersText.receipt(s, Lang.NL))
        assertTrue(nl.cap.endsWith(" Je weekoordeel maakt het Gewone dag."), nl.cap)
        assertFalse(nl.cap.contains("signaal"))
        val en = assertNotNull(CijfersText.receipt(s, Lang.EN))
        assertTrue(en.cap.endsWith(" Your weekly verdict makes it Normal day."), en.cap)
    }

    // ---- D29 / W18 ----

    @Test
    fun `a Verloop row is one spoken label with the week word last`() {
        val rows = VerloopText.weeks(fitter, Lang.NL)
        assertTrue(rows[1].spoken.startsWith("Vorige week, 16 – 22 nov: "), rows[1].spoken)
        assertTrue(rows[1].spoken.endsWith(", weekoordeel: fitter"), rows[1].spoken)
        assertTrue(rows[0].spoken.endsWith(", weekoordeel: loopt nog"), rows[0].spoken)
        val unknown = fitter.copy(weeks = fitter.weeks.map { if (it.from == "2026-11-16") it.copy(fitness = WeekVerdict.UNKNOWN) else it })
        val row = VerloopText.weeks(unknown, Lang.NL)[1]
        assertEquals("—", row.word.text)
        assertFalse(row.spoken.contains("weekoordeel"))
        assertEquals("Vorige week, 16 – 22 nov", WeekText.page(unknown, Lang.NL)?.weeks?.get(1)?.spoken)
    }

    @Test
    fun `Kracht reads no heavier weights when every open advice is a hold`() {
        val o = strict.decodeFromString<StrengthOverview>(Fixtures.adr20StrengthWeekHold)
        assertTrue(o.advice.all { it.kind == dev.opencoach.mobile.api.AdviceKind.HOLD })
        assertEquals("Voor nu geen zwaarder gewicht." to "", StrengthText.lede(o, Lang.NL))
        assertEquals("No heavier weights for now." to "", StrengthText.lede(o, Lang.EN))
    }
}
