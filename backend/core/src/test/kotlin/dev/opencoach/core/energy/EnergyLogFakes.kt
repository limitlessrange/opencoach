package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.energy.port.BatteryRepository
import dev.opencoach.core.energy.port.EnergyCategoryRepository
import dev.opencoach.core.energy.port.EnergyMomentRepository
import dev.opencoach.core.energy.port.FatigueCheckRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class FakeEnergyCategoryRepository(private val moments: FakeEnergyMomentRepository) : EnergyCategoryRepository {
    private val rows = mutableMapOf<Pair<UserId, Long>, OwnCategory>()
    private var nextId = 1L
    val locked = mutableListOf<UserId>()

    override fun lockWrites(userId: UserId) {
        locked += userId
    }

    override fun listActive(userId: UserId): List<OwnCategory> = rows.filterKeys { it.first == userId }.values.filter { !it.archived }.sortedBy { it.id }

    override fun find(userId: UserId, id: Long): OwnCategory? = rows[userId to id]

    override fun activeNameExists(userId: UserId, name: String, exceptId: Long?): Boolean =
        listActive(userId).any { it.id != exceptId && it.name.lowercase() == name.lowercase() }

    override fun insert(userId: UserId, name: String, icon: CategoryIcon, at: Instant): OwnCategory =
        OwnCategory(nextId++, name, icon, archived = false).also { rows[userId to it.id] = it }

    override fun update(userId: UserId, id: Long, name: String, icon: CategoryIcon, at: Instant): Boolean {
        val row = rows[userId to id] ?: return false
        rows[userId to id] = row.copy(name = name, icon = icon)
        return true
    }

    override fun usedByMoments(userId: UserId, id: Long): Boolean = moments.all(userId).any { it.ownCategory == id }

    override fun archive(userId: UserId, id: Long, at: Instant) {
        rows[userId to id]?.let { rows[userId to id] = it.copy(archived = true) }
    }

    override fun delete(userId: UserId, id: Long) {
        rows.remove(userId to id)
    }

    fun all(userId: UserId): List<OwnCategory> = rows.filterKeys { it.first == userId }.values.toList()
}

class FakeEnergyMomentRepository : EnergyMomentRepository {
    private val rows = mutableMapOf<Pair<UserId, UUID>, EnergyMoment>()

    override fun find(userId: UserId, id: UUID): EnergyMoment? = rows[userId to id]

    override fun upsert(userId: UserId, moment: EnergyMoment, at: Instant) {
        rows[userId to moment.id] = moment
    }

    override fun delete(userId: UserId, id: UUID) {
        rows.remove(userId to id)
    }

    fun all(userId: UserId): List<EnergyMoment> = rows.filterKeys { it.first == userId }.values.toList()
}

class FakeFatigueCheckRepository : FatigueCheckRepository {
    private val rows = mutableMapOf<Pair<UserId, LocalDate>, FatigueCheck>()

    override fun upsert(userId: UserId, check: FatigueCheck) {
        rows[userId to check.date] = check
    }

    override fun delete(userId: UserId, date: LocalDate) {
        rows.remove(userId to date)
    }

    fun all(userId: UserId): List<FatigueCheck> = rows.filterKeys { it.first == userId }.values.toList()
}

class FakeBatteryRepository : BatteryRepository {
    private val days = mutableMapOf<Pair<UserId, LocalDate>, StoredBatteryDay>()
    var writes = 0
        private set

    override fun lockWrites(userId: UserId) = Unit

    override fun find(userId: UserId, date: LocalDate): StoredBatteryDay? = days[userId to date]

    override fun upsertDay(userId: UserId, date: LocalDate, overLimit: Boolean?, at: Instant) {
        writes++
        days[userId to date] = StoredBatteryDay(overLimit, at, days[userId to date]?.answers.orEmpty())
    }

    override fun upsertAnswer(userId: UserId, date: LocalDate, item: BatteryItem, answer: Int, at: Instant) {
        writes++
        val day = checkNotNull(days[userId to date]) { "the day row comes first (foreign key)" }
        days[userId to date] = StoredBatteryDay(day.overLimit, day.updatedAt, day.answers + (item to answer))
    }

    override fun deleteAnswer(userId: UserId, date: LocalDate, item: BatteryItem) {
        writes++
        val day = days[userId to date] ?: return
        days[userId to date] = StoredBatteryDay(day.overLimit, day.updatedAt, day.answers - item)
    }

    override fun deleteDay(userId: UserId, date: LocalDate) {
        writes++
        days.remove(userId to date)
    }

    fun all(userId: UserId): Map<LocalDate, StoredBatteryDay> = days.filterKeys { it.first == userId }.mapKeys { it.key.second }
}

/** The Energie log services over in-memory fakes with a fixed clock and a sync zone; [consent] stores the current consent of [TEST_USER]. */
class EnergyLogWorld(now: Instant = Instant.parse("2026-12-07T10:00:00Z"), val zone: ZoneId = ZoneOffset.UTC, consent: Boolean = true) {
    val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
    val settingsRepo = FakeEnergySettingsRepository()
    val settings = EnergySettingsService(settingsRepo, DirectTransactions, clock)
    val momentRepo = FakeEnergyMomentRepository()
    val categoryRepo = FakeEnergyCategoryRepository(momentRepo)
    val categories = EnergyCategoryService(settings, categoryRepo, DirectTransactions, clock)
    val moments = EnergyMomentService(settings, categoryRepo, momentRepo, DirectTransactions, clock, zone)
    val batteryRepo = FakeBatteryRepository()
    val batteries = BatteryService(settings, batteryRepo, DirectTransactions, clock, zone)

    init {
        if (consent) settings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)
    }

    fun ownCategory(name: String = "Wandelen"): OwnCategory = categories.create(TEST_USER, CategoryInput(name, "WALK"))

    fun momentInput(
        category: Any? = "VISIT",
        ownCategory: Any? = null,
        at: Any? = "2026-12-07T09:30:00Z",
        minutes: Any? = null,
    ) = MomentInput(category, ownCategory, at, minutes)
}
