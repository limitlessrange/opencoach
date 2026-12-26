package dev.opencoach.core.bodycoach

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.body.rating
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.bodycoach.port.ExerciseDone
import dev.opencoach.core.status.InvalidPartException
import dev.opencoach.core.strength.FakeAdviceStates
import dev.opencoach.core.strength.FakeStrengthQueries
import dev.opencoach.core.strength.FakeStrengthSettings
import dev.opencoach.core.strength.StrengthActivity
import dev.opencoach.core.strength.StrengthService
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthSet
import dev.opencoach.core.strength.UnknownExerciseException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0016 sections 2 (doneToday, held), 4 (Done writes the journal) and 5 (errors). Today = 2026-11-23 (UTC). */
class BodyCoachServiceTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val zone: ZoneId = ZoneOffset.UTC
    private var reads = 0
    private var now = Instant.parse("2026-11-23T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = zone
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant {
            reads++
            return now
        }
    }

    private val bodyLog = FakeBodyLogRepository()
    private val queries = FakeStrengthQueries()
    private val done = FakeExerciseDone()
    private val journal = FakeJournalRepository()
    private val library = libraryOf(
        exercise("back_stretch", ExerciseRole.STRETCH, "lower back", rank = 1),
        exercise("back_stretch_2", ExerciseRole.STRETCH, "lower back", rank = 2),
        exercise("back_mobility", ExerciseRole.MOBILITY, "lower back", rank = 1),
        exercise("ham_stretch", ExerciseRole.STRETCH, "hamstrings", rank = 1),
        exercise("back_strength", ExerciseRole.STRENGTH, "middle back", garmin = "ROW.SEATED_CABLE_ROW"),
    )
    private val source = FakeLibrarySource(library, TEST_MAPPINGS)
    private val coach = BodyCoach(library, TEST_MAPPINGS)
    private val strength = StrengthService(
        queries, FakeStrengthSettings(), FakeAdviceStates(), bodyLog, coach, clock, zone, dev.opencoach.core.strength.FakeStrengthPins(),
    )
    private val service = BodyCoachService(bodyLog, source, coach, done, StretchingJournal(journal), strength, DirectTransactions, clock, zone)

    private fun session(id: Long, daysAgo: Long, category: String, name: String, kg: Double) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            id, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, category, name, 12, kg, 30.0, null) }),
        )
    }

    private val back = BodyPart.LOWER_BACK.id
    private fun stretching() = journal.find(TEST_USER, today, JournalItem.STRETCHING)
    private fun doneRow(id: String, part: String = back) = done.find(TEST_USER, today, id, part)

    // --- suggestions ---------------------------------------------------------------------------------------------

    @Test
    fun `no open spot is an empty list`() {
        val s = service.suggestions(TEST_USER)

        assertThat(s.date).isEqualTo(today)
        assertThat(s.spots).isEmpty()
        assertThat(s.held).isEmpty()
    }

    @Test
    fun `an open spot is suggested with its exercises, a closed part is open false`() {
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))

        val p = service.suggestion(TEST_USER, back)

        assertThat(p.open).isTrue()
        assertThat(p.spot?.exercises?.map { it.exercise.id }).containsExactly("back_stretch", "back_stretch_2", "back_mobility")
        val closed = service.suggestion(TEST_USER, "biceps-left")
        assertThat(closed.open).isFalse()
        assertThat(closed.spot).isNull()
        assertThat(closed.held).isEmpty()
    }

    @Test
    fun `an unknown part id is invalid, the id is never echoed`() {
        assertThatThrownBy { service.suggestion(TEST_USER, "lower-back-left") }.isInstanceOf(InvalidPartException::class.java)
        assertThatThrownBy { service.suggestion(TEST_USER, "") }.isInstanceOf(InvalidPartException::class.java)
    }

    @Test
    fun `doneToday is true for a done mark of that exercise and part only`() {
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))
        service.markDone(TEST_USER, "back_stretch", back)

        val rows = service.suggestion(TEST_USER, back).spot?.exercises.orEmpty().associate { it.exercise.id to it.doneToday }

        assertThat(rows).containsEntry("back_stretch", true).containsEntry("back_stretch_2", false).containsEntry("back_mobility", false)
    }

    @Test
    fun `a mark for another part does not make the exercise done for this one`() {
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))
        service.markDone(TEST_USER, "back_stretch", BodyPart.ABS.id)

        assertThat(service.suggestion(TEST_USER, back).spot?.exercises?.first { it.exercise.id == "back_stretch" }?.doneToday).isFalse()
    }

    @Test
    fun `a strength exercise is done today when a set of its Garmin key was lifted today, and not yesterday`() {
        for (d in 17..23) bodyLog.upsert(TEST_USER, rating("2026-11-$d", BodyPart.MIDDLE_TRAPEZIUS_LEFT, BodyKind.STIFF, BodySeverity.MILD))
        session(1, 1, "ROW", "SEATED_CABLE_ROW", 40.0)

        fun strengthRow() = service.suggestion(TEST_USER, BodyPart.MIDDLE_TRAPEZIUS_LEFT.id).spot?.exercises?.single { it.exercise.role == ExerciseRole.STRENGTH }

        assertThat(strengthRow()?.doneToday).isFalse()
        session(2, 0, "ROW", "SEATED_CABLE_ROW", 40.0)
        assertThat(strengthRow()?.doneToday).isTrue()
    }

    @Test
    fun `held strength advice is listed for the spot that holds it and filtered by part`() {
        session(99002075511, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        bodyLog.upsert(TEST_USER, rating("2026-11-21", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE))
        bodyLog.upsert(TEST_USER, rating("2026-11-22", BodyPart.BICEPS_LEFT, BodyKind.STIFF, BodySeverity.MILD))

        val all = service.suggestions(TEST_USER)
        val held = all.held.single()

        assertThat(held).isEqualTo(
            HeldAdvice(
                "HOLD:DEADLIFT.ROMANIAN_DEADLIFT:99002075511", "DEADLIFT.ROMANIAN_DEADLIFT", BodyPart.LOWER_BACK,
                BodyKind.SORE, BodySeverity.MODERATE, 30.0,
            ),
        )
        assertThat(service.suggestion(TEST_USER, back).held).containsExactly(held)
        assertThat(service.suggestion(TEST_USER, "biceps-left").held).isEmpty()
    }

    @Test
    fun `spots keep ADR 0014 S13 order, latest entry first`() {
        bodyLog.upsert(TEST_USER, rating("2026-11-21", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.BICEPS_LEFT, BodyKind.STIFF, BodySeverity.MILD))

        assertThat(service.suggestions(TEST_USER).spots.map { it.part }).containsExactly(BodyPart.BICEPS_LEFT, BodyPart.LOWER_BACK)
    }

    @Test
    fun `one clock read per request`() {
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))
        val start = reads
        service.suggestions(TEST_USER)
        assertThat(reads - start).isEqualTo(1)
        service.suggestion(TEST_USER, back)
        assertThat(reads - start).isEqualTo(2)
        service.markDone(TEST_USER, "back_stretch", back)
        assertThat(reads - start).isEqualTo(3)
        service.undoDone(TEST_USER, "back_stretch", back)
        assertThat(reads - start).isEqualTo(4)
    }

    // --- errors --------------------------------------------------------------------------------------------------

    @Test
    fun `done with a missing or unknown part is INVALID_PART, an unknown exercise is UNKNOWN_EXERCISE`() {
        assertThatThrownBy { service.markDone(TEST_USER, "back_stretch", null) }.isInstanceOf(InvalidPartException::class.java)
        assertThatThrownBy { service.markDone(TEST_USER, "back_stretch", "nope") }.isInstanceOf(InvalidPartException::class.java)
        assertThatThrownBy { service.markDone(TEST_USER, "nope", back) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.undoDone(TEST_USER, "nope", back) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.undoDone(TEST_USER, "back_stretch", null) }.isInstanceOf(InvalidPartException::class.java)
        assertThat(done.rows).isEmpty()
    }

    @Test
    fun `exercise lookup returns the curated exercise`() {
        assertThat(service.exercise("back_stretch").role).isEqualTo(ExerciseRole.STRETCH)
        assertThatThrownBy { service.exercise("nope") }.isInstanceOf(UnknownExerciseException::class.java)
    }

    // --- Done writes the journal (section 4) ----------------------------------------------------------------------

    @Test
    fun `done on a stretch creates today's STRETCHING entry with the part and remembers that it created it`() {
        service.markDone(TEST_USER, "back_stretch", back)

        val entry = stretching()
        assertThat(entry?.parts).containsExactly(BodyPart.LOWER_BACK)
        assertThat(entry?.source).isEqualTo(EntrySource.USER)
        assertThat(doneRow("back_stretch")?.createdJournal).isTrue()
    }

    @Test
    fun `done on a mobility move writes the journal too`() {
        service.markDone(TEST_USER, "back_mobility", back)

        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK)
    }

    @Test
    fun `done twice is idempotent and keeps the creator flag`() {
        service.markDone(TEST_USER, "back_stretch", back)
        service.markDone(TEST_USER, "back_stretch", back)

        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK)
        assertThat(done.rows).hasSize(1)
        assertThat(doneRow("back_stretch")?.createdJournal).isTrue()
    }

    @Test
    fun `done adds the part to an existing entry and keeps its parts, in catalogue order`() {
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, null, listOf(BodyPart.KNEE_LEFT), EntrySource.USER, null, now, now))

        service.markDone(TEST_USER, "back_stretch", back)

        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT)
        assertThat(doneRow("back_stretch")?.createdJournal).isFalse()
    }

    @Test
    fun `undo removes the done row and the entry when this mark created it`() {
        service.markDone(TEST_USER, "back_stretch", back)

        service.undoDone(TEST_USER, "back_stretch", back)

        assertThat(done.rows).isEmpty()
        assertThat(stretching()).isNull()
    }

    @Test
    fun `a hand-made STRETCHING entry survives undo, without the part`() {
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, LocalTime.of(7, 30), emptyList(), EntrySource.USER, null, now, now))
        service.markDone(TEST_USER, "back_stretch", back)

        service.undoDone(TEST_USER, "back_stretch", back)

        val entry = stretching()
        assertThat(entry).isNotNull
        assertThat(entry?.parts).isEmpty()
        assertThat(entry?.time).isEqualTo(LocalTime.of(7, 30))
    }

    @Test
    fun `a hand-made entry with other parts keeps them through done and undo`() {
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, null, listOf(BodyPart.KNEE_LEFT), EntrySource.USER, null, now, now))
        service.markDone(TEST_USER, "back_stretch", back)

        service.undoDone(TEST_USER, "back_stretch", back)

        assertThat(stretching()?.parts).containsExactly(BodyPart.KNEE_LEFT)
    }

    @Test
    fun `the part stays while another stretch for it is still done, and the entry goes with the last one`() {
        service.markDone(TEST_USER, "back_stretch", back)
        now = now.plusSeconds(60)
        service.markDone(TEST_USER, "back_stretch_2", back)

        service.undoDone(TEST_USER, "back_stretch", back)
        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK)

        service.undoDone(TEST_USER, "back_stretch_2", back)
        assertThat(stretching()).isNull()
        assertThat(done.rows).isEmpty()
    }

    @Test
    fun `undoing the exercise that created the entry hands the creator flag on, so the entry still goes with the last mark`() {
        service.markDone(TEST_USER, "back_stretch", back)
        now = now.plusSeconds(60)
        service.markDone(TEST_USER, "ham_stretch", BodyPart.HAMSTRING_INNER_LEFT.id)

        service.undoDone(TEST_USER, "back_stretch", back)
        assertThat(stretching()?.parts).containsExactly(BodyPart.HAMSTRING_INNER_LEFT)
        assertThat(doneRow("ham_stretch", BodyPart.HAMSTRING_INNER_LEFT.id)?.createdJournal).isTrue()

        service.undoDone(TEST_USER, "ham_stretch", BodyPart.HAMSTRING_INNER_LEFT.id)
        assertThat(stretching()).isNull()
    }

    @Test
    fun `undoing one part removes only that part from the entry`() {
        service.markDone(TEST_USER, "back_stretch", back)
        service.markDone(TEST_USER, "ham_stretch", BodyPart.HAMSTRING_INNER_LEFT.id)

        service.undoDone(TEST_USER, "ham_stretch", BodyPart.HAMSTRING_INNER_LEFT.id)

        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK)
    }

    @Test
    fun `a strength exercise is marked done without touching the journal, and its undo does not either`() {
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, null, listOf(BodyPart.KNEE_LEFT), EntrySource.USER, null, now, now))
        val before = stretching()

        service.markDone(TEST_USER, "back_strength", back)
        assertThat(doneRow("back_strength")?.createdJournal).isFalse()
        assertThat(stretching()).isEqualTo(before)

        service.undoDone(TEST_USER, "back_strength", back)
        assertThat(done.rows).isEmpty()
        assertThat(stretching()).isEqualTo(before)
    }

    @Test
    fun `a strength done on a day without an entry creates none`() {
        service.markDone(TEST_USER, "back_strength", back)

        assertThat(journal.entries).isEmpty()
    }

    @Test
    fun `undo with nothing to delete changes nothing`() {
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, null, listOf(BodyPart.LOWER_BACK), EntrySource.USER, null, now, now))
        val before = stretching()

        service.undoDone(TEST_USER, "back_stretch", back)

        assertThat(stretching()).isEqualTo(before)
    }

    @Test
    fun `an entry deleted and re-made by hand is not ours, undo of the old creator mark leaves it (P10)`() {
        service.markDone(TEST_USER, "back_stretch", back)
        journal.delete(TEST_USER, today, JournalItem.STRETCHING, now)
        now = now.plusSeconds(600)
        journal.upsert(TEST_USER, JournalEntry(today, JournalItem.STRETCHING, null, emptyList(), EntrySource.USER, null, now, now))

        service.undoDone(TEST_USER, "back_stretch", back)

        assertThat(stretching()).isNotNull
        assertThat(done.rows).isEmpty()
    }

    @Test
    fun `an entry deleted and re-made by a later mark belongs to that mark, not to the first one`() {
        service.markDone(TEST_USER, "back_stretch", back)
        journal.delete(TEST_USER, today, JournalItem.STRETCHING, now)
        now = now.plusSeconds(600)
        service.markDone(TEST_USER, "back_stretch_2", back)

        service.undoDone(TEST_USER, "back_stretch", back)
        assertThat(stretching()?.parts).containsExactly(BodyPart.LOWER_BACK)
        service.undoDone(TEST_USER, "back_stretch_2", back)

        assertThat(stretching()).isNull()
    }

    @Test
    fun `a photo is served through the library port, an unknown exercise, number or missing file is unknown`() {
        source.photos["ham_stretch" to 1] = byteArrayOf(1, 2, 3)

        assertThat(service.photo("ham_stretch", 1)).containsExactly(1, 2, 3)
        assertThatThrownBy { service.photo("ham_stretch", 0) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.photo("ham_stretch", 2) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.photo("ham_stretch", -1) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.photo("nope", 0) }.isInstanceOf(UnknownExerciseException::class.java)
    }

    @Test
    fun `yesterday's done mark does not count for today`() {
        done.upsert(TEST_USER, ExerciseDone(today.minusDays(1), "back_stretch", back, false, now))
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD))

        assertThat(service.suggestion(TEST_USER, back).spot?.exercises?.none { it.doneToday }).isTrue()
    }
}
