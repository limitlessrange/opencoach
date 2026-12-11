package dev.garmincoach.app.web

import dev.garmincoach.app.integrations.FeedKind
import dev.garmincoach.app.integrations.FeedRow
import dev.garmincoach.app.integrations.IntegrationsOverview
import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.app.integrations.MealieRow
import dev.garmincoach.core.calendar.RawInterval
import dev.garmincoach.core.port.CoachStatus
import dev.garmincoach.core.port.CoachStatusQueries
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

private val INSTALL_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

/** `toString` hides the link, so that logging or debugging the request can never leak it. */
data class AddFeedRequest(val label: String?, val url: String?) {
    override fun toString() = "AddFeedRequest(***)"
}

/** `toString` hides the token. [baseUrl] null = the server's default Mealie. */
data class SaveMealieRequest(val baseUrl: String?, val token: String?) {
    override fun toString() = "SaveMealieRequest(***)"
}

/** ADR 0021 section 9, `GET /api/integrations`: status only, never a URL or a token. */
data class IntegrationsResponse(
    val secretsReady: Boolean,
    /** `UNWRITABLE` | `INVALID_KEY_FILE` | `INVALID_ENV_KEY` while [secretsReady] is false, else null (ADR 0021 R15). */
    val secretsReason: String?,
    val calendar: CalendarResponse,
    val mealie: MealieResponse,
    val coach: IntegrationsCoachResponse,
)

data class CalendarResponse(val feeds: List<FeedResponse>)

/**
 * [kind] is `ICS` or `DEVICE`; [stale] is true for a DEVICE whose last push is older than 72 h (ICS: always false);
 * [installId] is set for a DEVICE only (ADR 0023 section 5).
 */
data class FeedResponse(
    val id: Long,
    val label: String,
    val status: String,
    val errorCode: String?,
    val lastFetchedAt: Instant?,
    val kind: String,
    val stale: Boolean,
    val installId: String?,
)

/** ADR 0023 section 5: nothing but instants and dates. Other JSON fields (titles, ...) are ignored and never read or stored. */
data class DevicePushRequest(val label: String?, val from: String?, val to: String?, val intervals: List<DeviceIntervalRequest?>?)

data class DeviceIntervalRequest(val start: String?, val end: String?, val date: String?, val sport: String? = null)

/** [baseUrl] is the user's address, or the server default (or null) while [configured] is false; the other fields are null then. */
data class MealieResponse(
    val configured: Boolean,
    val baseUrl: String?,
    val status: String?,
    val errorCode: String?,
    val recipeCount: Int?,
    val lastFetchedAt: Instant?,
)

/** `provider` is the adapter id (never shown), `providerName` what clients show (ADR 0021 R4). */
data class IntegrationsCoachResponse(val provider: String, val providerName: String?, val available: Boolean, val enabled: Boolean)

internal fun FeedRow.toResponse(now: Instant) = FeedResponse(
    id, label, status.name, errorCode, lastFetchedAt, kind.name,
    stale = kind == FeedKind.DEVICE && (lastFetchedAt?.isBefore(now.minus(IntegrationsService.DEVICE_STALE_AFTER)) ?: true),
    installId = installId?.toString().takeIf { kind == FeedKind.DEVICE },
)

internal fun MealieRow.toResponse() = MealieResponse(true, baseUrl, status.name, errorCode, recipeCount, lastFetchedAt)

internal fun IntegrationsOverview.toResponse(coach: CoachStatus) = IntegrationsResponse(
    secretsReady = secretsReady,
    secretsReason = secretsReason?.name,
    calendar = CalendarResponse(feeds.map { it.toResponse(now) }),
    mealie = mealie?.toResponse() ?: MealieResponse(false, mealieDefaultUrl, null, null, null, null),
    coach = IntegrationsCoachResponse(coach.provider, coach.providerName, coach.available, coach.enabled),
)

/** ADR 0021 section 9. The links and the token are write-only (as the Garmin key, ADR 0002): no endpoint returns them. */
@RestController
@RequestMapping("/api/integrations")
class IntegrationsController(
    private val service: IntegrationsService,
    private val coach: CoachStatusQueries,
    private val clock: Clock,
) {

    @GetMapping
    fun integrations(request: HttpServletRequest): IntegrationsResponse {
        val userId = request.userId()
        return service.overview(userId).toResponse(coach.status(userId))
    }

    @PostMapping("/calendar/feeds")
    fun addFeed(@RequestBody body: AddFeedRequest, request: HttpServletRequest): ResponseEntity<FeedResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.addFeed(request.userId(), body.label, body.url).toResponse(clock.instant()))

    /** ADR 0023 section 5: the phone pushes busy intervals for a window; the source is created on the first push. */
    @PutMapping("/calendar/devices/{installId}")
    fun pushDevice(@PathVariable installId: String, @RequestBody body: DevicePushRequest, request: HttpServletRequest): FeedResponse {
        val id = parseInstallId(installId)
        // a null element (`[null]`) is an invalid interval, never a 500 (Jackson puts nulls into the list)
        val intervals = body.intervals?.map { it?.toRaw() ?: RawInterval(null, null, null) }
        return service.pushDevice(request.userId(), id, body.label, body.from.toDateOrNull(), body.to.toDateOrNull(), intervals).toResponse(clock.instant())
    }

    private fun parseInstallId(raw: String): UUID {
        if (!INSTALL_ID.matches(raw)) throw InvalidParameterException("installId must be a lowercase UUID")
        return try {
            UUID.fromString(raw)
        } catch (_: IllegalArgumentException) {
            throw InvalidParameterException("installId must be a lowercase UUID")
        }
    }

    /** A value that is present but unparsable makes the interval invalid (never half-read). */
    private fun DeviceIntervalRequest.toRaw(): RawInterval {
        val s = start?.toInstantOrNull()
        val e = end?.toInstantOrNull()
        val d = date?.toDateOrNull()
        val broken = (start != null && s == null) || (end != null && e == null) || (date != null && d == null)
        return if (broken) RawInterval(null, null, null) else RawInterval(s, e, d, sport)
    }

    private fun String?.toDateOrNull(): LocalDate? = try { this?.let(LocalDate::parse) } catch (_: DateTimeException) { null }

    private fun String.toInstantOrNull(): Instant? = try { OffsetDateTime.parse(this).toInstant() } catch (_: DateTimeException) { null }

    @DeleteMapping("/calendar/feeds/{id}")
    fun deleteFeed(@PathVariable id: Long, request: HttpServletRequest): ResponseEntity<Void> {
        service.deleteFeed(request.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @PutMapping("/mealie")
    fun saveMealie(@RequestBody body: SaveMealieRequest, request: HttpServletRequest): MealieResponse =
        service.saveMealie(request.userId(), body.baseUrl, body.token).toResponse()

    @DeleteMapping("/mealie")
    fun deleteMealie(request: HttpServletRequest): ResponseEntity<Void> {
        service.deleteMealie(request.userId())
        return ResponseEntity.noContent().build()
    }
}
