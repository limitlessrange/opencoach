package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.journal.MomentDetector
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** What the day read knows when it comes to the questions of [date] (today or yesterday, mode CONNECTED, the consent in [settings] current). */
class QuestionRequest(
    val date: LocalDate,
    val today: LocalDate,
    val now: Instant,
    /** `questions=new` (ADR 0034 section 20.4). */
    val askForNew: Boolean,
    val settings: StoredEnergySettings,
    val reportPoints: List<CurvePoint>,
    val ownPoints: List<CurvePoint>,
) {
    fun withoutNew() = QuestionRequest(date, today, now, false, settings, reportPoints, ownPoints)

    override fun toString(): String = "QuestionRequest(redacted)"
}

/** The questions of a date with what they were decided on. */
sealed interface QuestionsRead {
    /** [settings] and [moments] (of the date) are from the read that decided; null [moments] = the decision did not need them, the caller reads them itself. */
    class Read(val settings: StoredEnergySettings, val moments: List<EnergyMoment>?, val questions: List<StoredQuestion>) : QuestionsRead {
        override fun toString(): String = "QuestionsRead.Read(redacted)"
    }

    /** The consent was withdrawn while the read waited for the lock. */
    data object ConsentGone : QuestionsRead
}

/**
 * ADR 0034 section 20.4: hands out the stored questions of a date that are open and allowed, and, only when asked, finds new ones and stores them. The rules
 * are [EnergyQuestions]; this gathers what they read. Compute first without a lock; only with a new one in hand take the Energie write lock, read again
 * everything the person can write in Energie, decide on that and store. The day never fails because of a question: one WARN with the error's class.
 */
@Suppress("LongParameterList")
class EnergyQuestionFinder(
    private val settings: EnergySettingsRepository,
    private val questions: EnergyQuestionRepository,
    private val queries: EnergyQueries,
    private val diary: JournalEntryQueries,
    private val garmin: JournalQueries,
    private val sessions: InsightsQueries,
    private val inputs: DashboardInputs,
    private val transactions: TransactionRunner,
    private val zone: ZoneId,
    private val newId: () -> UUID = UUID::randomUUID,
) {
    fun questions(userId: UserId, request: QuestionRequest): QuestionsRead = try {
        find(userId, request)
    } catch (e: RuntimeException) {
        log.warn("The questions of an Energie day could not be found or stored ({})", e.javaClass.simpleName)
        storedOnly(userId, request)
    }

    /** After a failure: the stored questions as an ordinary read hands them out; nothing when that fails as well (the WARN is out already). */
    private fun storedOnly(userId: UserId, request: QuestionRequest): QuestionsRead {
        val none = QuestionsRead.Read(request.settings, null, emptyList())
        if (!request.askForNew) return none
        return runCatching { find(userId, request.withoutNew()) }.getOrDefault(none)
    }

    private fun find(userId: UserId, request: QuestionRequest): QuestionsRead {
        val stored = questions.questionsOn(userId, request.date)
        val ask = request.askForNew && stored.size < EnergyQuestionRules.MAX_PER_DATE
        if (!request.settings.questions || (!ask && stored.none { it.status == QuestionStatus.OPEN })) return QuestionsRead.Read(request.settings, null, emptyList())

        val input = gather(userId, request, stored, ask)
        val first = EnergyQuestions.open(input)
        if (first.fresh.isEmpty()) return QuestionsRead.Read(request.settings, input.moments.on(request.date), first.handedOut)
        return transactions.run { storeUnderLock(userId, request, input) }
    }

    private fun storeUnderLock(userId: UserId, request: QuestionRequest, before: QuestionInput): QuestionsRead {
        questions.lockWrites(userId)
        val current = settings.find(userId)
        if (current == null || current.consent != ConsentState.CURRENT) return QuestionsRead.ConsentGone
        val input = before.copy(
            switchOn = current.questions,
            medication = current.heartRateMedication,
            moments = moments(userId, request.date),
            stored = questions.questionsOn(userId, request.date),
        )
        EnergyQuestions.open(input).fresh.forEach { questions.insert(userId, newId(), it, request.now) }
        val after = input.copy(askForNew = false, stored = questions.questionsOn(userId, request.date))
        return QuestionsRead.Read(current, input.moments.on(request.date), EnergyQuestions.open(after).handedOut)
    }

    private fun gather(userId: UserId, request: QuestionRequest, stored: List<StoredQuestion>, ask: Boolean): QuestionInput {
        val date = request.date
        val events = garmin.bodyBatteryEvents(userId, date.minusDays(1), date)
        val nights = inputs.days(userId, DateRange(date, date.plusDays(1))).associateBy { it.date }
        return QuestionInput(
            now = request.now,
            today = request.today,
            zone = zone,
            date = date,
            askForNew = ask,
            switchOn = request.settings.questions,
            consentCurrent = true,
            connected = true,
            medication = request.settings.heartRateMedication,
            reportPoints = request.reportPoints,
            ownPoints = request.ownPoints,
            events = events.filter { it.date == date },
            workouts = MomentDetector.activityWindows(sessions.sessions(userId)).map { QuestionSpan(it.start, it.end) },
            sleepEnd = nights[date]?.sleepEnd,
            nextSleep = nights[date.plusDays(1)]?.let { SleepNight(it.sleepEnd, it.sleepSeconds?.toLong(), it.awakeSleepSeconds?.toLong()) },
            moments = moments(userId, date),
            actedDiary = MomentDetector.actedWindows(diary.momentStates(userId, date.minusDays(1)), events).map { QuestionSpan(it.start, it.end) },
            stored = stored,
        )
    }

    /** The day around it too: a moment logged on one date can reach into the next. */
    private fun moments(userId: UserId, date: LocalDate): List<EnergyMoment> = queries.momentsBetween(userId, date.minusDays(1), date.plusDays(1))

    private fun List<EnergyMoment>.on(date: LocalDate): List<EnergyMoment> = filter { it.localDate == date }

    private companion object {
        val log = LoggerFactory.getLogger(EnergyQuestionFinder::class.java)
    }
}
