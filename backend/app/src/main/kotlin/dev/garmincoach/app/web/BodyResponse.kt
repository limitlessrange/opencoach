package dev.garmincoach.app.web

import dev.garmincoach.core.body.Body
import dev.garmincoach.core.body.FollowUp
import dev.garmincoach.core.body.OnsetCause
import dev.garmincoach.core.body.OpenPart
import dev.garmincoach.core.body.TagOption
import dev.garmincoach.core.body.TodayEntry
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0009 section 7 shared shapes. Web-only DTOs; nulls are explicit `null`, enums by name, part ids = catalogue ids. */
data class BodyResponse(
    val open: List<OpenPartResponse>,
    val today: List<TodayEntryResponse>,
    val followUps: List<FollowUpResponse>,
    val tagOptions: List<TagOptionResponse>,
)

data class OnsetCauseResponse(
    val activityId: Long,
    val typeKey: String,
    val name: String?,
    val startTimeLocal: LocalDateTime,
    val source: String,
)

data class OpenPartResponse(
    val part: String,
    val kind: String,
    val severity: String,
    val since: LocalDate,
    val lastEntryDate: LocalDate,
    val trend: String?,
    val source: String,
    val flags: List<String>,
    val onsetAfter: List<OnsetCauseResponse>,
)

data class TodayEntryResponse(
    val part: String,
    val kind: String?,
    val severity: String?,
    val answer: String?,
    val ratingTagActivityId: Long?,
    val answerTagActivityId: Long?,
    val updatedAt: Instant,
)

data class LastRatingResponse(val date: LocalDate, val kind: String, val severity: String)

data class FollowUpResponse(
    val part: String,
    val last: LastRatingResponse,
    val onsetAfter: List<OnsetCauseResponse>,
    val since: LocalDate,
)

data class TagOptionResponse(val activityId: Long, val typeKey: String, val name: String?, val startTimeLocal: LocalDateTime)

fun Body.toResponse() = BodyResponse(
    open = open.map { it.toResponse() },
    today = today.map { it.toResponse() },
    followUps = followUps.map { it.toResponse() },
    tagOptions = tagOptions.map { it.toResponse() },
)

private fun OnsetCause.toResponse() = OnsetCauseResponse(activity.id, activity.typeKey, activity.name, activity.startTimeLocal, source.name)

fun OpenPart.toResponse() = OpenPartResponse(
    part.id, kind.name, severity.name, since, lastEntryDate, trend?.name, source.name, flags.map { it.name },
    onsetAfter.map { it.toResponse() },
)

fun TodayEntry.toResponse() = TodayEntryResponse(
    part.id, kind?.name, severity?.name, answer?.name, ratingTagActivityId, answerTagActivityId, updatedAt,
)

private fun FollowUp.toResponse() = FollowUpResponse(
    part.id, LastRatingResponse(last.date, last.kind.name, last.severity.name), onsetAfter.map { it.toResponse() }, since,
)

private fun TagOption.toResponse() = TagOptionResponse(activityId, typeKey, name, startTimeLocal)
