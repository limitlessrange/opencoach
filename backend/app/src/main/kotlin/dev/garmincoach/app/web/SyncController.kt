package dev.garmincoach.app.web

import com.fasterxml.jackson.annotation.JsonInclude
import dev.garmincoach.app.scheduling.SyncRequestResult
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.core.sync.SyncRun
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncState
import dev.garmincoach.core.sync.SyncTrigger
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate

data class SyncStatusResponse(
    val enabled: Boolean,
    val disabledReason: String?,
    val running: Boolean,
    val lastRun: SyncRunResponse?,
    val streams: List<StreamStatusResponse>,
    /** ADR 0033 section 4: null when the Garmin mode is not CONNECTED. */
    val backfill: BackfillResponse?,
)

/** ADR 0033 section 4; [active] (ruling E18) is what the strip and the first-sync words read, never [complete]. */
data class BackfillResponse(val daysPlanned: Int, val daysIn: Int, val daysWithData: Int, val normalNeeds: Int, val complete: Boolean, val active: Boolean)

data class SyncRunResponse(
    val id: Long,
    val trigger: String,
    val status: String,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val error: String?,
)

data class StreamStatusResponse(
    val stream: String,
    val oldestSyncedDate: LocalDate?,
    val newestSyncedDate: LocalDate?,
    val backfillComplete: Boolean,
    val lastAttemptAt: Instant?,
    val lastSuccessAt: Instant?,
    val lastError: String?,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class SyncRequestResponse(val result: String, val reason: String? = null)

/** The sync of the CURRENT user only (ADR 0019 section 4): their status, their run. */
@RestController
@RequestMapping("/api/sync")
class SyncController(private val syncService: SyncService, private val scheduler: SyncScheduler) {

    @GetMapping("/status")
    fun status(request: HttpServletRequest): SyncStatusResponse {
        val status = syncService.status(request.userId())
        val disabled = status.availability as? SyncAvailability.Disabled
        return SyncStatusResponse(
            enabled = disabled == null,
            disabledReason = disabled?.reason,
            running = status.running,
            lastRun = status.lastRun?.toResponse(),
            streams = status.streams.map { it.toResponse() },
            backfill = status.backfill?.let { BackfillResponse(it.daysPlanned, it.daysIn, it.daysWithData, it.normalNeeds, it.complete, it.active) },
        )
    }

    @PostMapping
    fun requestRun(request: HttpServletRequest): ResponseEntity<SyncRequestResponse> =
        when (val result = scheduler.requestRun(request.userId(), SyncTrigger.MANUAL)) {
            SyncRequestResult.Started ->
                ResponseEntity.status(HttpStatus.ACCEPTED).body(SyncRequestResponse("STARTED"))
            // Also while ANOTHER user's run is busy (one run at a time, U6): the existing copy still fits.
            SyncRequestResult.AlreadyRunning ->
                ResponseEntity.status(HttpStatus.CONFLICT).body(SyncRequestResponse("ALREADY_RUNNING"))
            is SyncRequestResult.Disabled ->
                ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(SyncRequestResponse("DISABLED", result.reason))
        }

    private fun SyncRun.toResponse() = SyncRunResponse(id, trigger.name, status.name, startedAt, finishedAt, error)

    private fun SyncState.toResponse() = StreamStatusResponse(
        stream = stream.name,
        oldestSyncedDate = oldestSyncedDate,
        newestSyncedDate = newestSyncedDate,
        backfillComplete = backfillComplete,
        lastAttemptAt = lastAttemptAt,
        lastSuccessAt = lastSuccessAt,
        lastError = lastError,
    )
}
