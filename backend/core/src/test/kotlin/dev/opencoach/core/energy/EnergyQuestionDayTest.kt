package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.MomentState
import dev.opencoach.core.journal.MomentStatus
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0034 section 20.4 through the day view: when a question is looked for, stored and handed out, and what is read again under the lock. The rules
 * themselves are in [EnergyQuestionsTest] and its property. The clock stands on 2026-12-27 17:00 in Amsterdam; the energy fell from 13:00 to 13:45.
 */
class EnergyQuestionDayTest {
    private val u = TEST_USER
    private val now = QF.at(QF.today, "17:00")
    private val settings = FakeEnergySettingsRepository()
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val queries = FakeEnergyQueries()
    private val inputs = FakeDashboardInputs()
    private val questions = FakeEnergyQuestionRepository()
    private val diary = FakeJournalRepository()
    private val garmin = FakeJournalQueries()
    private val sessions = FakeInsightsQueries()

    init {
        settings.rows[u] = settings()
        for (date in listOf(QF.yesterday, QF.today)) {
            inputs.put(emptyDay(date).copy(sleepEnd = QF.at(date, "07:00"), sleepSeconds = 7 * 3600, awakeSleepSeconds = 1800))
        }
        fall(QF.today)
    }

    private fun settings(medication: Boolean? = null, questions: Boolean = true, version: String = EnergyConsent.CURRENT_VERSION) =
        StoredEnergySettings(version, now, medication, 25, now, questions)

    private fun fall(date: LocalDate) {
        queries.report.getOrPut(u) { mutableListOf() } += QF.curve(date, "08:00" to 52, "13:00" to 52, "13:45" to 43, "16:45" to 43)
    }

    private fun service(mode: FakeGarminModes = modes) = EnergyDayService(
        settings, mode, queries, DashboardService(inputs), inputs,
        questionFinder(settings, queries, inputs, QF.zone, questions, diary, garmin, sessions), Clock.fixed(now, ZoneOffset.UTC), QF.zone,
    )

    private fun day(date: LocalDate? = null, askForNew: Boolean = false) = service().day(u, date, askForNew) as EnergyDay.Full

    @Test
    fun `a read that does not ask stores nothing and finds nothing`() {
        assertThat(day().questions).isEmpty()
        assertThat(questions.all(u)).isEmpty()
        assertThat(questions.locked).describedAs("no lock").isEmpty()
    }

    @Test
    fun `asking finds the fall, stores it and hands out the same question ever after`() {
        val first = day(askForNew = true).questions.single()

        assertThat(listOf(first.kind, first.start, first.end, first.before, first.after, first.status)).containsExactly(
            QuestionKind.DOWN, QF.at(QF.today, "13:00"), QF.at(QF.today, "13:45"), 52, 43, QuestionStatus.OPEN,
        )
        assertThat(day().questions).containsExactly(first)

        // a stronger fall came in for the same hours, and asking again changes nothing of it
        queries.report.getValue(u).clear()
        queries.report.getValue(u) += QF.curve(QF.today, "08:00" to 80, "13:00" to 80, "13:45" to 20, "16:45" to 20)
        assertThat(day(askForNew = true).questions).containsExactly(first)
        assertThat(questions.all(u)).hasSize(1)
    }

    @Test
    fun `without a new one there is no lock and no write`() {
        queries.report.getValue(u).clear()
        queries.report.getValue(u) += QF.flat(QF.today, "16:45")

        assertThat(day(askForNew = true).questions).isEmpty()
        assertThat(questions.locked).isEmpty()
    }

    @Test
    fun `yesterday is asked about, the day before and a day without a Garmin are not`() {
        fall(QF.yesterday)
        fall(QF.yesterday.minusDays(1))

        assertThat(day(QF.yesterday, askForNew = true).questions).hasSize(1)
        assertThat(day(QF.yesterday.minusDays(1), askForNew = true).questions).isEmpty()
        assertThat((service(FakeGarminModes(GarminMode.NONE)).day(u, null, askForNew = true) as EnergyDay.Full).questions).isEmpty()
        assertThat(questions.all(u).map { it.question.date }).containsExactly(QF.yesterday)
    }

    @Test
    fun `a log that was saved while the read waited for the lock is seen, and it is in the answer`() {
        val logged = QF.moment(QF.today, "13:10", 20)
        questions.whileWaiting = { queries.momentRows.getOrPut(u) { mutableListOf() } += logged }

        val day = day(askForNew = true)

        assertThat(day.questions).isEmpty()
        assertThat(day.moments).containsExactly(logged)
        assertThat(questions.all(u)).describedAs("nothing is stored").isEmpty()
    }

    @Test
    fun `medication yes that was saved while the read waited for the lock is seen, and it is in the answer`() {
        queries.report.getValue(u).clear()
        queries.report.getValue(u) += QF.flat(QF.today, "16:45")
        garmin.events += QF.event(QF.today, "NAP", "13:00", 40, 6)
        questions.whileWaiting = { settings.rows[u] = settings(medication = true) }

        val day = day(askForNew = true)

        assertThat(questions.locked).describedAs("there was a nap to ask about").hasSize(1)
        assertThat(day.questions).isEmpty()
        assertThat(day.heartRateMedication).isTrue()
        assertThat(questions.all(u)).isEmpty()
    }

    @Test
    fun `the switch that was turned off while the read waited for the lock is seen`() {
        questions.whileWaiting = { settings.rows[u] = settings(questions = false) }

        assertThat(day(askForNew = true).questions).isEmpty()
        assertThat(questions.all(u)).isEmpty()
    }

    @Test
    fun `a consent that was withdrawn while the read waited for the lock gives the day of a missing consent`() {
        questions.whileWaiting = { settings.rows.remove(u) }

        assertThat(service().day(u, null, askForNew = true)).isEqualTo(EnergyDay.ConsentMissing(QF.today, EnergyConsent.CURRENT_VERSION))
        assertThat(questions.all(u)).isEmpty()
    }

    @Test
    fun `a question another device stored while the read waited for the lock is the one that is handed out`() {
        val theirs = QF.stored(kind = QuestionKind.DOWN, from = "13:00", to = "13:45", before = 52, after = 43)
        questions.whileWaiting = { questions.put(u, theirs) }

        assertThat(day(askForNew = true).questions).containsExactly(theirs)
        assertThat(questions.all(u)).hasSize(1)
    }

    @Test
    fun `an answered question and one put aside are not handed out`() {
        questions.put(u, QF.stored(from = "10:00", to = "10:40", status = QuestionStatus.ANSWERED))
        questions.put(u, QF.stored(from = "15:00", to = "15:40", status = QuestionStatus.NOTHING))

        assertThat(day().questions).isEmpty()
        assertThat(day(askForNew = true).questions).describedAs("two are stored: no third").isEmpty()
        assertThat(questions.all(u)).hasSize(2)
    }

    @Test
    fun `a stored question goes and comes back with the switch, a workout, a log and a diary moment`() {
        val stored = day(askForNew = true).questions.single()

        settings.rows[u] = settings(questions = false)
        assertThat(day().questions).isEmpty()
        settings.rows[u] = settings()
        assertThat(day().questions).containsExactly(stored)

        sessions.of(u) += InsightSession(1, "running", QF.at(QF.today, "12:30"), null, 3600.0, null)
        assertThat(day().questions).isEmpty()
        sessions.of(u).clear()
        assertThat(day().questions).containsExactly(stored)

        // logged yesterday late in the evening: it does not touch the afternoon; logged at half past one: it does
        queries.momentRows[u] = mutableListOf(QF.moment(QF.yesterday, "23:00", 180))
        assertThat(day().questions).containsExactly(stored)
        queries.momentRows[u] = mutableListOf(QF.moment(QF.today, "13:30", null))
        assertThat(day().questions).isEmpty()
        queries.momentRows.clear()

        val start = QF.at(QF.today, "13:05")
        diary.momentsOf(u)["STRESS-${start.epochSecond}"] = MomentState("STRESS-${start.epochSecond}", QF.today, MomentStatus.DISMISSED, null, null, now, now)
        garmin.events += QF.event(QF.today, "STRESS", "13:05", 30, -6)
        assertThat(day().questions).describedAs("the same moment was put aside in the diary").isEmpty()
        diary.momentsOf(u).clear()
        assertThat(day().questions).containsExactly(stored)
    }

    @Test
    fun `an insert that fails gives the day with what was stored`() {
        val nap = QF.stored(from = "15:30", to = "16:00")
        questions.put(u, nap)
        questions.insertFails = IllegalStateException("no room")

        val day = day(askForNew = true)

        assertThat(day.state).isEqualTo(EnergyDayState.OK)
        assertThat(day.questions).containsExactly(nap)
        assertThat(day.curve).isNotEmpty()
    }

    @Test
    fun `when even the stored questions cannot be read the day has none`() {
        val broken = object : JournalQueries by garmin {
            override fun bodyBatteryEvents(userId: dev.opencoach.core.model.UserId, from: LocalDate, to: LocalDate) = error("gone")
        }
        questions.put(u, QF.stored(from = "15:30", to = "16:00"))
        val service = EnergyDayService(
            settings, modes, queries, DashboardService(inputs), inputs,
            questionFinder(settings, queries, inputs, QF.zone, questions, diary, broken, sessions), Clock.fixed(now, ZoneOffset.UTC), QF.zone,
        )

        for (ask in listOf(true, false)) assertThat((service.day(u, null, ask) as EnergyDay.Full).questions).isEmpty()
    }
}
