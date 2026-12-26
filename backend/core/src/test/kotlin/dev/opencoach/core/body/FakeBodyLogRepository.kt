package dev.opencoach.core.body

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class FakeBodyLogRepository : BodyLogRepository {
    private val rowsByUser = mutableMapOf<UserId, MutableMap<Pair<LocalDate, BodyPart>, BodyLogRow>>()
    private val activitiesByUser = mutableMapOf<UserId, MutableList<BodyActivity>>()

    fun rowsOf(userId: UserId) = rowsByUser.getOrPut(userId) { mutableMapOf() }
    fun activitiesOf(userId: UserId) = activitiesByUser.getOrPut(userId) { mutableListOf() }

    /** The rows and activities of [TEST_USER]. */
    val rows: MutableMap<Pair<LocalDate, BodyPart>, BodyLogRow> get() = rowsOf(TEST_USER)
    val activities: MutableList<BodyActivity> get() = activitiesOf(TEST_USER)

    override fun all(userId: UserId) = rowsOf(userId).values.sortedWith(compareBy({ it.date }, { it.part.ordinal }))
    override fun find(userId: UserId, date: LocalDate, part: BodyPart) = rowsOf(userId)[date to part]
    override fun upsert(userId: UserId, row: BodyLogRow) {
        val first = rowsOf(userId)[row.date to row.part]?.createdAt ?: row.createdAt
        rowsOf(userId)[row.date to row.part] = row.copy(createdAt = first)
    }
    override fun delete(userId: UserId, date: LocalDate, part: BodyPart) {
        rowsOf(userId).remove(date to part)
    }
    override fun activitiesByLocalDate(userId: UserId, from: LocalDate, to: LocalDate) =
        activitiesOf(userId).filter { it.startTimeLocal.toLocalDate() in from..to }.sortedByDescending { it.startTime }
    override fun activity(userId: UserId, id: Long) = activitiesOf(userId).firstOrNull { it.id == id }
}

val EPOCH_NOW: Instant = Instant.parse("2026-11-20T10:00:00.789Z")

fun day(s: String): LocalDate = LocalDate.parse(s)

fun bodyRow(
    date: String,
    part: BodyPart = BodyPart.LOWER_BACK,
    kind: BodyKind? = null,
    severity: BodySeverity? = null,
    answer: BodyAnswer? = null,
    ratingTag: Long? = null,
    answerTag: Long? = null,
    source: BodySource = BodySource.USER,
) = BodyLogRow(day(date), part, kind, severity, answer, ratingTag, answerTag, source, EPOCH_NOW, EPOCH_NOW)

fun rating(date: String, part: BodyPart = BodyPart.LOWER_BACK, kind: BodyKind = BodyKind.SORE, severity: BodySeverity = BodySeverity.MODERATE, tag: Long? = null) =
    bodyRow(date, part, kind, severity, ratingTag = tag)

fun answer(date: String, answer: BodyAnswer, part: BodyPart = BodyPart.LOWER_BACK, tag: Long? = null) =
    bodyRow(date, part, answer = answer, answerTag = tag)

fun activity(id: Long, typeKey: String, local: String, name: String? = null): BodyActivity {
    val t = LocalDateTime.parse(local)
    return BodyActivity(id, typeKey, name, t.toInstant(ZoneOffset.UTC), t)
}

/** Test helper in place of `!!`: fails with a clear message when the value is missing. */
fun <T : Any> T?.orFail(): T = checkNotNull(this) { "expected a value but was null" }
