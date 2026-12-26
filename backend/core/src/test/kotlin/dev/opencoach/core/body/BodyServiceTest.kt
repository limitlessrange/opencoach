package dev.opencoach.core.body

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.model.BodyPart
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** ADR 0009 section 2: onset cause, tag options and the writes. */
class BodyServiceTest {
    private val repo = FakeBodyLogRepository()
    private val clock = Clock.fixed(EPOCH_NOW, ZoneOffset.UTC)
    private val service = BodyService(repo, clock, ZoneOffset.UTC, FakeJournalRepository())

    private fun put(vararg rows: BodyLogRow) = rows.forEach { repo.upsert(TEST_USER, it) }

    @Test
    fun `today is the date in the configured zone`() {
        val late = Clock.fixed(Instant.parse("2026-11-20T23:30:00Z"), ZoneOffset.UTC)
        assertThat(BodyService(repo, late, java.time.ZoneId.of("Pacific/Auckland"), FakeJournalRepository()).today()).isEqualTo(day("2026-11-21"))
    }

    // --- body() ---

    @Test
    fun `body lists open parts, today's entries and follow-ups in catalogue order`() {
        put(
            rating("2026-11-19", BodyPart.KNEE_LEFT), rating("2026-11-19", BodyPart.NECK_BACK),
            rating("2026-11-20", BodyPart.ABS, BodyKind.STIFF, BodySeverity.MILD),
        )
        val body = service.body(TEST_USER)
        assertThat(body.open.map { it.part }).containsExactly(BodyPart.NECK_BACK, BodyPart.ABS, BodyPart.KNEE_LEFT)
        assertThat(body.today.map { it.part }).containsExactly(BodyPart.ABS)
        assertThat(body.followUps.map { it.part }).containsExactly(BodyPart.NECK_BACK, BodyPart.KNEE_LEFT)
        assertThat(body.followUps[0].last).isEqualTo(LastRating(day("2026-11-19"), BodyKind.SORE, BodySeverity.MODERATE))
        assertThat(body.followUps[0].since).isEqualTo(day("2026-11-19"))
    }

    @Test
    fun `body reads a shared onset day once and returns the same causes for every part`() {
        repo.activities += activity(7, "running", "2026-11-18T18:00:00")
        put(rating("2026-11-19", BodyPart.KNEE_LEFT), rating("2026-11-19", BodyPart.NECK_BACK))
        val dayReads = mutableListOf<Pair<java.time.LocalDate, java.time.LocalDate>>()
        val counting = object : dev.opencoach.core.body.port.BodyLogRepository by repo {
            override fun activitiesByLocalDate(userId: dev.opencoach.core.model.UserId, from: java.time.LocalDate, to: java.time.LocalDate) =
                repo.activitiesByLocalDate(TEST_USER, from, to).also { dayReads += from to to }
        }
        val body = BodyService(counting, clock, ZoneOffset.UTC, FakeJournalRepository()).body(TEST_USER)

        val causes = body.open.map { it.onsetAfter } + body.followUps.map { it.onsetAfter }
        assertThat(causes).hasSize(4).allMatch { it == causes[0] }
        assertThat(causes[0].map { it.activity.id }).containsExactly(7L)
        assertThat(dayReads.count { it == day("2026-11-18") to day("2026-11-18") }).isEqualTo(1)
    }

    @Test
    fun `a part answered today is open but no longer a follow-up`() {
        put(rating("2026-11-19"), answer("2026-11-20", BodyAnswer.BETTER))
        val body = service.body(TEST_USER)
        assertThat(body.open.single().trend).isEqualTo(BodyAnswer.BETTER)
        assertThat(body.followUps).isEmpty()
        assertThat(body.today.single().answer).isEqualTo(BodyAnswer.BETTER)
    }

    @Test
    fun `open part carries source of the onset row and flags`() {
        put(bodyRow("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.BAD, source = BodySource.CHECKIN))
        val open = service.body(TEST_USER).open.single()
        assertThat(open.source).isEqualTo(BodySource.CHECKIN)
        assertThat(open.flags).containsExactly(BodyFlag.BAD_PAIN)
    }

    // --- onset cause ---

    @Test
    fun `onsetAfter is AUTO with the activities of the day before the onset, newest first`() {
        repo.activities += listOf(
            activity(1, "run", "2026-11-18T07:00:00"), activity(2, "basketball", "2026-11-18T19:00:00", "Basketball"),
            activity(3, "run", "2026-11-19T07:00:00"), activity(4, "run", "2026-11-17T07:00:00"),
        )
        put(rating("2026-11-19"))
        val cause = service.body(TEST_USER).open.single().onsetAfter
        assertThat(cause.map { it.activity.id }).containsExactly(2L, 1L)
        assertThat(cause.map { it.source }.distinct()).containsExactly(OnsetSource.AUTO)
    }

    @Test
    fun `onsetAfter is the tagged activity alone when the onset rating has a tag`() {
        repo.activities += listOf(activity(1, "run", "2026-11-18T07:00:00"), activity(9, "tennis", "2026-11-16T07:00:00"))
        put(rating("2026-11-19", tag = 9))
        assertThat(service.body(TEST_USER).open.single().onsetAfter.map { it.activity.id to it.source })
            .containsExactly(9L to OnsetSource.TAGGED)
    }

    @Test
    fun `onsetAfter uses the onset row, not a later rating's tag`() {
        repo.activities += listOf(activity(1, "run", "2026-11-18T07:00:00"), activity(9, "tennis", "2026-11-18T09:00:00"))
        put(rating("2026-11-19"), rating("2026-11-20", tag = 9))
        assertThat(service.body(TEST_USER).open.single().onsetAfter.map { it.source }.distinct()).containsExactly(OnsetSource.AUTO)
    }

    @Test
    fun `onsetAfter is empty when there is no activity the day before`() {
        put(rating("2026-11-19"))
        assertThat(service.body(TEST_USER).open.single().onsetAfter).isEmpty()
    }

    @Test
    fun `onsetAfter is empty, not AUTO, when the onset tag's activity is unknown`() {
        repo.activities += activity(1, "run", "2026-11-18T07:00:00")
        put(rating("2026-11-19", tag = 404))
        assertThat(service.body(TEST_USER).open.single().onsetAfter).isEmpty()
    }

    // --- one clock read per request (B19) ---

    /** Every `instant()` call moves the clock one second on, starting just before local midnight. */
    private class TickingClock(private var next: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?): Clock = this
        override fun instant(): Instant = next.also { next = next.plusSeconds(1) }
    }

    @Test
    fun `a write spanning local midnight evaluates the clock once and answers for that day`() {
        val ticking = TickingClock(Instant.parse("2026-11-20T23:59:59Z"))
        val body = BodyService(repo, ticking, ZoneOffset.UTC, FakeJournalRepository()).putRating(TEST_USER, BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MILD)

        assertThat(repo.all(TEST_USER).map { it.date }).containsExactly(day("2026-11-20"))
        assertThat(body.today.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
        assertThat(body.open.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
    }

    @Test
    fun `deleteRating and putAnswer evaluate the clock once`() {
        put(rating("2026-11-19"), rating("2026-11-20", BodyPart.ABS))
        val delete = BodyService(repo, TickingClock(Instant.parse("2026-11-20T23:59:59Z")), ZoneOffset.UTC, FakeJournalRepository())
            .deleteRating(TEST_USER, BodyPart.ABS)
        assertThat(delete.open.map { it.part }).containsExactly(BodyPart.LOWER_BACK)

        val answer = BodyService(repo, TickingClock(Instant.parse("2026-11-20T23:59:59Z")), ZoneOffset.UTC, FakeJournalRepository())
            .putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.SAME)
        assertThat(answer.today.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
    }

    // --- tag options ---

    @Test
    fun `tag options cover D-2 to D, started before now, newest first`() {
        repo.activities += listOf(
            activity(1, "run", "2026-11-18T01:00:00"), activity(2, "run", "2026-11-17T23:59:00"),
            activity(3, "ride", "2026-11-20T09:00:00", "Ride"), activity(4, "walk", "2026-11-20T10:30:00"),
            activity(5, "walk", "2026-11-18T08:00:00"),
        )
        assertThat(service.body(TEST_USER).tagOptions.map { it.activityId }).containsExactly(3L, 5L, 1L)
        assertThat(service.body(TEST_USER).tagOptions[0].name).isEqualTo("Ride")
    }

    @Test
    fun `tag options are limited to the six newest`() {
        for (i in 1..8) repo.activities += activity(i.toLong(), "run", "2026-11-19T0$i:00:00")
        assertThat(service.tagOptions(TEST_USER).map { it.activityId }).containsExactly(8L, 7L, 6L, 5L, 4L, 3L)
    }

    @Test
    fun `putRating rejects a tag that is not a tag option with a fixed message`() {
        repo.activities += activity(1, "run", "2026-11-10T07:00:00")
        assertThatThrownBy { service.putRating(TEST_USER, BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MILD, 1) }
            .isInstanceOf(InvalidBodyEntryException::class.java)
            .hasMessage("tagActivityId is not one of today's tag options")
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `putAnswer rejects a tag that is not a tag option`() {
        put(rating("2026-11-19"))
        assertThatThrownBy { service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.WORSE, 42) }
            .isInstanceOf(InvalidBodyEntryException::class.java)
    }

    // --- writes ---

    @Test
    fun `putRating writes today's row with USER source and a second-truncated timestamp`() {
        repo.activities += activity(1, "run", "2026-11-19T07:00:00")
        val body = service.putRating(TEST_USER, BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.MILD, 1)
        val row = repo.find(TEST_USER, day("2026-11-20"), BodyPart.LOWER_BACK).orFail()
        assertThat(row.kind).isEqualTo(BodyKind.PAIN)
        assertThat(row.ratingTagActivityId).isEqualTo(1L)
        assertThat(row.source).isEqualTo(BodySource.USER)
        assertThat(row.updatedAt).isEqualTo(Instant.parse("2026-11-20T10:00:00Z"))
        assertThat(body.today.single().part).isEqualTo(BodyPart.LOWER_BACK)
    }

    @Test
    fun `putRating keeps today's answer and replaces an earlier rating`() {
        put(rating("2026-11-19"), bodyRow("2026-11-20", kind = BodyKind.SORE, severity = BodySeverity.MILD, answer = BodyAnswer.SAME, answerTag = null))
        service.putRating(TEST_USER, BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.BAD)
        val row = repo.find(TEST_USER, day("2026-11-20"), BodyPart.LOWER_BACK).orFail()
        assertThat(row.answer).isEqualTo(BodyAnswer.SAME)
        assertThat(row.kind).isEqualTo(BodyKind.PAIN)
    }

    @Test
    fun `deleteRating without a rating throws NoBodyEntryException`() {
        assertThatThrownBy { service.deleteRating(TEST_USER, BodyPart.LOWER_BACK) }
            .isInstanceOf(NoBodyEntryException::class.java).hasMessage("No rating for this part today")
        put(rating("2026-11-19"), answer("2026-11-20", BodyAnswer.SAME))
        assertThatThrownBy { service.deleteRating(TEST_USER, BodyPart.LOWER_BACK) }.isInstanceOf(NoBodyEntryException::class.java)
    }

    @Test
    fun `deleteRating removes a row that has no answer`() {
        put(rating("2026-11-20"))
        service.deleteRating(TEST_USER, BodyPart.LOWER_BACK)
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `deleteRating keeps the answer and clears the rating and its tag`() {
        repo.activities += activity(1, "run", "2026-11-19T07:00:00")
        put(rating("2026-11-19"), bodyRow("2026-11-20", kind = BodyKind.SORE, severity = BodySeverity.MILD, answer = BodyAnswer.WORSE, ratingTag = 1, answerTag = 1))
        service.deleteRating(TEST_USER, BodyPart.LOWER_BACK)
        val row = repo.find(TEST_USER, day("2026-11-20"), BodyPart.LOWER_BACK).orFail()
        assertThat(row.kind).isNull()
        assertThat(row.severity).isNull()
        assertThat(row.ratingTagActivityId).isNull()
        assertThat(row.answer).isEqualTo(BodyAnswer.WORSE)
        assertThat(row.answerTagActivityId).isEqualTo(1L)
    }

    @Test
    fun `putAnswer without an open episode before today throws NoFollowUpException`() {
        assertThatThrownBy { service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.BETTER) }
            .isInstanceOf(NoFollowUpException::class.java).hasMessage("This part has no follow-up today")
        put(rating("2026-11-20"))
        assertThatThrownBy { service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.BETTER) }.isInstanceOf(NoFollowUpException::class.java)
        put(rating("2026-11-01", BodyPart.ABS))
        assertThatThrownBy { service.putAnswer(TEST_USER, BodyPart.ABS, BodyAnswer.BETTER) }.isInstanceOf(NoFollowUpException::class.java)
    }

    @Test
    fun `putAnswer stores the answer, keeps today's rating, and can be changed all day`() {
        repo.activities += activity(1, "run", "2026-11-19T07:00:00")
        put(rating("2026-11-19"), rating("2026-11-20"))
        service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.WORSE, 1)
        val body = service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.BETTER)
        val row = repo.find(TEST_USER, day("2026-11-20"), BodyPart.LOWER_BACK).orFail()
        assertThat(row.answer).isEqualTo(BodyAnswer.BETTER)
        assertThat(row.answerTagActivityId).isNull()
        assertThat(row.kind).isEqualTo(BodyKind.SORE)
        assertThat(row.source).isEqualTo(BodySource.USER)
        assertThat(body.followUps).isEmpty()
    }

    @Test
    fun `putAnswer GONE closes the part`() {
        put(rating("2026-11-19"))
        assertThat(service.putAnswer(TEST_USER, BodyPart.LOWER_BACK, BodyAnswer.GONE).open).isEmpty()
    }
}
