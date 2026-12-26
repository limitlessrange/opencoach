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
 * ADR 0036 sections 5 and 11, strict: the five `GET /api/weight` bodies of `docs/adr/0036-fixtures` are what the real controller and Jackson write
 * for the section 11 inputs, byte for byte. Written with `GARMINCOACH_WRITE_FIXTURES=1`, compared otherwise. Synthetic data only.
 */
@WebMvcTest(controllers = [WeightController::class], properties = ["garmincoach.sync.zone=Europe/Amsterdam"])
@Import(WeightCompositionJsonShapeTest.Wiring::class, WebMvcCurrentUser::class)
class WeightCompositionJsonShapeTest {

    class State {
        var rows: List<WeightReading> = emptyList()
        var direction: WeightDirection? = null
        var mode: GarminMode = GarminMode.CONNECTED
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun state() = State()

        @Bean
        fun weightService(state: State): WeightService {
            val queries = object : WeightQueries {
                override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = state.rows.filter { it.date in from..to }.sortedBy { it.timestamp }
                override fun latest(userId: UserId, upTo: LocalDate) = state.rows.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
                override fun garminGoalGrams(userId: UserId): Double? = null
            }
            return WeightService(queries, Clock.fixed(NOW, ZONE), ZONE, GarminModes { state.mode }, { null }, { state.direction })
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var state: State
    @Autowired lateinit var json: JsonMapper
    @MockitoBean lateinit var manual: ManualWeightService

    private fun garmin(text: String): List<WeightReading> = text.split(";").map { it.trim() }.map { entry ->
        val (md, kg, fat, muscle) = entry.split(" ")
        val date = LocalDate.parse("2026-$md")
        WeightReading(date.atTime(LocalTime.of(7, 0)).atZone(ZONE).toInstant(), date, kg.toDouble(), WeightSource.GARMIN, fat.toDouble(), muscle.toDouble())
    }

    private fun manualRows(text: String): List<WeightReading> = text.split(";").map { it.trim() }.map { entry ->
        val (md, kg) = entry.split(" ")
        val date = LocalDate.parse("2026-$md")
        WeightReading(date.atTime(LocalTime.of(7, 0)).atZone(ZONE).toInstant(), date, kg.toDouble(), WeightSource.MANUAL)
    }

    private fun body(rows: List<WeightReading>, direction: WeightDirection?, mode: GarminMode = GarminMode.CONNECTED): String {
        state.rows = rows
        state.direction = direction
        state.mode = mode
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

    private val gainMixed = "11-12 95.15 25.3 37950; 11-16 95.03 25.3 38119; 11-20 95.51 25.3 38137; 11-24 95.89 25.4 38156; " +
        "11-28 95.81 25.6 38324; 12-02 95.99 25.5 38343; 12-06 96.47 25.6 38411"
    private val gainLean = "11-12 72.15 16.8 32950; 11-16 71.97 16.6 33136; 11-20 72.39 16.5 33171; 11-24 72.71 16.6 33207; " +
        "11-28 72.59 16.8 33393; 12-02 72.71 16.6 33429; 12-06 73.13 16.5 33514"
    private val steadyFatUp = "11-12 80.15 22.6 34950; 11-16 79.8 22.6 34981; 11-20 80.05 22.6 34863; 11-24 80.2 22.9 34744; " +
        "11-28 79.9 23.2 34776; 12-02 79.85 23.2 34657; 12-06 80.1 23.3 34589"
    private val unclear = "11-25 88.6 27.4 35100; 12-01 88.9 27.6 35150; 12-06 88.7 27.5 35100"

    @Test
    fun `gain-mixed, the owner-like case, equals its fixture byte for byte`() {
        val actual = body(garmin(gainMixed), WeightDirection.LOSE)

        assertFixture("weight-composition-gain-mixed.json", actual)
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("GAIN_MIXED")
        assertThat(c.get("course").stringValue()).isEqualTo("DIFFERS")
    }

    @Test
    fun `gain-lean equals its fixture byte for byte`() {
        val actual = body(garmin(gainLean), WeightDirection.GAIN)

        assertFixture("weight-composition-gain-lean.json", actual)
        assertThat(composition(actual).get("verdict").stringValue()).isEqualTo("GAIN_MOSTLY_LEAN")
        assertThat(composition(actual).get("course").stringValue()).isEqualTo("FITS")
    }

    @Test
    fun `steady-fat-up equals its fixture byte for byte`() {
        val actual = body(garmin(steadyFatUp), WeightDirection.HOLD)

        assertFixture("weight-composition-steady-fat-up.json", actual)
        assertThat(composition(actual).get("verdict").stringValue()).isEqualTo("STEADY_FAT_UP")
        assertThat(composition(actual).get("course").stringValue()).isEqualTo("PARTLY")
    }

    @Test
    fun `none, manual weigh-ins only, has an explicit null composition and canEnter true`() {
        val actual = body(manualRows("11-20 81.4; 11-27 81.2; 12-02 80.9; 12-06 80.8"), WeightDirection.LOSE, GarminMode.NONE)

        assertFixture("weight-composition-none.json", actual)
        assertThat(json.readTree(actual).has("composition")).isTrue()
        assertThat(composition(actual).isNull).isTrue()
        assertThat(json.readTree(actual).get("canEnter").booleanValue()).isTrue()
    }

    @Test
    fun `unclear, three sparse readings, has null changes and a null course`() {
        val actual = body(garmin(unclear), WeightDirection.LOSE)

        assertFixture("weight-composition-unclear.json", actual)
        val c = composition(actual)
        assertThat(c.get("verdict").stringValue()).isEqualTo("UNCLEAR")
        assertThat(c.get("fatChangePerWeekKg").isNull).isTrue()
        assertThat(c.get("muscleChangePerWeekKg").isNull).isTrue()
        assertThat(c.get("course").isNull).isTrue()
    }

    @Test
    fun `an old scale without fat and muscle gives the same null composition as none`() {
        val noComposition = garmin(gainMixed).map { it.copy(fatPct = null, muscleGrams = null) }

        val actual = body(noComposition, WeightDirection.LOSE)

        assertThat(json.readTree(actual).has("composition")).isTrue()
        assertThat(composition(actual).isNull).isTrue()
    }

    @Test
    fun `the composition object has exactly the ADR names, no lean slope, and the body keeps its earlier fields`() {
        val node = json.readTree(body(garmin(gainMixed), WeightDirection.LOSE))

        assertThat(node.propertyNames().asSequence().toList()).containsExactly(
            "latestKg", "latestDate", "avg7Kg", "changePerWeekKg", "noTrend", "goalKg", "goalSource", "garminGoalKg", "toGoalKg", "goalReached", "points",
            "canEnter", "composition",
        )
        assertThat(node.get("composition").propertyNames().asSequence().toList()).containsExactly(
            "latestDate", "fatKg", "fatPct", "muscleKg", "fatChangePerWeekKg", "muscleChangePerWeekKg", "verdict", "course",
            "waterPct", "points", "fatLine", "muscleLine",
        )
        assertThat(node.get("composition").get("latestDate").stringValue()).isEqualTo("2026-12-06")
    }

    @Test
    fun `without a direction a clear verdict has a null course`() {
        assertThat(composition(body(garmin(gainMixed), null)).get("course").isNull).isTrue()
    }

    @Test
    fun `the response types print no value`() {
        state.rows = garmin(gainMixed)
        val response = mvc.get("/api/weight").andReturn().response.contentAsString

        assertThat(response).contains("composition")
        assertThat(WeightCompositionResponse(LocalDate.parse("2026-12-06"), 24.7, 25.6, 38.41, 0.2, 0.1, "GAIN_MIXED", "DIFFERS", null, emptyList(), null, null).toString())
            .isEqualTo("WeightCompositionResponse(redacted)")
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-12-07T12:00:00Z")
        private val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")
        private val FIXTURES: Path = Path.of("../../docs/adr/0036-fixtures")
    }
}
