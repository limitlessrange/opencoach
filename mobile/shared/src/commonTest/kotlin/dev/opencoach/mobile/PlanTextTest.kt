package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BusyInterval
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CalendarFeed
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.FallbackReason
import dev.opencoach.mobile.api.FeedStatus
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.MealieConnection
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.NoTrend
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.ProposalChange
import dev.opencoach.mobile.api.ProposalWorkout
import dev.opencoach.mobile.api.WeekCoach
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.PlanText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanTextTest {
    /** U+00A0 by its code (N24). */
    private val nb = Char(0xA0)
    private val nl = Lang.NL
    private val en = Lang.EN
    private val accepted = week()
    private val tuesday = accepted.days[1].workouts[0]

    // ---- templates ----

    @Test
    fun `an optional part stays only when all its placeholders are filled`() {
        val t = "{a} · {b}[ · {c}][ · {d}]"
        assertEquals("x · y · z", PlanText.fill(t, mapOf("a" to "x", "b" to "y", "c" to "z", "d" to null)))
        assertEquals("x · y", PlanText.fill(t, mapOf("a" to "x", "b" to "y")))
        assertEquals("19:30 Basketbal", PlanText.fill("[{day} ]{start} {name}", mapOf("start" to "19:30", "name" to "Basketbal")))
        assertEquals("Vandaag 19:30 Basketbal", PlanText.fill("[{day} ]{start} {name}", mapOf("day" to "Vandaag", "start" to "19:30", "name" to "Basketbal")))
    }

    @Test
    fun `visible text binds numbers to units and days to months but the plain strings stay plain`() {
        assertEquals("Avondeten · Curry · 2${nb}porties · 480${nb}kcal", PlanText.nb("Avondeten · Curry · 2 porties · 480 kcal"))
        assertEquals("Gewoon · 45${nb}min · gewogen 28${nb}nov", PlanText.nb("Gewoon · 45 min · gewogen 28 nov"))
        assertEquals("Avondeten · Pasta met spinazie · 2 porties · 540 kcal", PlanText.mealLine(accepted.days[1].meals[0], nl))
    }

    @Test
    fun `a number and its kg never break apart`() {
        assertEquals("Nog 4,5${nb}kg tot 80,0${nb}kg.", PlanText.w(nl, "weight.toGoal", "kg" to "4,5", "goal" to "80,0"))
    }

    private fun weightFixture(): WeightResponse = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.planWeight)

    // ---- eyebrow and lede per state (week-coach.md 5.1) ----

    @Test
    fun `Gepland names the missing plan until the last day of the week and then only says that today has none`() {
        val none = accepted.none() // 30 nov - 6 dec
        for (day in listOf("2026-11-30", "2026-12-05")) assertEquals("Nog geen plan voor deze week.", PlanText.noPlanToday(none, day, nl), day)
        assertEquals("Geen training", PlanText.noPlanToday(none, "2026-12-06", nl))
        assertEquals("No workout", PlanText.noPlanToday(none, "2026-12-06", en))
        assertEquals("Nog geen plan voor deze week.", PlanText.noPlanToday(none, "2026-12-07", nl)) // last week still on show
    }

    @Test
    fun `a week without a plan says so and offers the coach or the rules`() {
        val none = accepted.none()
        assertEquals("Week 49 · 30 nov – 6 dec", PlanText.eyebrow(none, nl))
        val lede = PlanText.lede(none, nl, next = false)
        assertEquals("Nog geen plan voor deze week.", lede.head)
        assertEquals("De coach plant je trainingen in je vrije tijd, om je agenda en je herstel heen.", lede.tail)
        assertEquals("Nog geen plan voor volgende week.", PlanText.lede(none, nl, next = true).head)
        val rules = PlanText.lede(none.copy(coach = WeekCoach(available = true, enabled = false)), nl, false)
        assertEquals("Zonder coach maken we een plan uit je vaste trainingen en je gewone ritme.", rules.tail)
        assertEquals("Week 49 · 30 Nov – 6 Dec", PlanText.eyebrow(none, en))
    }

    @Test
    fun `a generating draft names the coach or the rules and says you can leave`() {
        val on = accepted.none().draft(PlanStatus.GENERATING)
        assertEquals("De coach maakt je week…", PlanText.lede(on, nl, false).head)
        assertEquals("Je kunt dit scherm gerust verlaten. Het voorstel staat hier straks klaar.", PlanText.lede(on, nl, false).tail)
        val off = on.copy(coach = WeekCoach(available = true, enabled = false))
        assertEquals("Je weekplan wordt gemaakt…", PlanText.lede(off, nl, false).head)
        assertTrue(PlanText.generating(on))
        assertEquals("Week 49 · 30 nov – 6 dec", PlanText.eyebrow(on, nl))
    }

    @Test
    fun `a failed draft says it did not work out`() {
        val failed = accepted.none().draft(PlanStatus.FAILED)
        assertEquals("Het weekplan lukte niet.", PlanText.lede(failed, nl, false).head)
        assertEquals("The week plan didn't work out.", PlanText.lede(failed, en, false).head)
        assertFalse(PlanText.generating(failed))
    }

    @Test
    fun `a model draft shows the focus of the server under the proposal banner`() {
        val draft = accepted.none().draft(PlanStatus.DRAFT)
        assertEquals("Voorstel voor 30 nov – 6 dec", PlanText.eyebrow(draft, nl))
        assertEquals("Proposal for 30 Nov – 6 Dec", PlanText.eyebrow(draft, en))
        assertEquals("Een eigen focus van de server.", PlanText.lede(draft, nl, false).head)
        assertNull(PlanText.lede(draft, nl, false).tail)
    }

    @Test
    fun `a draft next to an accepted plan is a new proposal`() {
        val draft = accepted.draft(PlanStatus.DRAFT)
        assertEquals("Nieuw voorstel voor 30 nov – 6 dec", PlanText.eyebrow(draft, nl))
    }

    @Test
    fun `a fallback draft ignores the server focus and names why per reason`() {
        fun lede(r: FallbackReason?) = PlanText.lede(accepted.none().draft(PlanStatus.DRAFT, PlanSource.FALLBACK, r), nl, false)
        assertEquals("Je vaste trainingen, aangevuld met wat je meestal doet.", lede(FallbackReason.OFF).head)
        assertEquals("Gemaakt zonder coach, want die staat uit.", lede(FallbackReason.OFF).tail)
        assertEquals("Gemaakt zonder coach: je hebt nog geen taalmodel gekoppeld.", lede(FallbackReason.NOT_CONFIGURED).tail)
        assertEquals("Gemaakt zonder coach: hij gaf geen bruikbaar antwoord.", lede(FallbackReason.FAILED).tail)
        assertNull(lede(null).tail)
        assertEquals("Made without the coach, because it's off.", PlanText.fallbackNote(FallbackReason.OFF, en))
    }

    @Test
    fun `an accepted fallback plan shows the fallback focus and no reason`() {
        val fallbackAccepted = accepted.copy(accepted = accepted.accepted?.copy(source = PlanSource.FALLBACK, fallbackReason = FallbackReason.OFF))
        val lede = PlanText.lede(fallbackAccepted, nl, false)
        assertEquals("Je vaste trainingen, aangevuld met wat je meestal doet.", lede.head)
        assertNull(lede.tail)
    }

    @Test
    fun `an accepted plan shows its own focus under the plan eyebrow`() {
        assertEquals("Je plan voor 30 nov – 6 dec", PlanText.eyebrow(accepted, nl))
        assertEquals("Twee keer kracht, basketbal op dinsdag, vrijdag rustig.", PlanText.lede(accepted, nl, false).head)
    }

    @Test
    fun `the plan level mealie line speaks for pending and failed only`() {
        assertEquals("Je maaltijden gaan naar Mealie…", PlanText.mealieLine(accepted.accepted(MealieSync.PENDING), nl))
        assertEquals("Your meals aren't in Mealie.", PlanText.mealieLine(accepted.accepted(MealieSync.FAILED), en))
        assertNull(PlanText.mealieLine(accepted.accepted(MealieSync.DONE), nl))
        assertNull(PlanText.mealieLine(accepted.accepted(MealieSync.NONE), nl))
    }

    @Test
    fun `the week id of a date is its ISO week and week year`() {
        assertEquals("2026-W49", PlanText.weekId(CalendarDate(2026, 12, 1)))
        assertEquals("2026-W53", PlanText.weekId(CalendarDate(2027, 1, 1)))
        assertEquals("2026-W50", PlanText.nextWeekId("2026-12-01"))
    }

    // ---- workouts, meals, days ----

    @Test
    fun `intensity is always a word and the line follows the template`() {
        assertEquals("Zwaar · 90 min · vaste training", PlanText.workoutLine(tuesday, nl))
        assertEquals("Hard · 90 min · fixed session", PlanText.workoutLine(tuesday, en))
        val done = tuesday.copy(fixed = false, status = ItemStatus.DONE)
        assertEquals("Zwaar · 90 min · ✓ gedaan", PlanText.workoutLine(done, nl))
        assertEquals("Zwaar · 90 min · overgeslagen", PlanText.workoutLine(done.copy(status = ItemStatus.SKIPPED), nl))
        assertEquals("Zwaar · 90 min · verplaatst", PlanText.workoutLine(done.copy(status = ItemStatus.MOVED), nl))
        assertEquals("Zwaar · 90 min", PlanText.workoutLine(done.copy(status = ItemStatus.PLANNED), nl))
        assertEquals("—", PlanText.intensity(PlanIntensity.UNKNOWN, nl))
        assertEquals(listOf(1, 2, 3, 4), listOf(PlanIntensity.REST, PlanIntensity.EASY, PlanIntensity.NORMAL, PlanIntensity.HARD).map(PlanText::step))
    }

    @Test
    fun `in a fallback plan a fixed session keeps its title and every other workout shows its kind word`() {
        val fixed = tuesday.copy(fixed = true, title = "Basketbal club", kind = PlannedKind.BASKETBALL)
        val generated = tuesday.copy(fixed = false, title = "Generated title", kind = PlannedKind.RUN)
        assertEquals("Basketbal club", PlanText.workoutTitle(fixed, nl, fallbackPlan = true))
        assertEquals("Hardlopen", PlanText.workoutTitle(generated, nl, fallbackPlan = true))
        assertEquals("Generated title", PlanText.workoutTitle(generated, nl, fallbackPlan = false))
    }

    @Test
    fun `a stored secret that no longer decrypts says to link again`() {
        assertEquals("koppel opnieuw: de opgeslagen link is niet meer te lezen", PlanText.feedError("RELINK", nl))
        assertEquals("link again: the stored link can no longer be read", PlanText.feedError("RELINK", en))
        val m = MealieConnection(configured = true, status = FeedStatus.FAILED, errorCode = "RELINK")
        assertEquals("koppel opnieuw: de opgeslagen token is niet meer te lezen", PlanText.mealieStatusLine(m, null, nl))
        assertEquals("fout bij ophalen", PlanText.mealieStatusLine(m.copy(errorCode = "UNREACHABLE"), null, nl))
    }

    @Test
    fun `the spoken label of a done workout has the word gedaan and no check mark while the shown line keeps it`() {
        val done = tuesday.copy(fixed = false, status = ItemStatus.DONE)
        val tick = Char(0x2713)
        assertTrue(PlanText.workoutLine(done, nl).contains(tick), "the line on screen keeps its mark")
        val spoken = PlanText.workoutSpoken(done, nl)
        assertTrue(spoken.endsWith("gedaan") && !spoken.contains(tick), spoken)
    }

    @Test
    fun `the fallback title rule holds in the spoken label the planned row the past row and the proposal`() {
        val generated = tuesday.copy(fixed = false, title = "Generated title", kind = PlannedKind.RUN)
        assertTrue(!PlanText.workoutSpoken(generated, nl, fallbackPlan = true).contains("Generated"))
        assertTrue(PlanText.workoutSpoken(generated, nl, fallbackPlan = false).contains("Generated"))
        assertEquals("19:30 Hardlopen · Zwaar", PlanText.plannedToday(listOf(generated), nl, fallbackPlan = true))
        val day = accepted.days[1].copy(workouts = listOf(generated))
        assertEquals("Hardlopen", PlanText.pastRow(day, nl, fallbackPlan = true).first)
        val p = accepted.proposals[0]
        val old = ProposalWorkout("2026-12-01", "19:30", PlannedKind.BASKETBALL, "Generated title", PlanIntensity.HARD, 90)
        assertEquals("19:30 Basketbal · Gewoon · 60 min", PlanText.proposal(p, old, false, null, nl, fallbackPlan = true).newLine)
        assertEquals("19:30 Generated title · Gewoon · 60 min", PlanText.proposal(p, old, false, null, nl, fallbackPlan = false).newLine)
    }

    @Test
    fun `the spoken past row names the status in words with no mark and no open or close sentence`() {
        val tick = Char(0x2713)
        val day = accepted.days[1].copy(workouts = listOf(tuesday.copy(status = ItemStatus.DONE)))
        assertTrue(PlanText.pastRow(day, nl).second.orEmpty().contains(tick), "the row on screen keeps its mark")
        val spoken = PlanText.pastRowSpoken(day, nl)
        assertTrue(spoken.endsWith(", gedaan.") && !spoken.contains(tick), spoken)
        assertTrue(!spoken.contains("Inklappen") && !spoken.contains("Uitklappen"), "the state is the row's state, not a sentence: $spoken")
    }

    @Test
    fun `a past row says Rust only when there is a plan`() {
        val empty = accepted.days[4]
        assertEquals("Rust", PlanText.pastRow(empty, nl, hasPlan = true).first)
        assertEquals("", PlanText.pastRow(empty, nl, hasPlan = false).first)
        assertEquals("energie oké", PlanText.pastRow(accepted.days[0].copy(workouts = emptyList()), nl, hasPlan = false).first)
    }

    @Test
    fun `the model line and status read from the connection and never name the key`() {
        val c = ApiJson.decodeFromString(dev.opencoach.mobile.api.CoachConnection.serializer(), Fixtures.planConnection)
        assertEquals("Google Gemini · gemini-2.5-flash", PlanText.modelLine(c, nl))
        assertEquals("je taalmodel · gemini-2.5-flash", PlanText.modelLine(c.copy(providerName = null), nl))
        assertTrue(PlanText.modelStatus(c, null, nl).startsWith("werkt · gecontroleerd "))
        val bad = c.copy(lastCheck = dev.opencoach.mobile.api.ModelCheck(false, "2026-12-01T09:30:00Z", "COACH_KEY_REJECTED"))
        assertEquals("Het taalmodel kent deze sleutel niet.", PlanText.modelStatus(bad, null, nl))
        assertEquals("Not reachable at this address.", PlanText.modelStatus(c.copy(lastCheck = bad.lastCheck?.copy(errorCode = "COACH_UNREACHABLE")), null, en))
        assertEquals("Je agenda's", PlanText.setupStep("CALENDAR", nl))
    }

    @Test
    fun `an empty title falls back to the kind word`() {
        assertEquals("Hardlopen", PlanText.workoutTitle(tuesday.copy(title = " ", kind = PlannedKind.RUN), nl))
        assertEquals("Basketbal", PlanText.workoutTitle(tuesday, nl))
    }

    @Test
    fun `the adjusted line picks the first match in the order spot week recovery calendar`() {
        assertEquals("Rustiger gemaakt voor een plek in je lichaam", PlanText.adjustedLine(listOf("G1", "G3"), nl))
        assertEquals("Rustiger gemaakt: pas deze week op jezelf", PlanText.adjustedLine(listOf("G2", "G1"), nl))
        assertEquals("Rustiger gemaakt voor je herstel", PlanText.adjustedLine(listOf("G5"), nl))
        assertEquals("Moved to a free moment", PlanText.adjustedLine(listOf("G7"), en))
        assertNull(PlanText.adjustedLine(listOf("G4", "M1"), nl))
        assertNull(PlanText.adjustedLine(emptyList(), nl))
    }

    @Test
    fun `a meal line has the optional servings and kcal and the mealie suffix`() {
        val meal = accepted.days[1].meals[0]
        assertEquals("Avondeten · Pasta met spinazie · 2 porties · 540 kcal", PlanText.mealLine(meal, nl))
        assertEquals("Dinner · Pasta met spinazie · 2 servings · 540 kcal", PlanText.mealLine(meal, en))
        assertEquals("Avondeten · Linzensoep · 2 porties", PlanText.mealLine(accepted.days[0].meals[0], nl))
        assertEquals("Avondeten · Soep · 1 portie", PlanText.mealLine(meal.copy(recipeName = "Soep", servings = 1.0, kcalPerServing = null), nl))
        assertEquals("Avondeten · Soep · niet in Mealie", PlanText.mealLine(meal.copy(recipeName = "Soep", servings = null, kcalPerServing = null, mealieStatus = MealieSync.FAILED), nl))
    }

    @Test
    fun `a busy span with a sport shows its word before the time and is spoken with it`() {
        val day = accepted.days[1].copy(
            busy = listOf(
                BusyInterval("09:00", "17:30"),
                BusyInterval("19:00", "20:00", PlannedKind.YOGA),
                BusyInterval("20:30", "21:30", PlannedKind.OTHER),
            ),
        )
        assertNull(PlanText.sportBusyLine(day.busy[0], nl), "a plain span keeps the plain busy look")
        assertEquals("Yoga 19:00–20:00", PlanText.sportBusyLine(day.busy[1], nl))
        assertEquals("Yoga 19:00–20:00", PlanText.sportBusyLine(day.busy[1], en))
        assertEquals("Sport 20:30–21:30", PlanText.sportBusyLine(day.busy[2], nl), "OTHER reads busy.sport.OTHER")
        assertEquals("Sport 20:30–21:30", PlanText.sportBusyLine(day.busy[2], en))
        assertEquals("Kracht 07:00–08:00", PlanText.sportBusyLine(BusyInterval("07:00", "08:00", PlannedKind.STRENGTH), nl), "other kinds use the kind word")
        assertEquals("Bezet 09:00 tot 17:30. Yoga 19:00 tot 20:00. Sport 20:30 tot 21:30", PlanText.busySpoken(day, true, nl))
        assertEquals("Busy 09:00 to 17:30. Yoga 19:00 to 20:00. Sport 20:30 to 21:30", PlanText.busySpoken(day, true, en))
    }

    @Test
    fun `the week response decodes a span sport and an unknown sport value`() {
        val json = """{"start":"19:00","end":"20:00","sport":"YOGA"}"""
        assertEquals(BusyInterval("19:00", "20:00", PlannedKind.YOGA), ApiJson.decodeFromString<BusyInterval>(json))
        assertEquals(PlannedKind.UNKNOWN, ApiJson.decodeFromString<BusyInterval>("""{"start":"19:00","end":"20:00","sport":"CURLING"}""").sport)
        assertNull(ApiJson.decodeFromString<BusyInterval>("""{"start":"19:00","end":"20:00","sport":null}""").sport)
        assertNull(ApiJson.decodeFromString<BusyInterval>("""{"start":"19:00","end":"20:00"}""").sport)
    }

    @Test
    fun `a day is spoken with its date the call and its busy times`() {
        val today = accepted.days[1]
        assertEquals(
            "Dinsdag 1 december, vandaag. Advies voor vandaag: Rustige dag. Bezet 09:00 tot 17:30.",
            PlanText.daySpoken(today, "2026-12-01", linked = true, nl),
        )
        assertEquals("Vrijdag 4 december. Geen afspraken.", PlanText.daySpoken(accepted.days[4], "2026-12-01", linked = true, nl))
        assertEquals("Vrijdag 4 december.", PlanText.daySpoken(accepted.days[4], "2026-12-01", linked = false, nl))
        assertEquals("Hele dag bezet", PlanText.busySpoken(today.copy(allDayBusy = true), true, nl))
        assertEquals("Vandaag · di 1 dec", PlanText.dayHead("2026-12-01", "2026-12-01", nl))
        assertEquals("Wo 2 dec", PlanText.dayHead("2026-12-02", "2026-12-01", nl))
        assertEquals("energie oké", PlanText.energyWord(accepted.days[0], nl))
        assertEquals("Rustige dag", PlanText.callWord(CallLevel.EASY, nl))
    }

    @Test
    fun `the strip hours are six to twenty two and widen to whole hours around the plan`() {
        assertEquals(6 to 22, PlanText.stripHours(accepted.days))
        assertEquals(5 to 23, PlanText.stripHours(accepted.days, earliest = "05:15", latestEnd = "22:30"))
        val late = accepted.days.map { it.copy(workouts = it.workouts.map { w -> w.copy(start = "21:00", minutes = 90) }) }
        assertEquals(6 to 23, PlanText.stripHours(late))
    }

    @Test
    fun `the past row joins the titles and keeps the status word`() {
        assertEquals("Kracht bovenlichaam" to "✓ gedaan", PlanText.pastRow(accepted.days[0], nl))
        assertEquals("Rust" to null, PlanText.pastRow(accepted.days[4], nl))
    }

    // ---- proposals ----

    @Test
    fun `a proposal says the new item and what it replaces`() {
        val p = accepted.proposals[0]
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), showDay = false, today = "2026-12-01", lang = nl)
        assertEquals("De coach stelt voor", v.title)
        assertEquals("19:30 Basketbal · Gewoon · 60 min", v.newLine)
        assertEquals("in plaats van Zwaar · 90 min", v.instead)
        assertEquals("Je gaf vandaag aan weinig energie te hebben. Een gewone training houdt je op koers.", v.why)
    }

    @Test
    fun `a proposal outside Week names the day`() {
        val p = accepted.proposals[0]
        val old = PlanText.oldWorkout(p, accepted.days)
        assertEquals("Vandaag 19:30 Basketbal · Gewoon · 60 min", PlanText.proposal(p, old, true, "2026-12-01", nl).newLine)
        assertEquals("Morgen 19:30 Basketbal · Gewoon · 60 min", PlanText.proposal(p, old, true, "2026-11-30", nl).newLine)
        assertEquals("Di 1 dec 19:30 Basketbal · Gewoon · 60 min", PlanText.proposal(p, old, true, "2026-12-08", nl).newLine)
    }

    @Test
    fun `a proposal that moves the time lists only the old start`() {
        val p = accepted.proposals[0].copy(change = ProposalChange(start = "20:30"))
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("20:30 Basketbal · Zwaar · 90 min", v.newLine)
        assertEquals("in plaats van 19:30", v.instead)
    }

    @Test
    fun `a proposal that changes the kind uses the kind word and the old name`() {
        val p = accepted.proposals[0].copy(change = ProposalChange(kind = PlannedKind.WALK, intensity = PlanIntensity.EASY, minutes = 30))
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("19:30 Wandelen · Rustig · 30 min", v.newLine)
        assertEquals("in plaats van Basketbal · Zwaar · 90 min", v.instead)
    }

    @Test
    fun `a rest proposal reads Rust and replaces the whole item`() {
        val p = accepted.proposals[0].copy(change = ProposalChange(rest = true))
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("19:30 Basketbal · Rust", v.newLine)
        assertEquals("in plaats van 19:30 Basketbal · Zwaar · 90 min", v.instead)
    }

    @Test
    fun `a fallback proposal uses the trigger words and ignores the server why`() {
        val p = accepted.proposals[0].copy(source = PlanSource.FALLBACK, why = "Tekst van de server")
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("Voorstel voor je plan", v.title)
        assertEquals("Je gaf vandaag aan weinig energie te hebben.", v.why)
        assertEquals("A spot you reported needs gentler movement now.", PlanText.proposalWhy(p.copy(trigger = dev.opencoach.mobile.api.ProposalTrigger.T4), en))
        assertEquals("Suggested change", PlanText.proposal(p, null, false, null, en).title)
    }

    @Test
    fun `a CHAT model proposal shows its why`() {
        val p = accepted.proposals[0].copy(source = PlanSource.MODEL, trigger = dev.opencoach.mobile.api.ProposalTrigger.CHAT, why = "Omdat je dat vroeg.")
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("Omdat je dat vroeg.", v.why)
    }

    @Test
    fun `an unknown trigger on a fallback proposal shows the fallback title without a reason`() {
        val p = accepted.proposals[0].copy(source = PlanSource.FALLBACK, trigger = dev.opencoach.mobile.api.ProposalTrigger.UNKNOWN, why = "Tekst van de server")
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("Voorstel voor je plan", v.title)
        assertNull(v.why)
    }

    @Test
    fun `a CHAT trigger on a fallback proposal shows no reason and does not throw`() {
        val p = accepted.proposals[0].copy(source = PlanSource.FALLBACK, trigger = dev.opencoach.mobile.api.ProposalTrigger.CHAT, why = "Tekst van de server")
        val v = PlanText.proposal(p, PlanText.oldWorkout(p, accepted.days), false, null, nl)
        assertEquals("Voorstel voor je plan", v.title)
        assertNull(v.why)
    }

    @Test
    fun `without the old workout the card shows only the new line`() {
        val p = accepted.proposals[0].copy(workout = null, workoutId = 999)
        assertNull(PlanText.oldWorkout(p, accepted.days))
        val v = PlanText.proposal(p, null, false, null, nl)
        assertEquals("Gewoon · 60 min", v.newLine)
        assertNull(v.instead)
    }

    @Test
    fun `the old workout comes from the snapshot or else from the shown days`() {
        val p = accepted.proposals[0]
        assertEquals(ProposalWorkout("2026-12-01", "19:30", PlannedKind.BASKETBALL, "Basketbal", PlanIntensity.HARD, 90), PlanText.oldWorkout(p, emptyList()))
        assertEquals("19:30", PlanText.oldWorkout(p.copy(workout = null), accepted.days)?.start)
    }

    @Test
    fun `more proposals say one or a number`() {
        assertEquals("Nog 1 voorstel in je week", PlanText.moreProposals(1, nl))
        assertEquals("Nog 3 voorstellen in je week", PlanText.moreProposals(3, nl))
        assertEquals("2 more suggestions in your week", PlanText.moreProposals(2, en))
    }

    // ---- chat ----

    @Test
    fun `a coach message is paragraphs and lists with the emphasis characters stripped`() {
        val blocks = PlanText.chatBlocks("Ik heb **vandaag** rustiger gemaakt.\nDat is beter.\n\nDit past:\n- gewone intensiteit\n- 60 minuten\n\nKlopt dat?")
        assertEquals(
            listOf(
                PlanText.ChatBlock.Paragraph("Ik heb vandaag rustiger gemaakt. Dat is beter."),
                PlanText.ChatBlock.Paragraph("Dit past:"),
                PlanText.ChatBlock.Bullets(listOf("gewone intensiteit", "60 minuten")),
                PlanText.ChatBlock.Paragraph("Klopt dat?"),
            ),
            blocks,
        )
        assertTrue(PlanText.chatBlocks("").isEmpty())
    }

    @Test
    fun `a message day is today yesterday or a short date`() {
        assertEquals("Vandaag", PlanText.chatDay("2026-12-01T12:00:00", "2026-12-01", nl)?.second)
        assertEquals("Gisteren", PlanText.chatDay("2026-11-30T12:00:00", "2026-12-01", nl)?.second)
        assertEquals("Yesterday", PlanText.chatDay("2026-11-30T12:00:00", "2026-12-01", en)?.second)
        assertEquals("Do 26 nov", PlanText.chatDay("2026-11-26T12:00:00", "2026-12-01", nl)?.second)
        assertNull(PlanText.chatDay(null, "2026-12-01", nl))
    }

    // ---- Vandaag ----

    @Test
    fun `the planned row names one workout with its intensity and two with their kinds`() {
        assertEquals("19:30 Basketbal · Zwaar", PlanText.plannedToday(accepted.acceptedToday, nl))
        assertEquals("Geen training", PlanText.plannedToday(emptyList(), nl))
        val two = listOf(tuesday, tuesday.copy(start = "07:00", kind = PlannedKind.STRENGTH, status = ItemStatus.DONE))
        assertEquals("19:30 Basketbal, 07:00 Kracht · ✓ gedaan", PlanText.plannedToday(two, nl))
    }

    // ---- weight ----

    @Test
    fun `the weight row says the number the trend and the way to the goal`() {
        val v = PlanText.weight(weightFixture(), nl)
        assertEquals("84,2${nb}kg", v.latest)
        assertEquals("Je gewicht daalt: 0,4${nb}kg per week.", v.trend)
        assertEquals("Nog 4,2${nb}kg tot 80,0${nb}kg.", v.goal)
        assertEquals("gewogen 28 nov$nb· laatste 90 dagen", v.foot)
        assertEquals("Gewicht 84,2${nb}kg, gewogen 28 november. Je gewicht daalt: 0,4${nb}kg per week. Nog 4,2${nb}kg tot 80,0${nb}kg.", v.spoken)
    }

    private fun adr48(json: String) = ApiJson.decodeFromString(WeightResponse.serializer(), json)

    @Test
    fun `ADR 0048 a weight beyond the goal says reached and never the distance past it`() {
        val v = PlanText.weight(adr48(Fixtures.adr48WeightBeyondGoal), nl)
        assertEquals("Je hebt je streefgewicht van 90,0${nb}kg bereikt.", v.goal)
        assertEquals(false, "0,6" in v.spoken.orEmpty(), v.spoken)
        assertEquals(true, "bereikt" in v.spoken.orEmpty(), v.spoken)
    }

    @Test
    fun `ADR 0048 a weight short of the goal says the distance the server gave`() {
        val v = PlanText.weight(adr48(Fixtures.adr48WeightToGoal), nl)
        assertEquals("Nog 4,1${nb}kg tot 90,0${nb}kg.", v.goal)
        assertEquals(true, "Nog 4,1${nb}kg tot 90,0${nb}kg." in v.spoken.orEmpty(), v.spoken)
    }

    @Test
    fun `ADR 0048 the distance is the servers and not the subtraction`() {
        // 94,1 - 90,0 = 4,1; the body says 3,7 and the page shows 3,7: nothing is computed here.
        val v = PlanText.weight(adr48(Fixtures.adr48WeightToGoal).copy(toGoalKg = 3.7), nl)
        assertEquals("Nog 3,7${nb}kg tot 90,0${nb}kg.", v.goal)
        // And the judgement is the server's too: not reached although the weight is below the goal.
        assertEquals("Nog 0,6${nb}kg tot 90,0${nb}kg.", PlanText.weight(adr48(Fixtures.adr48WeightBeyondGoal).copy(goalReached = false), nl).goal)
    }

    @Test
    fun `ADR 0048 a body without the two keys decodes and has no goal sentence`() {
        val older = adr48(Fixtures.adr48WeightToGoal.replace("\"toGoalKg\" : 4.1,", "").replace("\"goalReached\" : false,", ""))
        assertNull(older.toGoalKg)
        assertNull(older.goalReached)
        val v = PlanText.weight(older, nl)
        assertNull(v.goal)
        assertEquals("94,1${nb}kg", v.latest)
        assertEquals(false, "tot" in v.spoken.orEmpty(), v.spoken)
        // One key alone is no sentence either.
        assertNull(PlanText.weight(adr48(Fixtures.adr48WeightToGoal).copy(goalReached = null), nl).goal)
        assertNull(PlanText.weight(adr48(Fixtures.adr48WeightToGoal).copy(toGoalKg = null), nl).goal)
    }

    @Test
    fun `the weight trend has steady up no trend at goal and none states`() {
        val base = weightFixture()
        assertEquals("Je gewicht blijft gelijk.", PlanText.weight(base.copy(changePerWeekKg = 0.05), nl).trend)
        assertEquals("Your weight is going up: 0.3${nb}kg per week.", PlanText.weight(base.copy(changePerWeekKg = 0.3), en).trend)
        assertEquals("Nog te weinig weegmomenten voor een trend.", PlanText.weight(base.copy(changePerWeekKg = null), nl).trend)
        assertEquals("Je hebt je streefgewicht van 80,0${nb}kg bereikt.", PlanText.weight(base.copy(latestKg = 80.04, toGoalKg = 0.0, goalReached = true), nl).goal)
        assertNull(PlanText.weight(base.copy(goalKg = null, toGoalKg = null, goalReached = null), nl).goal)
        // ADR 0048 R35: the sentence takes the server's two values (owner 2026-12-16: 93,9 with "nog 4,1 tot 90,0" came from computing).
        assertEquals("Nog 3,9${nb}kg tot 90,0${nb}kg.", PlanText.weight(base.copy(latestKg = 93.9, avg7Kg = 94.1, goalKg = 90.0, toGoalKg = 3.9, goalReached = false), nl).goal)
        assertEquals("Nog 4,2${nb}kg tot 80,0${nb}kg.", PlanText.weight(base.copy(avg7Kg = null), nl).goal)
        val empty = PlanText.weight(WeightResponse(), nl)
        assertEquals("Nog geen weegmomenten in Garmin Connect.", empty.none)
        assertNull(empty.latest)
    }

    @Test
    fun `no trend says why and an unknown or missing reason reads as too few - ADR 0022 F24 10`() {
        val base = weightFixture().copy(changePerWeekKg = null)
        fun trend(reason: NoTrend?, lang: Lang = nl) = PlanText.weight(base.copy(noTrend = reason), lang).trend
        val few = "Nog te weinig weegmomenten voor een trend."
        assertEquals(few, trend(NoTrend.FEW))
        assertEquals("Je weegmomenten beslaan nog een te korte periode voor een trend.", trend(NoTrend.SHORT))
        assertEquals("Je gewicht schommelt nog te veel voor een trend.", trend(NoTrend.NOISY))
        assertEquals(few, trend(NoTrend.UNKNOWN))
        assertEquals(few, trend(null))
        assertEquals("Your weigh-ins cover too short a period for a trend yet.", trend(NoTrend.SHORT, en))
        assertEquals("Your weight still moves around too much for a trend.", trend(NoTrend.NOISY, en))
        assertTrue(PlanText.weight(base.copy(noTrend = NoTrend.SHORT), nl).spoken.orEmpty().contains("een te korte periode"))
    }

    // ---- settings ----

    @Test
    fun `the coach row and note follow available and enabled`() {
        assertEquals("Niet gekoppeld", PlanText.coachValue(CoachStatus(available = false), nl))
        assertEquals("Je hebt nog geen taalmodel gekoppeld.", PlanText.coachNote(CoachStatus(available = false), nl))
        assertEquals("Aan", PlanText.coachValue(CoachStatus(available = true, enabled = true), nl))
        assertEquals("Off", PlanText.coachValue(CoachStatus(available = true, enabled = false), en))
        assertEquals("De coach gebruikt Google Gemini.", PlanText.coachNote(CoachStatus(available = true, enabled = true, providerName = "Google Gemini"), nl))
        assertEquals("De coach gebruikt je taalmodel.", PlanText.coachNote(CoachStatus(provider = "openai-compatible", available = true, enabled = true), nl))
    }

    @Test
    fun `the links value counts calendars and names Mealie`() {
        val two = IntegrationsResponse(calendar = dev.opencoach.mobile.api.CalendarStatus(listOf(CalendarFeed(1, "a"), CalendarFeed(2, "b"))), mealie = MealieConnection(configured = true))
        assertEquals("2 agenda's · Mealie", PlanText.linksValue(two, nl))
        assertEquals("2 calendars · Mealie", PlanText.linksValue(two, en))
        assertEquals("1 agenda", PlanText.linksValue(IntegrationsResponse(calendar = dev.opencoach.mobile.api.CalendarStatus(listOf(CalendarFeed(1, "a")))), nl))
        assertEquals("Mealie", PlanText.linksValue(IntegrationsResponse(mealie = MealieConnection(configured = true)), nl))
        assertEquals("Niet gekoppeld", PlanText.linksValue(IntegrationsResponse(), nl))
    }

    @Test
    fun `a feed says when it was updated or why it failed`() {
        val ok = CalendarFeed(3, "Werk", FeedStatus.OK, null, "2026-12-01T09:30:00Z")
        assertTrue(PlanText.feedLine(ok, "2026-12-01", nl).matches(Regex("""bijgewerkt \d\d:\d\d""")) || PlanText.feedLine(ok, "2026-11-30", nl).matches(Regex("""bijgewerkt \d\d:\d\d""")))
        assertTrue(PlanText.feedLine(ok, "2026-12-05", nl).matches(Regex("""bijgewerkt \d+ (nov|dec), \d\d:\d\d""")))
        assertEquals("fetching…", PlanText.feedLine(CalendarFeed(1, "x", FeedStatus.PENDING), null, en))
        assertEquals("niet bereikbaar · we gebruiken de laatst opgehaalde tijden", PlanText.feedLine(CalendarFeed(1, "x", FeedStatus.FAILED, "UNREACHABLE"), null, nl))
        assertEquals("link werkt niet meer · we gebruiken de laatst opgehaalde tijden", PlanText.feedLine(CalendarFeed(1, "x", FeedStatus.FAILED, "HTTP_404"), null, nl))
        assertEquals("fout 500 van de server · we gebruiken de laatst opgehaalde tijden", PlanText.feedLine(CalendarFeed(1, "x", FeedStatus.FAILED, "HTTP_500"), null, nl))
        assertEquals("te groot (meer dan 5 MB) · we gebruiken de laatst opgehaalde tijden", PlanText.feedLine(CalendarFeed(1, "x", FeedStatus.FAILED, "TOO_LARGE"), null, nl))
    }

    @Test
    fun `the mealie status says recipes and time or the failure`() {
        val ok = MealieConnection(configured = true, status = FeedStatus.OK, recipeCount = 124, lastFetchedAt = "2026-12-01T06:00:00Z")
        assertTrue(PlanText.mealieStatusLine(ok, "2026-12-01", nl).startsWith("124 recepten · bijgewerkt "))
        assertEquals("fetching recipes…", PlanText.mealieStatusLine(ok.copy(status = FeedStatus.PENDING), null, en))
        assertEquals("fout bij ophalen", PlanText.mealieStatusLine(ok.copy(status = FeedStatus.FAILED), null, nl))
    }

    @Test
    fun `the profile lines read like the settings mock`() {
        val p = profile()
        assertEquals("Di 19:30 · Basketbal · Zwaar · 90 min", PlanText.fixedLine(p.fixedSessions[0], nl))
        assertEquals("Do 07:00 · Kracht · Gewoon · 45 min", PlanText.fixedLine(p.fixedSessions[1], nl))
        assertEquals("06:30 – 21:30 · 30 min ruimte rond afspraken", PlanText.timesLine(p, nl))
        assertEquals("80,0 kg vóór 1 mei", PlanText.weightGoalLine(p, nl).replace(nb, ' '))
        assertEquals("Avondeten", PlanText.mealSlotsLine(p, nl))
        assertEquals("—", PlanText.weightGoalLine(p.copy(weightGoalKg = null), nl))
    }

    @Test
    fun `the profile is valid only with ordered times and sane counts`() {
        val p = profile()
        assertTrue(PlanText.profileValid(p))
        assertFalse(PlanText.profileValid(p.copy(earliest = "22:00")))
        assertFalse(PlanText.profileValid(p.copy(bufferMinutes = 200)))
        assertFalse(PlanText.profileValid(p.copy(sessionsPerWeek = 15)))
        assertFalse(PlanText.profileValid(p.copy(goalText = "x".repeat(501))))
        assertFalse(PlanText.profileValid(p.copy(fixedSessions = p.fixedSessions.map { it.copy(minutes = 5) })))
    }
}
