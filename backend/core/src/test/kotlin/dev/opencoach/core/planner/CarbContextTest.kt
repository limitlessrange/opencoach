package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.food.DayClass
import dev.opencoach.core.food.ExpenditureSource
import dev.opencoach.core.food.NutritionFacts
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0022 F22: the coach sees the carb numbers only with the guide on, fuelling for a long session, and the A20 carb clause is in every prompt. */
class CarbContextTest {
    private val sunday = day(6)

    private fun facts(on: Boolean) = NutritionFacts(
        3100, 126, 800.0, 30.0, null, null, 0, ExpenditureSource.GARMIN,
        carbGuide = on, carbTargetG = 490.takeIf { on }, carbGPerKg = 7.takeIf { on }, carbCapped = false.takeIf { on }, dayClass = DayClass.LONG.takeIf { on },
        todayCarbsG = 90.0.takeIf { on }, trainingMinutesToday = 120,
    )

    private fun ride(minutes: Int, kind: PlannedKind = PlannedKind.CYCLING) = workout(sunday, kind = kind, minutes = minutes, fixed = true).copy(occurrenceId = "fx:$sunday:18:00", id = -5)

    private fun context(on: Boolean, vararg sessions: PlanWorkout, weight: WeightFacts = WeightFacts(70.0, 70.0, null, null)) = CoachContext(
        "UTC", signals(), guard(profile = CoachProfile(carbGuide = on)), emptyList(), emptyList(), weight, emptyList(), nutrition = facts(on), sessions = sessions.toList(),
    )

    private fun nutrition(json: String) = (MiniJson.parse(json) as Map<*, *>)["nutrition"] as Map<*, *>

    private fun sessionsOf(json: String) = (MiniJson.parse(json) as Map<*, *>)["sessionsThisWeek"] as List<*>

    @Test
    fun `the coach context holds the carb numbers only while the guide is on`() {
        val off = nutrition(context(false).toJson())
        val on = nutrition(context(true).toJson())

        assertThat(off.keys).doesNotContain("carbTargetG", "carbGPerKg", "carbCapped", "dayClass", "todayCarbsG")
        assertThat(off["carbGuide"]).isEqualTo(false)
        assertThat(off["trainingMinutesToday"]).isEqualTo(java.math.BigDecimal(120))
        assertThat(on.keys).contains("carbTargetG", "carbGPerKg", "carbCapped", "dayClass", "todayCarbsG", "trainingMinutesToday")
        assertThat(on["carbGuide"]).isEqualTo(true)
        assertThat(on["carbTargetG"]).isEqualTo(java.math.BigDecimal(490))
        assertThat(on["dayClass"]).isEqualTo("LONG")
    }

    @Test
    fun `a long ride in the sessions carries its fuelling numbers with the guide on, not with it off or for a short one`() {
        val on = sessionsOf(context(true, ride(210), ride(60)).toJson()).map { it as Map<*, *> }
        val off = sessionsOf(context(false, ride(210)).toJson()).map { it as Map<*, *> }

        assertThat(on[0]["fuel"]).isEqualTo(
            mapOf(
                "beforeCarbsG" to java.math.BigDecimal(70), "duringMinGPerHour" to java.math.BigDecimal(60), "duringMaxGPerHour" to java.math.BigDecimal(90),
                "afterCarbsG" to java.math.BigDecimal(70), "afterProteinG" to java.math.BigDecimal(20),
            ),
        )
        assertThat(on[1].keys).doesNotContain("fuel")
        assertThat(off[0].keys).doesNotContain("fuel")
    }

    @Test
    fun `without a known weight there is no fuelling advice, the goal weight comes before the current one`() {
        assertThat(sessionsOf(context(true, ride(210), weight = WeightFacts(null, null, null, null)).toJson()).map { it as Map<*, *> }[0].keys).doesNotContain("fuel")
        val goal = sessionsOf(context(true, ride(120), weight = WeightFacts(90.0, 90.0, null, 60.0)).toJson()).map { it as Map<*, *> }[0]["fuel"] as Map<*, *>
        assertThat(goal["beforeCarbsG"]).isEqualTo(java.math.BigDecimal(60)) // 1 g/kg of the goal weight
    }

    @Test
    fun `the A20 carb clause is in the chat prompt with consults on and off, the daily note and the planner prompts`() {
        val ctx = context(false)
        for (consults in listOf(false, true)) {
            assertThat(ChatPrompts.system(CoachProfile(), ctx, LocalTime.of(10, 0), consults = consults)).describedAs("chat consults=$consults")
                .contains(PlannerPrompts.CARB_CLAUSE).contains("nutrition.carbTargetG and sessions[].fuel").contains("never advise on blood glucose, low blood sugar, insulin")
        }
        for (part in PartOfDay.entries.filter { it != PartOfDay.NIGHT }) {
            assertThat(DailyNotePrompts.system(CoachProfile(), ctx, part, "09:00")).describedAs("daily note $part").contains(PlannerPrompts.CARB_CLAUSE)
        }
        for (language in listOf("nl", "en")) {
            assertThat(PlannerPrompts.draftSystem(language)).contains(PlannerPrompts.CARB_CLAUSE_PLANNER).contains("diabetes nurse")
            assertThat(PlannerPrompts.adjustSystem(language)).contains(PlannerPrompts.CARB_CLAUSE_PLANNER)
        }
    }

    // ------------------------------------------------------------------------------------------------- the week view

    private fun viewWorld(on: Boolean, kg: Double?): Pair<PlannerWorld, WeekViewService> {
        val w = PlannerWorld(clockAt(WEEK, "09:00"))
        w.enable(CoachProfile(carbGuide = on, fixedSessions = listOf(FixedSession(sunday.dayOfWeek, LocalTime.of(8, 0), 210, PlannedKind.CYCLING, Intensity.NORMAL, "Lange rit"))))
        val weights = object : WeightQueries {
            override fun readings(userId: dev.opencoach.core.model.UserId, from: LocalDate, to: LocalDate) =
                if (kg == null) emptyList() else listOf(WeightReading(instantAt(WEEK, "07:00"), WEEK, kg))
            override fun latest(userId: dev.opencoach.core.model.UserId, upTo: LocalDate) = readings(userId, upTo, upTo).firstOrNull()
            override fun garminGoalGrams(userId: dev.opencoach.core.model.UserId): Double? = null
        }
        return w to WeekViewService(w.plans, w.profiles, w.checkins, w.contexts, w.sig, w.coachStatus, w.clock, ZONE, overrides = w.overrides, sessions = w.sessions, weights = WeightService(weights, w.clock, ZONE))
    }

    @Test
    fun `the week view gives the fuelling advice of a long fixed ride with the guide on, keyed by the item`() {
        val (_, view) = viewWorld(on = true, kg = 70.0)

        val week = view.week(TEST_USER, WEEK)

        val ride = week.days.single { it.date == sunday }.workouts.single()
        assertThat(week.fuel[ride.id]).isNotNull
        assertThat(week.fuel.getValue(ride.id).duringMaxGPerHour).isEqualTo(90)
    }

    @Test
    fun `the week view gives no fuelling advice with the guide off or without a weight`() {
        assertThat(viewWorld(on = false, kg = 70.0).second.week(TEST_USER, WEEK).fuel).isEmpty()
        assertThat(viewWorld(on = true, kg = null).second.week(TEST_USER, WEEK).fuel).isEmpty()
    }
}
