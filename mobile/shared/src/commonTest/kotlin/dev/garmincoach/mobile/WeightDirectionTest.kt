package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FoodTarget
import dev.garmincoach.mobile.api.PaceCap
import dev.garmincoach.mobile.api.WeekBalance
import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.PlanText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F23, design D77: the weight direction in the text layer (ledger, how-line, doctor line, the 7-day line, the form helpers). */
class WeightDirectionTest {
    private val nl = Lang.NL
    private val en = Lang.EN
    private val nb = FoodText.NBSP

    private fun target(json: String) = foodDay(json).target!!
    private fun energy(t: FoodTarget, lang: Lang = nl) = FoodText.ledger(t, true, lang)[1]

    // ---- the DTOs ----

    @Test
    fun `the direction pace surplus and cap decode and an unknown code decodes to UNKNOWN`() {
        val gain = target(Fixtures.foodGain)
        assertEquals(WeightDirection.GAIN, gain.direction)
        assertEquals(0.5, gain.paceKgPerWeek)
        assertEquals(440.0, gain.surplusKcal)
        assertEquals(PaceCap.WEIGHT, gain.paceCap)
        val unknown = foodDay(Fixtures.foodGain.replace("\"GAIN\"", "\"BULK\"").replace("\"WEIGHT\"", "\"LEG\"")).target!!
        assertEquals(WeightDirection.UNKNOWN, unknown.direction)
        assertEquals(PaceCap.UNKNOWN, unknown.paceCap)
    }

    @Test
    fun `a target of an older server with a deficit reads as LOSE with the profile pace and adds up`() {
        val old = foodDay(Fixtures.adr22FoodExample).target!!
        assertTrue((old.deficitKcal ?: 0.0) > 0.0)
        assertEquals(WeightDirection.LOSE, FoodText.targetDirection(old))
        val rows = FoodText.ledger(old, true, nl, profilePace = 0.5)
        assertEquals("Afvallen, 0,5${nb}kg per week", rows[1].label)
        assertEquals(FoodText.signed(-(old.deficitKcal ?: 0.0), nl), rows[1].value)
        assertNull(rows[1].note)
        assertEquals("Wat je verbrandt, min wat je wilt afvallen, plus je training.", FoodText.howLine(old, nl))
        assertTrue(FoodText.targetDirectionValue(old, nl).startsWith("Afvallen"))
    }

    @Test
    fun `a profile of an older server with a pace reads as LOSE`() {
        val p = profile(Fixtures.planProfile).copy(weightDirection = null, weightPaceKgPerWeek = 0.5)
        assertEquals(WeightDirection.LOSE, FoodText.profileDirection(p))
        assertNull(FoodText.profileDirection(p.copy(weightPaceKgPerWeek = 0.0)))
    }

    @Test
    fun `an older server without the new fields decodes with the defaults`() {
        val old = foodDay(Fixtures.adr22FoodExample).target!!
        assertNull(old.direction)
        assertNull(old.paceKgPerWeek)
        assertEquals(0.0, old.surplusKcal)
        assertNull(old.paceCap)
        assertNull(foodDay(Fixtures.foodDay).weekBalance)
    }

    // ---- the ledger per direction ----

    @Test
    fun `LOSE shows the deficit row with a minus and no note`() {
        val row = energy(target(Fixtures.foodDay))
        assertEquals("Afvallen, 0,5${nb}kg per week", row.label)
        assertEquals("−${nb}550${nb}kcal", row.value)
        assertNull(row.note)
    }

    @Test
    fun `GAIN shows the surplus row with a plus and the weight cap note when capped`() {
        val row = energy(target(Fixtures.foodGain))
        assertEquals("Aankomen, 0,5${nb}kg per week", row.label)
        assertEquals("+${nb}440${nb}kcal", row.value)
        assertEquals("begrensd op 0,5${nb}% van je gewicht per week", row.note)
        assertEquals("Gaining 0.5${nb}kg a week", energy(target(Fixtures.foodGain), en).label)
        assertEquals("capped at 0.5% of your weight a week", energy(target(Fixtures.foodGain), en).note)
    }

    @Test
    fun `GAIN without a cap has no note`() {
        val row = energy(target(Fixtures.foodGainUncapped))
        assertEquals("Aankomen, 0,25${nb}kg per week", row.label)
        assertEquals("+${nb}275${nb}kcal", row.value)
        assertNull(row.note)
    }

    @Test
    fun `a capped LOSE keeps the chosen pace and says the cap`() {
        val row = energy(target(Fixtures.foodLoseCapped))
        assertEquals("Afvallen, 0,75${nb}kg per week", row.label)
        assertEquals("−${nb}770${nb}kcal", row.value)
        assertEquals("begrensd op 1${nb}% van je gewicht per week", row.note)
    }

    @Test
    fun `the kcal cap notes name 1000 for LOSE and 500 for GAIN`() {
        assertEquals("begrensd op 1.000${nb}kcal per dag", energy(target(Fixtures.foodLoseCapped).copy(paceCap = PaceCap.KCAL)).note)
        assertEquals("begrensd op 500${nb}kcal per dag", energy(target(Fixtures.foodGain).copy(paceCap = PaceCap.KCAL)).note)
        assertEquals("capped at 500${nb}kcal a day", energy(target(Fixtures.foodGain).copy(paceCap = PaceCap.KCAL), en).note)
    }

    @Test
    fun `HOLD shows Gewicht houden with zero kcal and no note`() {
        val row = energy(target(Fixtures.foodHold))
        assertEquals("Gewicht houden", row.label)
        assertEquals("0${nb}kcal", row.value)
        assertNull(row.note)
        assertEquals("Maintaining your weight", energy(target(Fixtures.foodHold), en).label)
    }

    @Test
    fun `not chosen shows Gewicht houden and says until you choose`() {
        val row = energy(target(Fixtures.foodUnset))
        assertEquals("Gewicht houden", row.label)
        assertEquals("0${nb}kcal", row.value)
        assertEquals("tot je kiest: afvallen, houden of aankomen", row.note)
    }

    @Test
    fun `a direction this app does not know is read as not chosen`() {
        val row = energy(target(Fixtures.foodHold).copy(direction = WeightDirection.UNKNOWN))
        assertEquals("tot je kiest: afvallen, houden of aankomen", row.note)
    }

    @Test
    fun `a reached goal shows Streefgewicht bereikt for LOSE and for GAIN`() {
        val gain = energy(target(Fixtures.foodGainReached))
        assertEquals("Streefgewicht bereikt", gain.label)
        assertEquals("0${nb}kcal", gain.value)
        assertNull(gain.note)
        assertEquals("Streefgewicht bereikt", energy(target(Fixtures.foodDay).copy(deficitKcal = 0.0)).label)
        assertEquals("Goal weight reached", energy(target(Fixtures.foodGainReached), en).label)
        assertFalse(FoodText.goalReachedTarget(target(Fixtures.foodHold)))
        assertFalse(FoodText.goalReachedTarget(target(Fixtures.foodUnset)))
    }

    @Test
    fun `the ledger floor row counts the surplus`() {
        val t = target(Fixtures.foodGain).copy(kcal = 3400.0, floorApplied = true)
        // 2700 - 0 - 0 + 440 + 200 = 3340; the floor added the rest.
        assertEquals(60.0, FoodText.floorExtra(t))
        assertEquals("+${nb}60${nb}kcal", FoodText.ledger(t, true, nl).first { it.label == "Ondergrens" }.value)
    }

    @Test
    fun `the how line follows the direction and HOLD and not chosen and a reached goal share one`() {
        assertEquals("Wat je verbrandt, min wat je wilt afvallen, plus je training.", FoodText.howLine(target(Fixtures.foodDay), nl))
        assertEquals("Wat je verbrandt, plus wat je wilt aankomen, plus je training.", FoodText.howLine(target(Fixtures.foodGain), nl))
        assertEquals("What you burn, plus what you want to gain, plus your training.", FoodText.howLine(target(Fixtures.foodGain), en))
        val hold = "Wat je verbrandt, plus je training."
        assertEquals(hold, FoodText.howLine(target(Fixtures.foodHold), nl))
        assertEquals(hold, FoodText.howLine(target(Fixtures.foodUnset), nl))
        assertEquals(hold, FoodText.howLine(target(Fixtures.foodGainReached), nl))
    }

    @Test
    fun `the doctor line is the deficit one with a deficit and the GAIN one with a surplus and none otherwise`() {
        assertEquals("target.medical", FoodText.medicalKey(target(Fixtures.foodDay)))
        assertEquals("target.medical.GAIN", FoodText.medicalKey(target(Fixtures.foodGain)))
        assertNull(FoodText.medicalKey(target(Fixtures.foodHold)))
        assertNull(FoodText.medicalKey(target(Fixtures.foodUnset)))
        assertNull(FoodText.medicalKey(target(Fixtures.foodGainReached)))
        assertTrue(nl.food["target.medical.GAIN"].contains("huisarts"))
        assertTrue(en.food["target.medical.GAIN"].contains("doctor"))
    }

    // ---- the read values ----

    @Test
    fun `the read value names the direction and the pace`() {
        assertEquals("Afvallen, 0,5${nb}kg per week", FoodText.profileDirectionValue(profile(), nl))
        assertEquals("Aankomen, 0,25${nb}kg per week", FoodText.profileDirectionValue(profile(Fixtures.planProfileGain), nl))
        assertEquals("Gewicht houden", FoodText.profileDirectionValue(profile(Fixtures.planProfileHold), nl))
        assertEquals("Nog niet gekozen", FoodText.profileDirectionValue(profile(Fixtures.planProfileUnset), nl))
        assertEquals("Gain 0.25${nb}kg a week", FoodText.profileDirectionValue(profile(Fixtures.planProfileGain), en))
        assertEquals("Not chosen yet", FoodText.profileDirectionValue(profile(Fixtures.planProfileUnset), en))
        assertNull(FoodText.profileDirectionValue(null, nl))
    }

    @Test
    fun `the door on Dagdoel reads the value of the target`() {
        assertEquals("Aankomen, 0,5${nb}kg per week", FoodText.targetDirectionValue(target(Fixtures.foodGain), nl))
        assertEquals("Nog niet gekozen", FoodText.targetDirectionValue(target(Fixtures.foodUnset), nl))
    }

    @Test
    fun `the paces per direction and the spoken option with its unit`() {
        assertEquals(listOf(0.25, 0.5, 0.75), FoodText.paces(WeightDirection.LOSE))
        assertEquals(listOf(0.25, 0.5), FoodText.paces(WeightDirection.GAIN))
        assertEquals(emptyList(), FoodText.paces(WeightDirection.HOLD))
        assertEquals(emptyList(), FoodText.paces(null))
        assertEquals("0,25 kg per week", FoodText.paceSpoken(0.25, nl))
        assertEquals("0.5 kg a week", FoodText.paceSpoken(0.5, en))
    }

    @Test
    fun `the note under the control follows the direction`() {
        assertEquals("Hoe snel je wilt afvallen. Je dagdoel gaat nooit onder je ondergrens.", FoodText.paceNote(WeightDirection.LOSE, nl))
        assertEquals("Je dagdoel is wat je verbrandt, plus je training.", FoodText.paceNote(WeightDirection.HOLD, nl))
        assertEquals(nl.food["profile.paceNote.GAIN"], FoodText.paceNote(WeightDirection.GAIN, nl))
        assertNull(FoodText.paceNote(null, nl))
    }

    @Test
    fun `the goal reached note shows only when the goal is on the reached side of the weight`() {
        // GAIN with 85 as the goal and 85,2 now: reached. LOSE with 80 and 85: not yet. A goal on the far side counts as reached.
        assertEquals("Met 85${nb}kg als streefgewicht ben je daar al: je dagdoel blijft op wat je verbrandt.", FoodText.goalReachedNote(WeightDirection.GAIN, 85.0, 85.2, nl))
        assertNull(FoodText.goalReachedNote(WeightDirection.GAIN, 85.0, 80.0, nl))
        assertNull(FoodText.goalReachedNote(WeightDirection.LOSE, 80.0, 85.0, nl))
        assertTrue(FoodText.goalReached(WeightDirection.LOSE, 80.0, 79.5))
        assertTrue(FoodText.goalReached(WeightDirection.LOSE, 90.0, 85.0))
        assertTrue(FoodText.goalReached(WeightDirection.GAIN, 80.0, 85.0))
        assertFalse(FoodText.goalReached(WeightDirection.HOLD, 80.0, 80.0))
        assertFalse(FoodText.goalReached(null, 80.0, 79.0))
        assertFalse(FoodText.goalReached(WeightDirection.LOSE, null, 79.0))
        assertFalse(FoodText.goalReached(WeightDirection.LOSE, 80.0, null))
    }

    @Test
    fun `the setup step GOAL has its words`() {
        assertEquals("Afvallen, houden of aankomen", PlanText.setupStep("GOAL", nl))
        assertEquals("Lose, maintain or gain", PlanText.setupStep("GOAL", en))
    }

    // ---- the 7-day line ----

    private fun week(kcal: Int, days: Int, lang: Lang = nl) = FoodText.weekLine(WeekBalance(kcal, days, "2026-12-01"), lang)

    @Test
    fun `a week under the targets says the absolute value and the days when fewer than 7 were counted`() {
        assertEquals("De laatste 7 dagen at je 1.060${nb}kcal minder dan je dagdoelen samen (6 van de 7 dagen volledig ingevuld).", week(-1060, 6))
        assertEquals("Over the last 7 days you ate 1,060${nb}kcal less than your targets added up (6 of the 7 days fully logged).", week(-1060, 6, en))
    }

    @Test
    fun `a week over the targets with all 7 days counted has no days tail`() {
        assertEquals("De laatste 7 dagen at je 360${nb}kcal meer dan je dagdoelen samen.", week(360, 7))
        assertEquals("Over the last 7 days you ate 360${nb}kcal more than your targets added up.", week(360, 7, en))
    }

    @Test
    fun `a week within 100 kcal is even in both directions and 100 itself is not`() {
        assertEquals("De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren (5 van de 7 dagen volledig ingevuld).", week(-50, 5))
        assertEquals("De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren.", week(90, 7))
        assertEquals("De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren.", week(0, 7))
        assertEquals("De laatste 7 dagen at je 100${nb}kcal meer dan je dagdoelen samen.", week(100, 7))
        assertEquals("De laatste 7 dagen at je 100${nb}kcal minder dan je dagdoelen samen.", week(-100, 7))
        assertEquals("Over the last 7 days you ate about what your targets added up to.", week(0, 7, en))
    }

    @Test
    fun `no balance from the server means no line`() {
        assertNull(FoodText.weekLine(null, nl))
        assertNull(foodDay(Fixtures.foodOver).weekBalance)
    }

    @Test
    fun `the week fixtures decode and give their line`() {
        assertEquals(WeekBalance(-1060, 6, "2026-12-01"), foodDay(Fixtures.foodWeekUnder).weekBalance)
        assertTrue(FoodText.weekLine(foodDay(Fixtures.foodWeekUnder).weekBalance, nl)!!.contains("minder dan je dagdoelen"))
        assertTrue(FoodText.weekLine(foodDay(Fixtures.foodWeekOver).weekBalance, nl)!!.contains("meer dan je dagdoelen"))
        assertTrue(FoodText.weekLine(foodDay(Fixtures.foodWeekEven).weekBalance, nl)!!.contains("ongeveer"))
    }
}
