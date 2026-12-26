package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.ManualWorkoutList
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.api.TargetSource
import dev.opencoach.mobile.api.VerloopWeek
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.VerloopText
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0033 O3 fix round 2 (docs/design/onboarding/o3-fixes-2.md): the shared rules behind C1-C9 of the app. */
class NoGarminFix2Test {
    private val strict = Json { ignoreUnknownKeys = false }
    private val lenient = Json { ignoreUnknownKeys = true }
    private val nbsp = Char(0xA0)

    private fun status(json: String) = lenient.decodeFromString<Status>(json)
    private fun bodyTarget() = assertNotNull(strict.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget).target)

    // ---- C1 (E43): the answered check-in card on a CHECKIN call ----

    @Test
    fun `a CHECKIN call repeats nothing in the answered check-in card`() {
        val checkin = status(Fixtures.adr33StatusCheckinEnergy4)
        assertTrue(StatusText.isCheckin(checkin))
        assertNull(StatusText.strip(checkin, Lang.NL).saved, "no Meegenomen sentence and no Je advies blijft")
        assertEquals(Lang.NL.noGarmin["nog.checkin.edit"], StatusText.checkinEditDoor(checkin, Lang.NL))
        assertEquals("Meegenomen", StatusText.takenNow(checkin, "Normale dag", Lang.NL))
        // A GARMIN call keeps its card and its "je advies blijft" head.
        val garmin = status(Fixtures.status)
        assertFalse(StatusText.isCheckin(garmin))
        assertNull(StatusText.checkinEditDoor(garmin, Lang.NL))
        assertEquals("Meegenomen · je advies blijft Normale dag", StatusText.takenNow(garmin, "Normale dag", Lang.NL))
    }

    // ---- C2 (E44) and C5 (E47): the expenditure line of the charts ----

    private val adaptive = TargetHistoryDay("2026-12-01", expenditureKcal = 2400.0, source = TargetSource.ADAPTIVE, targetKcal = 2000.0)
    private val garmin = TargetHistoryDay("2026-12-02", expenditureKcal = 2300.0, source = TargetSource.GARMIN, targetKcal = 2000.0)
    private fun body(date: String, e: Double, t: Double) = TargetHistoryDay(date, expenditureKcal = e, source = TargetSource.BODY, targetKcal = t)

    @Test
    fun `a BODY expenditure line has its own key and end label`() {
        val words = FoodText.expenditureWords(listOf(adaptive, body("2026-12-03", 2138.0, 2140.0)))
        assertEquals("target.history.keyExpenditure.BODY", words.keyKey)
        assertEquals("target.history.expenditure.BODY", words.endKey)
        val learned = FoodText.expenditureWords(listOf(body("2026-12-01", 2138.0, 2140.0), adaptive.copy(date = "2026-12-04")))
        assertEquals("target.history.keyExpenditure", learned.keyKey)
        assertEquals("target.history.expenditure", learned.endKey)
        listOf(Lang.NL, Lang.EN).forEach { lang ->
            assertEquals(lang.food["target.history.keyExpenditure.BODY"], lang.food[words.keyKey])
            assertFalse("Garmin" in lang.food[words.endKey])
        }
    }

    @Test
    fun `a line within 5 kcal of the target on every drawn day is not drawn without a Garmin`() {
        val flat = listOf(body("2026-12-01", 2140.0, 2140.0), TargetHistoryDay("2026-12-02", targetKcal = 2140.0), body("2026-12-03", 2138.0, 2140.0))
        assertTrue(FoodText.hideFlatExpenditure(flat, GarminMode.NONE).all { it.expenditureKcal == null })
        assertTrue(FoodText.hideFlatExpenditure(flat, null).all { it.expenditureKcal == null })
        // The edge is inclusive (the rounding step 10 / 2, as the web); 6 kcal apart is a line.
        val edge = listOf(body("2026-12-01", 2135.0, 2140.0), body("2026-12-03", 2145.0, 2140.0))
        assertTrue(FoodText.hideFlatExpenditure(edge, GarminMode.PENDING).all { it.expenditureKcal == null })
        val apart = listOf(body("2026-12-01", 2140.0, 2140.0), body("2026-12-03", 2134.0, 2140.0))
        assertEquals(listOf(2140.0, 2134.0), FoodText.hideFlatExpenditure(apart, GarminMode.NONE).map { it.expenditureKcal })
        // Any source: a learned line that meets the target on every drawn day is flat too.
        val learned = listOf(adaptive.copy(expenditureKcal = 2000.0), adaptive.copy(date = "2026-12-02", expenditureKcal = 2003.0))
        assertTrue(FoodText.hideFlatExpenditure(learned, GarminMode.NONE).all { it.expenditureKcal == null })
        // One day away from the target keeps the whole line.
        val mixed = listOf(body("2026-12-01", 2140.0, 2140.0), adaptive.copy(date = "2026-12-02", expenditureKcal = 2400.0))
        assertEquals(listOf(2140.0, 2400.0), FoodText.hideFlatExpenditure(mixed, GarminMode.NONE).map { it.expenditureKcal })
    }

    @Test
    fun `with a Garmin a line that equals the target is kept`() {
        val flat = listOf(body("2026-12-01", 2140.0, 2140.0), body("2026-12-03", 2138.0, 2140.0))
        assertEquals(listOf(2140.0, 2138.0), FoodText.hideFlatExpenditure(flat, GarminMode.CONNECTED).map { it.expenditureKcal })
    }

    @Test
    fun `ADAPTIVE is drawn in every mode and GARMIN only with a Garmin`() {
        val days = listOf(adaptive, garmin)
        listOf(GarminMode.NONE, GarminMode.PENDING, null).forEach { mode ->
            assertEquals(listOf(2400.0, null), FoodText.chartExpenditure(days, mode).map { it.expenditureKcal }, "$mode")
        }
        assertEquals(listOf(2400.0, 2300.0), FoodText.chartExpenditure(days, GarminMode.CONNECTED).map { it.expenditureKcal })
    }

    // ---- C3 (E45): empty weeks of mode NONE ----

    @Test
    fun `a NONE week without a manual session says so under its heading`() {
        val base = status(Fixtures.adr33StatusCheckinNone)
        val week = strict.decodeFromString<VerloopWeek>(Fixtures.adr33VerloopWeekManualRun)
        val s = base.copy(weeks = base.weeks.dropLast(1) + week)
        val rows = VerloopText.weeks(s, Lang.NL, garmin = false)
        assertNull(rows.first().empty, "the week with a run has its sport line")
        val empty = rows.drop(1)
        assertTrue(empty.isNotEmpty())
        empty.forEach {
            assertEquals(Lang.NL.noGarmin["nog.week.empty"], it.empty)
            assertTrue(it.spoken.endsWith(Lang.NL.noGarmin["nog.week.empty"]), it.spoken)
        }
        // With a Garmin a week never says it.
        assertTrue(VerloopText.weeks(s, Lang.NL, garmin = true).all { it.empty == null })
    }

    // ---- C4 (E46): said once, and lines that do not split ----

    @Test
    fun `Zo leert het says een keer per week once without a Garmin`() {
        val target = bodyTarget()
        listOf(Lang.NL to "een keer per week", Lang.EN to "once a week").forEach { (lang, phrase) ->
            val text = FoodText.learnLines(target, null, lang, mode = GarminMode.NONE).joinToString("\n").replace(nbsp, ' ')
            assertEquals(1, Regex(phrase).findAll(text).count(), text)
        }
    }

    @Test
    fun `the floor note keeps 1200 kcal together and the weight readout keeps its own word`() {
        val target = bodyTarget()
        val lines = FoodText.learnLines(target, null, Lang.NL, mode = GarminMode.NONE)
        assertTrue(lines.any { "1.200${nbsp}kcal" in it }, lines.toString())
        val manual = lenient.decodeFromString<WeightResponse>(Fixtures.adr33WeightManualPoints.replace("\"source\" : \"GARMIN\"", "\"source\" : \"MANUAL\""))
        val foot = PlanText.weight(manual, Lang.NL).foot.orEmpty()
        assertTrue(foot.endsWith("$nbsp· ${Lang.NL.noGarmin["nog.weight.manual"]}"), foot)
        assertTrue(" ·" !in foot, "no line can start with a dot: $foot")
    }

    // ---- C6 (E48): floorBasis null of a stored day ----

    @Test
    fun `a stored day without floorBasis says the Garmin floor line only with a Garmin`() {
        val stored = assertNotNull(lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace(",\n    \"floorBasis\" : \"BODY\"", "")).target)
        assertNull(stored.floorBasis)
        assertEquals("target.floorNote", FoodText.floorNoteKey(stored, GarminMode.CONNECTED))
        assertNull(FoodText.floorNoteKey(stored, GarminMode.NONE))
        assertNull(FoodText.floorNoteKey(stored, GarminMode.PENDING))
        assertNull(FoodText.floorNoteKey(stored, null))
        val lines = FoodText.learnLines(stored, null, Lang.NL, mode = GarminMode.NONE)
        assertTrue(lines.none { it == Lang.NL.food["target.floorNote"] || "Garmin" in it }, lines.toString())
    }

    // ---- C8: one kind order on both clients ----

    @Test
    fun `the kinds follow the contract order`() {
        assertEquals(
            listOf(
                PlannedKind.STRENGTH, PlannedKind.RUN, PlannedKind.BASKETBALL, PlannedKind.YOGA, PlannedKind.CYCLING, PlannedKind.WALK,
                PlannedKind.MOBILITY, PlannedKind.SWIM, PlannedKind.OTHER,
            ),
            NoGarminText.kinds,
        )
        assertEquals(
            listOf("Kracht", "Hardlopen", "Basketbal", "Yoga", "Fietsen", "Wandelen", "Rekken en losmaken", "Zwemmen", "Anders"),
            NoGarminText.kinds.map { PlanText.kind(it, Lang.NL) },
        )
    }

    // ---- C9: no Garmin words while the mode is not known ----

    @Test
    fun `the mode is known only once functions answered`() {
        val none = strict.decodeFromString<FunctionsView>(Fixtures.adr33FunctionsNone)
        assertNull(NoGarminText.knownMode(LoadState.Loading))
        // ADR 0033 section 9 "Compatibility": any failure of /api/functions reads as CONNECTED (a server from before ADR 0033, an
        // outage, no network): the pre-O3 app, nothing hidden. Only Loading waits.
        assertEquals(GarminMode.CONNECTED, NoGarminText.knownMode(LoadState.Error(ApiException(ApiException.Kind.NETWORK))))
        assertEquals(GarminMode.CONNECTED, NoGarminText.knownMode(LoadState.Error(ApiException(ApiException.Kind.HTTP, 500))))
        assertEquals(GarminMode.CONNECTED, NoGarminText.knownMode(LoadState.Error(ApiException(ApiException.Kind.HTTP, 404))))
        assertEquals(GarminMode.NONE, NoGarminText.knownMode(LoadState.Data(none)))
        assertEquals(GarminMode.CONNECTED, NoGarminText.knownMode(LoadState.Data(none.copy(garmin = GarminMode.UNKNOWN))))
        assertEquals(GarminMode.CONNECTED, NoGarminText.knownMode(null), "no functions store: the CONNECTED app as before O3")
    }

    @Test
    fun `while the mode is not known the learn lines name no Garmin`() {
        val target = bodyTarget()
        val stored = assertNotNull(lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace(",\n    \"floorBasis\" : \"BODY\"", "")).target)
        listOf(target, stored).forEach { t ->
            val lines = FoodText.learnLines(t, null, Lang.NL, mode = null)
            assertTrue(lines.none { "Garmin" in it }, lines.toString())
            assertFalse(Lang.NL.food["target.learn.weight"] in lines)
            assertFalse(Lang.NL.food["target.learn.weight.manual"] in lines)
        }
    }

    // ---- A2: the manual row stacks at an accessibility size ----

    @Test
    fun `a manual row joins its parts on one line and stacks them one a line`() {
        val w = strict.decodeFromString<ManualWorkoutList>(Fixtures.adr33ManualWorkoutsList).workouts.first()
        val row = NoGarminText.workoutRow(w, Lang.NL)
        assertEquals(3, row.parts.size)
        assertEquals(row.parts.joinToString("$nbsp· "), row.meta)
        assertEquals((row.parts + listOfNotNull(row.distance)).joinToString("\n"), row.stacked)
        assertTrue(row.distance == null || row.stacked.endsWith("\n${row.distance}"), "the distance closes the stack: ${row.stacked}")
        assertTrue(row.parts.first().contains(nbsp), "weekday and day stay together: ${row.parts.first()}")
        assertFalse(row.spoken.contains(nbsp))
    }
}
