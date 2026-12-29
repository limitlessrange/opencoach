package dev.opencoach.app.web

import dev.opencoach.core.insights.EffectGroup
import dev.opencoach.core.insights.Headline
import dev.opencoach.core.insights.InsightCard
import dev.opencoach.core.insights.InsightsResult
import dev.opencoach.core.insights.MetricEffect
import dev.opencoach.core.journal.JournalInsights
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0008 section 4. Web-only DTOs; enums by name, explicit `null` (the Jackson default; no NON_NULL), no prose (I6). */
data class InsightsResponse(
    val asOf: LocalDate,
    val minSessions: Int,
    val cards: List<InsightCardResponse>,
    val journal: JournalInsightsResponse,
)

data class InsightCardResponse(
    val id: String,
    val kind: String,
    val typeKey: String,
    val status: String,
    val strength: String?,
    val sampleSize: Int,
    val excludedOverlap: Int,
    val headline: HeadlineResponse?,
    val recoveredBy: String?,
    val groups: List<EffectGroupResponse>,
    val sessions: List<CardSessionResponse>,
    /** ADR 0008 amendment #337: true only on a CLEAR card whose link may also be the days of the week it falls on. */
    val fixedDays: Boolean,
)

data class HeadlineResponse(val metric: String, val delta: Double, val effectSd: Double, val valence: String?)
data class EffectGroupResponse(val key: String, val sessionCount: Int, val effects: List<MetricEffectResponse>)
data class MetricEffectResponse(val metric: String, val sampleSize: Int, val delta: Double?, val effectSd: Double?, val sameDirection: Int?)
data class CardSessionResponse(val id: Long, val startTimeLocal: LocalDateTime, val group: String?)

fun InsightsResult.toResponse(journal: JournalInsights) =
    InsightsResponse(asOf, minSessions, cards.map { it.toResponse() }, journal.toResponse())

fun InsightCard.toResponse() = InsightCardResponse(
    id = id,
    kind = kind.name,
    typeKey = typeKey,
    status = status.name,
    strength = strength?.name,
    sampleSize = sampleSize,
    excludedOverlap = excludedOverlap,
    headline = headline?.toResponse(),
    recoveredBy = recoveredBy?.name,
    groups = groups.map { it.toResponse() },
    sessions = sessions.map { CardSessionResponse(it.id, it.startTimeLocal, it.group?.name) },
    fixedDays = fixedDays,
)

private fun Headline.toResponse() = HeadlineResponse(metric.name, delta, effectSd, valence?.name)

private fun EffectGroup.toResponse() = EffectGroupResponse(key.name, sessionCount, effects.map { it.toResponse() })

private fun MetricEffect.toResponse() = MetricEffectResponse(metric.name, sampleSize, delta, effectSd, sameDirection)
