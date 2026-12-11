package dev.garmincoach.core.onboarding

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** The in-memory fakes keep the contracts the ports document (the JDBC adapters of O1 must behave the same). */
class OnboardingFakesTest {
    private val t0 = Instant.parse("2026-12-05T09:00:00Z")
    private val t1 = Instant.parse("2026-12-05T10:00:00Z")
    private val other = UserId(2)

    @Test
    fun `finish is idempotent and a step saved after it is ignored`() {
        val repo = FakeOnboardingRepository()
        repo.saveStep(TEST_USER, OnboardingStep.GARMIN, t0)
        repo.finish(TEST_USER, CompletedVia.DONE, t0)
        repo.finish(TEST_USER, CompletedVia.LATER, t1)
        repo.saveStep(TEST_USER, OnboardingStep.WELCOME, t1)

        val row = checkNotNull(repo.find(TEST_USER))
        assertThat(row.completedAt).isEqualTo(t0)
        assertThat(row.completedVia).isEqualTo(CompletedVia.DONE)
        assertThat(row.step).isEqualTo(OnboardingStep.COACH)
        assertThat(repo.find(other)).isNull()
    }

    @Test
    fun `insertIfAbsent keeps the first row and set marks only that switch as chosen`() {
        val repo = FakeFunctionsRepository()
        val first = StoredFunctions(ActiveFunctions.ALL_ON, false, false, false, DefaultsFrom.PLAIN, t0, t0)
        assertThat(repo.set(TEST_USER, FunctionName.FOOD, false, t1)).describedAs("no row yet").isFalse()
        assertThat(repo.insertIfAbsent(TEST_USER, first)).isTrue()
        assertThat(repo.insertIfAbsent(TEST_USER, first.copy(active = ActiveFunctions(false, false, false)))).isFalse()
        assertThat(repo.set(TEST_USER, FunctionName.FOOD, false, t1)).isTrue()

        val row = checkNotNull(repo.find(TEST_USER))
        assertThat(row.active).isEqualTo(ActiveFunctions(week = true, food = false, weight = true))
        assertThat(row.foodChosen).isTrue()
        assertThat(row.weekChosen || row.weightChosen).isFalse()
        assertThat(row.fixedAt).isEqualTo(t0)
        assertThat(repo.find(other)).isNull()
    }

    @Test
    fun `the all-on constant has every ADR 0033 function on and never Energie, which needs consent`() {
        assertThat(FunctionName.COACH_SCOPED.all { ActiveFunctions.ALL_ON.isOn(it) }).isTrue()
        assertThat(ActiveFunctions.ALL_ON.isOn(FunctionName.ENERGY)).isFalse()
    }
}
