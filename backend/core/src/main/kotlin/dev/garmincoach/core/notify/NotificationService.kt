package dev.garmincoach.core.notify

import dev.garmincoach.core.body.BodyEpisodes
import dev.garmincoach.core.energy.ConsentState
import dev.garmincoach.core.energy.EnergyCurve
import dev.garmincoach.core.energy.StoredEnergySettings
import dev.garmincoach.core.food.TargetLearningSource
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.ActiveFunctions
import dev.garmincoach.core.onboarding.ActiveFunctionsReader
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.EnergyQueries
import dev.garmincoach.core.port.EnergySettingsRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.ActivityFeelRepository
import dev.garmincoach.core.port.BodyLogRepository
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.NotificationLedger
import dev.garmincoach.core.port.NotificationReads
import dev.garmincoach.core.port.NotificationSettingsRepository
import dev.garmincoach.core.port.PushDeviceRepository
import dev.garmincoach.core.port.PushMessage
import dev.garmincoach.core.port.PushResult
import dev.garmincoach.core.port.PushSender
import dev.garmincoach.core.port.WeighInRefresh
import dev.garmincoach.core.port.WeighInRefresher
import dev.garmincoach.core.port.WeightQueries
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** `POST /api/notifications/pause` (ADR 0031 section 6, section 10 ruling 4). */
enum class PauseUntil { MORNING, SEVEN_DAYS }

/** A subscribe request (section 6). [origin] is the web origin it came from (the VAPID `sub` fallback, rulings L3). */
data class Subscription(val endpoint: String, val p256dh: String, val auth: String, val label: String?, val language: String?, val origin: String?)

/** `POST /api/notifications/devices/{id}/test`: [reason] is null when a push service accepted it, `GONE` when it was deleted. */
data class TestResult(val ok: Boolean, val status: Int?, val reason: String?)

class DeviceNotFoundException : RuntimeException("No such device")

/** The subscription is not one a push can be sent to, or a value is out of range; [field] names it. Fixed text. */
class InvalidSubscriptionException(val field: String) : RuntimeException("The subscription has a value that is not valid")

class ActivityNotFoundException : RuntimeException("No workout with this id")

/** [field] names the value that is out of range. Fixed text. */
class InvalidFeelException(val field: String) : RuntimeException("The feel has a value that is out of range")

/** Section 10 ruling 2: the feel can be changed while today is at most the workout's local date + 7. */
class FeelClosedException : RuntimeException("The feel of this workout can no longer be changed")

/**
 * Push notifications of ADR 0031: the evaluation (section 2), the settings, the devices, the test push and the per-workout
 * feel. Every call acts on the one user it is given. No call reaches the language model.
 */
class NotificationService(
    private val settings: NotificationSettingsRepository,
    private val devices: PushDeviceRepository,
    private val ledger: NotificationLedger,
    private val feels: ActivityFeelRepository,
    private val reads: NotificationReads,
    private val weight: WeightQueries,
    private val profiles: CoachProfileRepository,
    private val body: BodyLogRepository,
    /** A5: the target's learning (complete log days, weight grip); read only while T2 is on. */
    private val learning: TargetLearningSource,
    private val sender: PushSender,
    /** ADR 0031 A6: today's Garmin weigh-ins, fetched again right before a planned T2 goes out. */
    private val refresher: WeighInRefresher,
    private val clock: Clock,
    private val zone: ZoneId,
    /** The evaluation tick (section 2, 5 minutes): A8.3 needs to know when the last tick before a plan window's end has come. */
    private val tick: Duration = DEFAULT_TICK,
    /** ADR 0033 section 3.3: the functions and the Garmin mode that hold T2, T5, T1 and T4; null = nothing is held. */
    private val functions: ActiveFunctionsReader? = null,
    private val modes: GarminModes? = null,
    /** ADR 0034 section 7: the consent and the threshold of T6; null = Energie is not wired (T6 never goes). */
    private val energySettings: EnergySettingsRepository? = null,
    /** ADR 0034 section 7.2: today's report points and own samples, the line T6 reads. */
    private val energyQueries: EnergyQueries? = null,
) {
    private val planner = NotificationPlanner(clock, zone)

    /**
     * What [userId]'s functions and key allow, read once per evaluation. T6 is held (and `energyLow` hidden) while Energie is off or the
     * consent is not the current version (ADR 0034 section 7.1).
     */
    private fun scope(userId: UserId, energyStored: StoredEnergySettings? = energySettings?.find(userId)): NotificationScope {
        val active = functions?.read(userId) ?: ActiveFunctions.ALL_ON
        val consent = energyStored?.consent == ConsentState.CURRENT
        return NotificationScope(active.week, active.weight, (modes?.mode(userId) ?: GarminMode.CONNECTED) == GarminMode.CONNECTED, active.energy && consent)
    }

    /** `GET /api/notifications/settings` `hidden` (ADR 0033 section 9): the type keys the Meldingen page does not show. */
    fun hidden(userId: UserId): List<String> = scope(userId).hidden()

    /**
     * One evaluation for [userId] (section 2): under the user's notification lock (the caller's transaction), plan at most
     * one push, send it to every enabled device that is not resting after a failure, and write the ledger rows only when at
     * least one device accepted it (section 4). A3.3: a device that failed for a passing reason (429, 5xx, unreachable) rests
     * for 30 minutes after that failure; a permanent failure has turned it off. The first subscription (T1's backfill
     * guard) is the oldest ENABLED device (A3.8). Returns the push that was accepted.
     */
    fun evaluate(userId: UserId): PlannedPush? {
        ledger.lock(userId)
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val enabled = devices.all(userId).filter { it.enabled }
        val ready = enabled.filter { !resting(it, now) }
        if (ready.isEmpty()) return null
        val effective = effective(userId, today)
        if (!effective.enabled) return null
        val firstSubscriptionAt = enabled.minOf { it.createdAt }
        val sent = ledger.all(userId)
        // The snapshot (the target's learning above all) is read only when a push could go out at all.
        if (!planner.gatesOpen(effective, sent, firstSubscriptionAt, now)) return null
        val energyStored = energySettings?.find(userId)
        val scope = scope(userId, energyStored)
        val snapshot = snapshot(userId, effective, today, firstSubscriptionAt, scope, now, energyStored)
        val first = planner.plan(effective, sent, snapshot, now, scope) ?: return null
        val planned = if (first.isPlannedWeighIn()) recheckedPlan(userId, effective, sent, snapshot, today, now, scope) ?: return null else first
        val accepted = deliver(userId, ready, PushMessage(planned.payload, PushType.TTL), now)
            .any { it is PushResult.Accepted }
        if (!accepted) {
            log.info("Push {} of user {} reached no device; the next evaluation retries", planned.type.wire, userId)
            return null
        }
        ledger.record(userId, planned.subjects.map { SentPush(planned.type, it, now, today) })
        log.info("Push {} sent to user {}", planned.type.wire, userId)
        return planned
    }

    private fun PlannedPush.isPlannedWeighIn() =
        type == PushType.WEIGH_IN && subjects.any { it.startsWith(PushCandidates.PLAN_SUBJECT_PREFIX) }

    /**
     * ADR 0031 A6: a planned T2 is about to go out. Today's weigh-ins are fetched again from Garmin first; then the planner decides
     * once more with what is stored now (a weigh-in of this morning suppresses the push; another push may be due instead, and
     * that one goes without a second refresh). HELD waits for a later evaluation (the window is hours long), except in the last
     * tick before the window ends (A8.3: HELD cannot lose the day), where it counts as FAILED; FAILED leaves the stored weigh-ins
     * to decide, so a Garmin outage neither silences the plan nor makes every 5-minute tick call Garmin again. Why a refresh
     * failed (no key, a rate limit, Garmin's answer) is logged by the refresher.
     */
    private fun recheckedPlan(
        userId: UserId,
        effective: NotificationSettings,
        sent: List<SentPush>,
        snapshot: NotificationSnapshot,
        today: LocalDate,
        now: Instant,
        scope: NotificationScope,
    ): PlannedPush? {
        when (refresher.refreshToday(userId)) {
            WeighInRefresh.HELD -> {
                val windowEnd = PushCandidates.planWindow(today, zone, effective.quietFrom, effective.quietTo).second
                if (now.plus(tick).isBefore(windowEnd)) {
                    log.info("Planned weigh-in push of user {} waits: today's weigh-ins could not be refreshed now", userId)
                    return null
                }
                log.info("Planned weigh-in push of user {}: no refresh in the last tick of the window; the stored weigh-ins decide", userId)
            }
            WeighInRefresh.FAILED -> log.info("Planned weigh-in push of user {}: today's weigh-ins were not refreshed; the stored ones decide", userId)
            WeighInRefresh.REFRESHED -> Unit
        }
        val fresh = snapshot.copy(lastWeighIn = weight.latest(userId, today)?.date)
        return planner.plan(effective, sent, fresh, now, scope)
    }

    // -------------------------------------------------------------------------------------------------- settings

    /** The effective settings (defaults filled in), as `GET /api/notifications/settings` returns them. */
    fun settings(userId: UserId): NotificationSettings = effective(userId, clock.instant().atZone(zone).toLocalDate())

    /**
     * A client's save: every value is stored (the computed T2 default becomes the user's choice), except the pause: A3.5, a
     * pause changes only through [pause], so a stale screen cannot lift one. [values]' `pausedUntil` is ignored: the
     * repository's save never writes it (A4.3, atomic with a concurrent pause).
     */
    fun saveSettings(userId: UserId, values: NotificationSettings): NotificationSettings {
        settings.save(userId, StoredNotificationSettings.of(values.validated()), clock.instant())
        return settings(userId)
    }

    /** "Stil tot morgenochtend" = the next end of quiet hours after now; "Pauze 7 dagen"; null ends a pause. */
    fun pause(userId: UserId, until: PauseUntil?): NotificationSettings {
        val now = clock.instant()
        val pausedUntil = when (until) {
            null -> null
            PauseUntil.SEVEN_DAYS -> now.plus(Duration.ofDays(7))
            PauseUntil.MORNING -> {
                val local = now.atZone(zone)
                val end = local.toLocalDate().atTime(settings(userId).quietTo).atZone(zone)
                (if (end.toInstant().isAfter(now)) end else end.plusDays(1)).toInstant()
            }
        }
        settings.savePause(userId, pausedUntil, now)
        return settings(userId)
    }

    private fun effective(userId: UserId, today: LocalDate): NotificationSettings {
        val profile = profiles.find(userId)
        return NotificationDefaults.effective(
            stored = settings.find(userId),
            direction = profile?.weightDirection,
            lastWeighIn = weight.latest(userId, today)?.date,
            today = today,
            profileLanguage = profile?.language,
            weighDays = profile?.weighDays.orEmpty(),
        )
    }

    // -------------------------------------------------------------------------------------------------- devices

    fun devices(userId: UserId): List<PushDevice> = devices.all(userId)

    /**
     * Subscribe (same endpoint again = update). The endpoint and keys are stored trimmed (A3.8), and only when the sender can
     * push to them (A3.2: an allowed push-service host). Writes the client's language to the settings when it sends one.
     */
    fun subscribe(userId: UserId, subscription: Subscription): PushDevice {
        val label = label(subscription.label ?: throw InvalidSubscriptionException("label"))
        val language = subscription.language
        if (language != null && language !in NotificationSettings.LANGUAGES) throw InvalidSubscriptionException("language")
        val endpoint = subscription.endpoint.trim()
        val p256dh = subscription.p256dh.trim()
        val auth = subscription.auth.trim()
        if (!sender.accepts(endpoint, p256dh, auth)) throw InvalidSubscriptionException("subscription")
        val now = clock.instant()
        val device = devices.upsert(userId, endpoint, p256dh, auth, label, subscription.origin, now)
        if (language != null) settings.saveLanguage(userId, language, now)
        return device
    }

    fun updateDevice(userId: UserId, id: Long, enabled: Boolean?, label: String?): PushDevice =
        devices.update(userId, id, enabled, label?.let(::label)) ?: throw DeviceNotFoundException()

    fun deleteDevice(userId: UserId, id: Long) {
        if (!devices.delete(userId, id)) throw DeviceNotFoundException()
    }

    /**
     * Sends the test push now: ignores quiet hours, the pause, the cap and a device's rest after a failure, writes no ledger
     * row (section 6). A3.3: it is also the retry of a device that is off; when it is accepted, the device is on again.
     */
    fun testDevice(userId: UserId, id: Long): TestResult {
        val device = devices.find(userId, id) ?: throw DeviceNotFoundException()
        val payload = PushWords.test(settings(userId).language)
        val result = deliver(userId, listOf(device), PushMessage(payload, PushType.TTL), clock.instant()).single()
        return when (result) {
            is PushResult.Accepted -> {
                if (!device.enabled) devices.update(userId, id, enabled = true, label = null)
                TestResult(true, result.status, null)
            }
            is PushResult.Gone -> TestResult(false, result.status, "GONE")
            is PushResult.Failed -> TestResult(false, result.status, result.reason.name)
        }
    }

    /** A3.3: a passing failure (not followed by a success) rests the device for 30 minutes. */
    private fun resting(device: PushDevice, now: Instant): Boolean {
        val failed = device.lastFailureAt ?: return false
        val since = device.lastSuccessAt
        return (since == null || since.isBefore(failed)) && now.isBefore(failed.plus(RETRY_AFTER))
    }

    private fun deliver(userId: UserId, targets: List<PushDevice>, message: PushMessage, now: Instant): List<PushResult> =
        targets.map { device ->
            val result = sender.send(device, message)
            when (result) {
                is PushResult.Accepted -> devices.markSuccess(userId, device.id, now)
                is PushResult.Gone -> {
                    devices.delete(userId, device.id)
                    log.info("Push subscription {} of user {} is gone ({}); deleted", device.id, userId, result.status)
                }
                is PushResult.Failed -> {
                    when {
                        result.reason.permanent -> devices.disable(userId, device.id, now)
                        result.reason.deviceFault -> devices.markFailure(userId, device.id, now)
                    }
                    log.info(
                        "Push to subscription {} of user {} failed: {} {}{}", device.id, userId, result.status, result.reason,
                        if (result.reason.permanent) "; turned off" else "",
                    )
                }
            }
            result
        }

    private fun label(raw: String): String {
        val text = raw.trim()
        val length = text.codePointCount(0, text.length)
        if (length !in 1..MAX_LABEL || text.any { it.isISOControl() }) throw InvalidSubscriptionException("label")
        return text
    }

    // -------------------------------------------------------------------------------------------------- feel

    fun feel(userId: UserId, activityId: Long): ActivityFeel? = feels.find(userId, activityId)

    /**
     * Rulings L5, section 10 ruling 2: GOOD/HARD with an optional note of at most 200 characters, inside the 7-day window.
     * A3.4: [noteSent] false (the request had no `note` key, as the service worker's actions) keeps the stored note; a sent
     * null or blank note clears it.
     */
    fun saveFeel(userId: UserId, activityId: Long, feel: Feel, note: String?, noteSent: Boolean = true): ActivityFeel {
        val text = note?.trim()?.takeIf { it.isNotEmpty() }
        if (text != null && (text.codePointCount(0, text.length) > MAX_NOTE || text.any { it.isISOControl() && it != '\n' })) {
            throw InvalidFeelException("note")
        }
        openWindow(userId, activityId)
        val kept = if (noteSent) text else feels.find(userId, activityId)?.note
        return feels.save(userId, activityId, feel, kept, clock.instant())
    }

    fun deleteFeel(userId: UserId, activityId: Long) {
        openWindow(userId, activityId)
        feels.delete(userId, activityId)
    }

    /** ADR 0025 A24.2: the check [saveFeel] makes first, for a FEEL card's tap that must fail on a closed window before it looks at the stored label. */
    fun requireOpenFeelWindow(userId: UserId, activityId: Long) = openWindow(userId, activityId)

    private fun openWindow(userId: UserId, activityId: Long) {
        val date = reads.activityDate(userId, activityId) ?: throw ActivityNotFoundException()
        val today = clock.instant().atZone(zone).toLocalDate()
        if (today.isAfter(date.plusDays(FEEL_DAYS))) throw FeelClosedException()
    }

    // -------------------------------------------------------------------------------------------------- snapshot

    private fun snapshot(
        userId: UserId,
        settings: NotificationSettings,
        today: LocalDate,
        firstSubscriptionAt: Instant,
        scope: NotificationScope,
        now: Instant,
        energyStored: StoredEnergySettings?,
    ): NotificationSnapshot {
        val types = settings.types
        val needsActivities = types.workout || types.week
        val from = minOf(
            LocalDate.of(today.minusDays(1).year, 1, 1),
            today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusDays(ACTIVITY_WEEKS_BACK),
        )
        val learned = if (settings.weighInOn) learning.learning(userId) else null
        return NotificationSnapshot(
            activities = if (needsActivities) reads.activitiesSince(userId, from) else emptyList(),
            lastWeighIn = if (settings.weighInOn) weight.latest(userId, today)?.date else null,
            followUps = if (types.bodyCheck) followUps(userId, today) else emptyList(),
            garmin = reads.garminHealth(userId),
            firstSubscriptionAt = firstSubscriptionAt,
            completeLogDays = learned?.completeDays ?: 0,
            weightGrip = learned?.weight?.grip,
            energy = if (scope.energy && types.energyLow) energyInput(userId, energyStored, today, now) else null,
        )
    }

    /** T6's input: the threshold and today's line (ADR 0034 section 3.6, the one `EnergyCurve` the day view uses), read only when T6 could go. */
    private fun energyInput(userId: UserId, stored: StoredEnergySettings?, today: LocalDate, now: Instant): EnergyLowInput? {
        stored ?: return null
        val queries = energyQueries ?: return null
        val start = today.atStartOfDay(zone).toInstant()
        val report = queries.reportPoints(userId, start, today.plusDays(1).atStartOfDay(zone).toInstant())
        val own = queries.ownSamples(userId, today, today)
        return EnergyLowInput(stored.threshold, EnergyCurve.build(report, own, now, zone).line)
    }

    private fun followUps(userId: UserId, today: LocalDate): List<BodyFollowUp> =
        body.all(userId).groupBy { it.part }.mapNotNull { (part, rows) ->
            val episodes = BodyEpisodes.of(rows, today)
            val open = episodes.openBeforeToday
            if (episodes.followUpDue && open != null) BodyFollowUp(part.id, open.since) else null
        }

    companion object {
        const val MAX_LABEL = 80
        const val MAX_NOTE = 200
        const val FEEL_DAYS = 7L
        private const val ACTIVITY_WEEKS_BACK = 14L
        /** A3.3: how long a device rests after a passing failure (429, 5xx, unreachable). */
        val RETRY_AFTER: Duration = Duration.ofMinutes(30)

        /** Section 2: the 5-minute tick (`garmincoach.sync.snapshot-check-interval`). */
        val DEFAULT_TICK: Duration = Duration.ofMinutes(5)
        private val log = LoggerFactory.getLogger(NotificationService::class.java)
    }
}
