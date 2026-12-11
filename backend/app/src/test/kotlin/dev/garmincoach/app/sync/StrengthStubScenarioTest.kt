package dev.garmincoach.app.sync

import dev.garmincoach.app.support.testUser
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val stubClock: Clock = Clock.fixed(Instant.parse("2026-11-22T10:00:00Z"), ZoneOffset.UTC)
private val stub: StubServer = StubServer(20_260_101L, ZoneOffset.UTC, stubClock, "127.0.0.1", 0).start()

/**
 * ADR 0015 section 7: the default stub scenario synced into Postgres, read through the real `GET /api/strength`: exactly
 * the advices of the ADRs (the dumbbell bench press 18 to 20 kg in the Garmin workout, the goblet squat 16 to 18 kg
 * as a free session), the Garmin workout name, and nothing else.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=130",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.sync.max-activity-enrichments-per-run=1000",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StrengthStubScenarioTest.Wiring::class)
class StrengthStubScenarioTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = stubClock
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun garmin(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { "http://127.0.0.1:${stub.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopStub() = stub.close()
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `the default stub yields exactly the UPDATE_WORKOUT, UPDATE_WORKOUT (deadlift) and ADD_WEIGHT advice of the ADRs and the exercise rows`() {
        val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)

        val body = mvc.get("/api/strength").andExpect { status { isOk() } }.andReturn().response.contentAsString

        fun at(path: String): Any? = JsonPath.read<Any?>(body, path)
        assertThat(at("$.advice.length()")).isEqualTo(3)
        assertThat(at("$.advice[0].kind")).isEqualTo("UPDATE_WORKOUT")
        assertThat(at("$.advice[0].exerciseKey")).isEqualTo("BENCH_PRESS.DUMBBELL_BENCH_PRESS")
        assertThat(at("$.advice[0].workoutName")).isEqualTo("Kracht Blok 1 - Dag B")
        assertThat(at("$.advice[0].reason")).isEqualTo("TARGET_REACHED")
        assertThat(at("$.advice[0].fromKg")).isEqualTo(18.0)
        assertThat(at("$.advice[0].toKg")).isEqualTo(20.0)
        // ADR 0016 section 8: the newest session also lifted the Romanian deadlift 3 x 12 at its planned 30 kg
        assertThat(at("$.advice[1].kind")).isEqualTo("UPDATE_WORKOUT")
        assertThat(at("$.advice[1].exerciseKey")).isEqualTo("DEADLIFT.ROMANIAN_DEADLIFT")
        assertThat(at("$.advice[1].fromKg")).isEqualTo(30.0)
        assertThat(at("$.advice[1].toKg")).isEqualTo(32.0)
        assertThat(at("$.advice[1].part")).isNull()
        assertThat(at("$.advice[2].kind")).isEqualTo("ADD_WEIGHT")
        assertThat(at("$.advice[2].exerciseKey")).isEqualTo("SQUAT.GOBLET_SQUAT")
        assertThat(at("$.advice[2].workoutName")).isNull()
        assertThat(at("$.advice[2].fromKg")).isEqualTo(16.0)
        assertThat(at("$.advice[2].toKg")).isEqualTo(18.0)
        assertThat(JsonPath.read<List<String>>(body, "$.exercises[*].exerciseKey")).containsExactlyInAnyOrder(
            "BENCH_PRESS.DUMBBELL_BENCH_PRESS", "ROW.DUMBBELL_ROW", "SHOULDER_PRESS.DUMBBELL_SHOULDER_PRESS", "SQUAT.GOBLET_SQUAT",
            "DEADLIFT.ROMANIAN_DEADLIFT",
        )
    }
}
