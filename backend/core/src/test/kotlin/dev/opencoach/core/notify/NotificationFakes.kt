package dev.opencoach.core.notify

import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.profile.port.CoachProfileQueries
import java.time.ZoneOffset
import dev.opencoach.core.food.TargetLearning
import dev.opencoach.core.food.TargetLearningSource
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.port.ActivityFeelRepository
import dev.opencoach.core.notify.port.NotificationLedger
import dev.opencoach.core.notify.port.NotificationReads
import dev.opencoach.core.notify.port.NotificationSettingsRepository
import dev.opencoach.core.notify.port.PushDeviceRepository
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.core.notify.port.WeighInRefresher
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.sync.WeighInRefresh
import dev.opencoach.core.weight.WeightGrip
import dev.opencoach.core.weight.WeightSlope
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A clock the test moves. */
class TestClock(var now: Instant, private val zone: ZoneId = ZoneId.of("UTC")) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = TestClock(now, zone)
}

class FakeNotificationSettings : NotificationSettingsRepository {
    val rows = mutableMapOf<UserId, StoredNotificationSettings>()
    override fun find(userId: UserId) = rows[userId]
    /**
     * A4.3: never writes the pause. The rule of the one upsert: `energyLow` and `dayCheck` are what was SENT; absent (null) keeps the stored value, a
     * dayCheck true is true, a dayCheck false is false only when the stored value is not NULL.
     */
    override fun save(userId: UserId, settings: StoredNotificationSettings, now: Instant) {
        val before = rows[userId]
        val dayCheck = when {
            settings.dayCheck == null -> before?.dayCheck
            settings.dayCheck -> true
            else -> before?.dayCheck?.let { false }
        }
        rows[userId] = settings.copy(pausedUntil = before?.pausedUntil, energyLow = settings.energyLow ?: before?.energyLow, dayCheck = dayCheck)
    }
    override fun saveLanguage(userId: UserId, language: String, now: Instant) {
        rows[userId] = (rows[userId] ?: StoredNotificationSettings()).copy(language = language)
    }
    override fun saveDayCheck(userId: UserId, on: Boolean, now: Instant) {
        rows[userId] = (rows[userId] ?: StoredNotificationSettings()).copy(dayCheck = on)
    }
    override fun savePause(userId: UserId, pausedUntil: Instant?, now: Instant) {
        rows[userId] = (rows[userId] ?: StoredNotificationSettings()).copy(pausedUntil = pausedUntil)
    }
}

class FakePushDevices : PushDeviceRepository {
    val rows = mutableMapOf<Long, Pair<UserId, PushDevice>>()
    private var nextId = 1L

    override fun all(userId: UserId) = rows.values.filter { it.first == userId }.map { it.second }.sortedBy { it.id }
    override fun find(userId: UserId, id: Long) = rows[id]?.takeIf { it.first == userId }?.second
    /** The session each device (by id) was stored with (ADR 0050 P5). */
    val sessions = mutableMapOf<Long, Long?>()
    override fun upsert(userId: UserId, endpoint: String, p256dh: String, auth: String, label: String, origin: String?, sessionId: Long?, now: Instant): PushDevice {
        val existing = all(userId).firstOrNull { it.endpoint == endpoint }
        val device = existing?.copy(
            p256dh = p256dh, auth = auth, label = label, origin = origin, enabled = true,
            lastFailureAt = if (existing.enabled) existing.lastFailureAt else null,
        )
            ?: PushDevice(nextId++, endpoint, p256dh, auth, label, origin, true, now, null, null)
        rows[device.id] = userId to device
        sessions[device.id] = sessionId
        return device
    }
    override fun update(userId: UserId, id: Long, enabled: Boolean?, label: String?): PushDevice? {
        val device = find(userId, id) ?: return null
        val reenabled = enabled == true && !device.enabled
        val updated = device.copy(enabled = enabled ?: device.enabled, label = label ?: device.label, lastFailureAt = if (reenabled) null else device.lastFailureAt)
        rows[id] = userId to updated
        return updated
    }
    override fun disable(userId: UserId, id: Long, at: Instant) {
        find(userId, id)?.let { rows[id] = userId to it.copy(enabled = false, lastFailureAt = at) }
    }
    override fun delete(userId: UserId, id: Long) = find(userId, id) != null && rows.remove(id) != null
    /** Runs at the start of every [markSuccess]: what goes wrong while an accepted push is stored. */
    var whileMarkingSuccess: () -> Unit = {}
    override fun markSuccess(userId: UserId, id: Long, at: Instant) {
        whileMarkingSuccess()
        find(userId, id)?.let { rows[id] = userId to it.copy(lastSuccessAt = at) }
    }
    override fun markFailure(userId: UserId, id: Long, at: Instant) {
        find(userId, id)?.let { rows[id] = userId to it.copy(lastFailureAt = at) }
    }
}

class FakeLedger : NotificationLedger {
    val rows = mutableListOf<Pair<UserId, SentPush>>()
    val locks = mutableListOf<UserId>()
    override fun lock(userId: UserId) {
        locks += userId
    }
    override fun all(userId: UserId) = rows.filter { it.first == userId }.map { it.second }
    /** Runs at the end of every [record]: what happens right after a push was claimed. */
    var afterRecording: () -> Unit = {}
    override fun record(userId: UserId, rows: List<SentPush>) {
        for (row in rows) {
            if (all(userId).none { it.type == row.type && it.subject == row.subject }) this.rows += userId to row
        }
        afterRecording()
    }
    /** Runs at the start of every release: what goes wrong while a claim is given back. */
    var whileReleasing: () -> Unit = {}
    override fun release(userId: UserId, rows: List<SentPush>) {
        whileReleasing()
        this.rows.removeAll { (user, row) -> user == userId && rows.any { it.type == row.type && it.subject == row.subject } }
    }
}

/** Runs the block directly and knows whether a transaction is [open] (ADR 0031 A13: none while Garmin or a push service answers). */
class RecordingTransactions : TransactionRunner {
    var open = false
        private set
    override fun <T> run(block: () -> T): T {
        check(!open) { "a transaction inside a transaction" }
        open = true
        try {
            return block()
        } finally {
            open = false
        }
    }
}

class FakeFeels : ActivityFeelRepository {
    val rows = mutableMapOf<Pair<UserId, Long>, ActivityFeel>()
    override fun find(userId: UserId, activityId: Long) = rows[userId to activityId]
    override fun save(userId: UserId, activityId: Long, feel: Feel, note: String?, now: Instant) =
        ActivityFeel(feel, note, now).also { rows[userId to activityId] = it }
    override fun delete(userId: UserId, activityId: Long) = rows.remove(userId to activityId) != null
    override fun feels(userId: UserId, activityIds: Collection<Long>): Map<Long, Feel> =
        activityIds.mapNotNull { id -> rows[userId to id]?.let { id to it.feel } }.toMap()
}

class FakeNotificationReads : NotificationReads {
    val activities = mutableMapOf<UserId, MutableList<NotifyActivity>>()
    var health = GarminHealth(null, null, null)
    override fun activitiesSince(userId: UserId, from: LocalDate) =
        activities[userId].orEmpty().filter { !it.startDate.isBefore(from) }.sortedBy { it.startTime }
    override fun garminHealth(userId: UserId) = health
    override fun activityDate(userId: UserId, activityId: Long) = activities[userId].orEmpty().firstOrNull { it.id == activityId }?.startDate
}

class FakeWeighIns : WeightQueries {
    val dates = mutableMapOf<UserId, MutableList<LocalDate>>()
    override fun readings(userId: UserId, from: LocalDate, to: LocalDate) =
        dates[userId].orEmpty().filter { it in from..to }.sorted().map { WeightReading(it.atStartOfDay(ZoneId.of("UTC")).toInstant(), it, 80.0) }
    override fun latest(userId: UserId, upTo: LocalDate) =
        dates[userId].orEmpty().filter { !it.isAfter(upTo) }.maxOrNull()?.let { WeightReading(it.atStartOfDay(ZoneId.of("UTC")).toInstant(), it, 80.0) }
    override fun garminGoalGrams(userId: UserId): Double? = null
}

/** A5: the target's learning per user ([rows]; default: nothing logged, no weigh-ins) and the users it was asked for. */
class FakeTargetLearning : TargetLearningSource {
    val rows = mutableMapOf<UserId, TargetLearning>()
    val asked = mutableListOf<UserId>()
    override fun learning(userId: UserId): TargetLearning {
        asked += userId
        return rows[userId] ?: TargetLearning(0, WeightSlope(null, null, WeightGrip.SPARSE, 0))
    }
}

/**
 * ADR 0031 A6: the Garmin refresh of today's weigh-ins. [result] is what it answers; [arrives] are weigh-ins Garmin has but the last
 * sync did not see yet, stored into [weights] by a REFRESHED call (as the sync's replace of today would). [calls] counts the users.
 */
/** A notification service over empty fakes, for tests of a service that needs one and does not look at it. */
fun emptyNotificationService(profiles: CoachProfileQueries, clock: Clock): NotificationService {
    val weighIns = FakeWeighIns()
    return NotificationService(
        FakeNotificationSettings(), FakePushDevices(), FakeLedger(), FakeFeels(), FakeNotificationReads(), weighIns, profiles, FakeBodyLogRepository(),
        FakeTargetLearning(), FakePushSender(), FakeWeighInRefresher(weighIns), DirectTransactions, clock, ZoneOffset.UTC,
    )
}

class FakeWeighInRefresher(private val weights: FakeWeighIns) : WeighInRefresher {
    var result = WeighInRefresh.REFRESHED
    val arrives = mutableMapOf<UserId, LocalDate>()
    val calls = mutableListOf<UserId>()
    /** Runs at the start of every refresh: what is true, or what another evaluation does, while Garmin answers. */
    var whileAsking: () -> Unit = {}
    override fun refreshToday(userId: UserId): WeighInRefresh {
        whileAsking()
        calls += userId
        if (result == WeighInRefresh.REFRESHED) arrives.remove(userId)?.let { weights.dates.getOrPut(userId) { mutableListOf() } += it }
        return result
    }
}

/** A push service per device id: the result to give ([results], default 201), and every push it got. */
class FakePushSender : PushSender {
    val results = mutableMapOf<Long, PushResult>()
    val sent = mutableListOf<Pair<PushDevice, PushMessage>>()
    var acceptAll = true
    /** Runs at the start of every send: what is true, or what goes wrong, while the push service answers. */
    var whileSending: (PushDevice) -> Unit = {}
    override fun accepts(endpoint: String, p256dh: String, auth: String) = acceptAll && endpoint.startsWith("https://")
    /** ADR 0050 P4: an address under [RELAY] is the relay's. */
    override fun viaRelay(endpoint: String) = endpoint.startsWith(RELAY)
    companion object {
        const val RELAY = "https://relay.example/v1/push/"
    }
    override fun send(device: PushDevice, message: PushMessage): PushResult {
        whileSending(device)
        sent += device to message
        return results[device.id] ?: PushResult.Accepted(201)
    }
}
