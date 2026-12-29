package dev.opencoach.core.energy

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** ADR 0034 section 20.5: answering a question, putting it aside, and taking either back. The clock stands on 2026-12-07 10:00Z, the zone is UTC. */
class EnergyQuestionAnswerTest {
    private val u = TEST_USER
    private val world = EnergyLogWorld()
    private val today = LocalDate.parse("2026-12-07")
    private val now = world.clock.instant()

    private fun question(date: LocalDate = today, status: QuestionStatus = QuestionStatus.OPEN, nothingAt: Instant? = null): UUID {
        val start = date.atTime(9, 0).toInstant(java.time.ZoneOffset.UTC)
        val stored = StoredQuestion(UUID.randomUUID(), date, QuestionKind.NAP, start, start.plusSeconds(2400), null, null, status)
        world.questionRepo.put(u, stored, nothingAt)
        return stored.id
    }

    private fun status(id: UUID) = world.questionRepo.find(u, id)?.question?.status

    private fun nothingAt(id: UUID) = world.questionRepo.find(u, id)?.nothingAt

    private fun answer(question: Any?, id: UUID = UUID.randomUUID(), at: String = "2026-12-07T09:00:00Z") = world.moments.save(u, id, world.momentInput(at = at, question = question))

    @Test
    fun `an activity that names a question answers it, whatever it was`() {
        for (id in listOf(question(), question(status = QuestionStatus.NOTHING, nothingAt = now), question(status = QuestionStatus.ANSWERED))) {
            val saved = answer(id.toString())

            assertThat(saved.question).isEqualTo(id)
            assertThat(saved.asked).isTrue()
            assertThat(status(id)).isEqualTo(QuestionStatus.ANSWERED)
        }
    }

    @Test
    fun `the answer is saved when the question is gone, unknown or another person's`() {
        val theirs = question()
        world.questionRepo.wipe(u)
        world.questionRepo.put(OTHER_USER, QF.stored(date = today).copy(id = theirs))

        for (id in listOf(theirs, UUID.randomUUID())) assertThat(answer(id.toString()).asked).isTrue()

        assertThat(world.momentRepo.all(u)).hasSize(2)
        assertThat(world.questionRepo.find(OTHER_USER, theirs)?.question?.status).isEqualTo(QuestionStatus.OPEN)
    }

    @Test
    fun `an edit that does not know the field keeps the question`() {
        val question = question()
        val id = UUID.randomUUID()
        answer(question.toString(), id)

        val edited = world.moments.save(u, id, world.momentInput(category = "REST", at = "2026-12-07T09:15:00Z"))

        assertThat(edited.question).isEqualTo(question)
        assertThat(world.momentRepo.find(u, id)?.asked).isTrue()
        assertThat(status(question)).isEqualTo(QuestionStatus.ANSWERED)
    }

    @Test
    fun `a question that is not a uuid is refused last`() {
        for (bad in listOf<Any>("morgen", 5, true, "")) {
            assertThatThrownBy { answer(bad) }.isInstanceOfSatisfying(InvalidMomentException::class.java) { assertThat(it.field).isEqualTo("question") }
        }
        assertThatThrownBy { world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "morgen", question = "morgen")) }
            .isInstanceOfSatisfying(InvalidMomentException::class.java) { assertThat(it.field).isEqualTo("at") }
        assertThatThrownBy { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = 99, question = "morgen")) }
            .isInstanceOfSatisfying(InvalidMomentException::class.java) { assertThat(it.field).isEqualTo("ownCategory") }
        assertThat(world.momentRepo.all(u)).isEmpty()
    }

    @Test
    fun `a question of two days ago can still be answered, with a moment on that date`() {
        val question = question(date = today.minusDays(2))

        assertThat(answer(question.toString(), at = "2026-12-05T09:10:00Z").localDate).isEqualTo(today.minusDays(2))
        assertThat(status(question)).isEqualTo(QuestionStatus.ANSWERED)
    }

    @Test
    fun `an older question, a moment on another date and an unknown question do not open an old date`() {
        val old = question(date = today.minusDays(3))
        val twoDays = question(date = today.minusDays(2))
        val yesterday = question(date = today.minusDays(1))
        val refused = listOf(
            old.toString() to "2026-12-04T09:10:00Z",
            twoDays.toString() to "2026-12-04T09:10:00Z",
            yesterday.toString() to "2026-12-05T09:10:00Z",
            UUID.randomUUID().toString() to "2026-12-05T09:10:00Z",
            null to "2026-12-05T09:10:00Z",
        )
        for ((question, at) in refused) {
            assertThatThrownBy { answer(question, at = at) }.isInstanceOfSatisfying(InvalidMomentException::class.java) { assertThat(it.field).isEqualTo("at") }
        }
        assertThat(listOf(old, twoDays, yesterday).map(::status)).containsOnly(QuestionStatus.OPEN)
    }

    @Test
    fun `nothing puts an open question of today and yesterday aside and changes no other`() {
        val open = listOf(question(), question(date = today.minusDays(1)))
        val answered = question(status = QuestionStatus.ANSWERED)
        val old = question(date = today.minusDays(2))

        for (id in open + answered + old + UUID.randomUUID()) world.questions.nothing(u, id)

        assertThat(open.map(::status)).containsOnly(QuestionStatus.NOTHING)
        assertThat(open.map(::nothingAt)).containsOnly(now)
        assertThat(status(answered)).isEqualTo(QuestionStatus.ANSWERED)
        assertThat(nothingAt(answered)).isNull()
        assertThat(status(old)).isEqualTo(QuestionStatus.OPEN)
    }

    @Test
    fun `taking nothing back reopens it, up to two days ago, and leaves an answer standing`() {
        val open = listOf(question(status = QuestionStatus.NOTHING, nothingAt = now), question(today.minusDays(2), QuestionStatus.NOTHING, now))
        val answered = question(status = QuestionStatus.ANSWERED, nothingAt = now)
        val old = question(today.minusDays(3), QuestionStatus.NOTHING, now)

        for (id in open + answered + old + UUID.randomUUID()) world.questions.undoNothing(u, id)

        assertThat(open.map(::status)).containsOnly(QuestionStatus.OPEN)
        assertThat((open + answered).map(::nothingAt)).containsOnlyNulls()
        assertThat(status(answered)).isEqualTo(QuestionStatus.ANSWERED)
        assertThat(status(old)).isEqualTo(QuestionStatus.NOTHING)
    }

    @Test
    fun `undoing an activity deletes that moment and reopens its question`() {
        val question = question()
        val id = UUID.randomUUID()
        answer(question.toString(), id)

        world.moments.delete(u, id, undo = true)

        assertThat(world.momentRepo.all(u)).isEmpty()
        assertThat(status(question)).isEqualTo(QuestionStatus.OPEN)
    }

    @Test
    fun `undoing an activity on a question somebody put aside goes back to put aside`() {
        val question = question(status = QuestionStatus.NOTHING, nothingAt = now)
        val id = UUID.randomUUID()
        answer(question.toString(), id)
        assertThat(status(question)).isEqualTo(QuestionStatus.ANSWERED)

        world.moments.delete(u, id, undo = true)

        assertThat(status(question)).isEqualTo(QuestionStatus.NOTHING)
        world.questions.undoNothing(u, question)
        assertThat(status(question)).isEqualTo(QuestionStatus.OPEN)
    }

    @Test
    fun `an undo on one device never removes the answer of another, in both orders`() {
        for (firstUndone in 0..1) {
            val question = question()
            val answers = List(2) { UUID.randomUUID().also { id -> answer(question.toString(), id) } }

            world.moments.delete(u, answers[firstUndone], undo = true)
            assertThat(status(question)).describedAs("the other device's answer stands").isEqualTo(QuestionStatus.ANSWERED)
            assertThat(world.momentRepo.find(u, answers[1 - firstUndone])).isNotNull()

            world.moments.delete(u, answers[1 - firstUndone], undo = true)
            assertThat(status(question)).isEqualTo(QuestionStatus.OPEN)
        }
    }

    @Test
    fun `an undo of an activity after nothing was taken back opens the question`() {
        val question = question()
        world.questions.nothing(u, question)
        val id = UUID.randomUUID()
        answer(question.toString(), id)
        world.questions.undoNothing(u, question)
        assertThat(status(question)).isEqualTo(QuestionStatus.ANSWERED)

        world.moments.delete(u, id, undo = true)

        assertThat(status(question)).isEqualTo(QuestionStatus.OPEN)
    }

    @Test
    fun `a plain delete leaves the question answered, and an undo of what is gone changes nothing`() {
        val question = question()
        val id = UUID.randomUUID()
        answer(question.toString(), id)

        world.moments.delete(u, id)
        world.moments.delete(u, id, undo = true)

        assertThat(world.momentRepo.all(u)).isEmpty()
        assertThat(status(question)).isEqualTo(QuestionStatus.ANSWERED)
    }

    @Test
    fun `every write takes the lock first and needs the consent`() {
        val none = EnergyLogWorld(consent = false)
        val question = UUID.randomUUID()

        for (write in listOf<() -> Unit>({ none.questions.nothing(u, question) }, { none.questions.undoNothing(u, question) })) {
            assertThatThrownBy { write() }.isInstanceOf(EnergyConsentRequiredException::class.java)
        }
        assertThat(none.questionRepo.locked).containsExactly(u, u)
    }
}
