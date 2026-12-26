package dev.opencoach.core.planner

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 section 3.3 and R18/R20.1: the FALLBACK draft is deterministic, honest about itself and always guardrail-valid. */
class FallbackPlannerTest {

    private val usual = listOf(
        UsualKind(PlannedKind.STRENGTH, 2.0, 50, LocalTime.of(7, 0)),
        UsualKind(PlannedKind.RUN, 1.0, 40, null),
        UsualKind(PlannedKind.WALK, 0.2, 30, null), // too rare to count as usual
    )

    private fun ctx(g: GuardrailInput, usual: List<UsualKind> = this.usual) = CoachContext(
        "UTC", signals(), g, emptyList(), usual, WeightFacts(null, null, null, null), g.recipes.values.toList(),
    )

    private fun plan(g: GuardrailInput, usual: List<UsualKind> = this.usual) = FallbackPlanner.plan(ctx(g, usual), FallbackReason.OFF)

    @Test
    fun `it plans the fixed sessions and then the usual kinds, no meals, and says it is a fallback`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")))
        val out = plan(guard(profile = profile))
        assertThat(out).matches { it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.OFF && it.meals.isEmpty() }
        assertThat(out.workouts.first { it.fixed }).matches { it.kind == PlannedKind.BASKETBALL && it.title == "Basketbal" && it.why == null }
        assertThat(out.workouts.filter { !it.fixed }.map { it.kind }).containsExactlyInAnyOrder(PlannedKind.STRENGTH, PlannedKind.STRENGTH, PlannedKind.RUN)
        assertThat(out.workouts.filter { !it.fixed }.all { it.intensity == Intensity.NORMAL && it.why == null }).isTrue()
        assertThat(out.focus).isEqualTo("Je vaste trainingen, aangevuld met wat je meestal doet.")
    }

    @Test
    fun `sessions per week from the profile limit how much is added to the fixed sessions`() {
        val profile = CoachProfile(sessionsPerWeek = 2, fixedSessions = listOf(FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal")))
        assertThat(plan(guard(profile = profile)).workouts).hasSize(2)
    }

    @Test
    fun `without history and without fixed sessions the plan is empty but valid`() {
        val out = plan(guard(), usual = emptyList())
        assertThat(out.workouts).isEmpty()
        assertThat(Guardrails.check(out, guard())).isEmpty()
    }

    @Test
    fun `it never fills every day of the week`() {
        val many = listOf(UsualKind(PlannedKind.RUN, 7.0, 30, null))
        val out = plan(guard(profile = CoachProfile(sessionsPerWeek = 14)), many)
        assertThat(out.workouts.map { it.date }.distinct().size).isLessThan(7)
    }

    private fun scenarios(): Map<String, GuardrailInput> {
        val fixed = (1..5).map { FixedSession(DayOfWeek.of(it), LocalTime.of(7, 0), 45, PlannedKind.STRENGTH, Intensity.HARD, "Kracht") }
        return mapOf(
            "empty calendar" to guard(),
            "nine to five" to guard(busy = (0..4).associate { busy(day(it), "09:00", "17:30") }),
            "busy evenings" to guard(busy = (0..6).associate { busy(day(it), "17:00", "21:00") }),
            "three days busy all day" to guard(busy = (0..2).associate { day(it) to DayBusy(emptyList(), true) }),
            "five fixed sessions" to guard(profile = CoachProfile(fixedSessions = fixed)),
            "rest call today with a rest spot" to guard(today = day(0), now = "06:00", callLevel = CallLevel.REST, spots = listOf(OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.BAD, SuggestionMode.REST))),
            "watch week and high load" to guard(weekWatch = true, loadRatio = 1.6),
            "mid week" to guard(today = day(3), now = "13:30", callLevel = CallLevel.EASY),
            "tight hours and a long buffer" to guard(profile = CoachProfile(earliest = LocalTime.of(12, 0), latestEnd = LocalTime.of(14, 0), bufferMinutes = 120), busy = mapOf(busy(day(1), "12:30", "13:00"))),
            "narrow window" to guard(profile = CoachProfile(earliest = LocalTime.of(12, 0), latestEnd = LocalTime.of(12, 30))),
            "everything busy" to guard(busy = (0..6).associate { day(it) to DayBusy(emptyList(), true) }),
        )
    }

    @Test
    fun `the FALLBACK is guardrail-valid for a range of calendars, profiles and body signals`() {
        for ((name, g) in scenarios()) {
            val out = FallbackPlanner.plan(ctx(g, usual + UsualKind(PlannedKind.YOGA, 3.0, 30, LocalTime.of(20, 0))), FallbackReason.NOT_CONFIGURED)
            assertThat(Guardrails.check(out, g)).describedAs(name).isEmpty()
            assertThat(out.source).describedAs(name).isEqualTo(PlanSource.FALLBACK)
            assertThat(out.workouts.all { it.why == null }).describedAs(name).isTrue()
        }
    }

    @Test
    fun `the guardrails cap fixed sessions even in a FALLBACK and the change is recorded`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(DayOfWeek.WEDNESDAY, LocalTime.of(7, 0), 45, PlannedKind.STRENGTH, Intensity.HARD, "Kracht")))
        val out = plan(guard(profile = profile, weekWatch = true))
        assertThat(out.workouts.single { it.fixed }).matches { it.intensity == Intensity.NORMAL && it.adjustedBy == listOf("G2") }
    }

    @Test
    fun `meals are never planned in a FALLBACK`() {
        val meals = guard(profile = CoachProfile(mealSlots = listOf(MealSlot.DINNER)))
        assertThat(plan(meals).meals).isEmpty()
    }

    @Test
    fun `today's past hours are not planned`() {
        val g = guard(today = LocalDate.parse("2026-12-02"), now = "20:00")
        val out = plan(g)
        assertThat(out.workouts.all { !g.isPast(it.date, it.start) }).isTrue()
    }
}
