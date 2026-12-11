package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.scheduling.SyncRequestResult
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.core.sync.SyncRun
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncState
import dev.garmincoach.core.sync.SyncStatus
import dev.garmincoach.core.sync.SyncStream
import dev.garmincoach.core.sync.SyncTrigger
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Instant
import java.time.LocalDate

@WebMvcTest(SyncController::class)
@Import(SyncControllerTest.Mocks::class, WebMvcCurrentUser::class)
class SyncControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Mocks {
        @Bean
        fun syncService(): SyncService = mockk()

        @Bean
        fun syncScheduler(): SyncScheduler = mockk(relaxed = true)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var syncService: SyncService
    @Autowired lateinit var scheduler: SyncScheduler

    private val started = Instant.parse("2026-11-18T07:30:00Z")

    @BeforeEach
    fun reset() {
        io.mockk.clearMocks(syncService, scheduler)
    }

    @Test
    fun `status of an enabled idle sync`() {
        every { syncService.status(TEST_USER) } returns SyncStatus(
            availability = SyncAvailability.Enabled,
            running = false,
            lastRun = SyncRun(7, SyncTrigger.SCHEDULED, started, started.plusSeconds(60), SyncRunStatus.PARTIAL, "Failed streams: [SLEEP]"),
            streams = listOf(
                SyncState(
                    stream = SyncStream.SLEEP,
                    oldestSyncedDate = LocalDate.parse("2026-05-22"),
                    newestSyncedDate = LocalDate.parse("2026-11-18"),
                    backfillCompletedAt = started,
                    lastAttemptAt = started,
                    lastSuccessAt = null,
                    lastError = "boom",
                ),
                SyncState.initial(SyncStream.HRV),
            ),
        )

        mvc.get("/api/sync/status").andExpect {
            status { isOk() }
            jsonPath("$.enabled") { value(true) }
            jsonPath("$.disabledReason") { value(null) }
            jsonPath("$.running") { value(false) }
            jsonPath("$.lastRun.id") { value(7) }
            jsonPath("$.lastRun.trigger") { value("SCHEDULED") }
            jsonPath("$.lastRun.status") { value("PARTIAL") }
            jsonPath("$.lastRun.startedAt") { value("2026-11-18T07:30:00Z") }
            jsonPath("$.lastRun.finishedAt") { value("2026-11-18T07:31:00Z") }
            jsonPath("$.lastRun.error") { value("Failed streams: [SLEEP]") }
            jsonPath("$.streams.length()") { value(2) }
            jsonPath("$.streams[0].stream") { value("SLEEP") }
            jsonPath("$.streams[0].oldestSyncedDate") { value("2026-05-22") }
            jsonPath("$.streams[0].newestSyncedDate") { value("2026-11-18") }
            jsonPath("$.streams[0].backfillComplete") { value(true) }
            jsonPath("$.streams[0].lastAttemptAt") { value("2026-11-18T07:30:00Z") }
            jsonPath("$.streams[0].lastSuccessAt") { value(null) }
            jsonPath("$.streams[0].lastError") { value("boom") }
            jsonPath("$.streams[1].stream") { value("HRV") }
            jsonPath("$.streams[1].backfillComplete") { value(false) }
            jsonPath("$.streams[1].oldestSyncedDate") { value(null) }
        }
    }

    @Test
    fun `status of a disabled sync with no run yet`() {
        every { syncService.status(TEST_USER) } returns SyncStatus(SyncAvailability.Disabled("No key"), running = false, lastRun = null, streams = emptyList())

        mvc.get("/api/sync/status").andExpect {
            status { isOk() }
            jsonPath("$.enabled") { value(false) }
            jsonPath("$.disabledReason") { value("No key") }
            jsonPath("$.lastRun") { value(null) }
            jsonPath("$.streams.length()") { value(0) }
        }
    }

    @Test
    fun `post starts a run and returns 202`() {
        every { scheduler.requestRun(TEST_USER, SyncTrigger.MANUAL) } returns SyncRequestResult.Started

        mvc.post("/api/sync") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isAccepted() }
            jsonPath("$.result") { value("STARTED") }
            jsonPath("$.reason") { doesNotExist() }
        }
        verify(exactly = 1) { scheduler.requestRun(TEST_USER, SyncTrigger.MANUAL) }
    }

    @Test
    fun `post while running returns 409`() {
        every { scheduler.requestRun(TEST_USER, SyncTrigger.MANUAL) } returns SyncRequestResult.AlreadyRunning

        mvc.post("/api/sync") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isConflict() }
            jsonPath("$.result") { value("ALREADY_RUNNING") }
        }
    }

    @Test
    fun `post when disabled returns 503 with reason`() {
        every { scheduler.requestRun(TEST_USER, SyncTrigger.MANUAL) } returns SyncRequestResult.Disabled("No Garmin Personal API key found")

        mvc.post("/api/sync") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.result") { value("DISABLED") }
            jsonPath("$.reason") { value("No Garmin Personal API key found") }
        }
    }
}
