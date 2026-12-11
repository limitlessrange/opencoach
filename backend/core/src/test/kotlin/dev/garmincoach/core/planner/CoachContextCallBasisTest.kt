package dev.garmincoach.core.planner

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.call.CallBasis
import dev.garmincoach.core.call.CallLevel
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0033 section 5.2: the coach context's `body.todaysCall` carries the call's `basis`, as the model must never read a check-in call as readiness. */
class CoachContextCallBasisTest {
    private fun todaysCall(basis: CallBasis?): String {
        val world = PlannerWorld().apply { enable() }
        world.sig.current = signals(callLevel = CallLevel.NORMAL).let { if (basis == null) it else it.copy(callBasis = basis) }
        val json = world.contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).toJson()
        return Regex("\"todaysCall\":\\{[^}]*\\}").find(json)?.value ?: error("no todaysCall in the context")
    }

    @Test
    fun `todaysCall carries basis CHECKIN for a call from the check-in and GARMIN otherwise`() {
        assertThat(todaysCall(CallBasis.CHECKIN)).contains("\"basis\":\"CHECKIN\"")
        assertThat(todaysCall(CallBasis.GARMIN)).contains("\"basis\":\"GARMIN\"")
        assertThat(todaysCall(null)).describedAs("the default of a call without a stated basis").contains("\"basis\":\"GARMIN\"")
    }
}
