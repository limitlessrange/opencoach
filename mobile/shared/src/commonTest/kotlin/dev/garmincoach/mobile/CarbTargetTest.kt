package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CarbGuide
import dev.garmincoach.mobile.api.CarbRef
import dev.garmincoach.mobile.api.CarbsNone
import dev.garmincoach.mobile.api.DayClass
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodRemaining
import dev.garmincoach.mobile.api.FoodTarget
import dev.garmincoach.mobile.api.FoodTotals
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.ItemStatus
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.TargetHistory
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.SessionMinutes
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F22 and design D76: the carb target and the fuel block, state by state, in the text layer (no Compose). */
class CarbTargetTest {
    private val nb = FoodText.NBSP
    private val nl = Lang.NL
    private val en = Lang.EN
    private val strict = Json { ignoreUnknownKeys = false }

    private fun week(json: String = Fixtures.planWeekLong) = ApiJson.decodeFromString(WeekResponse.serializer(), json)
    private fun target(json: String = Fixtures.foodDay): FoodTarget = assertNotNull(foodDay(json).target)
    private fun long(): PlannedWorkout = week().acceptedToday.single()
    private fun block(item: PlannedWorkout, lang: Lang = nl, pastDay: Boolean = false) = FoodText.fuelBlock(item, pastDay, lang)

    // ---- decoding: all new fields are optional, unknown codes are UNKNOWN ----

    @Test
    fun `the carb fixtures decode strictly and an older server answer decodes with the defaults`() {
        listOf(Fixtures.foodCarbsOn, Fixtures.foodCarbsLong, Fixtures.foodCarbsOffer, Fixtures.foodCarbsNoweight, Fixtures.foodCarbsNoroom, Fixtures.foodCarbsEmpty, Fixtures.foodCarbsOver)
            .forEach { strict.decodeFromString(FoodDay.serializer(), it) }
        val old = target()
        assertEquals(CarbGuide.OFF, old.carbGuide)
        assertNull(old.carbs)
        assertNull(old.carbsNone)
        assertEquals(0, old.trainingMinutes)
        assertEquals(0.0, old.longSpreadKcal)
        assertNull(foodDay().remaining?.carbsG)
        assertFalse(ApiJson.decodeFromString(dev.garmincoach.mobile.api.CoachProfile.serializer(), """{"enabled":true}""").carbGuide)
        assertTrue(week(Fixtures.planWeekAccepted).days.flatMap { it.workouts }.all { it.fuel == null })
    }

    @Test
    fun `the carb target decodes with its day class and reference weight`() {
        val c = assertNotNull(target(Fixtures.foodCarbsLong).carbs)
        assertEquals(345.0, c.g)
        assertEquals(630.0, c.guideG)
        assertEquals(7.0, c.gPerKg)
        assertTrue(c.capped)
        assertEquals(DayClass.LONG, c.dayClass)
        assertEquals(CarbRef.WEIGHT, c.refKg)
        assertEquals(CarbRef.GOAL, assertNotNull(target(Fixtures.foodCarbsOn).carbs).refKg)
        assertEquals(CarbsNone.NO_WEIGHT, target(Fixtures.foodCarbsNoweight).carbsNone)
        assertEquals(CarbsNone.NO_ROOM, target(Fixtures.foodCarbsNoroom).carbsNone)
        assertEquals(CarbGuide.OFFER, target(Fixtures.foodCarbsOffer).carbGuide)
    }

    @Test
    fun `an unknown guide state day class and reason decode to UNKNOWN`() {
        val json = """{"date":"2026-12-01","target":{"kcal":2000,"carbGuide":"LOUD","carbs":{"g":300,"dayClass":"EPIC","refKg":"MOON"},"carbsNone":"WHAT"}}"""
        val t = target(json)
        val carbs = assertNotNull(t.carbs)
        assertEquals(CarbGuide.UNKNOWN, t.carbGuide)
        assertEquals(DayClass.UNKNOWN, carbs.dayClass)
        assertEquals(CarbRef.UNKNOWN, carbs.refKg)
        assertEquals(CarbsNone.UNKNOWN, t.carbsNone)
        // An unknown guide state is read as OFF: no carb row without a target, no offer.
        assertNull(FoodText.carbRow(t.copy(carbs = null), nl))
        assertFalse(FoodText.carbOffer(t))
    }

    @Test
    fun `the history days carry the carb target of the day or nothing`() {
        val days = ApiJson.decodeFromString(TargetHistory.serializer(), """{"days":[{"date":"2026-11-30","targetKcal":2400,"carbTargetG":330},{"date":"2026-12-01","targetKcal":2250,"carbTargetG":null},{"date":"2026-12-02"}]}""").days
        assertEquals(listOf(330.0, null, null), days.map { it.carbTargetG })
    }

    // ---- Vandaag: the parts of the Eten row ----

    @Test
    fun `the Vandaag parts say what is left of the target the protein and the carbs`() {
        val p = FoodText.rowParts(foodDay(Fixtures.foodCarbsOn), nl)
        assertEquals("Nog 1.675${nb}kcal", p.kcal)
        assertEquals("nog 116${nb}g eiwit", p.protein)
        assertEquals("nog 290${nb}g koolhydraten", p.carbs)
        assertEquals("290${nb}g carbs to go", FoodText.rowParts(foodDay(Fixtures.foodCarbsOn), en).carbs)
        assertEquals("Nog 1.675${nb}kcal · nog 116${nb}g eiwit · nog 290${nb}g koolhydraten", FoodText.rowValue(foodDay(Fixtures.foodCarbsOn), nl))
    }

    @Test
    fun `the Vandaag button speaks the parts joined by commas`() {
        val day = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(820.0, 90.0, 210.0))
        assertEquals("Eten: Nog 820 kcal, nog 90 g eiwit, nog 210 g koolhydraten", FoodText.rowSpoken(FoodText.rowParts(day, nl), nl))
        assertEquals("Food: 820 kcal left, 90 g protein to go, 210 g carbs to go", FoodText.rowSpoken(FoodText.rowParts(day, en), en))
        assertEquals("Eten: niet geladen", FoodText.rowSpoken(null, nl))
        // Without carbs the spoken line is the old one with a comma for the dot.
        assertEquals("Eten: Nog 820 kcal, nog 48 g eiwit", FoodText.rowSpoken(FoodText.rowParts(foodDay(), nl), nl))
    }

    @Test
    fun `the carb part is left out once the kcal target is used up`() {
        val over = foodDay(Fixtures.foodCarbsOver)
        // The server still has carbs left (120 g) but the kcal are gone: asking for more food would be wrong.
        assertEquals(120.0, over.remaining?.carbsG)
        assertNull(FoodText.rowParts(over, nl).carbs)
        assertEquals("190${nb}kcal boven je doel · genoeg eiwit", FoodText.rowValue(over, nl))
        val exactly = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(0.0, 12.0, 40.0))
        assertNull(FoodText.rowParts(exactly, nl).carbs)
        assertEquals("Op je dagdoel · nog 12${nb}g eiwit", FoodText.rowValue(exactly, nl))
        val almost = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(0.4, 12.0, 40.0))
        assertNull(FoodText.rowParts(almost, nl).carbs, "0,4 kcal reads as Op je dagdoel")
        val oneLeft = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(1.0, 12.0, 40.0))
        assertNotNull(FoodText.rowParts(oneLeft, nl).carbs)
    }

    @Test
    fun `protein left reads from the rounded grams`() {
        val tiny = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(300.0, 0.3, 40.0))
        assertEquals("genoeg eiwit", FoodText.rowParts(tiny, nl).protein)
        val half = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(300.0, 0.6, 40.0))
        assertEquals("nog 1${nb}g eiwit", FoodText.rowParts(half, nl).protein)
    }

    @Test
    fun `enough carbs when the grams are used up and the part is left out when the carbs are unknown`() {
        val done = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(300.0, 50.0, 0.0))
        assertEquals("genoeg koolhydraten", FoodText.rowParts(done, nl).carbs)
        assertEquals("enough carbs", FoodText.rowParts(done, en).carbs)
        val almostDone = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(300.0, 50.0, 0.4))
        assertEquals("genoeg koolhydraten", FoodText.rowParts(almostDone, nl).carbs, "0,4 g never reads nog 0 g")
        // Intake exists but states no carbs: remaining.carbsG is null, so the row says nothing about carbs.
        val unknown = foodDay(Fixtures.foodCarbsOn).copy(remaining = FoodRemaining(300.0, 50.0, null))
        assertNull(FoodText.rowParts(unknown, nl).carbs)
    }

    @Test
    fun `a day with nothing logged names the carb goal and the guide off or offered adds no carbs`() {
        assertEquals("Doel 2.250${nb}kcal · 144${nb}g eiwit · 360${nb}g koolhydraten", FoodText.rowValue(foodDay(Fixtures.foodCarbsEmpty), nl))
        assertEquals("Target 2,250${nb}kcal · 144${nb}g protein · 360${nb}g carbs", FoodText.rowValue(foodDay(Fixtures.foodCarbsEmpty), en))
        assertNull(FoodText.rowParts(foodDay(Fixtures.foodCarbsOffer), nl).carbs)
        assertNull(FoodText.rowParts(foodDay(Fixtures.foodCarbsNoweight), nl).carbs)
        assertNull(FoodText.rowParts(foodDay(Fixtures.foodCarbsNoroom), nl).carbs)
        assertNull(FoodText.rowParts(foodDay(), nl).carbs)
    }

    @Test
    fun `the row without a target never has a carb part`() {
        val noTarget = foodDay(Fixtures.foodCarbsOn).copy(target = null, remaining = null)
        assertNull(FoodText.rowParts(noTarget, nl).carbs)
        val nothing = noTarget.copy(intakeSource = IntakeSource.NONE, totals = FoodTotals())
        assertEquals("Nog niets vandaag", FoodText.rowParts(nothing, nl).kcal)
    }

    // ---- Eten: the day line ----

    @Test
    fun `the day line puts the carbs of the target after the protein`() {
        assertEquals("Eiwit 28 van 144${nb}g · koolhydraten 70 van 360${nb}g · vet 18${nb}g", FoodText.macroLine(foodDay(Fixtures.foodCarbsOn), nl))
        assertEquals("Protein 28 of 144${nb}g · carbs 70 of 360${nb}g · fat 18${nb}g", FoodText.macroLine(foodDay(Fixtures.foodCarbsOn), en))
    }

    @Test
    fun `the day line of a day with nothing logged says carbs target`() {
        assertEquals("Eiwitdoel 144${nb}g · koolhydratendoel 360${nb}g", FoodText.macroLine(foodDay(Fixtures.foodCarbsEmpty), nl))
        assertEquals("Protein target 144${nb}g · carbs target 360${nb}g", FoodText.macroLine(foodDay(Fixtures.foodCarbsEmpty), en))
        // Guide off: the old line, protein only.
        assertEquals("Eiwitdoel 144${nb}g", FoodText.macroLine(foodDay(Fixtures.foodEmpty), nl))
    }

    @Test
    fun `the day line without a carb target keeps the plain carbs part`() {
        assertEquals("Eiwit 96 van 144${nb}g · koolhydraten 150${nb}g · vet 48${nb}g", FoodText.macroLine(foodDay(), nl))
        // The guide on without a target (NO_ROOM, something logged): the carbs eaten, no "van".
        val noRoom = foodDay(Fixtures.foodCarbsNoroom).copy(intakeSource = IntakeSource.GARMINCOACH, totals = FoodTotals(500.0, 20.0, 60.0, 10.0))
        assertEquals("Eiwit 20 van 144${nb}g · koolhydraten 60${nb}g · vet 10${nb}g", FoodText.macroLine(noRoom, nl))
    }

    // ---- Dagdoel: the ledger ----

    @Test
    fun `the ledger has the carb row after Eiwit with its note and the training minutes`() {
        val rows = FoodText.ledger(target(Fixtures.foodCarbsOn), goalWeight = true, lang = nl)
        assertEquals(listOf("Wat je verbrandt", "Afvallen, 0,5${nb}kg per week", "Je training vandaag", "Dagdoel", "Eiwit", "Koolhydraten"), rows.map { it.label })
        assertEquals("60 min, gepland of gedaan", rows[2].note)
        val carbs = rows.last()
        assertEquals("360${nb}g", carbs.value)
        assertEquals("5${nb}g per kilo van je streefgewicht op een gewone trainingsdag", carbs.note)
        assertNull(carbs.extraNote)
        val english = FoodText.ledger(target(Fixtures.foodCarbsOn), true, en).last()
        assertEquals("Carbs", english.label)
        assertEquals("5${nb}g per kilo of your goal weight on a normal training day", english.note)
    }

    @Test
    fun `the carb note names the weight when the kilos are of the weight`() {
        val note = FoodText.ledger(target(Fixtures.foodCarbsLong), false, nl).last().note
        assertEquals("7${nb}g per kilo van je gewicht op een dag met een lange training", note)
    }

    @Test
    fun `a capped carb row adds the guide grams as a second foot line and a spread row appears`() {
        val rows = FoodText.ledger(target(Fixtures.foodCarbsLong), false, nl)
        // The long-day fixture has no deficit (LOSE at goal weight), so the second row is "Streefgewicht bereikt".
        assertEquals(listOf("Wat je verbrandt", "Streefgewicht bereikt", "Je training vandaag", "Lange trainingen, over de week verdeeld", "Dagdoel", "Eiwit", "Koolhydraten"), rows.map { it.label })
        assertEquals("+${nb}500${nb}kcal", rows[2].value)
        assertEquals("210 min, gepland of gedaan", rows[2].note)
        assertEquals("−${nb}43${nb}kcal", rows[3].value)
        assertEquals("zo klopt het over de hele week", rows[3].note)
        assertEquals("345${nb}g", rows.last().value)
        assertEquals("minder dan de 630${nb}g voor deze dag, zodat het binnen je dagdoel past", rows.last().extraNote)
        assertEquals("Koolhydraten: 345 g, 7 g per kilo van je gewicht op een dag met een lange training, minder dan de 630 g voor deze dag, zodat het binnen je dagdoel past", FoodText.ledgerSpoken(rows.last()))
    }

    @Test
    fun `an uncapped carb row has no second line and no spread row without a long day`() {
        val rows = FoodText.ledger(target(Fixtures.foodCarbsOn), true, nl)
        assertNull(rows.last().extraNote)
        assertTrue(rows.none { it.label == nl.food["target.spread"] })
    }

    @Test
    fun `the floor row counts the long day spread`() {
        val t = target(Fixtures.foodCarbsLong).copy(kcal = 3300.0, floorApplied = true)
        // 2700 - 0 - 43 + 500 = 3157; the floor added the rest.
        assertEquals(143.0, FoodText.floorExtra(t))
        assertEquals("+${nb}143${nb}kcal", FoodText.ledger(t, true, nl).first { it.label == "Ondergrens" }.value)
    }

    @Test
    fun `the guide on without a weight or without room shows an empty value and says why`() {
        val noWeight = FoodText.ledger(target(Fixtures.foodCarbsNoweight), false, nl).last()
        assertEquals("Koolhydraten", noWeight.label)
        assertEquals("", noWeight.value)
        assertEquals("Daarvoor is je gewicht nodig.", noWeight.note)
        assertEquals("Koolhydraten, Daarvoor is je gewicht nodig.", FoodText.ledgerSpoken(noWeight))
        val noRoom = FoodText.ledger(target(Fixtures.foodCarbsNoroom), false, nl).last()
        assertEquals("Je dagdoel laat vandaag te weinig ruimte voor een richtlijn.", noRoom.note)
        assertEquals("This needs your weight.", FoodText.ledger(target(Fixtures.foodCarbsNoweight), false, en).last().note)
    }

    @Test
    fun `the guide off or offered has no carb row and only the offer has the door`() {
        val off = target()
        val offer = target(Fixtures.foodCarbsOffer)
        assertTrue(FoodText.ledger(off, true, nl).none { it.label == "Koolhydraten" })
        assertTrue(FoodText.ledger(offer, true, nl).none { it.label == "Koolhydraten" })
        assertFalse(FoodText.carbOffer(off))
        assertTrue(FoodText.carbOffer(offer))
        assertFalse(FoodText.carbOffer(target(Fixtures.foodCarbsOn)))
    }

    @Test
    fun `the doctor line shows with the carb amounts and never without them`() {
        val line = "Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek deze hoeveelheden dan eerst met je arts of diabetesverpleegkundige."
        assertEquals(line, FoodText.carbMedical(target(Fixtures.foodCarbsOn), nl))
        assertEquals(line, FoodText.carbMedical(target(Fixtures.foodCarbsLong), nl))
        assertNull(FoodText.carbMedical(target(Fixtures.foodCarbsOffer), nl))
        assertNull(FoodText.carbMedical(target(Fixtures.foodCarbsNoweight), nl))
        assertNull(FoodText.carbMedical(target(), nl))
    }

    // ---- Week: the fuel block ----

    @Test
    fun `a long session shows the fuel block with the lines and the gut line at 90 grams`() {
        val b = assertNotNull(block(long()))
        assertEquals("Eten rond deze training", b.title)
        assertEquals(
            listOf(
                "Ervoor: een maaltijd met ongeveer 70${nb}g koolhydraten, 2 tot 3 uur voor de start.",
                "Tijdens: 60 tot 90${nb}g koolhydraten per uur, te beginnen in het eerste half uur.",
                "Meer dan 60${nb}g per uur alleen als je maag dat gewend is.",
                "Erna: binnen 2 uur een maaltijd met ongeveer 70${nb}g koolhydraten en 20${nb}g eiwit.",
            ),
            b.lines,
        )
        assertEquals("Een richtlijn voor sporters, geen voorschrift. Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek deze hoeveelheden dan eerst met je arts of diabetesverpleegkundige.", b.foot)
        assertTrue(b.spoken.startsWith("Eten rond deze training. Ervoor: een maaltijd met ongeveer 70 g koolhydraten"))
        assertEquals("Food around this session", block(long(), en)?.title)
    }

    @Test
    fun `a run with at most 60 grams an hour has no gut line`() {
        val run = week().days.first { it.date == "2026-12-05" }.workouts.single()
        val b = assertNotNull(block(run))
        assertEquals(3, b.lines.size)
        assertTrue(b.lines.none { it.startsWith("Meer dan 60") })
        assertEquals("Tijdens: 30 tot 60${nb}g koolhydraten per uur, te beginnen in het eerste half uur.", b.lines[1])
    }

    @Test
    fun `the fuel block is hidden on a skipped item and on a past day and without fuel`() {
        val item = long()
        assertNotNull(block(item))
        assertNull(block(item.copy(status = ItemStatus.SKIPPED)), "skipped")
        assertNull(block(item, pastDay = true), "past day")
        assertNull(block(item.copy(fuel = null)), "no fuel")
        // The server's own null on a skipped swim and on a strength item.
        week().days.flatMap { it.workouts }.filter { it.kind == PlannedKind.STRENGTH || it.status == ItemStatus.SKIPPED }.forEach { assertNull(block(it)) }
        // Done is not skipped: a done item on today still shows (the day is not over).
        assertNotNull(block(item.copy(status = ItemStatus.DONE)))
    }

    @Test
    fun `the week decodes fuel on the long items and null elsewhere`() {
        val w = week()
        val tuesday = w.days.first { it.date == "2026-12-01" }.workouts.single()
        val fuel = assertNotNull(tuesday.fuel)
        assertEquals(60.0, fuel.duringMinGPerHour)
        assertEquals(90.0, fuel.duringMaxGPerHour)
        assertEquals(20.0, fuel.afterProteinG)
        assertNull(w.days.first { it.date == "2026-12-02" }.workouts.single().fuel)
        assertEquals(fuel, w.acceptedToday.single().fuel)
        strict.decodeFromString(WeekResponse.serializer(), Fixtures.planWeekLong)
    }

    // ---- the profile form: minutes of a fixed session ----

    @Test
    fun `the minutes step by 5 up to 120 and by 15 from 120 to 300 for a long kind`() {
        val run = PlannedKind.RUN
        assertEquals(65, SessionMinutes.up(60, run))
        assertEquals(120, SessionMinutes.up(115, run))
        assertEquals(120, SessionMinutes.up(118, run), "an off-step value lands on 120")
        assertEquals(135, SessionMinutes.up(121, run), "an off-step value lands on the next grid step")
        assertEquals(120, SessionMinutes.down(122), "down from an off-step value stops at 120")
        assertEquals(135, SessionMinutes.up(120, run))
        assertEquals(285, SessionMinutes.up(270, run))
        assertEquals(300, SessionMinutes.up(285, run))
        assertEquals(300, SessionMinutes.up(300, run), "stops at 300")
        assertEquals(10, SessionMinutes.down(10), "stops at 10")
        assertEquals(10, SessionMinutes.down(15))
        assertEquals(115, SessionMinutes.down(120))
        assertEquals(120, SessionMinutes.down(135))
        assertEquals(285, SessionMinutes.down(300))
        // From 10 to 300 and back is a closed walk of whole steps.
        var m = 10
        var steps = 0
        while (m < 300) { m = SessionMinutes.up(m, run); steps++ }
        assertEquals(22 + 12, steps)
        while (m > 10) { m = SessionMinutes.down(m); steps-- }
        assertEquals(0, steps)
    }

    @Test
    fun `a kind outside run ride swim and walk stops at 120 and a kind change clamps`() {
        listOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM, PlannedKind.WALK).forEach { assertEquals(300, SessionMinutes.max(it), "$it") }
        listOf(PlannedKind.STRENGTH, PlannedKind.BASKETBALL, PlannedKind.YOGA, PlannedKind.MOBILITY, PlannedKind.OTHER).forEach { assertEquals(120, SessionMinutes.max(it), "$it") }
        assertEquals(120, SessionMinutes.up(120, PlannedKind.STRENGTH))
        assertEquals(120, SessionMinutes.up(115, PlannedKind.BASKETBALL))
        assertEquals(120, SessionMinutes.clamp(240, PlannedKind.BASKETBALL))
        assertEquals(240, SessionMinutes.clamp(240, PlannedKind.CYCLING))
        assertEquals(300, SessionMinutes.clamp(400, PlannedKind.SWIM))
        assertEquals(10, SessionMinutes.clamp(5, PlannedKind.RUN))
    }
}
