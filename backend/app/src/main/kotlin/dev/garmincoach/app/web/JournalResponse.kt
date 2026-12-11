package dev.garmincoach.app.web

import dev.garmincoach.core.journal.HeartRateContext
import dev.garmincoach.core.journal.Journal
import dev.garmincoach.core.journal.JournalCard
import dev.garmincoach.core.journal.JournalDay
import dev.garmincoach.core.journal.JournalEffectGroup
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalHeadline
import dev.garmincoach.core.journal.JournalInsights
import dev.garmincoach.core.journal.JournalMetricEffect
import dev.garmincoach.core.journal.Moment
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** ADR 0010 section 7. Web-only DTOs; enums by name, explicit `null`, local datetimes without offset. */
data class JournalEntryResponse(
    val date: LocalDate,
    val item: String,
    /** "HH:mm" or null. */
    val time: String?,
    val parts: List<String>,
    val source: String,
    val momentId: String?,
    val updatedAt: Instant,
)

data class JournalDayResponse(val date: LocalDate, val entries: List<JournalEntryResponse>)

data class MomentHeartRateResponse(val mean: Int, val usual: Double, val delta: Double)

data class MomentResponse(
    val id: String,
    val date: LocalDate,
    val kind: String,
    val eventType: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val durationMinutes: Int,
    val bodyBatteryImpact: Int,
    val heartRate: MomentHeartRateResponse?,
    val labelOptions: List<String>,
)

data class JournalResponse(val today: JournalDayResponse, val yesterday: JournalDayResponse, val moments: List<MomentResponse>)

data class JournalInsightsResponse(val minDays: Int, val startedOn: LocalDate?, val cards: List<JournalCardResponse>)

data class JournalCardResponse(
    val id: String,
    val item: String,
    val status: String,
    val strength: String?,
    val sampleSize: Int,
    val alsoWorkoutDays: Int,
    val headline: JournalHeadlineResponse?,
    val groups: List<JournalEffectGroupResponse>,
    val days: List<LocalDate>,
)

data class JournalHeadlineResponse(val metric: String, val delta: Double, val effectSd: Double, val valence: String?)

data class JournalEffectGroupResponse(val key: String, val dayCount: Int, val effects: List<JournalMetricEffectResponse>)

data class JournalMetricEffectResponse(val metric: String, val sampleSize: Int, val delta: Double?, val effectSd: Double?, val sameDirection: Int?)

private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun Journal.toResponse() = JournalResponse(today.toResponse(), yesterday.toResponse(), moments.map { it.toResponse() })

private fun JournalDay.toResponse() = JournalDayResponse(date, entries.map { it.toResponse() })

private fun JournalEntry.toResponse() = JournalEntryResponse(
    date, item.name, time?.format(HH_MM), parts.map { it.id }, source.name, momentId, updatedAt,
)

private fun HeartRateContext.toResponse() = MomentHeartRateResponse(mean, usual, delta)

private fun Moment.toResponse() = MomentResponse(
    id, date, kind.name, eventType, start, end, durationMinutes, bodyBatteryImpact, heartRate?.toResponse(),
    labelOptions.map { it.name },
)

fun JournalInsights.toResponse() = JournalInsightsResponse(minDays, startedOn, cards.map { it.toResponse() })

private fun JournalCard.toResponse() = JournalCardResponse(
    id, item.name, status.name, strength?.name, sampleSize, alsoWorkoutDays, headline?.toResponse(),
    groups.map { it.toResponse() }, days,
)

private fun JournalHeadline.toResponse() = JournalHeadlineResponse(metric.name, delta, effectSd, valence?.name)

private fun JournalEffectGroup.toResponse() = JournalEffectGroupResponse(key.name, dayCount, effects.map { it.toResponse() })

private fun JournalMetricEffect.toResponse() = JournalMetricEffectResponse(metric.name, sampleSize, delta, effectSd, sameDirection)
