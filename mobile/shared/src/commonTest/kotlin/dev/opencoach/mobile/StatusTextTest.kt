package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AvailabilityStatus
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.Lead
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.Healing
import dev.opencoach.mobile.api.HealingState
import dev.opencoach.mobile.api.LeadDomain
import dev.opencoach.mobile.api.NightStatus
import dev.opencoach.mobile.api.Phase
import dev.opencoach.mobile.api.SleepStressState
import dev.opencoach.mobile.api.SpotDay
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.JargonCounter
import dev.opencoach.mobile.text.CijfersText
import dev.opencoach.mobile.text.Domain
import dev.opencoach.mobile.text.HealingText
import dev.opencoach.mobile.text.Jargon
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.TrendModel
import dev.opencoach.mobile.text.VerloopText
import dev.opencoach.mobile.text.plain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Design v3 Vandaag copy (system.md §9) from the ADR 0014 fixtures (stub scenarios T1–T8), NL and EN. */
class StatusTextTest {
    private fun status(json: String) = ApiJson.decodeFromString<Status>(json)
    private val NB = Char(0xA0).toString()

    private val morning = status(Fixtures.status)

    @Test
    fun `every status fixture decodes and the codes come through`() {
        val all = listOf(
            Fixtures.status, Fixtures.statusGood, Fixtures.statusWait, Fixtures.statusMissing, Fixtures.statusNew, Fixtures.statusEvening,
            Fixtures.statusAfter, Fixtures.statusRest, Fixtures.statusNotraining, Fixtures.statusFeelHigher, Fixtures.statusFeelLower,
            Fixtures.statusSpots,
        ).map(::status)
        assertEquals(LeadDomain.RECOVERY, all[0].verdict.lead.domain)
        assertEquals(NightStatus.PENDING, all[2].night.status)
        assertEquals(AvailabilityStatus.NOT_IN_YET, all[2].recovery.availability.status)
        assertEquals(Phase.EVENING, all[5].phase)
        assertEquals(HealingState.ON_TRACK, all[0].recovery.spots[0].healingState)
        assertEquals(HealingState.IMPROVING, all[0].recovery.spots[1].healingState)
        assertEquals(LeadDomain.FEEL, all[10].verdict.lead.domain)
        assertEquals(LeadDomain.BODY, all[11].verdict.lead.domain)
        assertEquals(3, all[11].recovery.spots.size)
    }

    @Test
    fun `unknown codes and fields decode to UNKNOWN instead of failing`() {
        val s = status(Fixtures.status.replace("\"SHORT\"", "\"CALM\"").replace("\"ON_TRACK\"", "\"HEALING\"").replace("\"date\": \"2026-11-22\"", "\"date\": \"2026-11-22\", \"newField\": 1"))
        assertEquals(SleepStressState.UNKNOWN, s.sleepStress.state)
        assertEquals(HealingState.UNKNOWN, s.recovery.spots[0].healingState)
        // An unknown word code renders no word: the answer falls back to the raw value, the spot line to no word.
        assertEquals("6${NB}u${NB}12", StatusText.sleep(s, Lang.NL) { true }.word)
        assertNull(StatusText.healLine(s.recovery.spots[0], Lang.NL).word)
    }

    @Test
    fun `morning verdict reads the lead domain's word and the call's verb`() {
        val t = StatusText.today(morning, Lang.NL)
        val v = t.verdict
        assertEquals(2, v.stair.step)
        assertEquals("Rustige dag", v.stair.word)
        assertEquals("Advies: Rustige dag, stap 2 van 4", v.stair.a11y)
        assertEquals("Zondag 22 november", v.topBold)
        assertEquals("66", v.readinessValue)
        assertEquals("Je lijf is nog bezig met zaterdag.", v.sentence1)
        assertEquals("Beweeg vandaag licht.", v.sentence2)
        assertEquals("Vooral door lagere HRV en zwaar basketbal zaterdag.", v.because?.plain())
        assertEquals(listOf(Mark.HRV, Mark.LOAD), v.because?.mapNotNull { it.mark })
        assertEquals(listOf("Past" to "Yoga, een wandeling", "Liever niet" to "Basketbal, zolang je rechter bovenste kuit stijf is"), v.fits.map { it.label to it.text.plain() })
        assertNull(v.note)
        assertEquals(
            "Advies: Rustige dag, stap 2 van 4. Je lijf is nog bezig met zaterdag. Beweeg vandaag licht. Presteren: Je bouwt op. Herstel: Nog bezig. Slaap en stress: Korte slaap.",
            v.spoken,
        )
        val en = StatusText.today(morning, Lang.EN).verdict
        assertEquals("Your body is still recovering from Saturday.", en.sentence1)
        assertEquals("Move lightly today.", en.sentence2)
        assertEquals("Mostly because of lower HRV and hard basketball Saturday.", en.because?.plain())
    }

    @Test
    fun `the three answers carry one word each and the key number bold`() {
        val (p, r, s) = StatusText.today(morning, Lang.NL).answers
        assertEquals("Je bouwt op", p.word)
        // ADR 0020 D27: Vandaag drops the VO2 tail (the week row says it); the Presteren page keeps it.
        assertEquals("4 trainingen, iets meer dan je normale week.", p.line.plain())
        assertEquals("4 trainingen, iets meer dan je normale week. Je conditie blijft gelijk.", StatusText.performing(morning, Lang.NL) { true }.line.plain())
        assertTrue(p.line.first().bold)
        assertEquals("Nog bezig", r.word)
        assertEquals("HRV 46${NB}ms (hoe soepel je hart varieert in je slaap): onder je normaal.", r.line.plain())
        assertEquals("Korte slaap", s.word)
        assertEquals("6${NB}u${NB}12, 1${NB}u${NB}18 korter dan je lijf vroeg. Stress tot nu toe laag.", s.line.plain())
        assertEquals("Herstel: Nog bezig. HRV 46${NB}ms (hoe soepel je hart varieert in je slaap): onder je normaal.", r.spoken)
        assertIs<TrendModel.LoadBars>(p.trend).also { assertEquals(6, it.values.size); assertEquals(400.0, it.low) }
        assertIs<TrendModel.HrvLine>(r.trend).also { assertFalse(it.pending) }
        assertIs<TrendModel.SleepBars>(s.trend).also { assertEquals(450.0, it.need) }
        assertEquals("Deze week tot nu toe: 4 trainingen en 3 rustdagen. Rustdagen tellen mee.", p.wideExtra?.plain())
        val en = StatusText.today(morning, Lang.EN).answers
        assertEquals("4 workouts, a bit more than your usual week.", en[0].line.plain())
        assertEquals("6${NB}h${NB}12, 1${NB}h${NB}18 less than your body asked for. Stress so far low.", en[2].line.plain())
    }

    @Test
    fun `jargon drops from the line once the device counter says so`() {
        val r = StatusText.recovery(morning, Lang.NL) { false }
        assertEquals("HRV 46${NB}ms: onder je normaal.", r.line.plain())
    }

    @Test
    fun `the healing line shows two spots in served order with their words`() {
        val h = StatusText.healing(morning, Lang.NL)
        assertEquals(2, h.lines.size)
        val calf = h.lines[0]
        assertEquals("Rechter bovenste kuit", calf.name)
        assertEquals("dag${NB}4", calf.day)
        assertEquals("Op schema", calf.word)
        assertEquals("Gisteren iets beter. Bij jou meestal weg na 5–6 dagen.", calf.sentence)
        // Day 1..6: four days so far, then the usual end days 5 and 6.
        assertEquals(6, calf.cells.size)
        assertTrue(calf.cells[3].today && calf.cells[3].pending)
        assertEquals(listOf(false, false, false, false, true, true), calf.cells.map { it.usual })
        assertEquals("Gaat beter", h.lines[1].word)
        assertEquals("Gisteren iets beter. De 1e keer dat we dit volgen.", h.lines[1].sentence)
        assertNull(h.more)
        val three = StatusText.healing(status(Fixtures.statusSpots), Lang.NL)
        assertEquals("en 1 andere: rechter zijkant schouder", three.more)
        assertTrue(StatusText.healing(status(Fixtures.statusSpots), Lang.EN).more!!.startsWith("and 1 more: "))
    }

    @Test
    fun `the question strip counts energy and each unanswered spot`() {
        val strip = StatusText.strip(morning, Lang.NL)
        assertEquals(3, strip.count)
        assertEquals("3 vragen voor je", strip.title)
        assertEquals("Hoe voel je je?  Je rechter bovenste kuit: beter?  Je linkerknie: beter?", strip.questions.plain())
        assertFalse(strip.openByDefault)
        assertEquals("Telt mee in je advies.", strip.note)
        val three = StatusText.strip(status(Fixtures.statusSpots), Lang.NL)
        assertEquals("+1 plek", three.more)
        assertEquals(1, three.extraSpots.size)
        val evening = StatusText.strip(status(Fixtures.statusEvening), Lang.NL)
        assertTrue(evening.done)
        assertEquals("Meegenomen: je voelt je oké, rechter bovenste kuit zelfde. Je advies blijft Rustige dag.", evening.saved?.plain())
        assertEquals("Iets dat je dag kleurde? Sauna, alcohol, laat gegeten${Char(0xA0)}…", evening.moment?.plain())
    }

    @Test
    fun `night not in yet shows the pending words the fetch button and an open strip`() {
        val s = status(Fixtures.statusWait)
        val t = StatusText.today(s, Lang.NL)
        assertEquals(0, t.verdict.stair.step)
        assertEquals("Advies volgt", t.verdict.stair.word)
        assertEquals("volgt", t.verdict.readinessValue)
        assertEquals("Je slaap is nog niet binnen.", t.verdict.sentence1)
        assertEquals("Begin rustig: zaterdag was zwaar.", t.verdict.sentence2)
        assertEquals("07:30", t.verdict.pending?.time)
        assertEquals("Nu ophalen", t.verdict.pending?.fetch)
        assertEquals("zwaar basketbal zaterdag · rechter bovenste kuit dag${NB}4", t.verdict.known?.plain())
        assertTrue(t.verdict.fits.isEmpty())
        assertNull(t.verdict.because)
        assertEquals("Komt met je slaap", t.answers[1].word)
        assertTrue(t.answers[1].muted)
        assertEquals("Je laatste slaap staat nog op je horloge.", t.answers[2].line.plain())
        assertTrue(assertIs<TrendModel.SleepBars>(t.answers[2].trend).pending)
        assertTrue(t.strip.openByDefault)
        assertEquals("Je antwoord geeft een voorlopig advies.", t.strip.note)
        assertEquals("Gereedheid volgt, HRV, rusthartslag, Body Battery, belasting, VO2 max, slaap, stress", t.doorPreview)
        assertEquals("Your sleep isn't in yet.", StatusText.sentence1(s, Lang.EN))
        assertEquals("Fetch now", StatusText.today(s, Lang.EN).verdict.pending?.fetch)
    }

    @Test
    fun `ADR 0048 R36 - before the first fetch no sentence speaks of the watch in the morning and after noon`() {
        for (fixture in listOf(Fixtures.statusWait, Fixtures.statusMissing)) {
            val served = status(fixture)
            val s = served.copy(lastSyncedAt = null, verdict = served.verdict.copy(call = served.verdict.call.copy(status = DataStatus.INSUFFICIENT_DATA, level = null)))
            val t = StatusText.today(s, Lang.NL)
            assertEquals("Je eerste advies komt eraan.", t.verdict.sentence1)
            assertEquals("Zodra je gegevens zijn opgehaald.", t.verdict.sentence2)
            assertNull(t.verdict.because)
            assertEquals(false, t.verdict.pending?.words ?: false)
            assertEquals("Nog niet binnen", t.answers[1].word)
            assertEquals("HRV en rusthartslag komen met de eerste keer ophalen.", t.answers[1].line.plain())
            assertEquals("Nog niet binnen", t.answers[2].word)
            assertEquals("Je slaap komt met de eerste keer ophalen.", t.answers[2].line.plain())
            assertEquals("Your first advice is on its way.", StatusText.sentence1(s, Lang.EN))
        }
        assertEquals(true, StatusText.today(status(Fixtures.statusWait), Lang.NL).verdict.pending?.words)
    }

    @Test
    fun `ADR 0048 R36 - before the first fetch advice the server has already stands in the hero`() {
        val served = status(Fixtures.statusMissing)
        val s = served.copy(lastSyncedAt = null)
        assertEquals(DataStatus.OK, s.verdict.call.status)
        assertEquals(StatusText.sentence1(served, Lang.NL), StatusText.sentence1(s, Lang.NL))
        assertEquals(StatusText.sentence2(served, Lang.NL), StatusText.sentence2(s, Lang.NL))
        val t = StatusText.today(s, Lang.NL)
        assertEquals("Rustige dag", t.verdict.stair.word)
        assertEquals("Nog niet binnen", t.answers[1].word)
    }

    @Test
    fun `ADR 0048 R36 - in the evening nothing says the day was kept light while no training is known and the reason still stands`() {
        val served = status(Fixtures.statusMissing)
        val s = served.copy(
            lastSyncedAt = null, phase = Phase.EVENING, performing = served.performing.copy(todaySessions = emptyList()),
            sleepStress = served.sleepStress.copy(bodyBattery = null), // nothing fetched, so no Body Battery either
        )
        val t = StatusText.today(s, Lang.NL)
        assertEquals(StatusText.sentence1(served, Lang.NL), t.verdict.sentence1)
        assertTrue(t.verdict.because?.plain().orEmpty().startsWith("Vooral door zwaar basketbal zaterdag"), "the mover: ${t.verdict.because?.plain()}")
        assertTrue(t.verdict.becauseTarget != null, "the reason line opens its page")
        // Something was fetched and the night never came: the sentence says so (S31.6), and it opens nothing.
        val fetched = StatusText.today(s.copy(lastSyncedAt = "2026-11-22T06:12:00Z"), Lang.NL).verdict
        assertEquals("Herstel en slaap slaan we vandaag over; de rest weet je al.", fetched.because?.plain())
        assertNull(fetched.becauseTarget)
        assertEquals("Je hield het licht, zoals je lijf vroeg.", StatusText.sentence1(s.copy(lastSyncedAt = served.lastSyncedAt ?: "2026-11-22T06:12:00Z"), Lang.NL))
    }

    @Test
    fun `ADR 0048 R36 - before the first fetch a night that is not in is an empty learning row and never works already`() {
        val served = status(Fixtures.adr33StatusFirstSync)
        val noData = { a: dev.opencoach.mobile.api.Availability -> a.copy(status = AvailabilityStatus.NO_DATA, have = null, need = null) }
        val s = served.copy(
            lastSyncedAt = null,
            recovery = served.recovery.copy(availability = noData(served.recovery.availability)),
            sleepStress = served.sleepStress.copy(availability = noData(served.sleepStress.availability)),
        )
        val rows = StatusText.today(s, Lang.NL).verdict.learningRows
        assertEquals(listOf("Nog niet binnen", "Nog niet binnen"), rows.take(2).map { it.text })
        assertEquals(listOf(0f, 0f), rows.take(2).map { it.progress })
    }

    @Test
    fun `no night after noon says so in the answers`() {
        val t = StatusText.today(status(Fixtures.statusMissing), Lang.NL)
        assertEquals("Geen slaap ontvangen", t.answers[1].word)
        assertEquals("Herstel en slaap slaan we vandaag over; de rest weet je al.", t.answers[1].line.plain())
        assertEquals("Geen slaap ontvangen", t.answers[2].word)
        assertEquals("Rustige dag", t.verdict.stair.word)
    }

    @Test
    fun `a night that is not in yet is an empty bar that says so and after a fetch that it comes with the sleep`() {
        val firstSync = status(Fixtures.adr33StatusFirstSync)
        for ((s, word) in listOf(firstSync to "Nog niet binnen", firstSync.copy(lastSyncedAt = "2026-12-05T06:12:00Z") to "Komt met je slaap")) {
            val rows = StatusText.today(s, Lang.NL).verdict.learningRows
            assertEquals(listOf(word, word), rows.take(2).map { it.text })
            assertEquals(listOf(0f, 0f), rows.take(2).map { it.progress })
            assertEquals(1, rows.count { it.text.contains("van 28") }, "Presteren keeps its own count")
        }
    }

    @Test
    fun `warming up shows learning rows and raw values as words`() {
        val t = StatusText.today(status(Fixtures.statusNew), Lang.NL)
        assertEquals("We leren je kennen", t.verdict.stair.word)
        assertEquals(0, t.verdict.stair.step)
        assertEquals("Je normaal is nog niet bekend.", t.verdict.sentence1)
        assertEquals("Doe vandaag wat goed voelt.", t.verdict.sentence2)
        assertEquals(listOf("werkt al", "5 van 14 dagen", "5 van 28 dagen"), t.verdict.learningRows.map { it.text })
        assertEquals("2 trainingen", t.answers[0].word)
        assertEquals("Basketbal en yoga. Belasting (hoe zwaar je trainingen samen waren): over 23 dagen kennen we je normale week.", t.answers[0].line.plain())
        assertEquals("HRV 49${NB}ms", t.answers[1].word)
        assertEquals("Hoe soepel je hart varieert in je slaap. Nog 9 dagen tot we weten wat normaal is voor jou.", t.answers[1].line.plain())
        assertNull(assertIs<TrendModel.HrvLine>(t.answers[1].trend).low)
        assertEquals("Goed geslapen", t.answers[2].word)
        assertEquals("1 vraag voor je", t.strip.title)
        // D81 P4: the hint that pointed at another tab retired; a new spot starts from Vandaag's "Er doet iets pijn" row.
        assertEquals("Hoe voel je je?", t.strip.questions.plain())
    }

    @Test
    fun `evening switches the words never the positions`() {
        val s = status(Fixtures.statusEvening)
        val t = StatusText.today(s, Lang.NL)
        assertEquals("Je hield het licht, zoals je lijf vroeg.", t.verdict.sentence1)
        assertEquals("Ga rond 22:45 slapen.", t.verdict.sentence2)
        assertEquals("Body Battery 31 (je energievoorraad, 0–100): je lijf is toe aan slaap.", t.verdict.because?.plain())
        assertEquals(listOf("Slaap" to "Je horloge zegt: 7${NB}u${NB}50 nodig", "Morgen" to "Je advies komt met je slaap, meestal rond 07:30."), t.verdict.fits.map { it.label to it.text.plain() })
        assertEquals("Vandaag: yoga 0:45, licht. 5 trainingen deze week, iets meer dan je normale week.", t.answers[0].line.plain())
        assertEquals("Stress vandaag laag. Body Battery zakte van 61 naar 31. Slapen rond 22:45.", t.answers[2].line.plain())
        assertIs<TrendModel.BodyBatteryDay>(t.answers[2].trend).also { assertEquals(6, it.points.size); assertEquals(1, it.blocks.size) }
        assertEquals(listOf(Domain.PERFORMING, Domain.RECOVERY, Domain.SLEEP), t.answers.map { it.domain })
        assertEquals("You kept it light, as your body asked.", StatusText.sentence1(s, Lang.EN))
    }

    @Test
    fun `after a light session the verb says so`() {
        val t = StatusText.today(status(Fixtures.statusAfter), Lang.NL)
        assertEquals("Je lijf is nog bezig met zaterdag.", t.verdict.sentence1)
        assertEquals("Je bewoog licht, zoals gevraagd. Rust nu verder.", t.verdict.sentence2)
        assertTrue(t.answers[0].line.plain().startsWith("Vandaag: yoga 0:45, licht."))
    }

    @Test
    fun `a rest day leads with recovery behind and adds the rest note`() {
        val t = StatusText.today(status(Fixtures.statusRest), Lang.NL)
        assertEquals(1, t.verdict.stair.step)
        assertEquals("Rustdag", t.verdict.stair.word)
        assertEquals("Je herstel loopt achter.", t.verdict.sentence1)
        assertEquals("Rust is vandaag je training.", t.verdict.sentence2)
        assertEquals("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.", t.verdict.note?.plain())
        assertEquals(listOf("Liever niet" to "Trainen met belasting"), t.verdict.fits.map { it.label to it.text.plain() })
        assertEquals("Achter", t.answers[1].word)
        assertEquals("HRV 41${NB}ms, rusthartslag 58 en Body Battery 34: vandaag alle drie minder goed.", t.answers[1].line.plain())
        assertEquals("Vooral door lagere HRV en hogere rusthartslag.", t.verdict.because?.plain())
    }

    @Test
    fun `ADR 0014 S31 - the rest note stands with a night in and before the evening`() {
        val rest = status(Fixtures.statusRest)
        fun note(s: dev.opencoach.mobile.api.Status) = StatusText.today(s, Lang.NL).verdict.note?.plain()
        assertEquals("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.", note(rest))
        assertNull(note(rest.copy(phase = Phase.EVENING)))
        for (night in listOf(NightStatus.MISSING, NightStatus.PENDING)) assertNull(note(rest.copy(night = rest.night.copy(status = night))), night.name)
        val checkin = rest.copy(
            phase = Phase.EVENING, night = rest.night.copy(status = NightStatus.MISSING),
            verdict = rest.verdict.copy(call = rest.verdict.call.copy(basis = dev.opencoach.mobile.api.CallBasis.CHECKIN)),
        )
        assertEquals("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.", note(checkin), "a check-in call has no night and no evening (ADR 0033 E36)")
    }

    @Test
    fun `no training in four weeks says what counts`() {
        val t = StatusText.today(status(Fixtures.statusNotraining), Lang.NL)
        assertEquals("Nog geen trainingen", t.answers[0].word)
        assertEquals("In 4 weken zag je horloge geen training. Telt mee: alles wat je horloge opneemt, ook wandelen en yoga.", t.answers[0].line.plain())
        assertEquals("Je sliep kort.", t.verdict.sentence1)
        assertTrue(t.verdict.fits.isEmpty())
        assertEquals("No workouts yet", StatusText.today(status(Fixtures.statusNotraining), Lang.EN).answers[0].word)
    }

    @Test
    fun `feeling and numbers disagree in both directions`() {
        val higher = StatusText.today(status(Fixtures.statusFeelHigher), Lang.NL).verdict
        assertEquals("Jij voelt je fris, je cijfers zeggen rustig aan. Allebei tellen: train gerust, maar niet voluit.", higher.note?.plain())
        assertTrue(higher.note!!.first().bold)
        val lower = StatusText.today(status(Fixtures.statusFeelLower), Lang.NL)
        assertEquals("Je voelt je leeg.", lower.verdict.sentence1)
        assertEquals("Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager.", lower.verdict.because?.plain())
        assertEquals("Meegenomen: je voelt je leeg. Je advies is nu Rustige dag.", lower.strip.saved?.plain())
        assertEquals("You feel drained.", StatusText.sentence1(status(Fixtures.statusFeelLower), Lang.EN))
    }

    @Test
    fun `a normal day says as planned only when today has a planned session`() {
        val normal = status(Fixtures.statusGood.replace("\"level\": \"GO\"", "\"level\": \"NORMAL\""))
        assertEquals(CallLevel.NORMAL, StatusText.level(normal))
        assertEquals("Train zoals gepland.", StatusText.today(normal, Lang.NL, planned = true).verdict.sentence2)
        assertEquals("Je kunt gewoon trainen.", StatusText.today(normal, Lang.NL, planned = false).verdict.sentence2)
        assertEquals("Train as planned.", StatusText.today(normal, Lang.EN, planned = true).verdict.sentence2)
        assertEquals("You can train as usual.", StatusText.today(normal, Lang.EN, planned = false).verdict.sentence2)
        // The other levels do not care about the plan.
        val easy = status(Fixtures.statusGood.replace("\"level\": \"GO\"", "\"level\": \"EASY\""))
        assertEquals("Beweeg vandaag licht.", StatusText.today(easy, Lang.NL, planned = false).verdict.sentence2)
        assertEquals("Train vandaag gerust hard.", StatusText.today(status(Fixtures.statusGood), Lang.NL, planned = false).verdict.sentence2)
    }

    @Test
    fun `a body part can lead the verdict`() {
        val s = status(Fixtures.statusSpots)
        assertEquals("Je rechter bovenste kuit is stijf, dag${NB}4: op schema.", StatusText.sentence1(s, Lang.NL))
        assertEquals("Your right upper calf is stiff, day${NB}4: on track.", StatusText.sentence1(s, Lang.EN))
    }

    @Test
    fun `a good day reads within normal and fits list the user's own sports`() {
        val s = status(Fixtures.statusGood)
        val v = StatusText.today(s, Lang.NL).verdict
        assertEquals(4, v.stair.step)
        assertEquals("Je lijf is hersteld.", v.sentence1)
        assertEquals("Train vandaag gerust hard.", v.sentence2)
        assertNull(v.because)
        assertEquals(listOf("Past" to "Basketbal, yoga"), v.fits.map { it.label to it.text.plain() })
        assertEquals("7${NB}u${NB}50, genoeg voor wat je lijf vroeg. Stress tot nu toe laag.", StatusText.sleep(s, Lang.NL) { true }.line.plain())
    }

    @Test
    fun `the jargon counter shows a term for 14 distinct days`() {
        val c = JargonCounter(InMemoryStore())
        (1..14).forEach { assertTrue(c.show(Jargon.HRV, "2026-11-${it.toString().padStart(2, '0')}")) }
        assertTrue(c.show(Jargon.HRV, "2026-11-14"))
        assertFalse(c.show(Jargon.HRV, "2026-11-15"))
        assertTrue(c.show(Jargon.LOAD, "2026-11-15"))
    }

    @Test
    fun `verloop names this week the slope and the week rows in counts`() {
        val m = VerloopText.model(morning, null, Lang.NL)
        assertEquals("week 47", m.top)
        assertEquals("Deze week: je bouwt op,", m.ledeHead)
        assertEquals(" herstel nog bezig, 2 keer kort geslapen.", m.ledeTail)
        assertEquals("Vergeleken met 4 weken geleden: je rusthartslag is lager en je had minder pijndagen. De rest is gelijk.", m.slopeTakeaway)
        assertEquals("19 okt", m.thenLabel)
        assertEquals(listOf("lager", "gelijk", "gelijk", "gelijk", "minder"), m.slope.map { it.word })
        assertEquals("7:02", m.slope[3].now)
        assertEquals(listOf("Deze week", "Vorige week", "Week 45", "Week 44"), m.weeks.map { it.title })
        assertEquals("16 – 22 nov", m.weeks[0].range)
        assertEquals("3 van 6 ochtenden hersteld", m.weeks[0].recovered)
        assertEquals("1 keer kort geslapen", m.weeks[1].shortNights)
        assertEquals(7, m.days.size)
        assertEquals("zo 22", m.days[0].label)
        assertEquals("rust", m.days[0].sport)
        assertEquals("vandaag", m.days[0].sub)
        assertEquals("basketbal", m.days[1].sport)
        assertEquals("Compared with 4 weeks ago: your resting heart rate is lower and you had fewer pain days. The rest is the same.", VerloopText.model(morning, null, Lang.EN).slopeTakeaway)
    }

    @Test
    fun `the healing page tells the day the usual and the physio line inputs`() {
        val h = ApiJson.decodeFromString<Healing>(Fixtures.healing)
        val m = HealingText.model(h, "2026-11-22", Lang.NL)
        assertEquals("Rechter bovenste kuit · stijf · sinds donderdag 19 nov", m.eyebrow)
        assertEquals("Op schema", m.healingWord)
        assertEquals("Dag${NB}4.", m.ledeHead)
        assertEquals(" Bij jou meestal weg na 5–6 dagen.", m.ledeTail)
        assertEquals("Gisteren meldde je iets beter.", m.reported)
        assertEquals("Hoe is je rechter bovenste kuit vandaag?", m.question)
        assertEquals(listOf("Na yoga meld je vaker 'beter'.", "Na basketbal meld je vaker 'slechter'."), m.patterns.map { it.line })
        assertEquals("3 van 4 keer · een verband, geen bewijs", m.patterns[1].count)
        assertEquals(4, m.reports.size)
        assertEquals("Stijf, matig", m.reports[0].text)
        assertEquals("Beter", m.reports[2].text)
        assertEquals("basketbal", m.reports[2].sub)
        assertTrue(m.reports[3].pending)
        assertEquals(listOf("14 – 18 oktober", "9 – 14 september", "12 – 16 augustus"), m.past.map { it.range })
        assertEquals("3${Char(0xA0)}keer · daarom${Char(0xA0)}'meestal'", m.pastCount)
        val none = HealingText.model(ApiJson.decodeFromString<Healing>(Fixtures.healingNone), "2026-11-22", Lang.NL)
        assertNull(HealingText.asked(ApiJson.decodeFromString<Healing>(Fixtures.healingNone), "2026-11-22", null, dev.opencoach.mobile.state.SaverView.EMPTY), "nothing open and nothing answered today: no question")
        assertTrue(none.reports.isEmpty())
    }

    /** D81 B17: the spot page keeps its question after an answer and selects today's answer, so it can be changed there too. */
    @Test
    fun `the healing page keeps the question after an answer and carries today's answer`() {
        val h = ApiJson.decodeFromString<Healing>(Fixtures.healing)
        assertNull(HealingText.model(h, "2026-11-22", Lang.NL).todayAnswer)
        val open = assertNotNull(h.open)
        val answered = h.copy(
            open = open.copy(answeredToday = true, days = open.days + SpotDay("2026-11-22", answer = BodyAnswer.WORSE)),
        )
        val m = HealingText.model(answered, "2026-11-22", Lang.NL)
        assertEquals("Hoe is je rechter bovenste kuit vandaag?", m.question)
        assertEquals(BodyAnswer.WORSE, m.todayAnswer)
        // An answer of an earlier day is not today's.
        assertNull(HealingText.model(answered, "2026-11-23", Lang.NL).todayAnswer)
    }

    @Test
    fun `the receipt names the base level and what capped it without band words`() {
        val r = CijfersText.receipt(morning, Lang.NL)
        assertEquals("66 geeft Gewone dag. Twee signalen maken het Rustige dag.", r?.cap)
        assertEquals(1, r?.thresholdIndex)
        assertEquals("82 gives Good to go.", CijfersText.receipt(status(Fixtures.statusGood), Lang.EN)?.cap)
        assertNull(CijfersText.receipt(status(Fixtures.statusWait), Lang.NL))
    }

    // ---- ADR 0014 S8c, S9a (B23): a BEHIND lead under a call that allows training, and the because line as a link ----

    /** The good-day fixture turned into a BEHIND recovery lead (the shape of tools/fixtures `behind-normal`). */
    private fun behind(
        level: CallLevel = CallLevel.NORMAL,
        far: Set<RecoveryMetric> = setOf(RecoveryMetric.HRV),
        off: Set<RecoveryMetric> = far,
        because: List<CallReason> = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV)),
        metrics: List<RecoveryMetric>? = null,
    ): Status {
        val good = status(Fixtures.statusGood)
        val ordered = metrics?.let { order -> order.mapNotNull { m -> good.recovery.metrics.firstOrNull { it.metric == m } } } ?: good.recovery.metrics
        return good.copy(
            verdict = good.verdict.copy(
                call = good.verdict.call.copy(level = level),
                lead = Lead(LeadDomain.RECOVERY, RecoveryState.BEHIND.name),
                because = because,
            ),
            recovery = good.recovery.copy(
                state = RecoveryState.BEHIND,
                metrics = ordered.map { it.copy(off = it.metric in off, farOff = it.metric in far) },
            ),
        )
    }

    @Test
    fun `a far-off HRV under a normal call names the metric and keeps the caution in the advice`() {
        val s = behind(CallLevel.NORMAL)
        assertEquals("Je HRV ligt vandaag flink onder je normaal.", StatusText.sentence1(s, Lang.NL))
        assertEquals("Je kunt gewoon trainen; houd het rustig als het zwaar voelt.", StatusText.sentence2(s, Lang.NL, planned = false))
        assertEquals("Your HRV is well below your normal today.", StatusText.sentence1(s, Lang.EN))
        assertEquals("You can train as usual; keep it easy if it feels hard.", StatusText.sentence2(s, Lang.EN, planned = false))
    }

    @Test
    fun `a far-off resting heart rate under a go call names it`() {
        val s = behind(CallLevel.GO, far = setOf(RecoveryMetric.RESTING_HR))
        assertEquals("Je rusthartslag ligt vandaag flink boven je normaal.", StatusText.sentence1(s, Lang.NL))
        assertEquals("Your resting heart rate is well above your normal today.", StatusText.sentence1(s, Lang.EN))
        // GO takes the same caution as NORMAL, not "Train vandaag gerust hard."
        assertEquals("Train zoals gepland; houd het rustig als het zwaar voelt.", StatusText.sentence2(s, Lang.NL, planned = true))
    }

    @Test
    fun `a far-off Body Battery names it`() {
        val s = behind(far = setOf(RecoveryMetric.BODY_BATTERY_AT_WAKE))
        assertEquals("Je Body Battery ligt vandaag flink onder je normaal.", StatusText.sentence1(s, Lang.NL))
        assertEquals("Your Body Battery is well below your normal today.", StatusText.sentence1(s, Lang.EN))
    }

    @Test
    fun `the first far-off metric wins in the served order`() {
        val all = setOf(RecoveryMetric.HRV, RecoveryMetric.RESTING_HR, RecoveryMetric.BODY_BATTERY_AT_WAKE)
        assertEquals("Je HRV ligt vandaag flink onder je normaal.", StatusText.sentence1(behind(far = all), Lang.NL))
        val reordered = behind(
            far = setOf(RecoveryMetric.RESTING_HR, RecoveryMetric.BODY_BATTERY_AT_WAKE),
            off = all,
            metrics = listOf(RecoveryMetric.BODY_BATTERY_AT_WAKE, RecoveryMetric.RESTING_HR, RecoveryMetric.HRV),
        )
        assertEquals("Je Body Battery ligt vandaag flink onder je normaal.", StatusText.sentence1(reordered, Lang.NL))
    }

    @Test
    fun `all three off without a far-off metric names all three`() {
        val all = setOf(RecoveryMetric.HRV, RecoveryMetric.RESTING_HR, RecoveryMetric.BODY_BATTERY_AT_WAKE)
        val s = behind(far = emptySet(), off = all)
        assertEquals("HRV, rusthartslag en Body Battery zijn vandaag alle drie minder goed.", StatusText.sentence1(s, Lang.NL))
        assertEquals("HRV, resting heart rate and Body Battery are all worse today.", StatusText.sentence1(s, Lang.EN))
        // A served BEHIND with neither (impossible by S4) keeps the plain lead.
        assertEquals("Je herstel loopt achter.", StatusText.sentence1(behind(far = emptySet(), off = emptySet()), Lang.NL))
    }

    @Test
    fun `under an easy or rest call the behind lead keeps its own sentence`() {
        assertEquals("Je herstel loopt achter.", StatusText.sentence1(behind(CallLevel.EASY), Lang.NL))
        assertEquals("Je herstel loopt achter.", StatusText.sentence1(behind(CallLevel.REST), Lang.NL))
        assertEquals("Your recovery is behind.", StatusText.sentence1(behind(CallLevel.EASY), Lang.EN))
        assertEquals("Beweeg vandaag licht.", StatusText.sentence2(behind(CallLevel.EASY), Lang.NL))
        assertEquals("Rust is vandaag je training.", StatusText.sentence2(behind(CallLevel.REST), Lang.NL))
    }

    @Test
    fun `the caution names the plan only when today has a planned session`() {
        val s = behind()
        assertEquals("Train zoals gepland; houd het rustig als het zwaar voelt.", StatusText.sentence2(s, Lang.NL, planned = true))
        assertEquals("Je kunt gewoon trainen; houd het rustig als het zwaar voelt.", StatusText.sentence2(s, Lang.NL, planned = false))
        assertEquals("Train as planned; keep it easy if it feels hard.", StatusText.sentence2(s, Lang.EN, planned = true))
        assertEquals("You can train as usual; keep it easy if it feels hard.", StatusText.sentence2(s, Lang.EN, planned = false))
    }

    @Test
    fun `the spoken verdict carries the new sentences`() {
        val v = StatusText.today(behind(), Lang.NL, planned = false).verdict
        assertTrue(v.spoken.contains("Je HRV ligt vandaag flink onder je normaal. Je kunt gewoon trainen; houd het rustig als het zwaar voelt."), v.spoken)
        val en = StatusText.today(behind(), Lang.EN, planned = true).verdict
        assertTrue(en.spoken.contains("Your HRV is well below your normal today. Train as planned; keep it easy if it feels hard."), en.spoken)
    }

    @Test
    fun `a recovery mover links to Herstel at that metric`() {
        assertEquals("herstel:hrv", StatusText.becauseTarget(behind()))
        val rhr = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR)))
        assertEquals("herstel:rhr", StatusText.becauseTarget(rhr))
        val bb = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.BODY_BATTERY_AT_WAKE)))
        assertEquals("herstel:bb", StatusText.becauseTarget(bb))
        // Only the FIRST mover decides.
        val two = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR), CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV)))
        assertEquals("herstel:rhr", StatusText.becauseTarget(two))
        assertEquals("herstel:hrv", StatusText.today(behind(), Lang.NL).verdict.becauseTarget)
    }

    @Test
    fun `a sleep mover links to Slaap`() {
        val score = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.SLEEP_SCORE)))
        val short = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.SLEEP_DURATION)))
        assertEquals("slaap", StatusText.becauseTarget(score))
        assertEquals("slaap", StatusText.becauseTarget(short))
    }

    @Test
    fun `a load mover links to Presteren`() {
        for (code in listOf(CallReasonCode.HARD_YESTERDAY, CallReasonCode.LOAD_HIGH, CallReasonCode.WEEK_CAREFUL)) {
            val s = behind(because = listOf(CallReason(code, typeKey = "basketball")))
            assertEquals("presteren", StatusText.becauseTarget(s), code.name)
        }
    }

    @Test
    fun `a complaint links to its spot page`() {
        val s = behind(because = listOf(CallReason(CallReasonCode.COMPLAINT, part = "knee-left", kind = BodyKind.SORE)))
        assertEquals("heal:knee-left", StatusText.becauseTarget(s))
    }

    @Test
    fun `an energy mover or a state sentence is no link`() {
        val energy = behind(because = listOf(CallReason(CallReasonCode.ENERGY_LOW)))
        assertNull(StatusText.becauseTarget(energy))
        assertNull(StatusText.today(energy, Lang.NL).verdict.becauseTarget)
        assertNull(StatusText.becauseTarget(behind(because = emptyList())))
        // The first DRAWN mover decides, so an energy mover in front of an HRV mover leaves no link.
        val energyFirst = behind(because = listOf(CallReason(CallReasonCode.ENERGY_LOW), CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV)))
        assertNull(StatusText.becauseTarget(energyFirst))
        // State sentences: night pending, evening, FEEL_LOWER.
        val pending = status(Fixtures.statusWait)
        assertNull(StatusText.today(pending, Lang.NL).verdict.becauseTarget)
        assertNull(StatusText.today(status(Fixtures.statusEvening), Lang.NL).verdict.becauseTarget)
        assertNull(StatusText.today(status(Fixtures.statusFeelLower), Lang.NL).verdict.becauseTarget)
        assertNull(StatusText.today(status(Fixtures.statusFeelLower), Lang.NL).verdict.becauseSpoken)
    }

    @Test
    fun `the parts of a line are its words between the dots and break at their own spaces`() {
        val nbsp = Char(0xA0)
        assertEquals(listOf("Gewoon", "90 min", "19:30"), StatusText.parts("Gewoon · 90${nbsp}min$nbsp· 19:30"))
        assertEquals(listOf("Vandaag"), StatusText.parts("Vandaag"))
    }

    @Test
    fun `the link's spoken label is the line and the page it opens`() {
        assertEquals("Vooral door lagere HRV. Opent Herstel.", StatusText.becauseSpoken(behind(), Lang.NL))
        assertEquals("Mostly because of lower HRV. Opens Recovery.", StatusText.becauseSpoken(behind(), Lang.EN))
        val sleep = behind(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.SLEEP_DURATION)))
        assertEquals("Vooral door korte slaap. Opent Slaap en stress.", StatusText.becauseSpoken(sleep, Lang.NL))
        val load = behind(because = listOf(CallReason(CallReasonCode.LOAD_HIGH)))
        assertTrue(StatusText.becauseSpoken(load, Lang.NL).orEmpty().endsWith(" Opent Presteren."))
        val spot = behind(because = listOf(CallReason(CallReasonCode.COMPLAINT, part = "knee-left", kind = BodyKind.SORE)))
        assertTrue(StatusText.becauseSpoken(spot, Lang.NL).orEmpty().endsWith(" Opent Linkerknie."), StatusText.becauseSpoken(spot, Lang.NL))
        assertEquals("Vooral door lagere HRV. Opent Herstel.", StatusText.today(behind(), Lang.NL).verdict.becauseSpoken)
        assertNull(StatusText.becauseSpoken(behind(because = emptyList()), Lang.NL))
    }
}
