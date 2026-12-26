package dev.opencoach.core.notify

import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.BodySource
import dev.opencoach.core.food.TargetLearning
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.notify.port.PushFailure
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.sync.WeighInRefresh
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.core.weight.WeightGrip
import dev.opencoach.core.weight.WeightSlope
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The evaluation around the planner (ADR 0031 sections 2-4), devices, settings, pause and the feel, with in-memory fakes. */
class NotificationServiceTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val a = UserId(1)
    private val b = UserId(2)
    private val clock = TestClock(at("2026-12-02T10:30"))
    private val settings = FakeNotificationSettings()
    private val devices = FakePushDevices()
    private val ledger = FakeLedger()
    private val feels = FakeFeels()
    private val reads = FakeNotificationReads()
    private val weights = FakeWeighIns()
    private val profiles = FakeProfiles()
    private val body = FakeBodyLogRepository()
    private val sender = FakePushSender()
    private val learning = FakeTargetLearning()
    private val refresher = FakeWeighInRefresher(weights)
    private val transactions = RecordingTransactions()
    private val service = NotificationService(settings, devices, ledger, feels, reads, weights, profiles, body, learning, sender, refresher, transactions, clock, zone)

    private fun subscribe(user: UserId = a, endpoint: String = "https://push.example/a1", at: Instant = at("2026-11-01T12:00")): PushDevice {
        val before = clock.now
        clock.now = at
        try {
            return service.subscribe(user, Subscription(endpoint, "p256dh", "auth", "iPhone · beginscherm", null, "https://coach.example"))
        } finally {
            clock.now = before
        }
    }

    private fun run(id: Long, endLocal: String, user: UserId = a) {
        val end = at(endLocal)
        val start = end.minus(Duration.ofMinutes(40))
        reads.activities.getOrPut(user) { mutableListOf() } += NotifyActivity(id, "running", start, start.atZone(zone).toLocalDate(), 2400.0, 6000.0)
    }

    @Test
    fun `an evaluation takes the user's lock, sends to every enabled device and writes one ledger row per subject`() {
        val one = subscribe(endpoint = "https://push.example/1")
        val two = subscribe(endpoint = "https://push.example/2")
        val off = subscribe(endpoint = "https://push.example/3")
        service.updateDevice(a, off.id, enabled = false, label = null)
        run(11, "2026-12-02T09:00")
        run(12, "2026-12-02T10:00")

        val push = service.evaluate(a)

        assertThat(ledger.locks).containsExactly(a)
        assertThat(push?.subjects).containsExactly("11", "12")
        assertThat(sender.sent.map { it.first.id }).containsExactly(one.id, two.id)
        assertThat(sender.sent.map { it.second.ttl }.distinct()).describedAs("A3.1: one TTL").containsExactly(Duration.ofHours(12))
        assertThat(ledger.all(a).map { it.subject }).containsExactly("11", "12")
        assertThat(ledger.all(a).map { it.sentAt }.distinct()).containsExactly(clock.now)
        assertThat(devices.find(a, one.id)?.lastSuccessAt).isEqualTo(clock.now)
        assertThat(service.evaluate(a)).describedAs("the gap and the ledger").isNull()
    }

    @Test
    fun `A13 the push is claimed before it is sent, no transaction is open while it is, and a second evaluation sends nothing`() {
        subscribe()
        run(11, "2026-12-02T10:00")
        val seen = mutableListOf<String>()
        sender.whileSending = {
            assertThat(transactions.open).describedAs("a transaction while the push service answers").isFalse()
            seen += ledger.all(a).map { it.subject }
            assertThat(service.evaluate(a)).describedAs("another evaluation meanwhile").isNull()
        }

        assertThat(service.evaluate(a)?.subjects).containsExactly("11")

        assertThat(seen).containsExactly("11")
        assertThat(sender.sent).hasSize(1)
        assertThat(ledger.all(a)).hasSize(1)
    }

    @Test
    fun `P5 a device whose login ends while the first one is being sent gets nothing, and the push keeps its claim`() {
        val first = subscribe(endpoint = "https://push.example/first")
        val second = subscribe(endpoint = "https://push.example/second")
        run(11, "2026-12-02T10:00")
        // The second device's session ends (its row goes: the repository reads it as not found) while the first one is being sent.
        sender.whileSending = { if (it.id == first.id) devices.delete(a, second.id) }

        assertThat(service.evaluate(a)?.subjects).containsExactly("11")

        assertThat(sender.sent.map { it.first.id }).containsExactly(first.id)
        assertThat(ledger.all(a).map { it.subject }).containsExactly("11")
    }

    @Test
    fun `P5 when the only device's login ended after the choice and nobody accepted, the claim is given back`() {
        val only = subscribe()
        run(11, "2026-12-02T10:00")
        var chosen = false
        sender.whileSending = { chosen = true }
        // The claim is taken in the transaction; the login ends right after it (the ledger already holds the row at that moment).
        ledger.afterRecording = { devices.delete(a, only.id) }

        assertThat(service.evaluate(a)).isNull()

        assertThat(chosen).describedAs("nothing was sent").isFalse()
        assertThat(sender.sent).isEmpty()
        assertThat(ledger.all(a)).describedAs("nobody accepted: due again").isEmpty()
    }

    @Test
    fun `P5 what is sent is the device as it is read right before the send`() {
        val first = subscribe(endpoint = "https://push.example/first")
        val second = subscribe(endpoint = "https://push.example/second")
        run(11, "2026-12-02T10:00")
        sender.whileSending = { if (it.id == first.id) service.updateDevice(a, second.id, enabled = null, label = "Nieuw label") }

        service.evaluate(a)

        assertThat(sender.sent.first { it.first.id == second.id }.first.label).isEqualTo("Nieuw label")
    }

    @Test
    fun `P5 a device that is turned off while the first one is being sent gets nothing`() {
        val first = subscribe(endpoint = "https://push.example/first")
        val second = subscribe(endpoint = "https://push.example/second")
        run(11, "2026-12-02T10:00")
        sender.whileSending = { if (it.id == first.id) service.updateDevice(a, second.id, enabled = false, label = null) }

        service.evaluate(a)

        assertThat(sender.sent.map { it.first.id }).containsExactly(first.id)
    }

    @Test
    fun `A13 an unexpected failure gives the claim back, unless a device had accepted the push`() {
        val first = subscribe(endpoint = "https://push.example/first")
        val second = subscribe(endpoint = "https://push.example/second")
        run(11, "2026-12-02T10:00")
        sender.whileSending = { if (it.id == first.id) error("broken") }
        assertThatThrownBy { service.evaluate(a) }.hasMessage("broken")
        assertThat(ledger.all(a)).describedAs("nobody got it: it is due again").isEmpty()

        sender.whileSending = { if (it.id == second.id) error("broken") }
        assertThatThrownBy { service.evaluate(a) }.hasMessage("broken")
        assertThat(ledger.all(a).map { it.subject }).describedAs("the first device got it: never twice").containsExactly("11")
    }

    @Test
    fun `A13 a push that was accepted keeps its claim when storing that result fails`() {
        subscribe()
        run(11, "2026-12-02T10:00")
        devices.whileMarkingSuccess = { error("no database") }

        assertThatThrownBy { service.evaluate(a) }.hasMessage("no database")

        assertThat(ledger.all(a).map { it.subject }).containsExactly("11")
    }

    @Test
    fun `A13 when the claim cannot be given back either, the first failure is the one reported`() {
        subscribe()
        run(11, "2026-12-02T10:00")
        sender.whileSending = { error("broken") }
        ledger.whileReleasing = { error("no database") }

        assertThatThrownBy { service.evaluate(a) }.hasMessage("broken").hasSuppressedException(IllegalStateException("no database"))
    }

    @Test
    fun `A13 a claim that is given back leaves the other ledger rows alone`() {
        val device = subscribe()
        val old = SentPush(PushType.WORKOUT, "10", at("2026-12-01T10:00"), LocalDate.parse("2026-12-01"))
        ledger.record(a, listOf(old))
        ledger.record(b, listOf(old.copy(subject = "11")))
        run(11, "2026-12-02T10:00")
        sender.results[device.id] = PushResult.Failed(503, PushFailure.SERVICE_ERROR)

        assertThat(service.evaluate(a)).isNull()

        assertThat(ledger.rows).containsExactly(a to old, b to old.copy(subject = "11"))
    }

    @Test
    fun `a 404 or 410 deletes that subscription, a 429 or 5xx keeps it, and no ledger row stays until one device accepted`() {
        val gone = subscribe(endpoint = "https://push.example/gone")
        val busy = subscribe(endpoint = "https://push.example/busy")
        val old = subscribe(endpoint = "https://push.example/old")
        sender.results[gone.id] = PushResult.Gone(410)
        sender.results[old.id] = PushResult.Gone(404)
        sender.results[busy.id] = PushResult.Failed(429, PushFailure.RATE_LIMITED)
        run(11, "2026-12-02T10:00")

        assertThat(service.evaluate(a)).isNull()
        assertThat(devices.all(a).map { it.id }).containsExactly(busy.id)
        assertThat(devices.find(a, busy.id)?.lastFailureAt).isEqualTo(clock.now)
        assertThat(ledger.all(a)).isEmpty()

        sender.results.remove(busy.id)
        val sentSoFar = sender.sent.size
        clock.now = clock.now.plusSeconds(300)
        assertThat(service.evaluate(a)).describedAs("A3.3: the next tick does not resend to a resting device").isNull()
        assertThat(sender.sent).hasSize(sentSoFar)
        assertThat(devices.find(a, busy.id)?.enabled).isTrue()

        clock.now = checkNotNull(devices.find(a, busy.id)?.lastFailureAt).plus(NotificationService.RETRY_AFTER)
        assertThat(service.evaluate(a)?.subjects).describedAs("30 minutes after the failure it is tried again").containsExactly("11")
        assertThat(ledger.all(a)).hasSize(1)
    }

    @Test
    fun `A3_3 a 5xx or an unreachable service rests the device for 30 minutes, then it is retried`() {
        val device = subscribe()
        run(11, "2026-12-02T10:00")
        for (failure in listOf(PushResult.Failed(503, PushFailure.SERVICE_ERROR), PushResult.Failed(null, PushFailure.UNREACHABLE))) {
            sender.results[device.id] = failure
            assertThat(service.evaluate(a)).isNull()
            val failedAt = clock.now
            sender.results.remove(device.id)
            val before = sender.sent.size
            for (minutes in listOf(5L, 10L, 29L)) {
                clock.now = failedAt.plusSeconds(minutes * 60)
                assertThat(service.evaluate(a)).describedAs("$failure after $minutes min").isNull()
            }
            assertThat(sender.sent).describedAs("no resend while resting").hasSize(before)
            sender.results[device.id] = failure
            clock.now = failedAt.plusSeconds(30 * 60)
        }
        sender.results.remove(device.id)
        assertThat(service.evaluate(a)?.subjects).containsExactly("11")
    }

    @Test
    fun `A3_3 a 400, 401, 403 or 413 turns the device off with its failure time, and it gets nothing until it is turned on again`() {
        run(11, "2026-12-02T10:00")
        for ((status, reason) in listOf(400 to PushFailure.REJECTED, 401 to PushFailure.BAD_AUTH, 403 to PushFailure.BAD_AUTH, 413 to PushFailure.TOO_LARGE)) {
            val device = subscribe(endpoint = "https://push.example/$status")
            sender.results[device.id] = PushResult.Failed(status, reason)
            assertThat(service.evaluate(a)).isNull()
            assertThat(devices.find(a, device.id)).describedAs("$status").matches { it?.enabled == false && it.lastFailureAt == clock.now }
            service.deleteDevice(a, device.id)
        }
        val device = subscribe(endpoint = "https://push.example/off")
        sender.results[device.id] = PushResult.Failed(403, PushFailure.BAD_AUTH)
        service.evaluate(a)
        sender.results.remove(device.id)
        val before = sender.sent.size
        clock.now = clock.now.plusSeconds(3 * 3600)
        assertThat(service.evaluate(a)).describedAs("the next ticks send nothing to a device that is off").isNull()
        assertThat(sender.sent).hasSize(before)

        val on = service.updateDevice(a, device.id, enabled = true, label = null)
        assertThat(on.lastFailureAt).describedAs("turning it on clears the failure").isNull()
        assertThat(service.evaluate(a)?.subjects).containsExactly("11")
    }

    @Test
    fun `A3_3 a test push is the retry of a device that is off, and an accepted test turns it on again`() {
        val device = subscribe()
        service.updateDevice(a, device.id, enabled = false, label = null)
        assertThat(service.testDevice(a, device.id).ok).isTrue()
        assertThat(devices.find(a, device.id)?.enabled).isTrue()

        sender.results[device.id] = PushResult.Failed(413, PushFailure.TOO_LARGE)
        assertThat(service.testDevice(a, device.id)).isEqualTo(TestResult(false, 413, "TOO_LARGE"))
        assertThat(devices.find(a, device.id)?.enabled).isFalse()
        sender.results[device.id] = PushResult.Failed(null, PushFailure.NO_VAPID_KEY)
        service.updateDevice(a, device.id, enabled = true, label = null)
        assertThat(service.testDevice(a, device.id).reason).isEqualTo("NO_VAPID_KEY")
        assertThat(devices.find(a, device.id)).describedAs("a server-side problem is not the device's").matches { it?.enabled == true && it.lastFailureAt == null }
    }

    @Test
    fun `A3_8 only enabled devices count as the first subscription, and the keys are stored trimmed`() {
        val old = subscribe(endpoint = "https://push.example/old", at = at("2026-11-01T12:00"))
        service.updateDevice(a, old.id, enabled = false, label = null)
        subscribe(endpoint = "https://push.example/new", at = at("2026-12-02T09:55"))
        run(11, "2026-12-02T09:50")
        assertThat(service.evaluate(a)).describedAs("ended before the oldest ENABLED device").isNull()

        val trimmed = service.subscribe(a, Subscription("  https://push.example/t \n", " key ", "\tsecret ", "Mac", null, null))
        assertThat(trimmed).matches { it.endpoint == "https://push.example/t" && it.p256dh == "key" && it.auth == "secret" }
    }

    @Test
    fun `P5 a relay address from an app session is stored with that session, a browser session is refused, no login means no session`() {
        val relayAddress = FakePushSender.RELAY + "a".repeat(64)
        val app = service.subscribe(a, Subscription(relayAddress, "key", "secret", "iPhone", null, null, CallerSession(41, app = true)))
        assertThat(devices.sessions[app.id]).describedAs("the session of the app's request").isEqualTo(41L)

        assertThatThrownBy { service.subscribe(a, Subscription(FakePushSender.RELAY + "b".repeat(64), "key", "secret", "iPhone", null, null, CallerSession(42, app = false))) }
            .describedAs("a web session may not register a relay address").isInstanceOf(InvalidSubscriptionException::class.java)
        assertThat(devices.all(a)).describedAs("nothing was stored for it").hasSize(1)

        val noLogins = service.subscribe(a, Subscription(FakePushSender.RELAY + "c".repeat(64), "key", "secret", "iPhone", null, null, session = null))
        assertThat(devices.sessions[noLogins.id]).describedAs("a server without logins").isNull()

        val browser = service.subscribe(a, Subscription("https://push.example/browser", "key", "secret", "Mac", null, null, CallerSession(43, app = false)))
        assertThat(devices.sessions[browser.id]).describedAs("a browser's device never has a session").isNull()
    }

    @Test
    fun `P5 the same relay address from a second session moves the device to that session`() {
        val relayAddress = FakePushSender.RELAY + "d".repeat(64)
        val first = service.subscribe(a, Subscription(relayAddress, "key", "secret", "iPhone", null, null, CallerSession(1, app = true)))
        val again = service.subscribe(a, Subscription(relayAddress, "key", "secret", "iPhone", null, null, CallerSession(2, app = true)))
        assertThat(again.id).isEqualTo(first.id)
        assertThat(devices.sessions[first.id]).isEqualTo(2L)
    }

    @Test
    fun `A3_5 a settings save never changes the pause, only POST pause does`() {
        val paused = service.pause(a, PauseUntil.SEVEN_DAYS)
        val stale = paused.copy(pausedUntil = null, dailyCap = 3)
        assertThat(service.saveSettings(a, stale)).matches { it.pausedUntil == paused.pausedUntil && it.dailyCap == 3 }
        assertThat(service.saveSettings(b, service.settings(b).copy(pausedUntil = clock.now.plusSeconds(3600))).pausedUntil)
            .describedAs("nor sets one").isNull()
    }

    @Test
    fun `A3_4 a feel without a note key keeps the stored note, a null or blank note clears it`() {
        run(5, "2026-12-02T09:00")
        service.saveFeel(a, 5, Feel.HARD, "Zware benen")
        assertThat(service.saveFeel(a, 5, Feel.GOOD, null, noteSent = false).note).isEqualTo("Zware benen")
        assertThat(service.saveFeel(a, 5, Feel.HARD, null, noteSent = true).note).isNull()
        service.saveFeel(a, 5, Feel.HARD, "weer")
        assertThat(service.saveFeel(a, 5, Feel.HARD, "  ", noteSent = true).note).isNull()
        assertThat(service.saveFeel(a, 6.let { run(6, "2026-12-02T09:00"); 6L }, Feel.GOOD, null, noteSent = false).note).describedAs("nothing stored yet").isNull()
    }

    @Test
    fun `one accepted device is enough for the ledger row`() {
        val ok = subscribe(endpoint = "https://push.example/ok")
        val failing = subscribe(endpoint = "https://push.example/failing")
        sender.results[failing.id] = PushResult.Failed(500, PushFailure.SERVICE_ERROR)
        run(11, "2026-12-02T10:00")

        assertThat(service.evaluate(a)).isNotNull()
        assertThat(ledger.all(a)).hasSize(1)
        assertThat(devices.find(a, ok.id)?.lastSuccessAt).isNotNull()
    }

    @Test
    fun `no device or the master switch off, nothing is read and nothing is sent`() {
        run(11, "2026-12-02T10:00")
        assertThat(service.evaluate(a)).isNull()
        subscribe()
        service.saveSettings(a, service.settings(a).copy(enabled = false))
        assertThat(service.evaluate(a)).isNull()
        assertThat(sender.sent).isEmpty()
    }

    @Test
    fun `a backfill never notifies, activities that ended before the oldest subscription`() {
        run(1, "2026-10-30T10:00")
        subscribe(at = at("2026-12-02T10:00"))
        run(2, "2026-12-02T09:55")
        clock.now = at("2026-12-02T10:30")
        assertThat(service.evaluate(a)).isNull()
        run(3, "2026-12-02T10:05")
        assertThat(service.evaluate(a)?.subjects).containsExactly("3")
    }

    @Test
    fun `T3 comes from the body log follow-ups, T2 from the latest weigh-in and the profile's direction`() {
        subscribe()
        val since = LocalDate.parse("2026-11-28")
        body.upsert(a, BodyLogRow(since, BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD, null, null, null, BodySource.USER, Instant.EPOCH, Instant.EPOCH))
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-11-26"))

        clock.now = at("2026-12-06T09:00")
        assertThat(service.evaluate(a)?.subjects).containsExactly("knee-left:2026-11-28")
        clock.now = at("2026-12-07T08:00")
        assertThat(service.evaluate(a)?.subjects).describedAs("T2 waits a day").containsExactly("2026-11-26")
        assertThat(service.settings(a).types.weighIn).isTrue()
    }

    @Test
    fun `A5 the target's learning feeds T2's extra mode, a NOISY grip with 7 complete days asks on a Wednesday 2 days after the last weigh-in`() {
        subscribe()
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-11-30"))
        val noisy = WeightSlope(-0.05, 0.06, WeightGrip.NOISY, 3)
        learning.rows[a] = TargetLearning(6, noisy)

        assertThat(service.evaluate(a)).describedAs("6 complete days: not learning yet, and 2 days is no 7-day gap").isNull()
        learning.rows[a] = TargetLearning(7, noisy)
        val push = service.evaluate(a)

        assertThat(push?.type).isEqualTo(PushType.WEIGH_IN)
        assertThat(push?.subjects).containsExactly("extra:2026-11-30")
        assertThat(push?.payload?.body).isEqualTo("Een extra keer wegen helpt deze week.")
    }

    // -------------------------------------------------------------------------------------------- A6 plan mode

    /** A LOSE user (T2 on by default) who weighs on Wednesdays, last weighed 25 November; the clock is Wednesday 2 December 10:30. */
    private fun weighsOnWednesday() {
        subscribe()
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5, weighDays = setOf(DayOfWeek.WEDNESDAY))
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-11-25"))
    }

    @Test
    fun `A6 a weigh-in that arrives in the refresh right before sending suppresses the planned push`() {
        weighsOnWednesday()
        refresher.arrives[a] = LocalDate.parse("2026-12-02")

        assertThat(service.evaluate(a)).isNull()

        assertThat(refresher.calls).describedAs("one refresh, of this user").containsExactly(a)
        assertThat(sender.sent).isEmpty()
        assertThat(ledger.all(a)).describedAs("no ledger row: nothing was sent").isEmpty()
        clock.now = at("2026-12-02T11:30")
        assertThat(service.evaluate(a)).isNull()
        assertThat(refresher.calls).describedAs("weighed today: the push is not due, Garmin is not asked again").hasSize(1)
    }

    @Test
    fun `A6 without a new weigh-in the refreshed check lets the planned push go`() {
        weighsOnWednesday()

        val push = service.evaluate(a)

        assertThat(push?.subjects).containsExactly("plan:2026-12-02")
        assertThat(refresher.calls).containsExactly(a)
        assertThat(ledger.all(a).map { it.subject }).containsExactly("plan:2026-12-02")
        assertThat(sender.sent).hasSize(1)
    }

    @Test
    fun `A13 Garmin is asked outside a transaction, and what changed meanwhile counts`() {
        weighsOnWednesday()
        refresher.whileAsking = {
            assertThat(transactions.open).describedAs("a transaction while Garmin answers").isFalse()
            // Another evaluation sends a workout push while Garmin answers: the 60-minute gap holds the weigh-in now.
            ledger.record(a, listOf(SentPush(PushType.WORKOUT, "11", clock.now, LocalDate.parse("2026-12-02"))))
        }

        assertThat(service.evaluate(a)).isNull()

        assertThat(ledger.locks).describedAs("the lock is taken again after the refresh").containsExactly(a, a)
        assertThat(sender.sent).isEmpty()
        assertThat(ledger.all(a).map { it.subject }).containsExactly("11")
    }

    @Test
    fun `A6 a refresh that cannot run now holds the push, a failed one leaves the stored weigh-ins to decide`() {
        weighsOnWednesday()
        refresher.result = WeighInRefresh.HELD
        assertThat(service.evaluate(a)).describedAs("another sync holds the Garmin lock").isNull()
        assertThat(sender.sent).isEmpty()

        refresher.result = WeighInRefresh.FAILED
        refresher.arrives[a] = LocalDate.parse("2026-12-02") // Garmin has it, but did not answer
        clock.now = at("2026-12-02T10:35")
        assertThat(service.evaluate(a)?.subjects).describedAs("Garmin down: the plan still reminds").containsExactly("plan:2026-12-02")
        assertThat(refresher.calls).hasSize(2)
    }

    @Test
    fun `A8 3 a refresh that cannot run in the last tick before the window ends counts as failed, so the day is not lost`() {
        weighsOnWednesday()
        refresher.result = WeighInRefresh.HELD
        clock.now = at("2026-12-02T11:50")
        assertThat(service.evaluate(a)).describedAs("11:50: a later tick (11:55) is still inside the window").isNull()

        clock.now = at("2026-12-02T11:55")
        assertThat(service.evaluate(a)?.subjects).describedAs("11:55: the last tick before 12:00").containsExactly("plan:2026-12-02")
        assertThat(refresher.calls).hasSize(2)
    }

    @Test
    fun `A6 only a planned push refreshes, never a workout push or an unplanned day`() {
        weighsOnWednesday()
        run(11, "2026-12-02T10:00")
        assertThat(service.evaluate(a)?.type).isEqualTo(PushType.WORKOUT)
        clock.now = at("2026-12-03T09:00") // Thursday, unplanned
        assertThat(service.evaluate(a)).isNull()
        assertThat(refresher.calls).isEmpty()
    }

    @Test
    fun `A6 the settings echo the profile's weigh days, read-only`() {
        profiles.rows[a] = CoachProfile(weighDays = setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))
        val shown = service.settings(a)
        assertThat(shown.weighDays).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        assertThat(service.saveSettings(a, shown.copy(weighDays = emptySet())).weighDays).describedAs("a save never writes them").hasSize(2)
        assertThat(profiles.rows[a]?.weighDays).hasSize(2)
    }

    @Test
    fun `the learning is read only when the global rules let a push out, not in quiet hours`() {
        subscribe()
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-11-30"))
        clock.now = at("2026-12-02T23:00")

        assertThat(service.evaluate(a)).isNull()
        assertThat(learning.asked).isEmpty()
        clock.now = at("2026-12-03T09:00")
        service.evaluate(a)
        assertThat(learning.asked).containsExactly(a)
    }

    @Test
    fun `A5 the learning is not read while T2 is off`() {
        subscribe()
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.HOLD)
        learning.rows[a] = TargetLearning(20, WeightSlope(-0.05, 0.06, WeightGrip.NOISY, 3))
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-11-20"))

        assertThat(service.evaluate(a)).isNull()
        assertThat(learning.asked).isEmpty()
    }

    @Test
    fun `settings round trip, the computed T2 default becomes stored on a save, and the language of a subscribe is kept`() {
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.HOLD)
        val defaults = service.settings(a)
        assertThat(defaults.types.weighIn).isFalse()

        val saved = service.saveSettings(a, defaults.copy(dailyCap = 3, language = "en"))
        profiles.rows[a] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)
        weights.dates[a] = mutableListOf(LocalDate.parse("2026-12-01"))
        assertThat(service.settings(a)).isEqualTo(saved.copy(suggestedWeighCadence = WeighCadence.WEEKLY))
        assertThat(saved.weighCadence).describedAs("the HOLD default, stored by the save").isEqualTo(WeighCadence.OFF)
        assertThat(saved.dailyCap).isEqualTo(3)

        service.subscribe(a, Subscription("https://push.example/x", "k", "s", "Mac", "nl", null))
        assertThat(service.settings(a).language).isEqualTo("nl")
        assertThat(service.settings(b)).describedAs("B has the defaults").isEqualTo(NotificationDefaults.effective(null, null, null, LocalDate.parse("2026-12-02"), null))
        assertThatThrownBy { service.saveSettings(a, saved.copy(dailyCap = 4)) }.isInstanceOfSatisfying(InvalidNotificationSettingsException::class.java) {
            assertThat(it.field).isEqualTo("dailyCap")
        }
        assertThatThrownBy { service.saveSettings(a, saved.copy(language = "de")) }.isInstanceOf(InvalidNotificationSettingsException::class.java)
    }

    @Test
    fun `pause morning ends at the next end of quiet hours, 7d after a week, null ends it`() {
        clock.now = at("2026-12-02T23:00")
        assertThat(service.pause(a, PauseUntil.MORNING).pausedUntil).isEqualTo(at("2026-12-03T07:00"))
        clock.now = at("2026-12-03T03:00")
        assertThat(service.pause(a, PauseUntil.MORNING).pausedUntil).isEqualTo(at("2026-12-03T07:00"))
        clock.now = at("2026-12-03T07:00")
        assertThat(service.pause(a, PauseUntil.MORNING).pausedUntil).isEqualTo(at("2026-12-04T07:00"))
        assertThat(service.pause(a, PauseUntil.SEVEN_DAYS).pausedUntil).isEqualTo(at("2026-12-10T07:00"))
        assertThat(service.pause(a, null).pausedUntil).isNull()
    }

    @Test
    fun `subscribe with the same endpoint again updates, a refused endpoint, a bad label or language is invalid`() {
        val first = subscribe()
        val again = subscribe()
        assertThat(again.id).isEqualTo(first.id)
        assertThat(service.devices(a)).hasSize(1)

        fun invalid(subscription: Subscription, field: String) = assertThatThrownBy { service.subscribe(a, subscription) }
            .isInstanceOfSatisfying(InvalidSubscriptionException::class.java) { assertThat(it.field).isEqualTo(field) }
        invalid(Subscription("http://10.0.0.1/x", "k", "s", "Mac", null, null), "subscription")
        invalid(Subscription("https://push.example/y", "k", "s", "  ", null, null), "label")
        invalid(Subscription("https://push.example/y", "k", "s", "x".repeat(81), null, null), "label")
        invalid(Subscription("https://push.example/y", "k", "s", null, null, null), "label")
        invalid(Subscription("https://push.example/y", "k", "s", "Mac", "de", null), "language")
    }

    @Test
    fun `devices of another user are unknown ids`() {
        val ofB = subscribe(user = b, endpoint = "https://push.example/b")
        assertThatThrownBy { service.updateDevice(a, ofB.id, false, null) }.isInstanceOf(DeviceNotFoundException::class.java)
        assertThatThrownBy { service.deleteDevice(a, ofB.id) }.isInstanceOf(DeviceNotFoundException::class.java)
        assertThatThrownBy { service.testDevice(a, ofB.id) }.isInstanceOf(DeviceNotFoundException::class.java)
        assertThat(service.devices(a)).isEmpty()
        assertThat(devices.find(b, ofB.id)?.enabled).isTrue()
    }

    @Test
    fun `the test push ignores quiet hours, the pause and the cap, writes no ledger row and reports the outcome`() {
        val device = subscribe()
        service.pause(a, PauseUntil.SEVEN_DAYS)
        clock.now = at("2026-12-02T23:30")

        assertThat(service.testDevice(a, device.id)).isEqualTo(TestResult(true, 201, null))
        assertThat(sender.sent.single().second.payload.type).isEqualTo("test")
        assertThat(ledger.all(a)).isEmpty()
        sender.results[device.id] = PushResult.Failed(403, PushFailure.BAD_AUTH)
        assertThat(service.testDevice(a, device.id)).isEqualTo(TestResult(false, 403, "BAD_AUTH"))
        sender.results[device.id] = PushResult.Gone(410)
        assertThat(service.testDevice(a, device.id)).isEqualTo(TestResult(false, 410, "GONE"))
        assertThat(service.devices(a)).isEmpty()
    }

    @Test
    fun `the feel is stored while today is at most the workout's date plus 7, then it is read-only`() {
        run(5, "2026-11-25T18:00")
        val stored = service.saveFeel(a, 5, Feel.HARD, "  Zware benen  ")
        assertThat(stored).isEqualTo(ActivityFeel(Feel.HARD, "Zware benen", clock.now))
        assertThat(service.feel(a, 5)).isEqualTo(stored)

        clock.now = at("2026-12-02T23:59")
        service.saveFeel(a, 5, Feel.GOOD, null)
        clock.now = at("2026-12-03T00:00")
        assertThatThrownBy { service.saveFeel(a, 5, Feel.HARD, null) }.isInstanceOf(FeelClosedException::class.java)
        assertThatThrownBy { service.deleteFeel(a, 5) }.isInstanceOf(FeelClosedException::class.java)
        assertThat(service.feel(a, 5)?.feel).isEqualTo(Feel.GOOD)
    }

    @Test
    fun `the feel note is at most 200 characters, and an unknown or another user's workout is not found`() {
        run(5, "2026-12-02T09:00")
        run(6, "2026-12-02T09:00", user = b)
        service.saveFeel(a, 5, Feel.GOOD, "é".repeat(200))
        assertThatThrownBy { service.saveFeel(a, 5, Feel.GOOD, "x".repeat(201)) }.isInstanceOf(InvalidFeelException::class.java)
        assertThatThrownBy { service.saveFeel(a, 6, Feel.GOOD, null) }.isInstanceOf(ActivityNotFoundException::class.java)
        assertThatThrownBy { service.deleteFeel(a, 999) }.isInstanceOf(ActivityNotFoundException::class.java)
        service.deleteFeel(a, 5)
        assertThat(service.feel(a, 5)).isNull()
    }
}
