package dev.opencoach.core.notify

import dev.opencoach.core.body.BodyEpisodes
import dev.opencoach.core.energy.ConsentState
import dev.opencoach.core.energy.EnergyCurve
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.food.TargetLearningSource
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsQueries
import dev.opencoach.core.notify.port.ActivityFeelRepository
import dev.opencoach.core.body.port.BodyLogQueries
import dev.opencoach.core.profile.port.CoachProfileQueries
import dev.opencoach.core.notify.port.NotificationLedger
import dev.opencoach.core.notify.port.NotificationReads
import dev.opencoach.core.notify.port.NotificationSettingsRepository
import dev.opencoach.core.notify.port.PushDeviceRepository
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.sync.WeighInRefresh
import dev.opencoach.core.notify.port.WeighInRefresher
import dev.opencoach.core.weight.port.WeightQueries
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** `POST /api/notifications/pause` (ADR 0031 section 6, section 10 ruling 4). */
enum class PauseUntil { MORNING, SEVEN_DAYS }

/** The login session of a request: its id (never from a body) and whether it is the iPhone app's (`APP`) rather than a browser's (ADR 0050 P5). */
data class CallerSession(val id: Long, val app: Boolean)

/**
 * A subscribe request (section 6). [origin] is the web origin it came from (the VAPID `sub` fallback, rulings L3). [session] is the
 * caller's login, null on a server without logins.
 */
data class Subscription(
    val endpoint: String,
    val p256dh: String,
    val auth: String,
    val label: String?,
    val language: String?,
    val origin: String?,
    val session: CallerSession? = null,
)

/** ADR 0050 P5: the session the device was to belong to ended during the call. Answered 401. Fixed text. */
class SessionEndedException : RuntimeException("The login of this request ended")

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
    private val profiles: CoachProfileQueries,
    private val body: BodyLogQueries,
    /** A5: the target's learning (complete log days, weight grip); read only while T2 is on. */
    private val learning: TargetLearningSource,
    private val sender: PushSender,
    /** ADR 0031 A6: today's Garmin weigh-ins, fetched again right before a planned T2 goes out. */
    private val refresher: WeighInRefresher,
    /** ADR 0031 A13: the short transaction that plans and claims a push; never open while something is sent. */
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
    /** The evaluation tick (section 2, 5 minutes): A8.3 needs to know when the last tick before a plan window's end has come. */
    private val tick: Duration = DEFAULT_TICK,
    /** ADR 0033 section 3.3: the functions and the Garmin mode that hold T2, T5, T1 and T4; null = nothing is held. */
    private val functions: ActiveFunctionsReader? = null,
    private val modes: GarminModes? = null,
    /** ADR 0034 section 7: the consent and the threshold of T6; null = Energie is not wired (T6 never goes). */
    private val energySettings: EnergySettingsQueries? = null,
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
     * One evaluation for [userId] (section 2, A13): plan at most one push and CLAIM it (write its ledger rows) in a short
     * transaction under the user's notification lock; after the commit send it to every enabled device that is not resting
     * after a failure. When no device accepted it the claim is given back, so a later evaluation retries (section 4). No
     * transaction is open while Garmin or a push service answers, so this must not be called inside one. A process that dies
     * between the claim and the sending loses that one push: never twice goes before never lost. Returns the push that was
     * accepted.
     */
    fun evaluate(userId: UserId): PlannedPush? {
        val now = clock.instant()
        val claimed = when (val first = transactions.run { claim(userId, now, refreshed = false) }) {
            Decision.NoPush -> return null
            is Decision.Claimed -> first
            is Decision.RefreshFirst -> {
                if (!refreshedOrDue(userId, first.settings, now)) return null
                transactions.run { claim(userId, now, refreshed = true) } as? Decision.Claimed ?: return null
            }
        }
        return send(userId, claimed, now)
    }

    /** What the transaction of one evaluation decided. */
    private sealed interface Decision {
        data object NoPush : Decision

        /** A planned T2 is due, but today's weigh-ins must be fetched from Garmin first (A6); nothing is claimed. */
        data class RefreshFirst(val settings: NotificationSettings) : Decision

        data class Claimed(val push: PlannedPush, val rows: List<SentPush>, val targets: List<PushDevice>) : Decision
    }

    /**
     * The part under the user's lock, in the caller's transaction: reads, plans and claims. [refreshed]: today's weigh-ins were
     * fetched already, so a planned T2 is claimed too (another push may be due instead by then, and goes without a second
     * refresh). A3.3: a device that failed for a passing reason (429, 5xx, unreachable) rests for 30 minutes after that failure; a
     * permanent failure has turned it off. The first subscription (T1's backfill guard) is the oldest ENABLED device (A3.8).
     */
    private fun claim(userId: UserId, now: Instant, refreshed: Boolean): Decision {
        ledger.lock(userId)
        val today = now.atZone(zone).toLocalDate()
        val enabled = devices.all(userId).filter { it.enabled }
        val ready = enabled.filter { !resting(it, now) }
        if (ready.isEmpty()) return Decision.NoPush
        val effective = effective(userId, today)
        if (!effective.enabled) return Decision.NoPush
        val firstSubscriptionAt = enabled.minOf { it.createdAt }
        val sent = ledger.all(userId)
        // The snapshot (the target's learning above all) is read only when a push could go out at all.
        if (!planner.gatesOpen(effective, sent, firstSubscriptionAt, now)) return Decision.NoPush
        val energyStored = energySettings?.find(userId)
        val scope = scope(userId, energyStored)
        val snapshot = snapshot(userId, effective, today, firstSubscriptionAt, scope, now, energyStored)
        val planned = planner.plan(effective, sent, snapshot, now, scope) ?: return Decision.NoPush
        if (planned.isPlannedWeighIn() && !refreshed) return Decision.RefreshFirst(effective)
        val rows = planned.subjects.map { SentPush(planned.type, it, now, today) }
        ledger.record(userId, rows)
        return Decision.Claimed(planned, rows, ready)
    }

    private fun send(userId: UserId, claimed: Decision.Claimed, now: Instant): PlannedPush? {
        val push = claimed.push
        val message = PushMessage(push.payload, PushType.TTL)
        var accepted = false
        try {
            for (chosen in claimed.targets) {
                // ADR 0050 P5: read again right before each send (a plain read, between two sends and in no transaction): a login that ended
                // after the choice was made, or a device that was deleted or turned off, gets nothing; what is sent is what was found now.
                val device = devices.find(userId, chosen.id)?.takeIf { it.enabled } ?: continue
                val result = sender.send(device, message)
                // Before the result is stored: a push that went out keeps its claim, also when storing the result fails.
                if (result is PushResult.Accepted) accepted = true
                store(userId, device, result, now)
            }
        } catch (e: RuntimeException) {
            if (!accepted) releaseAfter(e, userId, claimed)
            throw e
        }
        if (!accepted) {
            ledger.release(userId, claimed.rows)
            log.info("{} of user {} reached no device; a later evaluation retries", push.logName(), userId)
            return null
        }
        log.info("{} sent to user {}", push.logName(), userId)
        return push
    }

    /**
     * What a log line calls a push. T6 and T7 are named by no type: "below the threshold" and "said yes and filled in nothing" would be facts about a
     * person's day in a log (ADR 0035 section 4.3, ADR 0034 section 2.4). The other types keep theirs, which T1 and T4 are diagnosed with.
     */
    private fun PlannedPush.logName(): String = logName(type)

    private fun logName(type: PushType): String =
        if (type == PushType.ENERGY_LOW || type == PushType.DAY_CHECK) "A push" else "Push ${type.wire}"

    /** Gives the claim back after [failure]; when that fails too the push is lost, and [failure] stays the one that is reported. */
    private fun releaseAfter(failure: RuntimeException, userId: UserId, claimed: Decision.Claimed) {
        try {
            ledger.release(userId, claimed.rows)
        } catch (e: RuntimeException) {
            log.warn("The claim of {} of user {} could not be given back: {}", claimed.push.logName().replaceFirstChar { it.lowercase() }, userId, e.javaClass.simpleName)
            failure.addSuppressed(e)
        }
    }

    private fun PlannedPush.isPlannedWeighIn() =
        type == PushType.WEIGH_IN && subjects.any { it.startsWith(PushCandidates.PLAN_SUBJECT_PREFIX) }

    /**
     * ADR 0031 A6: a planned T2 is about to go out. Today's weigh-ins are fetched again from Garmin first; then [claim] decides
     * once more with what is stored now (a weigh-in of this morning suppresses the push). False = wait: HELD waits for a later
     * evaluation (the window is hours long), except in the last tick before the window ends (A8.3: HELD cannot lose the day),
     * where it counts as FAILED; FAILED leaves the stored weigh-ins to decide, so a Garmin outage neither silences the plan nor
     * makes every 5-minute tick call Garmin again. Why a refresh failed (no key, a rate limit, Garmin's answer) is logged by
     * the refresher.
     */
    private fun refreshedOrDue(userId: UserId, effective: NotificationSettings, now: Instant): Boolean {
        when (refresher.refreshToday(userId)) {
            WeighInRefresh.HELD -> {
                val windowEnd = PushCandidates.planWindow(now.atZone(zone).toLocalDate(), zone, effective.quietFrom, effective.quietTo).second
                if (now.plus(tick).isBefore(windowEnd)) {
                    log.info("Planned weigh-in push of user {} waits: today's weigh-ins could not be refreshed now", userId)
                    return false
                }
                log.info("Planned weigh-in push of user {}: no refresh in the last tick of the window; the stored weigh-ins decide", userId)
            }
            WeighInRefresh.FAILED -> log.info("Planned weigh-in push of user {}: today's weigh-ins were not refreshed; the stored ones decide", userId)
            WeighInRefresh.REFRESHED -> Unit
        }
        return true
    }

    // -------------------------------------------------------------------------------------------------- settings

    /** The effective settings (defaults filled in), as `GET /api/notifications/settings` returns them. */
    fun settings(userId: UserId): NotificationSettings = effective(userId, clock.instant().atZone(zone).toLocalDate())

    /**
     * A client's save: every value is stored (the computed T2 default becomes the user's choice), except the pause: A3.5, a
     * pause changes only through [pause], so a stale screen cannot lift one. [values]' `pausedUntil` is ignored: the
     * repository's save never writes it (A4.3, atomic with a concurrent pause).
     */
    fun saveSettings(
        userId: UserId,
        values: NotificationSettings,
        energyLow: Boolean? = values.types.energyLow,
        dayCheck: Boolean? = values.types.dayCheck,
    ): NotificationSettings {
        // What was SENT goes to the upsert, which decides in one statement (no read of the stored row here, so a yes given in between cannot be
        // written over): null = absent = keep the stored value; a dayCheck false never turns NULL (not asked) into an answer (ADR 0035 section 11.7).
        val stored = StoredNotificationSettings.of(values.validated()).copy(energyLow = energyLow, dayCheck = dayCheck)
        settings.save(userId, stored, clock.instant())
        return settings(userId)
    }

    /**
     * `PUT /api/notifications/day-check` (ADR 0035 section 11.7): the answer to "an evening reminder?". Writes that one column, also without a settings
     * row (every other value stays its default). A preference, not a health answer: no consent check.
     */
    fun saveDayCheck(userId: UserId, on: Boolean): NotificationSettings {
        settings.saveDayCheck(userId, on, clock.instant())
        return settings(userId)
    }

    /**
     * ADR 0035 section 11.5: [DayCheckTime.remindAt] of the person's quiet hours, while the question is open (the answer is NULL = not asked); null
     * when it was answered, either way. The day response's `askReminderAt` (the adapter adds it) and nothing else of the answer.
     */
    fun askDayCheckAt(userId: UserId): LocalTime? {
        // One read, the stored row only: the day response reads this on every call, and the weigh plan and the profile are not needed for it.
        val stored = settings.find(userId)
        if (stored?.dayCheck != null) return null
        return DayCheckTime.remindAt(stored?.quietFrom ?: NotificationDefaults.QUIET_FROM, stored?.quietTo ?: NotificationDefaults.QUIET_TO)
    }

    /**
     * ADR 0035 section 11.7 `reachesDevice`: notifications are on and at least one device is enabled; a pause does not count. [current] is the
     * settings the caller has just read (one read less on the settings route).
     */
    fun reachesDevice(userId: UserId, current: NotificationSettings): Boolean = current.enabled && devices.all(userId).any { it.enabled }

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
        val sessionId = sessionOf(endpoint, subscription.session)
        val now = clock.instant()
        val device = devices.upsert(userId, endpoint, p256dh, auth, label, subscription.origin, sessionId, now)
        if (language != null) settings.saveLanguage(userId, language, now)
        return device
    }

    /**
     * ADR 0050 P5: a device of the project's relay is the iPhone app's and ends with its login, so it is stored with the caller's session; a
     * browser's session may not make one (400). A browser's own subscription never has a session. A server without logins has no session: null.
     */
    private fun sessionOf(endpoint: String, session: CallerSession?): Long? {
        if (!sender.viaRelay(endpoint) || session == null) return null
        if (!session.app) throw InvalidSubscriptionException("session")
        return session.id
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
        val now = clock.instant()
        val result = sender.send(device, PushMessage(payload, PushType.TTL))
        store(userId, device, result, now)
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

    /** Stores what the push service answered for [device] (section 4, A3.3). */
    private fun store(userId: UserId, device: PushDevice, result: PushResult, now: Instant) {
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
            dayCheck = if (scope.energy && types.dayCheck == true) dayCheckInput(userId, settings, today, now) else null,
        )
    }

    /**
     * T7's input (ADR 0035 section 11.5): whether today has a day row. Read only inside the window (`DayCheckTime.inWindow` first), so outside the
     * two hours no tick reads it. Nothing of it is logged.
     */
    private fun dayCheckInput(userId: UserId, settings: NotificationSettings, today: LocalDate, now: Instant): DayCheckInput? {
        if (!DayCheckTime.inWindow(now.atZone(zone).toLocalTime(), DayCheckTime.remindAt(settings.quietFrom, settings.quietTo))) return null
        return energyQueries?.let { DayCheckInput(filledToday = it.batteryDay(userId, today) != null) }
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
