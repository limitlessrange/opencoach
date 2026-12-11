package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import dev.garmincoach.core.weight.ManualWeightService
import dev.garmincoach.core.weight.WeightService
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
import tools.jackson.databind.JsonNode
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
 * ADR 0037 sections 3, 5 and 8, strict: the five `GET /api/weight` bodies of `docs/adr/0037-fixtures` are what the real controller and Jackson write
 * for the section 5 inputs, byte for byte. Written with `GARMINCOACH_WRITE_FIXTURES=1`, compared otherwise. Synthetic data only.
 */
@WebMvcTest(controllers = [WeightController::class], properties = ["garmincoach.sync.zone=Europe/Amsterdam"])
@Import(WeightChartsJsonShapeTest.Wiring::class, WebMvcCurrentUser::class)
class WeightChartsJsonShapeTest {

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

    /** `MM-DD kg [fat% muscle-g water%]`, `-` = no water; two fields = a reading without composition. */
    private fun garmin(text: String): List<WeightReading> = text.split(";").map { it.trim() }.map { entry ->
        val f = entry.split(" ")
        val date = LocalDate.parse("2026-${f[0]}")
        val at = date.atTime(LocalTime.of(7, 0)).atZone(ZONE).toInstant()
        if (f.size == 2) {
            WeightReading(at, date, f[1].toDouble(), WeightSource.GARMIN)
        } else {
            WeightReading(at, date, f[1].toDouble(), WeightSource.GARMIN, f[2].toDouble(), f[3].toDouble(), f[4].takeIf { it != "-" }?.toDouble())
        }
    }

    private fun body(rows: List<WeightReading>, direction: WeightDirection?, garminGoalGrams: Double?, profileGoalKg: Double?): String {
        state.rows = rows
        state.direction = direction
        state.garminGoalGrams = garminGoalGrams
        state.profileGoalKg = profileGoalKg
        return mvc.get("/api/weight").andReturn().response.contentAsString
    }

    private fun pretty(text: String): String {
        val mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(text)) + "\n"
    }

    private fun assertFixture(name: String, actual: String) {
        val expected = pretty(actual)
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES)
            Files.writeString(FIXTURES.resolve(name), expected)
        }
        assertThat(Files.readString(FIXTURES.resolve(name))).describedAs(name).isEqualTo(expected)
    }

    private fun composition(text: String): JsonNode = json.readTree(text).get("composition")

    private fun values(node: JsonNode, key: String): List<Double?> = node.get("points").toList().map { p -> p.get(key).takeUnless { it.isNull }?.doubleValue() }

    private val ownerSparse = "09-14 94.2 25.0 38100 53.1; 09-29 94.6 25.1 38050 53.0; 10-12 95.1 25.3 38200 52.8; 10-27 95.0 25.2 38300 52.9; " +
        "11-09 95.4 25.4 38250 52.7; 11-25 95.9 25.5 38400 -; 12-01 96.2 25.6 38350 52.6; 12-06 96.5 25.6 38450 52.5"

    private val dense = "09-09 87.3 24.3 35076 55.5; 09-12 86.9 23.9 34969 55.5; 09-15 87.2 24.3 34986 55.3; 09-18 86.6 24.0 34982 55.8; " +
        "09-21 86.7 23.8 34975 55.4; 09-24 86.8 24.0 35013 55.7; 09-27 86.4 23.6 34905 55.7; 09-30 86.7 23.9 34969 55.6; " +
        "10-03 86.1 23.6 34964 56.1; 10-06 86.2 23.4 34955 55.7; 10-09 86.3 23.6 34995 56.0; 10-12 85.9 23.2 34885 56.0; " +
        "10-15 86.2 23.5 34950 55.8; 10-18 85.5 23.2 34902 56.4; 10-21 85.6 23.1 34848 55.9; 10-24 85.7 23.2 34933 56.3; " +
        "10-27 85.3 22.8 34821 56.3; 10-30 85.6 23.1 34888 56.1; 11-02 85.0 22.9 34834 56.6; 11-05 85.1 22.7 34825 56.2; " +
        "11-08 85.2 22.8 34910 56.6; 11-11 84.8 22.4 34797 56.5; 11-14 85.1 22.8 34820 56.4; 11-17 84.5 22.5 34808 56.9; " +
        "11-20 84.6 22.3 34799 56.5; 11-23 84.7 22.5 34841 56.8; 11-26 84.3 22.1 34725 56.8; 11-29 84.6 22.4 34794 56.6; " +
        "12-02 84.0 22.1 34781 57.2; 12-05 84.1 21.9 34772 56.8"

    private val noWater = "10-20 80.1 22.4 34850 -; 11-03 79.9 22.3 34900 -; 11-12 80.0 22.4 34880 -; 11-19 80.2 22.5 34860 -; " +
        "11-26 79.9 22.3 34910 -; 12-03 80.0 22.4 34890 -"

    private val oneDay = "11-20 82.4; 11-27 82.1; 12-04 81.9 23.8 35200 54.9"

    private val none = "11-20 82.4; 11-27 82.1; 12-02 81.8; 12-06 81.9"

    @Test
    fun `owner-sparse, unclear with a Garmin goal 93 and a profile goal 90, has points, no lines and the profile goal`() {
        val actual = body(garmin(ownerSparse), WeightDirection.LOSE, 93000.0, 90.0)

        assertFixture("weight-charts-owner-sparse.json", actual)
        val node = json.readTree(actual)
        assertThat(node.get("goalKg").doubleValue()).isEqualTo(90.0)
        assertThat(node.get("goalSource").stringValue()).isEqualTo("PROFILE")
        // ADR 0040 R1: Garmin's goal travels next to the winning profile goal
        assertThat(node.get("garminGoalKg").doubleValue()).isEqualTo(93.0)
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("UNCLEAR")
        assertThat(c.get("points").size()).isEqualTo(8)
        assertThat(values(c, "waterPct").count { it != null }).isEqualTo(7)
        assertThat(c.get("fatLine").isNull).isTrue()
        assertThat(c.get("muscleLine").isNull).isTrue()
    }

    @Test
    fun `dense, loss mostly fat with only a Garmin goal, has 30 points and both lines that state the readout's change`() {
        val actual = body(garmin(dense), WeightDirection.LOSE, 80000.0, null)

        assertFixture("weight-charts-dense.json", actual)
        val node = json.readTree(actual)
        assertThat(node.get("goalKg").doubleValue()).isEqualTo(80.0)
        assertThat(node.get("goalSource").stringValue()).isEqualTo("GARMIN")
        assertThat(node.get("garminGoalKg").doubleValue()).isEqualTo(80.0)
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("LOSS_MOSTLY_FAT")
        assertThat(c.get("course").stringValue()).isEqualTo("FITS")
        assertThat(c.get("points").size()).isEqualTo(30)
        assertThat(c.get("fatLine").get("fromDate").stringValue()).isEqualTo("2026-11-11")
        assertThat(c.get("fatLine").get("toDate").stringValue()).isEqualTo("2026-12-05")
        assertThat(c.get("fatLine").get("fromKg").doubleValue()).isEqualTo(19.19)
        assertThat(c.get("fatLine").get("toKg").doubleValue()).isEqualTo(18.47)
        assertThat(c.get("muscleLine").get("fromKg").doubleValue()).isEqualTo(34.82)
        assertThat(c.get("muscleLine").get("toKg").doubleValue()).isEqualTo(34.78)
    }

    @Test
    fun `no-water, a weekly weigher on hold, has lines and no water anywhere`() {
        val actual = body(garmin(noWater), WeightDirection.HOLD, null, null)

        assertFixture("weight-charts-no-water.json", actual)
        val node = json.readTree(actual)
        assertThat(node.get("goalKg").isNull).isTrue()
        assertThat(node.get("goalSource").isNull).isTrue()
        assertThat(node.has("garminGoalKg")).isTrue()
        assertThat(node.get("garminGoalKg").isNull).isTrue()
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("STEADY")
        assertThat(c.get("course").stringValue()).isEqualTo("FITS")
        assertThat(c.get("waterPct").isNull).isTrue()
        assertThat(values(c, "waterPct")).containsOnlyNulls()
        assertThat(c.get("fatLine").isNull).isFalse()
        assertThat(c.get("muscleLine").isNull).isFalse()
    }

    @Test
    fun `one-day, a single composition day, has one point, no lines and no goal`() {
        val actual = body(garmin(oneDay), null, null, null)

        assertFixture("weight-charts-one-day.json", actual)
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("UNCLEAR")
        assertThat(c.get("points").size()).isEqualTo(1)
        assertThat(c.get("waterPct").doubleValue()).isEqualTo(54.9)
        assertThat(c.get("fatLine").isNull).isTrue()
        assertThat(json.readTree(actual).get("goalSource").isNull).isTrue()
    }

    @Test
    fun `none, readings without composition, has an explicit null composition and the profile goal`() {
        val actual = body(garmin(none), WeightDirection.LOSE, 80000.0, 78.0)

        assertFixture("weight-charts-none.json", actual)
        val node = json.readTree(actual)
        assertThat(node.has("composition")).isTrue()
        assertThat(node.get("composition").isNull).isTrue()
        assertThat(node.get("goalKg").doubleValue()).isEqualTo(78.0)
        assertThat(node.get("goalSource").stringValue()).isEqualTo("PROFILE")
    }

    @Test
    fun `the composition object has exactly the twelve ADR names in order and a line has exactly its four`() {
        val c = composition(body(garmin(dense), WeightDirection.LOSE, null, null))

        assertThat(c.propertyNames().asSequence().toList()).containsExactly(
            "latestDate", "fatKg", "fatPct", "muscleKg", "fatChangePerWeekKg", "muscleChangePerWeekKg", "verdict", "course",
            "waterPct", "points", "fatLine", "muscleLine",
        )
        assertThat(c.get("points").get(0).propertyNames().asSequence().toList()).containsExactly("date", "fatKg", "muscleKg", "waterPct")
        assertThat(c.get("fatLine").propertyNames().asSequence().toList()).containsExactly("fromDate", "fromKg", "toDate", "toKg")
    }

    @Test
    fun `the lines are non-null exactly when the readout's change is, and the line's slope equals that change`() {
        val dense = composition(body(garmin(dense), WeightDirection.LOSE, null, null))
        val unclear = composition(body(garmin(ownerSparse), WeightDirection.LOSE, null, null))

        assertThat(dense.get("fatChangePerWeekKg").isNull).isFalse()
        assertThat(dense.get("fatLine").isNull).isFalse()
        assertThat(unclear.get("fatChangePerWeekKg").isNull).isTrue()
        assertThat(unclear.get("fatLine").isNull).isTrue()
        assertThat(unclear.get("muscleChangePerWeekKg").isNull).isTrue()
        assertThat(unclear.get("muscleLine").isNull).isTrue()
        val line = dense.get("fatLine")
        val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(line.get("fromDate").stringValue()), LocalDate.parse(line.get("toDate").stringValue()))
        val perWeek = (line.get("toKg").doubleValue() - line.get("fromKg").doubleValue()) / days * 7
        assertThat(perWeek).isEqualTo(dense.get("fatChangePerWeekKg").doubleValue(), org.assertj.core.data.Offset.offset(0.02))
    }

    @Test
    fun `the new response types print no value`() {
        assertThat(WeightCompositionPointResponse(LocalDate.parse("2026-12-06"), 24.7, 38.45, 52.5).toString())
            .isEqualTo("WeightCompositionPointResponse(redacted)")
        assertThat(WeightTrendLineResponse(LocalDate.parse("2026-11-11"), 19.19, LocalDate.parse("2026-12-05"), 18.47).toString())
            .isEqualTo("WeightTrendLineResponse(redacted)")
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-12-07T12:00:00Z")
        private val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")
        private val FIXTURES: Path = Path.of("../../docs/adr/0037-fixtures")
    }
}
