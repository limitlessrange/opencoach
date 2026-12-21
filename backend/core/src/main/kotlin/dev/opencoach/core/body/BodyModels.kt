package dev.opencoach.core.body

import dev.opencoach.core.model.BodyPart
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0009 section 2. Enum order = severity order (worst last), used by the call's COMPLAINT priority. */
enum class BodyKind { STIFF, SORE, PAIN }

enum class BodySeverity { MILD, MODERATE, BAD }

enum class BodyAnswer { BETTER, SAME, WORSE, GONE }

enum class BodySource { USER, CHECKIN }

/** One `body_log` row: a rating (kind + severity both set or both null) and/or an answer; at least one is set. */
data class BodyLogRow(
    val date: LocalDate,
    val part: BodyPart,
    val kind: BodyKind?,
    val severity: BodySeverity?,
    val answer: BodyAnswer?,
    val ratingTagActivityId: Long?,
    val answerTagActivityId: Long?,
    val source: BodySource,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** An activity with a non-null `type_key`, as tag options, auto-attribution and `onsetAfter` need it. */
data class BodyActivity(
    val id: Long,
    val typeKey: String,
    val name: String?,
    val startTime: Instant,
    val startTimeLocal: LocalDateTime,
)

enum class OnsetSource { AUTO, TAGGED }

data class OnsetCause(val activity: BodyActivity, val source: OnsetSource)

enum class BodyFlag { BAD_PAIN, PERSISTENT, WORSENING }

/** ADR 0009 section 7 `OpenPart`. */
data class OpenPart(
    val part: BodyPart,
    val kind: BodyKind,
    val severity: BodySeverity,
    val since: LocalDate,
    val lastEntryDate: LocalDate,
    val trend: BodyAnswer?,
    val source: BodySource,
    val flags: List<BodyFlag>,
    val onsetAfter: List<OnsetCause>,
)
