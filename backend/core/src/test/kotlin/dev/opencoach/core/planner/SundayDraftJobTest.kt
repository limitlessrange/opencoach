package dev.opencoach.core.planner

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0021 section 3.4: the Sunday draft job. */
class SundayDraftJobTest {
    private val nextWeek = WEEK.plusDays(7)
    private val model = FakeLanguageModel.replying("""{"focus":"f","workouts":[],"restDays":[],"meals":[]}""")

    private fun world(): PlannerWorld = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00"), model = model).also {
        it.models = FakeLanguageModels(model, perUser = mapOf(OTHER_USER to FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }))
    }

    @Test
    fun `an enabled user gets a MODEL draft for next week when the model is available`() {
        val w = world().apply { enable() }
        assertThat(w.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.DRAFTED)
        val plan = w.plans.plansOfWeek(TEST_USER, nextWeek).single()
        assertThat(plan).matches { it.status == PlanStatus.DRAFT && it.source == PlanSource.MODEL }
    }

    @Test
    fun `an enabled user whose own model is not configured gets a FALLBACK draft with the reason`() {
        val w = world()
        w.profiles.rows[OTHER_USER] = CoachProfile(enabled = true)
        assertThat(w.sunday.run(OTHER_USER)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.plans.plansOfWeek(OTHER_USER, nextWeek).single()).matches { it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.NOT_CONFIGURED }
    }

    @Test
    fun `a user without the opt-in, or without a profile, gets nothing`() {
        val w = world()
        w.profiles.rows[TEST_USER] = CoachProfile(enabled = false)
        assertThat(w.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.SKIPPED_NOT_ENABLED)
        assertThat(w.sunday.run(OTHER_USER)).isEqualTo(SundayOutcome.SKIPPED_NOT_ENABLED)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `a user who has a DRAFT or an ACCEPTED plan for next week is skipped, a FAILED one does not block`() {
        val w = world().apply { enable() }
        assertThat(w.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.SKIPPED_PLAN_EXISTS) // the DRAFT
        w.planner.accept(TEST_USER, w.plans.plansOfWeek(TEST_USER, nextWeek).single().id)
        assertThat(w.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.SKIPPED_PLAN_EXISTS) // the ACCEPTED plan
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)

        val failed = world().apply { enable() }
        val id = failed.plans.createGenerating(TEST_USER, nextWeek, failed.clock.now)!!
        failed.plans.fail(TEST_USER, id, failed.clock.now)
        assertThat(failed.sunday.run(TEST_USER)).isEqualTo(SundayOutcome.DRAFTED)
    }

    @Test
    fun `the plan is for the Monday after today, whichever day the job runs`() {
        val w = PlannerWorld(clock = clockAt(WEEK.plusDays(2), "18:00"), model = model).apply { enable() }
        w.sunday.run(TEST_USER)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)
    }
}
