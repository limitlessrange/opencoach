package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate

/** ADR 0011: what the stub serves so that every range, trend, sleep feedback and rest-paid-off case can be seen. */
@org.junit.jupiter.api.Tag("scenario")
class StubUnderstandingScenarioTest {
    private val json = ObjectMapper()

    private fun rel(r: Long): LocalDate = TODAY.plusDays(r)

    /** The sleep endpoint answers at most 31 days at a time. */
    private fun sleepOf(stub: StubHarness, from: Long, to: Long) =
        (from..to step 30).flatMap { start ->
            json.readTree(stub.get(endpointsFor(rel(start), rel(minOf(start + 29, to))).single { it.name == "sleep" }.path).text)
                .let { n -> if (n.isArray) n.toList() else n.properties().first { it.value.isArray }.value.toList() }
        }

    @Test
    fun `the history is long enough for the 90 of 180 values the trends need`() {
        StubHarness().use { stub ->
            val adr = Adr0004.fromServed(stub)
            val withRestingHr = (-179L..0L).count { adr.restingHr(rel(it)) != null }
            assertThat(withRestingHr).isGreaterThanOrEqualTo(90)
            val withSleep = (-179L..0L).count { adr.sleepScore(rel(it)) != null }
            assertThat(withSleep).isGreaterThanOrEqualTo(90)
        }
    }

    @Test
    fun `the history starts at day -129, so its first days have too few earlier days for a 28-day baseline`() {
        // The history starts at -129: only a few earlier days exist, so the 28-day baseline is not valid yet.
        StubHarness().use { stub ->
            val adr = Adr0004.fromServed(stub)
            val early = (-129L..-122L).count { adr.sleepScore(rel(it)) != null }
            assertThat(early).isEqualTo(8)
            assertThat(adr.sleepScore(rel(-130))).isNull()
            assertThat(adr.sleepScore(rel(0))).isNotNull()
        }
    }

    @Test
    fun `sleep feedback shows positive, negative and no code, and insights show late exercise, stress, rest and none`() {
        StubHarness().use { stub ->
            val nights = sleepOf(stub, -129, 0)
            val feedback = nights.map { it.path("sleepScoreFeedback").asString() }.toSet()
            val insight = nights.map { it.path("sleepScoreInsight").asString() }.toSet()
            assertThat(feedback).contains("POSITIVE_HIGHLY_RECOVERING", "POSITIVE_OPTIMAL_STRUCTURE", "NONE", "NEGATIVE_LIGHT")
            assertThat(insight).contains("NEGATIVE_LATE_EXERCISE", "NEGATIVE_STRESSFUL_DAY", "POSITIVE_RESTFUL_DAY", "NONE")
        }
    }

    @Test
    fun `the rest-paid-off scenario has an easy empty yesterday and a clearly good today`() {
        StubHarness(scenario = StubScenario.REST_PAID_OFF).use { stub ->
            val adr = Adr0004.fromServed(stub)
            assertThat(adr.readiness(rel(-1)).band).isEqualTo(Adr0004.Band.TAKE_IT_EASY)
            assertThat(adr.readiness(rel(0)).band).isIn(Adr0004.Band.READY, Adr0004.Band.MODERATE)
            val activities = json.readTree(stub.get(endpointsFor(rel(-1), rel(-1)).single { it.name == "activities" }.path).text)
            assertThat(activities.size()).describedAs("activities yesterday").isZero()
            // Every other day is unchanged by the scenario.
            StubHarness().use { plain ->
                assertThat(Adr0004.fromServed(plain).sleepScore(rel(-3))).isEqualTo(adr.sleepScore(rel(-3)))
            }
        }
    }

    @Test
    fun `the default scenario keeps today an easy day with yesterday's evening session`() {
        StubHarness().use { stub ->
            val activities = json.readTree(stub.get(endpointsFor(rel(-1), rel(-1)).single { it.name == "activities" }.path).text)
            assertThat(activities.size()).isGreaterThanOrEqualTo(1)
        }
    }

    @Test
    fun `an unknown scenario name is rejected with the valid names`() {
        val e = org.junit.jupiter.api.assertThrows<IllegalArgumentException> { StubSettings.parse(mapOf("STUB_SCENARIO" to "nope")) }
        assertThat(e.message).contains("default", "rest-paid-off", "nope")
        assertThat(StubSettings.parse(mapOf("STUB_SCENARIO" to "rest-paid-off")).scenario).isEqualTo(StubScenario.REST_PAID_OFF)
    }
}
