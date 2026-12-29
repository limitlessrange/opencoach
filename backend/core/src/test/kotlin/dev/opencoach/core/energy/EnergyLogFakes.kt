package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.energy.port.BatteryRepository
import dev.opencoach.core.energy.port.EnergyCategoryRepository
import dev.opencoach.core.energy.port.EnergyMomentRepository
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.energy.port.ExerciseRepository
import dev.opencoach.core.energy.port.FatigueCheckRepository
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.port.ClosedQuestionQueries
import dev.opencoach.core.journal.port.ClosedSpan
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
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

    override fun namesQuestion(userId: UserId, question: UUID): Boolean = all(userId).any { it.question == question }

    fun all(userId: UserId): List<EnergyMoment> = rows.filterKeys { it.first == userId }.values.toList()

    fun wipe(userId: UserId) {
        rows.keys.removeAll { it.first == userId }
    }
}

/** The question rows in memory, with the adapter semantics of the port's KDoc; also what the diary sees of them. */
class FakeEnergyQuestionRepository : EnergyQuestionRepository, ClosedQuestionQueries {
    private val rows = mutableMapOf<Pair<UserId, UUID>, AnsweredQuestion>()
    val locked = mutableListOf<UserId>()

    /** Runs when the lock is taken: what another transaction committed while this one waited. */
    var whileWaiting: () -> Unit = {}

    /** When set, every insert throws it. */
    var insertFails: RuntimeException? = null

    override fun lockWrites(userId: UserId) {
        locked += userId
        whileWaiting()
    }

    override fun questionsOn(userId: UserId, date: LocalDate): List<StoredQuestion> = all(userId).map { it.question }.filter { it.date == date }.sortedBy { it.start }

    override fun find(userId: UserId, id: UUID): AnsweredQuestion? = rows[userId to id]

    override fun insert(userId: UserId, id: UUID, question: NewQuestion, at: Instant) {
        insertFails?.let { throw it }
        if (all(userId).any { it.question.kind == question.kind && it.question.start == question.start }) return
        put(userId, StoredQuestion(id, question.date, question.kind, question.start, question.end, question.before, question.after, QuestionStatus.OPEN))
    }

    override fun setStatus(userId: UserId, id: UUID, status: QuestionStatus, nothingAt: Instant?, at: Instant) {
        val row = rows[userId to id] ?: return
        rows[userId to id] = AnsweredQuestion(row.question.copy(status = status), nothingAt)
    }

    override fun closedSpans(userId: UserId, from: LocalDate, to: LocalDate): List<ClosedSpan> =
        all(userId).map { it.question }.filter { it.date in from..to && it.status != QuestionStatus.OPEN }.sortedBy { it.start }.map { ClosedSpan(it.start, it.end) }

    fun put(userId: UserId, question: StoredQuestion, nothingAt: Instant? = null) {
        rows[userId to question.id] = AnsweredQuestion(question, nothingAt)
    }

    fun all(userId: UserId): List<AnsweredQuestion> = rows.filterKeys { it.first == userId }.values.toList()

    fun wipe(userId: UserId) {
        rows.keys.removeAll { it.first == userId }
    }
}

/** The finder of the day read over in-memory fakes; what is not given is empty. */
@Suppress("LongParameterList")
internal fun questionFinder(
    settings: EnergySettingsRepository,
    queries: EnergyQueries,
    inputs: DashboardInputs,
    zone: ZoneId = ZoneOffset.UTC,
    questions: EnergyQuestionRepository = FakeEnergyQuestionRepository(),
    diary: JournalEntryQueries = FakeJournalRepository(),
    garmin: JournalQueries = FakeJournalQueries(),
    sessions: InsightsQueries = FakeInsightsQueries(),
) = EnergyQuestionFinder(settings, questions, queries, diary, garmin, sessions, inputs, DirectTransactions, zone)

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

class FakeExerciseRepository(private val switchOf: (UserId) -> Boolean = { true }) : ExerciseRepository {
    val rows = mutableMapOf<UserId, StoredExercise>()
    var writes = 0
        private set

    override fun find(userId: UserId): StoredExercise? = rows[userId]

    override fun findWithSwitch(userId: UserId): ExerciseAndSwitch? = rows[userId]?.let { ExerciseAndSwitch(it, switchOf(userId)) }

    override fun save(userId: UserId, row: StoredExercise, at: Instant) {
        writes++
        rows[userId] = row
    }
}

/** The Energie log services over in-memory fakes with a fixed clock and a sync zone; [consent] stores the current consent of [TEST_USER]. */
class EnergyLogWorld(
    now: Instant = Instant.parse("2026-12-07T10:00:00Z"),
    val zone: ZoneId = ZoneOffset.UTC,
    consent: Boolean = true,
    val clock: Clock = Clock.fixed(now, ZoneOffset.UTC),
) {
    val settingsRepo = FakeEnergySettingsRepository()
    val settings = EnergySettingsService(settingsRepo, DirectTransactions, clock)
    val momentRepo = FakeEnergyMomentRepository()
    val categoryRepo = FakeEnergyCategoryRepository(momentRepo)
    val categories = EnergyCategoryService(settings, categoryRepo, DirectTransactions, clock)
    val questionRepo = FakeEnergyQuestionRepository()
    val moments = EnergyMomentService(settings, categoryRepo, momentRepo, questionRepo, DirectTransactions, clock, zone)
    val questions = EnergyQuestionService(settings, questionRepo, DirectTransactions, clock, zone)
    val batteryRepo = FakeBatteryRepository()
    val exerciseRepo = FakeExerciseRepository { user -> settingsRepo.find(user)?.exercises ?: true }
    val batteries = BatteryService(settings, batteryRepo, exerciseRepo, DirectTransactions, clock, zone)
    val exercises = ExerciseService(settings, settingsRepo, batteryRepo, exerciseRepo, DirectTransactions, clock, zone)

    init {
        if (consent) settings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)
    }

    fun ownCategory(name: String = "Wandelen"): OwnCategory = categories.create(TEST_USER, CategoryInput(name, "WALK"))

    fun momentInput(
        category: Any? = "VISIT",
        ownCategory: Any? = null,
        at: Any? = "2026-12-07T09:30:00Z",
        minutes: Any? = null,
        question: Any? = null,
    ) = MomentInput(category, ownCategory, at, minutes, question)
}
