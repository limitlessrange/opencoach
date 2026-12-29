package dev.opencoach.core.onboarding

import dev.opencoach.core.TEST_USER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0033 section 2 and rulings E16: the flow's server state. */
class OnboardingServiceTest {
    private val world = OnboardingWorld(Instant.parse("2026-12-05T09:14:03Z"))
    private val service = world.onboarding

    @Test
    fun `a user who never started shows the flow at WELCOME`() {
        assertThat(service.view(TEST_USER)).isEqualTo(OnboardingView(true, OnboardingStep.WELCOME, null, null))
    }

    @Test
    fun `resume returns the step the person was on, back navigation included`() {
        service.saveStep(TEST_USER, OnboardingStep.GARMIN)
        assertThat(service.view(TEST_USER).step).isEqualTo(OnboardingStep.GARMIN)

        service.saveStep(TEST_USER, OnboardingStep.COACH)
        service.saveStep(TEST_USER, OnboardingStep.GARMIN)

        assertThat(service.view(TEST_USER)).isEqualTo(OnboardingView(true, OnboardingStep.GARMIN, null, null))
    }

    @Test
    fun `step FUNCTIONS fixes the functions, other steps do not`() {
        service.saveStep(TEST_USER, OnboardingStep.GARMIN)
        assertThat(world.functions.rows).isEmpty()

        service.saveStep(TEST_USER, OnboardingStep.FUNCTIONS)

        assertThat(world.functions.rows).containsKey(TEST_USER)
    }

    @Test
    fun `finish DONE completes the flow at step COACH and fixes the functions`() {
        val view = service.finish(TEST_USER, CompletedVia.DONE)

        assertThat(view).isEqualTo(OnboardingView(false, OnboardingStep.COACH, Instant.parse("2026-12-05T09:14:03Z"), CompletedVia.DONE))
        assertThat(world.functions.rows).containsKey(TEST_USER)
    }

    @Test
    fun `finish LATER from Welkom also sets step COACH`() {
        service.saveStep(TEST_USER, OnboardingStep.WELCOME)

        val view = service.finish(TEST_USER, CompletedVia.LATER)

        assertThat(view.step).isEqualTo(OnboardingStep.COACH)
        assertThat(view.completedVia).isEqualTo(CompletedVia.LATER)
        assertThat(view.show).isFalse()
    }

    @Test
    fun `finish is idempotent, a second call keeps the first completedAt and completedVia`() {
        val first = service.finish(TEST_USER, CompletedVia.DONE)
        val second = OnboardingService(world.onboardingRepo, world.functionsService, dev.opencoach.core.bodycoach.DirectTransactions, java.time.Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), java.time.ZoneOffset.UTC))
            .finish(TEST_USER, CompletedVia.LATER)

        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `a step after completion is ignored and the view stays unchanged`() {
        val done = service.finish(TEST_USER, CompletedVia.DONE)

        val after = service.saveStep(TEST_USER, OnboardingStep.WELCOME)

        assertThat(after).isEqualTo(done)
    }

    @Test
    fun `finish does not accept EXISTING, only the migration and the bootstrap write that`() {
        assertThatThrownBy { service.finish(TEST_USER, CompletedVia.EXISTING) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `markExisting gives a completed EXISTING row and everything on, and is idempotent`() {
        service.markExisting(TEST_USER)
        service.markExisting(TEST_USER)

        assertThat(service.view(TEST_USER).show).isFalse()
        assertThat(service.view(TEST_USER).completedVia).isEqualTo(CompletedVia.EXISTING)
        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(ActiveFunctions.ALL_ON)
        assertThat(world.functions.rows.getValue(TEST_USER).defaultsFrom).isEqualTo(DefaultsFrom.EXISTING)
    }

    /** Issue 279: the bootstrap calls it at every start, also while the owner is in the flow or has finished it their own way. */
    @Test
    fun `markExisting leaves a user that has a row alone`() {
        val halfway = service.saveStep(TEST_USER, OnboardingStep.WELCOME)
        service.markExisting(TEST_USER)
        assertThat(service.view(TEST_USER)).isEqualTo(halfway)
        assertThat(world.functions.rows[TEST_USER]).describedAs("no switches fixed behind the person's back").isNull()

        val done = service.finish(TEST_USER, CompletedVia.LATER)
        val switches = world.functions.rows[TEST_USER]
        service.markExisting(TEST_USER)
        assertThat(service.view(TEST_USER)).isEqualTo(done)
        assertThat(world.functions.rows[TEST_USER]).isEqualTo(switches)
    }
}
