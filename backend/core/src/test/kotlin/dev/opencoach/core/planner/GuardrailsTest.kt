package dev.opencoach.core.planner

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalTime

/** ADR 0021 section 3.2: one test per guardrail, each checking the violation id AND the deterministic fix of section 3.3 step 4. */
class GuardrailsTest {

    private fun ids(c: PlanContent, g: GuardrailInput) = Guardrails.check(c, g).map { it.id }

    private fun fixed(c: PlanContent, g: GuardrailInput): PlanContent = PlanFixer.fix(c, g).also {
        assertThat(Guardrails.check(it, g)).describedAs("the fixed plan passes every guardrail").isEmpty()
    }

    private val spot = { mode: SuggestionMode -> OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MILD, mode) }

    @Test
    fun `G1 a workout today above today's call is lowered to the call and says so`() {
        val g = guard(today = day(0), now = "06:00", callLevel = CallLevel.EASY)
        val plan = content(workout(day(0), intensity = Intensity.NORMAL), workout(day(2), intensity = Intensity.HARD))
        assertThat(ids(plan, g)).contains("G1")
        val out = fixed(plan, g)
        val today = out.workouts.single { it.date == day(0) }
        assertThat(today.intensity).isEqualTo(Intensity.EASY)
        assertThat(today.adjustedBy).containsExactly("G1")
        assertThat(out.workouts.single { it.date == day(2) }.adjustedBy).isEmpty() // the call is only for today
    }

    @Test
    fun `G1 a rest call leaves no workout today`() {
        val g = guard(today = day(0), now = "06:00", callLevel = CallLevel.REST)
        val out = fixed(content(workout(day(0)), workout(day(1))), g)
        assertThat(out.workouts.map { it.date }).containsExactly(day(1))
    }

    @Test
    fun `G2 a WATCH week allows no HARD day`() {
        val g = guard(weekWatch = true)
        val plan = content(workout(day(1), intensity = Intensity.HARD))
        assertThat(ids(plan, g)).contains("G2")
        val w = fixed(plan, g).workouts.single()
        assertThat(w.intensity).isEqualTo(Intensity.NORMAL)
        assertThat(w.adjustedBy).containsExactly("G2")
    }

    @Test
    fun `G3 a REST spot caps everything but MOBILITY at EASY, a GENTLE spot only forbids HARD`() {
        val rest = guard(spots = listOf(spot(SuggestionMode.REST)))
        val plan = content(workout(day(0), PlannedKind.RUN, Intensity.NORMAL), workout(day(2), PlannedKind.MOBILITY, Intensity.NORMAL, minutes = 20))
        assertThat(ids(plan, rest)).contains("G3")
        val out = fixed(plan, rest)
        assertThat(out.workouts.first { it.kind == PlannedKind.RUN }).matches { it.intensity == Intensity.EASY && it.adjustedBy == listOf("G3") }
        assertThat(out.workouts.first { it.kind == PlannedKind.MOBILITY }.intensity).isEqualTo(Intensity.NORMAL)

        val gentle = guard(spots = listOf(spot(SuggestionMode.GENTLE)))
        val hard = content(workout(day(1), intensity = Intensity.HARD), workout(day(3), intensity = Intensity.NORMAL))
        assertThat(fixed(hard, gentle).workouts.map { it.intensity }).containsExactly(Intensity.NORMAL, Intensity.NORMAL)
    }

    @Test
    fun `G4 a workout that prescribes weights loses that text`() {
        val g = guard()
        val plan = content(workout(day(1), PlannedKind.STRENGTH, why = "Doe 5 kg erbij op bankdrukken", title = "Kracht"))
        assertThat(ids(plan, g)).contains("G4")
        val w = fixed(plan, g).workouts.single()
        assertThat(w.why).isNull()
        assertThat(w.adjustedBy).containsExactly("G4")
    }

    @Test
    fun `G5 two HARD days in a row, the later one is lowered`() {
        val g = guard()
        val plan = content(workout(day(1), intensity = Intensity.HARD), workout(day(2), intensity = Intensity.HARD))
        assertThat(ids(plan, g)).contains("G5")
        val out = fixed(plan, g)
        assertThat(out.workouts.map { it.intensity }).containsExactly(Intensity.HARD, Intensity.NORMAL)
        assertThat(out.workouts.last().adjustedBy).containsExactly("G5")
    }

    @Test
    fun `G5 at most 3 HARD days a week, and 1 when the load ratio is at the safe maximum`() {
        val four = content(*listOf(0, 2, 4, 6).map { workout(day(it), intensity = Intensity.HARD) }.toTypedArray())
        assertThat(ids(four, guard())).contains("G5")
        assertThat(fixed(four, guard()).workouts.count { it.intensity == Intensity.HARD }).isEqualTo(3)

        val two = content(workout(day(0), intensity = Intensity.HARD), workout(day(3), intensity = Intensity.HARD))
        assertThat(ids(two, guard())).isEmpty()
        val high = guard(loadRatio = 1.3)
        assertThat(ids(two, high)).contains("G5")
        assertThat(fixed(two, high).workouts.count { it.intensity == Intensity.HARD }).isEqualTo(1)
    }

    @Test
    fun `G6 a week with a workout every day loses the lowest-priority day`() {
        val g = guard()
        val plan = content(*(0..6).map { workout(day(it), if (it == 4) PlannedKind.WALK else PlannedKind.RUN, if (it == 4) Intensity.EASY else Intensity.NORMAL) }.toTypedArray())
        assertThat(ids(plan, g)).contains("G6")
        val out = fixed(plan, g)
        assertThat(out.workouts.map { it.date }).doesNotContain(day(4)).hasSize(6)
    }

    @Test
    fun `G6 a short MOBILITY session still counts as a free day`() {
        val plan = content(*(0..6).map { workout(day(it), if (it == 2) PlannedKind.MOBILITY else PlannedKind.RUN, minutes = if (it == 2) 20 else 45) }.toTypedArray())
        assertThat(ids(plan, guard())).doesNotContain("G6")
    }

    @Test
    fun `G7 a workout over an appointment moves to the nearest free slot that day`() {
        val g = guard(busy = mapOf(busy(day(1), "17:00", "19:00")))
        val plan = content(workout(day(1), start = "18:00", minutes = 45))
        assertThat(ids(plan, g)).contains("G7")
        val w = fixed(plan, g).workouts.single()
        assertThat(w.adjustedBy).containsExactly("G7")
        // 30 minutes of buffer: free again from 19:30 (90 minutes from 18:00) or, ending by 16:30, from 15:45 (135 minutes away).
        assertThat(w.start).isEqualTo(LocalTime.of(19, 30))
    }

    @Test
    fun `G7 a day that is busy all day, or has no slot, drops the workout`() {
        val g = guard(busy = mapOf(day(1) to DayBusy(emptyList(), true)))
        val out = fixed(content(workout(day(1)), workout(day(2))), g)
        assertThat(out.workouts.map { it.date }).containsExactly(day(2))
    }

    @Test
    fun `G7 a workout outside the allowed hours is moved inside them`() {
        val g = guard()
        val w = fixed(content(workout(day(1), start = "05:00")), g).workouts.single()
        assertThat(w.start).isEqualTo(LocalTime.of(6, 30))
    }

    @Test
    fun `G7 two workouts that overlap are separated`() {
        val g = guard()
        val out = fixed(content(workout(day(1), PlannedKind.RUN, start = "18:00"), workout(day(1), PlannedKind.YOGA, start = "18:15")), g)
        assertThat(out.workouts).hasSize(2)
        assertThat(Guardrails.overlaps(out.workouts[0], out.workouts[1])).isFalse()
    }

    @Test
    fun `G8 a fixed session the model left out is planned as given and counts as fixed`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(java.time.DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")))
        val g = guard(profile = profile)
        val plan = content(workout(day(0)))
        assertThat(ids(plan, g)).contains("G8")
        val out = fixed(plan, g)
        val f = out.workouts.single { it.kind == PlannedKind.BASKETBALL }
        assertThat(f).matches { it.fixed && it.date == day(1) && it.start == LocalTime.of(19, 0) && it.minutes == 60 && it.intensity == Intensity.HARD && it.title == "Basketbal" }
    }

    @Test
    fun `G8 a fixed session counts for G5 and is lowered, never dropped, by the other guardrails`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(java.time.DayOfWeek.MONDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")))
        val g = guard(profile = profile, weekWatch = true)
        val out = fixed(content(), g)
        assertThat(out.workouts.single()).matches { it.fixed && it.intensity == Intensity.NORMAL && it.adjustedBy == listOf("G2") }
    }

    @Test
    fun `G9 a workout outside the week, in the past, of the wrong length or the third of a day is dropped`() {
        val g = guard(today = day(2), now = "12:00")
        val plan = content(
            workout(day(-1)), // outside the week
            workout(day(1)), // in the past (today is day 2)
            workout(day(3), minutes = 5),
            workout(day(3), minutes = 200),
            workout(day(4), PlannedKind.RUN, start = "07:00"), workout(day(4), PlannedKind.YOGA, start = "12:00"), workout(day(4), PlannedKind.WALK, start = "18:00", intensity = Intensity.EASY),
            workout(day(5)),
        )
        assertThat(ids(plan, g)).contains("G9")
        val out = fixed(plan, g)
        assertThat(out.workouts.map { it.date }).containsExactly(day(4), day(4), day(5))
        assertThat(out.workouts.filter { it.date == day(4) }.map { it.kind }).doesNotContain(PlannedKind.WALK) // the lowest priority of three went
    }

    @Test
    fun `G9 a copied 210 minute fixed ride passes, the same ride off the fixed session still does not`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(java.time.DayOfWeek.MONDAY, LocalTime.of(8, 0), 210, PlannedKind.CYCLING, Intensity.NORMAL, "Lange rit")))
        val g = guard(profile = profile)
        // The parser gives a model item fixed = false, so the fixed session's limit has to come from the expected occurrence.
        val copy = workout(day(0), PlannedKind.CYCLING, Intensity.NORMAL, start = "08:00", minutes = 210)

        assertThat(ids(content(copy), g)).doesNotContain("G9")
        assertThat(ids(content(workout(day(2), PlannedKind.CYCLING, Intensity.NORMAL, start = "08:00", minutes = 210)), g)).contains("G9")
    }

    @Test
    fun `M1 a recipe that is not in the list, a slot the profile lacks, or a bad serving count is dropped`() {
        val g = guard()
        val meals = listOf(
            PlanMeal(date = day(1), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2),
            PlanMeal(date = day(2), slot = MealSlot.DINNER, recipeId = "unknown", recipeName = "", kcalPerServing = null, servings = 2),
            PlanMeal(date = day(3), slot = MealSlot.LUNCH, recipeId = "r-curry", recipeName = "Curry", kcalPerServing = null, servings = 2),
            PlanMeal(date = day(4), slot = MealSlot.DINNER, recipeId = "r-curry", recipeName = "Curry", kcalPerServing = null, servings = 0),
        )
        val plan = content(meals = meals)
        assertThat(ids(plan, g)).containsOnly("M1")
        assertThat(fixed(plan, g).meals.map { it.recipeId }).containsExactly("r-soup")
    }

    @Test
    fun `M2 the same recipe a third time in a week is dropped`() {
        val g = guard()
        val meals = (1..3).map { PlanMeal(date = day(it), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2) }
        val plan = content(meals = meals)
        assertThat(ids(plan, g)).containsOnly("M2")
        assertThat(fixed(plan, g).meals.map { it.date }).containsExactly(day(1), day(2))
    }

    @Test
    fun `a valid plan has no violation and is left alone`() {
        val g = guard(profile = CoachProfile(mealSlots = listOf(MealSlot.DINNER)))
        val plan = content(workout(day(0), intensity = Intensity.HARD), workout(day(2), PlannedKind.STRENGTH), meals = listOf(PlanMeal(date = day(1), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2)))
        assertThat(Guardrails.check(plan, g)).isEmpty()
        assertThat(PlanFixer.fix(plan, g)).isEqualTo(plan.copy(workouts = plan.workouts.sortedWith(compareBy({ it.date }, { it.start }))))
    }
}
