package dev.opencoach.core.notify

import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.energy.BatteryItem
import dev.opencoach.core.energy.EnergyConsent
import dev.opencoach.core.energy.FakeEnergyQueries
import dev.opencoach.core.energy.StoredBatteryDay
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import dev.opencoach.core.onboarding.FakeFunctionEvidence
import dev.opencoach.core.onboarding.FakeFunctionsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.onboarding.FunctionDefaults
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.planner.FakeProfiles
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** ADR 0035 section 11.5-11.7 through [NotificationService]: the snapshot of T7, the question, the one column and `reachesDevice`, with in-memory fakes. */
class DayCheckServiceTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val a = UserId(1)
    private val clock = TestClock(at("2026-12-02T20:00"))
    private val settings = FakeNotificationSettings()
    private val devices = FakePushDevices()
    private val ledger = FakeLedger()
    private val weights = FakeWeighIns()
    private val energySettings = FakeEnergySettingsRepository()
    private val energyQueries = FakeEnergyQueries()
    private val sender = FakePushSender()

    /** Energie is switched on (`user_functions`, ADR 0034 section 1.1); the consent is the energy settings row. */
    private val functions = FakeFunctionsRepository().also {
        it.rows[a] = StoredFunctions(ActiveFunctions(week = true, food = true, weight = true, energy = true), false, false, false, DefaultsFrom.PLAIN, clock.now, clock.now)
    }
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val service = NotificationService(
        settings, devices, ledger, FakeFeels(), FakeNotificationReads(), weights, FakeProfiles(), FakeBodyLogRepository(), FakeTargetLearning(), sender,
        FakeWeighInRefresher(weights), RecordingTransactions(), clock, zone,
        functions = ActiveFunctionsReader(functions, FunctionDefaults(modes, FakeFunctionEvidence(), clock, zone)), modes = modes,
        energySettings = energySettings, energyQueries = energyQueries,
    )

    private fun consent(version: String = EnergyConsent.CURRENT_VERSION) {
        energySettings.rows[a] = StoredEnergySettings(version, at("2026-12-01T10:00"), null, 25, at("2026-12-01T10:00"))
    }

    private fun subscribe() {
        val before = clock.now
        clock.now = at("2026-11-01T12:00")
        try {
            service.subscribe(a, Subscription("https://push.example/a1", "p256dh", "auth", "iPhone", null, "https://coach.example"))
        } finally {
            clock.now = before
        }
    }

    private fun yes() = service.saveDayCheck(a, true)

    @Test
    fun `a person who said yes gets one reminder at 20 00 on a day without a day row, and the ledger says which date`() {
        consent()
        subscribe()
        yes()

        val push = service.evaluate(a)

        assertThat(push?.type).isEqualTo(PushType.DAY_CHECK)
        assertThat(ledger.all(a).map { it.type to it.subject }).containsExactly(PushType.DAY_CHECK to "day:2026-12-02")
        assertThat(sender.sent.single().second.payload.url).isEqualTo("/energie?check=1")
        assertThat(service.evaluate(a)).describedAs("no second one that day").isNull()
    }

    @Test
    fun `a day row of today holds it, also a row with only the over-limit answer`() {
        consent()
        subscribe()
        yes()
        energyQueries.batteryRows[a to LocalDate.parse("2026-12-02")] = StoredBatteryDay(true, at("2026-12-02T09:00"), emptyMap())

        assertThat(service.evaluate(a)).isNull()
        assertThat(ledger.all(a)).isEmpty()
    }

    @Test
    fun `a day row of another date does not hold it`() {
        consent()
        subscribe()
        yes()
        energyQueries.batteryRows[a to LocalDate.parse("2026-12-01")] = StoredBatteryDay(null, at("2026-12-01T09:00"), mapOf(BatteryItem.BODY_STRENGTH to 3))

        assertThat(service.evaluate(a)?.type).isEqualTo(PushType.DAY_CHECK)
    }

    @Test
    fun `not asked is no reminder and the day is not even read, and no is no reminder`() {
        consent()
        subscribe()

        assertThat(service.evaluate(a)).isNull()
        assertThat(energyQueries.calls).describedAs("the day row is read only when T7 could go").doesNotContain("batteryDay")
        service.saveDayCheck(a, false)
        assertThat(service.evaluate(a)).isNull()
    }

    @Test
    fun `the day row is read only inside the two hours of the reminder`() {
        consent()
        subscribe()
        yes()

        for (outside in listOf("2026-12-02T12:00", "2026-12-02T19:59", "2026-12-02T22:00")) {
            clock.now = at(outside)
            service.evaluate(a)
            assertThat(energyQueries.calls).describedAs("a tick at $outside reads no day row").doesNotContain("batteryDay")
        }
        clock.now = at("2026-12-02T20:05")
        assertThat(service.evaluate(a)?.type).isEqualTo(PushType.DAY_CHECK)
        assertThat(energyQueries.calls).describedAs("inside the window it is read").contains("batteryDay")
    }

    @Test
    fun `without the current consent it is held and its key is hidden`() {
        consent("energie-1")
        subscribe()
        yes()

        assertThat(service.evaluate(a)).isNull()
        assertThat(service.hidden(a)).contains("dayCheck")
        consent()
        assertThat(service.hidden(a)).doesNotContain("dayCheck")
        assertThat(service.evaluate(a)?.type).describedAs("found again when the consent is back").isEqualTo(PushType.DAY_CHECK)
    }

    // ------------------------------------------------------------------------------------------------ the one column

    @Test
    fun `the answer is written without a settings row and every other value stays its default`() {
        assertThat(settings.rows[a]).isNull()

        val saved = service.saveDayCheck(a, true)

        assertThat(settings.rows[a]).isEqualTo(StoredNotificationSettings(dayCheck = true))
        assertThat(saved.types.dayCheck).isTrue()
        assertThat(saved.enabled).isTrue()
        assertThat(saved.dailyCap).isEqualTo(NotificationDefaults.DAILY_CAP)
        assertThat(saved.quietFrom).isEqualTo(NotificationDefaults.QUIET_FROM)
        assertThat(saved.types.energyLow).isTrue()
    }

    @Test
    fun `a settings save keeps what the full save stores, the answer null stays null`() {
        val defaults = service.settings(a)

        service.saveSettings(a, defaults.copy(dailyCap = 3))

        assertThat(settings.rows[a]?.dayCheck).describedAs("not asked stays not asked").isNull()
        assertThat(service.settings(a).types.dayCheck).isNull()
        service.saveSettings(a, service.settings(a).let { it.copy(types = it.types.copy(dayCheck = true)) })
        assertThat(settings.rows[a]?.dayCheck).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ the question and reachesDevice

    @Test
    fun `the question is open only while the answer is not asked, and its time follows the quiet hours`() {
        assertThat(service.askDayCheckAt(a)).isEqualTo(LocalTime.of(20, 0))
        service.saveSettings(a, service.settings(a).copy(quietFrom = LocalTime.of(20, 30)))
        assertThat(service.askDayCheckAt(a)).isEqualTo(LocalTime.of(19, 30))
        service.saveDayCheck(a, false)
        assertThat(service.askDayCheckAt(a)).describedAs("answered: no").isNull()
        service.saveDayCheck(a, true)
        assertThat(service.askDayCheckAt(a)).describedAs("answered: yes").isNull()
    }

    @Test
    fun `reachesDevice is notifications on with an enabled device, a pause does not count`() {
        fun reaches() = service.reachesDevice(a, service.settings(a))
        assertThat(reaches()).describedAs("no device").isFalse()
        subscribe()
        assertThat(reaches()).isTrue()
        service.pause(a, PauseUntil.SEVEN_DAYS)
        assertThat(reaches()).describedAs("a pause does not count").isTrue()
        service.saveSettings(a, service.settings(a).copy(enabled = false))
        assertThat(reaches()).describedAs("notifications off").isFalse()
        service.saveSettings(a, service.settings(a).copy(enabled = true))
        val device = service.devices(a).single()
        service.updateDevice(a, device.id, enabled = false, label = null)
        assertThat(reaches()).describedAs("the only device is off").isFalse()
    }

    @Test
    fun `a save passes what was sent and the stored row decides, absent keeps, false on NULL stays NULL, false on a yes is no`() {
        val shown = service.settings(a)

        service.saveSettings(a, shown, energyLow = null, dayCheck = false)
        assertThat(settings.rows[a]?.dayCheck).describedAs("false on NULL (also without a row) stays NULL").isNull()
        assertThat(settings.rows[a]?.energyLow).describedAs("absent on a row that never had it").isNull()

        service.saveDayCheck(a, true)
        service.saveSettings(a, shown.copy(dailyCap = 3), energyLow = null, dayCheck = null)
        assertThat(settings.rows[a]?.dayCheck).describedAs("absent keeps the yes given in between").isTrue()

        service.saveSettings(a, shown, energyLow = false, dayCheck = null)
        service.saveSettings(a, shown, energyLow = null, dayCheck = null)
        assertThat(settings.rows[a]?.energyLow).describedAs("energyLow absent keeps").isFalse()

        service.saveSettings(a, shown, energyLow = true, dayCheck = false)
        assertThat(settings.rows[a]?.dayCheck).describedAs("false on a yes is no").isFalse()
        assertThat(settings.rows[a]?.energyLow).isTrue()
    }
}
