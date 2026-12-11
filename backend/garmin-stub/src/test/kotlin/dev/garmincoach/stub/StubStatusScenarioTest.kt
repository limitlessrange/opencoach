package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate

/** ADR 0014 section 7: the stub scenarios T1, T2, T3 and T7 serve what the status needs, within the effective spec. */
@org.junit.jupiter.api.Tag("scenario")
class StubStatusScenarioTest {
    private val json = JsonMapper.builder().build()
    private val effective = ContractSpec.effective()

    private fun rel(days: Long): LocalDate = TODAY.plusDays(days)

    private fun read(stub: StubHarness, name: String, from: LocalDate, to: LocalDate): JsonNode {
        val reply = stub.get(endpointsFor(from, to).single { it.name == name }.path)
        return if (reply.body.isEmpty()) json.readTree("[]") else json.readTree(reply.text)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(StubScenario::class, names = ["GOOD_DAY", "NIGHT_PENDING", "NEW", "NO_TRAINING"])
    fun `every endpoint of the last 28 days conforms to the effective spec`(scenario: StubScenario) {
        StubHarness(scenario = scenario).use { stub ->
            val endpoints = endpointsFor(rel(-27), TODAY) + perDayEndpointsFor(TODAY) + perDayEndpointsFor(rel(-1))
            val violations = endpoints.flatMap { e ->
                val reply = stub.get(e.path)
                when {
                    reply.status == 204 && e.name == "hrv" -> emptyList()
                    reply.status != 200 -> listOf("${e.name}: HTTP ${reply.status}")
                    reply.body.isEmpty() -> emptyList()
                    else -> effective.violations(reply.text, e.specPath, e.path.substringBefore('?')).map { "${e.name}: $it" }
                }
            }
            assertThat(violations).isEmpty()
        }
    }

    @Test
    fun `good-day today sleeps 7 h 50 against a 7 h 30 need, after an empty yesterday, on a busy day`() {
        StubHarness(scenario = StubScenario.GOOD_DAY).use { stub ->
            val sleep = read(stub, "sleep", TODAY, TODAY).single()
            assertThat(sleep.path("sleepTimeSeconds").asInt()).isEqualTo(28_200)
            assertThat(sleep.path("sleepNeed").path("actual").asInt()).isEqualTo(450)
            assertThat(read(stub, "activities", rel(-1), rel(-1)).size()).isZero()
            val summary = read(stub, "daily summaries", TODAY, TODAY).path("data").single()
            assertThat(summary.path("stress").path("avgLevel").asInt()).isEqualTo(Scenarios.GOOD_DAY_STRESS)
            // today's values are the rounded means of the week before: every sign in line
            val week = (1L..7L).mapNotNull { stub.days().day(rel(-it)) }
            assertThat(read(stub, "hrv", TODAY, TODAY).path("hrvSummaries").single().path("lastNightAvg").asInt())
                .isEqualTo(week.map { it.hrv }.average().let { Math.round(it).toInt() })
            // every other day equals the default scenario
            StubHarness().use { plain ->
                assertThat(read(plain, "sleep", rel(-3), rel(-3))).isEqualTo(read(stub, "sleep", rel(-3), rel(-3)))
            }
        }
    }

    @Test
    fun `night-pending serves no sleep and no HRV for today, but yesterday and today's summary`() {
        StubHarness(scenario = StubScenario.NIGHT_PENDING).use { stub ->
            assertThat(read(stub, "sleep", rel(-1), TODAY).toList().map { it.path("calendarDate").asString() }).containsExactly(rel(-1).toString())
            assertThat(read(stub, "hrv", rel(-1), TODAY).path("hrvSummaries").toList().map { it.path("calendarDate").asString() }).containsExactly(rel(-1).toString())
            assertThat(read(stub, "daily summaries", TODAY, TODAY).path("data").size()).isEqualTo(1)
        }
    }

    @Test
    fun `new has data on days -4 to 0 only, without HRV band or resting HR`() {
        StubHarness(scenario = StubScenario.NEW).use { stub ->
            val days = read(stub, "daily summaries", rel(-27), TODAY).path("data").toList().map { it.path("calendarDate").asString() }
            assertThat(days).containsExactlyElementsOf((-4L..0L).map { rel(it).toString() })
            val hrv = read(stub, "hrv", rel(-27), TODAY).path("hrvSummaries")
            assertThat(hrv.size()).isEqualTo(5)
            assertThat(hrv.toList()).allSatisfy { assertThat(it.path("baseline").isMissingNode || it.path("baseline").isNull).isTrue() }
            assertThat(read(stub, "daily summaries", rel(-4), TODAY).path("data").toList())
                .allSatisfy { assertThat(it.path("heartRate").path("restingValue").isMissingNode || it.path("heartRate").path("restingValue").isNull).isTrue() }
        }
    }

    @Test
    fun `no-training has no activity in the last 28 days but older ones`() {
        StubHarness(scenario = StubScenario.NO_TRAINING).use { stub ->
            assertThat(read(stub, "activities", rel(-27), TODAY).size()).isZero()
            assertThat(read(stub, "activities", rel(-55), rel(-28)).size()).isPositive()
        }
    }
}
