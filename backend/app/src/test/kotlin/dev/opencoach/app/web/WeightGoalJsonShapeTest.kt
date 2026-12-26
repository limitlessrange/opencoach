package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.ManualWeightService
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.weight.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0048 R35, strict: the two `GET /api/weight` bodies of `docs/adr/0048-fixtures` are what the real controller and Jackson write, byte for
 * byte. Written with `GARMINCOACH_WRITE_FIXTURES=1`, compared otherwise. Synthetic data only.
 */
@WebMvcTest(controllers = [WeightController::class], properties = ["garmincoach.sync.zone=Europe/Amsterdam"])
@Import(WeightGoalJsonShapeTest.Wiring::class, WebMvcCurrentUser::class)
class WeightGoalJsonShapeTest {

    class State {
        var rows: List<WeightReading> = emptyList()
        var direction: WeightDirection? = null
        var garminGoalGrams: Double? = null
        var profileGoalKg: Double? = null
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun state() = State()

        @Bean
        fun weightService(state: State): WeightService {
            val queries = object : WeightQueries {
                override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = state.rows.filter { it.date in from..to }.sortedBy { it.timestamp }
                override fun latest(userId: UserId, upTo: LocalDate) = state.rows.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
                override fun garminGoalGrams(userId: UserId): Double? = state.garminGoalGrams
            }
            return WeightService(queries, Clock.fixed(NOW, ZONE), ZONE, GarminModes { GarminMode.CONNECTED }, { state.profileGoalKg }, { state.direction })
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var state: State
    @Autowired lateinit var json: JsonMapper
    @MockitoBean lateinit var manual: ManualWeightService

    /** `MM-DD kg`, one Garmin reading a day at 07:00. */
    private fun garmin(text: String): List<WeightReading> = text.split(";").map { it.trim() }.map { entry ->
        val f = entry.split(" ")
        val date = LocalDate.parse("2026-${f[0]}")
        WeightReading(date.atTime(LocalTime.of(7, 0)).atZone(ZONE).toInstant(), date, f[1].toDouble(), WeightSource.GARMIN)
    }

    private fun body(rows: List<WeightReading>, direction: WeightDirection?, profileGoalKg: Double?): String {
        state.rows = rows
        state.direction = direction
        state.garminGoalGrams = null
        state.profileGoalKg = profileGoalKg
        return mvc.get("/api/weight").andReturn().response.contentAsString
    }

    private fun assertFixture(name: String, actual: String) {
        val mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()
        val expected = mapper.writeValueAsString(mapper.readTree(actual)) + "\n"
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES)
            Files.writeString(FIXTURES.resolve(name), expected)
        }
        assertThat(Files.readString(FIXTURES.resolve(name))).describedAs(name).isEqualTo(expected)
    }

    @Test
    fun `beyond the goal, the latest weigh-in is below it while the seven-day average is still above, and the goal is reached`() {
        val actual = body(garmin("12-02 93.0; 12-04 92.0; 12-05 91.5; 12-06 90.6; 12-07 89.4"), WeightDirection.LOSE, 90.0)

        assertFixture("weight-beyond-goal.json", actual)
        val node = json.readTree(actual)
        assertThat(node.get("avg7Kg").doubleValue()).isGreaterThan(90.0)
        assertThat(node.get("latestKg").doubleValue()).isLessThan(90.0)
        assertThat(node.get("toGoalKg").doubleValue()).isEqualTo(0.6)
        assertThat(node.get("goalReached").booleanValue()).isTrue()
        assertThat(node.propertyNames().asSequence().toList().windowed(3).any { it == listOf("garminGoalKg", "toGoalKg", "goalReached") }).isTrue()
    }

    @Test
    fun `to goal, the distance is that of the latest weigh-in 94 point 1 and not of the average 94 point 9`() {
        val actual = body(garmin("12-03 95.2; 12-04 95.2; 12-05 95.1; 12-07 94.1"), WeightDirection.LOSE, 90.0)

        assertFixture("weight-to-goal.json", actual)
        val node = json.readTree(actual)
        assertThat(node.get("latestKg").doubleValue()).isEqualTo(94.1)
        assertThat(node.get("avg7Kg").doubleValue()).isEqualTo(94.9)
        assertThat(node.get("toGoalKg").doubleValue()).isEqualTo(4.1)
        assertThat(node.get("goalReached").booleanValue()).isFalse()
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-12-07T12:00:00Z")
        private val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")
        private val FIXTURES: Path = Path.of("../../docs/adr/0048-fixtures")
    }
}
