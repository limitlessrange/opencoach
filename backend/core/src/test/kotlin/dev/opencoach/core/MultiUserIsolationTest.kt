package dev.opencoach.core

import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.body.NoBodyEntryException
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.bodycoach.ExerciseRole
import dev.opencoach.core.bodycoach.FakeExerciseDone
import dev.opencoach.core.bodycoach.FakeLibrarySource
import dev.opencoach.core.bodycoach.TEST_MAPPINGS
import dev.opencoach.core.bodycoach.exercise
import dev.opencoach.core.bodycoach.libraryOf
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.FakeCheckinRepository
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeClosedQuestions
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalDayRef
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.journal.port.StoredBbEvent
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.FakeAdviceStates
import dev.opencoach.core.strength.FakeStrengthQueries
import dev.opencoach.core.strength.FakeStrengthSettings
import dev.opencoach.core.strength.StrengthActivity
import dev.opencoach.core.strength.StrengthService
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthSet
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * ADR 0019 section 2: user-entered data is per user. Two users with the SAME dates, part, moment id, exercise key and
 * advice id never see or change each other's rows.
 */
class MultiUserIsolationTest {
    private val a = TEST_USER
    private val b = OTHER_USER
    private val now = Instant.parse("2026-11-23T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val today = LocalDate.of(2026, 11, 23)

    private val bodyLog = FakeBodyLogRepository()
    private val journal = FakeJournalRepository()
    private val journalQueries = FakeJournalQueries()
    private val queries = FakeStrengthQueries()
    private val settings = FakeStrengthSettings()
    private val states = FakeAdviceStates()
    private val done = FakeExerciseDone()
    private val checkins = FakeCheckinRepository()

    private val library = libraryOf(exercise("back_stretch", ExerciseRole.STRETCH, "lower back"))
    private val coach = BodyCoach(library, TEST_MAPPINGS)
    private val strength = StrengthService(queries, settings, states, bodyLog, coach, clock, ZoneOffset.UTC, dev.opencoach.core.strength.FakeStrengthPins())
    private val bodyService = BodyService(bodyLog, clock, ZoneOffset.UTC, journal)
    private val journalService = JournalService(journal, journalQueries, FakeInsightsQueries(), FakeClosedQuestions(), clock, ZoneOffset.UTC)
    private val checkinService = CheckinService(checkins, clock, ZoneOffset.UTC, DashboardService(FakeDashboardInputs()))
    private val coachService = BodyCoachService(
        bodyLog, FakeLibrarySource(library, TEST_MAPPINGS), coach, done, dev.opencoach.core.journal.StretchingJournal(journal), strength, DirectTransactions, clock, ZoneOffset.UTC,
    )

    @Test
    fun `body log rows of the same part and day are per user, and a delete only removes the callers row`() {
        bodyService.putRating(a, BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.BAD)
        bodyService.putRating(b, BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD)

        assertThat(bodyService.body(a).today.single().severity).isEqualTo(BodySeverity.BAD)
        assertThat(bodyService.body(b).today.single().severity).isEqualTo(BodySeverity.MILD)

        bodyService.deleteRating(b, BodyPart.LOWER_BACK)
        assertThat(bodyService.body(b).today).isEmpty()
        assertThat(bodyService.body(a).today.single().kind).isEqualTo(BodyKind.PAIN) // the positive pair of B's empty today
    }

    @Test
    fun `deleting a rating that only the other user has is not found`() {
        bodyService.putRating(a, BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MILD)

        assertThatThrownBy { bodyService.deleteRating(b, BodyPart.KNEE_LEFT) }.isInstanceOf(NoBodyEntryException::class.java)
        assertThat(bodyService.body(a).today.single().part).isEqualTo(BodyPart.KNEE_LEFT)
    }

    @Test
    fun `check-ins of the same day are per user`() {
        checkinService.saveToday(a, 2)
        checkinService.saveToday(b, 5)

        assertThat(checkinService.find(a, today)?.energy).isEqualTo(2)
        assertThat(checkinService.find(b, today)?.energy).isEqualTo(5)
    }

    @Test
    fun `a journal moment id that both users have is open for each until that user acts on it`() {
        val yesterday = today.minusDays(1)
        val at = Instant.parse("2026-11-22T15:10:20Z")
        journalQueries.eventsOf(a).add(StoredBbEvent(yesterday, "RECOVERY", at, 3000, 12))
        journalQueries.eventsOf(b).add(StoredBbEvent(yesterday, "RECOVERY", at, 3000, 12))
        val id = journalService.journal(a).moments.single().id
        assertThat(journalService.journal(b).moments.single().id).isEqualTo(id)

        journalService.label(a, id, JournalItem.SAUNA, emptyList())

        assertThat(journalService.journal(a).moments).isEmpty()
        assertThat(journalService.journal(a).yesterday.entries.map { it.item }).containsExactly(JournalItem.SAUNA)
        assertThat(journalService.journal(b).moments.single().id).isEqualTo(id)
        assertThat(journalService.journal(b).yesterday.entries).isEmpty()
        assertThat(journal.momentsOf(b)).isEmpty()
    }

    @Test
    fun `journal entries of the same day and item are per user and delete only touches the caller`() {
        journalService.put(a, JournalDayRef.TODAY, JournalItem.SAUNA, LocalTime.of(20, 0), emptyList())
        journalService.put(b, JournalDayRef.TODAY, JournalItem.SAUNA, LocalTime.of(7, 30), emptyList())

        journalService.delete(b, JournalDayRef.TODAY, JournalItem.SAUNA)

        assertThat(journalService.journal(b).today.entries).isEmpty()
        assertThat(journalService.journal(a).today.entries.single().time).isEqualTo(LocalTime.of(20, 0))
    }

    private fun session(user: UserId, id: Long, daysAgo: Long, kg: Double) {
        val date = today.minusDays(daysAgo)
        queries.storedOf(user) += StrengthActivity(
            id, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, "DEADLIFT", "ROMANIAN_DEADLIFT", 12, kg, 30.0, null) }),
        )
    }

    private val key = "DEADLIFT.ROMANIAN_DEADLIFT"

    @Test
    fun `an advice id that both users have is decided per user`() {
        session(a, 101, 2, 30.0)
        session(b, 101, 2, 30.0)
        val id = strength.overview(a).advice.single().id
        assertThat(strength.overview(b).advice.single().id).isEqualTo(id)

        strength.decide(a, id, AdviceDecision.DONE)

        assertThat(strength.overview(a).advice).isEmpty()
        assertThat(strength.overview(b).advice.single().id).isEqualTo(id)
        assertThat(states.decidedOf(b)).isEmpty()
    }

    @Test
    fun `exercise settings of the same exercise key are per user, and the exercise must be the callers own`() {
        session(a, 101, 2, 30.0)
        session(b, 101, 2, 30.0)

        strength.saveSettings(a, key, ExerciseSettingValues(6, 8, 4, 2.5), 90)
        strength.saveSettings(b, key, ExerciseSettingValues(10, 12, 3, 1.0), 90)
        strength.deleteSettings(b, key, 90)

        assertThat(strength.exercise(a, key, 90).settings.repLow).isEqualTo(6)
        assertThat(settings.savedOf(b)).isEmpty()
    }

    @Test
    fun `an exercise only the other user trained is unknown, and saving settings for it changes nothing`() {
        session(a, 101, 2, 30.0)
        strength.saveSettings(a, key, ExerciseSettingValues(6, 8, 4, 2.5), 90)

        assertThatThrownBy { strength.saveSettings(b, key, ExerciseSettingValues(10, 12, 3, 1.0), 90) }
            .isInstanceOf(dev.opencoach.core.strength.UnknownExerciseException::class.java)
        assertThat(settings.savedOf(b)).isEmpty()
        assertThat(settings.savedOf(a).keys).containsExactly(key)
    }

    @Test
    fun `done marks of the same exercise and part are per user, and undo only removes the callers mark and entry`() {
        coachService.markDone(a, "back_stretch", BodyPart.LOWER_BACK.id)
        coachService.markDone(b, "back_stretch", BodyPart.LOWER_BACK.id)

        coachService.undoDone(b, "back_stretch", BodyPart.LOWER_BACK.id)

        assertThat(done.rowsOf(b)).isEmpty()
        assertThat(done.rowsOf(a).keys.map { it.second }).containsExactly("back_stretch")
        assertThat(journal.entriesOf(b)).isEmpty()
        assertThat(journal.entriesOf(a).keys.map { it.second }).containsExactly(JournalItem.STRETCHING)
    }
}
