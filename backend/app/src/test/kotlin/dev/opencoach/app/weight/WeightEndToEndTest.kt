package dev.opencoach.app.weight

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.persistence.JdbcWellnessRepository
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.rawJson
import dev.opencoach.app.support.testUser
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.model.WeightGoal
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** "Today" is 2026-11-29 (UTC zone). */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")
private val TODAY: LocalDate = LocalDate.parse("2026-11-29")

/** ADR 0021 section 9, `GET /api/weight`, end to end on Postgres. */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, WeightEndToEndTest.TestConfig::class)
class WeightEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        /**
         * The owner's key sources point at an empty temp directory, so no key file another test of this JVM wrote (`build/no-garmin-key`)
         * can make this context CONNECTED: the mode is PENDING and `canEnter` is true (ADR 0033 section 5.3). No test here syncs.
         */
        @Bean
        @Primary
        fun noKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), Files.createTempDirectory("garmincoach-weight-e2e").resolve("absent"))

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var wellness: JdbcWellnessRepository
    @Autowired lateinit var profiles: CoachProfileRepository

    @BeforeEach
    fun clean() {
        postgres.owner.execute("TRUNCATE weight_entry, weight_goal")
        postgres.owner.update("DELETE FROM coach_profile WHERE user_id = ?", postgres.ownerId())
    }

    private fun entry(daysBack: Long, kg: Double, time: LocalTime = LocalTime.of(7, 0)): WeightEntry {
        val date = TODAY.minusDays(daysBack)
        return WeightEntry(date.atTime(time).toInstant(ZoneOffset.UTC), date, kg, null, null, null, rawJson("weight" to kg))
    }

    private fun get(): String = mvc.get("/api/weight").andReturn().response.contentAsString

    @Test
    fun `without any weight data every scalar is null and the points are empty`() {
        val response = mvc.get("/api/weight").andReturn().response

        assertThat(response.status).isEqualTo(200)
        val json = JsonPath.parse(response.contentAsString).read<Map<String, Any?>>("$")
        // `canEnter` (ADR 0033 section 5.3, additive): this context has no key, so the mode is PENDING and the person may enter a weight.
        assertThat(json).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "latestKg" to null, "latestDate" to null, "avg7Kg" to null, "changePerWeekKg" to null,
                // ADR 0022 F24.10: the reason goes with the missing change, so it is there without data too.
                "noTrend" to "FEW",
                "goalKg" to null, "goalSource" to null, "garminGoalKg" to null,
                // ADR 0048 R35: always present, null without a goal or a weigh-in.
                "toGoalKg" to null, "goalReached" to null,
                "points" to emptyList<Any>(), "canEnter" to true,
                // ADR 0036 §5: `composition` is always present, null without Garmin fat and muscle readings.
                "composition" to null,
            ),
        )
    }

    @Test
    fun `the weight page has the latest value, the weekly average, the change per week, the Garmin goal and the points oldest first`() {
        wellness.upsertWeight(
            testUser(),
            listOf(
                entry(0, 90.0, LocalTime.of(6, 0)), // earlier the same day: the later entry is the daily value
                entry(0, 84.0, LocalTime.of(18, 0)),
                entry(1, 84.05),
                entry(2, 84.1),
                entry(25, 85.25),
                entry(26, 85.3),
                entry(27, 85.35),
                entry(100, 99.0), // older than 90 days: not a point
            ),
        )
        wellness.replaceWeightGoal(testUser(), WeightGoal(80000.0, null, null, "MANUAL", rawJson("goalValue" to 80000.0)))

        val body = get()

        assertThat(JsonPath.read<Double>(body, "$.latestKg")).isEqualTo(84.0)
        assertThat(JsonPath.read<String>(body, "$.latestDate")).isEqualTo("2026-11-29")
        assertThat(JsonPath.read<Double>(body, "$.avg7Kg")).isEqualTo(84.05)
        // ADR 0022 F24.4: the Theil-Sen slope of the last 28 days (today included) times 7; the weigh-ins lie on -0.05 kg a day
        assertThat(JsonPath.read<Double>(body, "$.changePerWeekKg")).isEqualTo(-0.35)
        assertThat(JsonPath.read<Double>(body, "$.goalKg")).isEqualTo(80.0)
        assertThat(JsonPath.read<String>(body, "$.goalSource")).isEqualTo("GARMIN")
        assertThat(JsonPath.read<List<String>>(body, "$.points[*].date"))
            .containsExactly("2026-11-02", "2026-11-03", "2026-11-04", "2026-11-27", "2026-11-28", "2026-11-29")
        assertThat(JsonPath.read<List<Double>>(body, "$.points[*].kg")).containsExactly(85.35, 85.3, 85.25, 84.1, 84.05, 84.0)
        // Fewer than three values in the week: no average; the third value of a week gives one.
        assertThat(JsonPath.read<List<Double?>>(body, "$.points[*].avg7Kg")).containsExactly(null, null, 85.3, null, null, 84.05)
        assertThat(JsonPath.parse(body).read<Map<String, Any?>>("$.points[0]").keys).containsExactlyInAnyOrder("date", "kg", "avg7Kg", "source")
        assertThat(JsonPath.read<List<String>>(body, "$.points[*].source").distinct()).describedAs("only Garmin weigh-ins here").containsExactly("GARMIN")
    }

    @Test
    fun `composition days from the database carry body water and points through the real stack, and no trend lines (ADR 0037)`() {
        wellness.upsertWeight(
            testUser(),
            (0L..26L step 2).map { back ->
                val kg = 84.0 + 0.1 * back // losing: the weight, fat and muscle slopes all agree
                entry(back, kg).copy(
                    bodyFatPct = 20.0 + 0.05 * back, muscleMass = 38000.0 + 10.0 * back,
                    bodyWaterPct = if (back == 4L) null else 56.0 + 0.01 * back,
                )
            },
        )

        val body = get()

        assertThat(JsonPath.read<Double>(body, "$.composition.waterPct")).isEqualTo(56.0)
        assertThat(JsonPath.read<List<Any?>>(body, "$.composition.points")).hasSize(14)
        assertThat(JsonPath.read<String>(body, "$.composition.points[0].date")).isEqualTo("2026-11-03")
        assertThat(JsonPath.read<Double?>(body, "$.composition.points[11].waterPct")).describedAs("2026-11-25: back 4 had no water").isNull()
        assertThat(JsonPath.read<Double>(body, "$.composition.points[0].waterPct")).isEqualTo(56.26)
        assertThat(JsonPath.read<String>(body, "$.composition.verdict")).isNotEqualTo("UNCLEAR")
        assertThat(JsonPath.read<Map<String, Any?>>(body, "$.composition")).doesNotContainKeys("fatLine", "muscleLine")
    }

    @Test
    fun `the profile's direction reaches the composition course through the real wiring (ADR 0036)`() {
        // The gain-mixed series of the ADR 0036 fixtures, moved to end today: days back, weight, fat percentage, muscle in grams.
        wellness.upsertWeight(
            testUser(),
            listOf(
                Triple(24L, 95.15, 25.3 to 37950.0), Triple(20L, 95.03, 25.3 to 38119.0), Triple(16L, 95.51, 25.3 to 38137.0),
                Triple(12L, 95.89, 25.4 to 38156.0), Triple(8L, 95.81, 25.6 to 38324.0), Triple(4L, 95.99, 25.5 to 38343.0),
                Triple(0L, 96.47, 25.6 to 38411.0),
            ).map { (back, kg, body) -> entry(back, kg).copy(bodyFatPct = body.first, muscleMass = body.second) },
        )
        fun courseFor(direction: WeightDirection): String? {
            profiles.save(testUser(), CoachProfile(weightDirection = direction, weightPaceKgPerWeek = 0.25), NOW)
            val body = get()
            assertThat(JsonPath.read<String>(body, "$.composition.verdict")).isEqualTo("GAIN_MIXED")
            return JsonPath.read<String?>(body, "$.composition.course")
        }

        assertThat(courseFor(WeightDirection.LOSE)).isEqualTo("DIFFERS")
        assertThat(courseFor(WeightDirection.GAIN)).isNotNull().isNotEqualTo("DIFFERS")
    }

    @Test
    fun `a weekly weigher has a change per week without a 7-day average (ADR 0022 F24 4)`() {
        wellness.upsertWeight(testUser(), listOf(entry(0, 84.0), entry(7, 84.3), entry(14, 84.6), entry(21, 84.9)))

        val body = get()

        assertThat(JsonPath.read<Any?>(body, "$.avg7Kg")).isNull()
        assertThat(JsonPath.read<Double>(body, "$.changePerWeekKg")).isEqualTo(-0.3)
        assertThat(JsonPath.read<Any?>(body, "$.noTrend")).isNull()
    }

    @Test
    fun `without a change per week the body says why, SHORT and NOISY (ADR 0022 F24 10)`() {
        wellness.upsertWeight(testUser(), listOf(entry(0, 84.0), entry(1, 84.0), entry(2, 84.0), entry(3, 84.0)))
        val short = get()
        assertThat(JsonPath.read<Any?>(short, "$.changePerWeekKg")).isNull()
        assertThat(JsonPath.read<String>(short, "$.noTrend")).isEqualTo("SHORT")

        wellness.upsertWeight(testUser(), listOf(entry(8, 89.0), entry(14, 80.0), entry(20, 89.0), entry(26, 80.0)))
        val noisy = get()
        assertThat(JsonPath.read<Any?>(noisy, "$.changePerWeekKg")).isNull()
        assertThat(JsonPath.read<String>(noisy, "$.noTrend")).isEqualTo("NOISY")
    }

    @Test
    fun `without a goal at Garmin the goal is null with no source`() {
        wellness.upsertWeight(testUser(), listOf(entry(0, 84.0)))

        val body = get()

        assertThat(JsonPath.read<Double>(body, "$.latestKg")).isEqualTo(84.0)
        assertThat(JsonPath.read<Any?>(body, "$.goalKg")).isNull()
        assertThat(JsonPath.read<Any?>(body, "$.goalSource")).isNull()
        assertThat(JsonPath.read<Any?>(body, "$.avg7Kg")).isNull()
        assertThat(JsonPath.read<Any?>(body, "$.changePerWeekKg")).isNull()
    }

    @Test
    fun `a weigh-in older than the 90 days is still the latest one, with no points and no average or change (R13)`() {
        wellness.upsertWeight(testUser(), listOf(entry(100, 91.3), entry(101, 91.5), entry(102, 91.7)))

        val body = get()

        assertThat(JsonPath.read<Double>(body, "$.latestKg")).isEqualTo(91.3)
        assertThat(JsonPath.read<String>(body, "$.latestDate")).isEqualTo(TODAY.minusDays(100).toString())
        assertThat(JsonPath.read<List<Any>>(body, "$.points")).isEmpty()
        assertThat(JsonPath.read<Any?>(body, "$.avg7Kg")).isNull()
        assertThat(JsonPath.read<Any?>(body, "$.changePerWeekKg")).isNull()
    }

    @Test
    fun `a person with a LOSE direction and a profile goal gets the distance and goalReached from the latest weigh-in (ADR 0048 R35)`() {
        postgres.owner.update(
            "INSERT INTO coach_profile (user_id, enabled, weight_direction, weight_pace_kg_per_week, weight_goal_kg, updated_at) VALUES (?, false, 'LOSE', 0.5, 90, now())",
            postgres.ownerId(),
        )
        wellness.upsertWeight(testUser(), listOf(entry(2, 95.0), entry(1, 95.0), entry(0, 89.5)))

        val beyond = get()

        assertThat(JsonPath.read<Double>(beyond, "$.toGoalKg")).isEqualTo(0.5)
        assertThat(JsonPath.read<Boolean>(beyond, "$.goalReached")).isTrue()
        assertThat(JsonPath.parse(beyond).read<Map<String, Any?>>("$").keys.toList().let { it.indexOf("goalReached") - it.indexOf("garminGoalKg") }).isEqualTo(2)
    }

    @Test
    fun `a person without a profile counts Garmin's goal and is reached only within a tenth`() {
        wellness.upsertWeight(testUser(), listOf(entry(0, 84.0)))
        wellness.replaceWeightGoal(testUser(), WeightGoal(80000.0, null, null, "MANUAL", rawJson("goalValue" to 80000.0)))

        val body = get()

        assertThat(JsonPath.read<String>(body, "$.goalSource")).isEqualTo("GARMIN")
        assertThat(JsonPath.read<Double>(body, "$.toGoalKg")).isEqualTo(4.0)
        assertThat(JsonPath.read<Boolean>(body, "$.goalReached")).isFalse()
    }

    @Test
    fun `a goal alone, without any weigh-in, is still reported`() {
        wellness.replaceWeightGoal(testUser(), WeightGoal(80000.0, null, null, null, rawJson("goalValue" to 80000.0)))

        val body = get()

        assertThat(JsonPath.read<Any?>(body, "$.latestKg")).isNull()
        assertThat(JsonPath.read<Double>(body, "$.goalKg")).isEqualTo(80.0)
        assertThat(JsonPath.read<List<Any>>(body, "$.points")).isEmpty()
    }
}
