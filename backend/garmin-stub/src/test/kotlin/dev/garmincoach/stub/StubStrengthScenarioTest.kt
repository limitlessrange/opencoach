package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import dev.garmincoach.garmin.fit.ActivityArchive
import dev.garmincoach.garmin.fit.FitStrength
import dev.garmincoach.garmin.fit.FitStrengthDecoder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.time.Clock
import java.time.Duration

/** ADR 0015 section 7: what the stub's strength FIT files carry, read through the real client and the real decoder. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.Tag("scenario")
class StubStrengthScenarioTest {
    private val stub = StubHarness()
    private val client = GarminPersonalApiClient(
        GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
        ApiKeySupplier { "stub-key" },
        Clock.fixed(NOW, ZONE),
    )

    @AfterAll
    fun stopStub() = stub.close()

    /** The strength sessions of the window as served, newest first. */
    private val sessions: List<FitStrength> = client.searchActivities(TODAY.minusDays(Scenarios.WINDOW_DAYS - 1), TODAY, 0, 100)
        .mapNotNull { it.dto }
        .filter { it.activityType?.typeKey == "strength_training" }
        .sortedByDescending { it.startTimeGMT }
        .map { FitStrengthDecoder.decode(ActivityArchive.extractFit(client.downloadActivityFile(requireNotNull(it.activityId)))) }

    private fun FitStrength.bench() = sets.filter { it.category == "BENCH_PRESS" }

    @Test
    fun `the two newest sessions run the Garmin workout and hit 3 x 12 at 18 kg on the dumbbell bench press`() {
        assertThat(sessions.size).isGreaterThanOrEqualTo(8)
        for (s in sessions.take(2)) {
            assertThat(s.workoutName).isEqualTo("Kracht Blok 1 - Dag B")
            assertThat(s.bench().map { it.exerciseName }).containsOnly("DUMBBELL_BENCH_PRESS")
            assertThat(s.bench().map { it.reps }).containsExactly(12, 12, 12)
            assertThat(s.bench().map { it.weightKg }).containsOnly(18.0)
            val step = s.steps.single { it.category == "BENCH_PRESS" }
            assertThat(step.weightKg).isEqualTo(18.0)
            assertThat(step.targetReps).isEqualTo(12)
            assertThat(step.rounds).isEqualTo(3)
            assertThat(s.bench().map { it.stepIndex }).containsOnly(step.index)
            assertThat(s.sets.map { it.category }.distinct()).startsWith("BENCH_PRESS", "ROW", "SHOULDER_PRESS")
        }
    }

    @Test
    fun `only the newest session has the Romanian deadlift 3 x 12 at 30 kg, planned at 30 kg (ADR 0016 section 8)`() {
        val deadlift = sessions[0].sets.filter { it.category == "DEADLIFT" }
        assertThat(deadlift.map { it.exerciseName }).containsOnly("ROMANIAN_DEADLIFT")
        assertThat(deadlift.map { it.reps }).containsExactly(12, 12, 12)
        assertThat(deadlift.map { it.weightKg }).containsOnly(30.0)
        assertThat(sessions[0].steps.single { it.category == "DEADLIFT" }.weightKg).isEqualTo(30.0)
        assertThat(sessions.drop(1).flatMap { it.sets }.map { it.category }).doesNotContain("DEADLIFT")
    }

    @Test
    fun `the third session is a free one with a goblet squat 3 x 12 at 16 kg and no workout`() {
        val free = sessions[2]

        assertThat(free.workoutName).isNull()
        assertThat(free.steps).isEmpty()
        assertThat(free.sets.map { it.category to it.exerciseName }.distinct()).containsExactly("SQUAT" to "GOBLET_SQUAT")
        assertThat(free.sets.map { it.reps }).containsExactly(12, 12, 12)
        assertThat(free.sets.map { it.weightKg }).containsOnly(16.0)
        assertThat(free.sets.map { it.stepIndex }).containsOnlyNulls()
    }

    @Test
    fun `older sessions run the same workout with lower numbers so that the progress page has a history`() {
        for (s in sessions.drop(3)) {
            assertThat(s.workoutName).isEqualTo("Kracht Blok 1 - Dag B")
            assertThat(s.bench().map { it.reps }.all { it != null && it <= 12 }).isTrue()
            assertThat(s.bench().map { it.reps }).isNotEqualTo(listOf(12, 12, 12))
        }
    }

    @Test
    fun `the stub is deterministic, the strength FIT bytes of a session are the same on every download`() {
        val id = client.searchActivities(TODAY.minusDays(Scenarios.WINDOW_DAYS - 1), TODAY, 0, 100)
            .mapNotNull { it.dto }.first { it.activityType?.typeKey == "strength_training" }.activityId
        val a = ActivityArchive.extractFit(client.downloadActivityFile(requireNotNull(id)))
        val b = ActivityArchive.extractFit(client.downloadActivityFile(requireNotNull(id)))

        assertThat(a).isEqualTo(b)
    }
}
