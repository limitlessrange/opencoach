package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.GoalSource
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.text.garminGoalToName
import dev.garmincoach.mobile.text.goalDiffersInGarmin
import dev.garmincoach.mobile.text.goalRowValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0040 R2 and R5: when the goals differ in Garmin, and what Gewicht's Streefgewicht row says. */
class WeightGoalTest {
    private fun differs(goal: Double?, source: GoalSource?, garmin: Double?) = goalDiffersInGarmin(goal, source, garmin)
    private val nl = Lang.NL
    private val nb = Char(0xA0)

    @Test
    fun `80 against 93 differs`() = assertTrue(differs(80.0, GoalSource.PROFILE, 93.0))

    @Test
    fun `80 point 04 against 80 does not differ`() = assertFalse(differs(80.04, GoalSource.PROFILE, 80.0))

    @Test
    fun `80 point 05 against 80 point 1 does not differ`() = assertFalse(differs(80.05, GoalSource.PROFILE, 80.1))

    @Test
    fun `80 point 05 against 80 differs`() = assertTrue(differs(80.05, GoalSource.PROFILE, 80.0))

    @Test
    fun `a Garmin goal source does not differ`() = assertFalse(differs(80.0, GoalSource.GARMIN, 93.0))

    @Test
    fun `no Garmin goal does not differ`() = assertFalse(differs(80.0, GoalSource.PROFILE, null))

    @Test
    fun `no goal at all does not differ`() = assertFalse(differs(null, null, 93.0))

    @Test
    fun `the name to show is the Garmin goal only when they differ`() {
        val w = WeightResponse(goalKg = 90.0, goalSource = GoalSource.PROFILE, garminGoalKg = 93.0)
        assertEquals(93.0, garminGoalToName(w))
        assertNull(garminGoalToName(w.copy(garminGoalKg = 90.04)))
        assertNull(garminGoalToName(null))
    }

    @Test
    fun `the weight response carries garminGoalKg and an older server has none`() {
        val with = ApiJson.decodeFromString(WeightResponse.serializer(), """{"goalKg":90.0,"goalSource":"PROFILE","garminGoalKg":93.0,"points":[]}""")
        assertEquals(93.0, with.garminGoalKg)
        assertTrue(goalDiffersInGarmin(with))
        assertNull(ApiJson.decodeFromString(WeightResponse.serializer(), """{"goalKg":90.0,"goalSource":"PROFILE","points":[]}""").garminGoalKg)
    }

    private fun profile(kg: Double?, date: String?) = CoachProfile(weightGoalKg = kg, weightGoalDate = date)

    @Test
    fun `the row says the profile line when the profile has a goal with a date`() {
        val w = WeightResponse(goalKg = 80.0, goalSource = GoalSource.PROFILE, garminGoalKg = 93.0)
        val p = profile(80.0, "2027-05-01")
        val line = goalRowValue(p, w, nl)
        assertEquals(PlanText.weightGoalLine(p, nl), line)
        assertTrue(line?.contains("80,0") == true && line.contains("mei"), "the kg and the date: $line")
    }

    @Test
    fun `the row says the Garmin goal with one decimal when the profile has none`() {
        val w = WeightResponse(goalKg = 80.0, goalSource = GoalSource.GARMIN, garminGoalKg = 80.0)
        assertEquals("80,0${nb}kg", goalRowValue(profile(null, null), w, nl))
        assertEquals("80,0${nb}kg", goalRowValue(null, w, nl))
    }

    @Test
    fun `the row is absent with no goal anywhere`() {
        assertNull(goalRowValue(profile(null, null), WeightResponse(), nl))
        assertNull(goalRowValue(null, null, nl))
    }
}
