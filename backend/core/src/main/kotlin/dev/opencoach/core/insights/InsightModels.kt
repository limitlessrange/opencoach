package dev.opencoach.core.insights

import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import java.time.LocalDate
import java.time.LocalDateTime

enum class CardKind { TYPE, RECOVERY, TIME_OF_DAY, BACK_TO_BACK }
enum class CardStatus { OK, NOT_ENOUGH_DATA }
enum class RecoveredBy { MORNING_1, MORNING_2, NOT_WITHIN_2 }
enum class GroupKey { ALL, MORNING_1, MORNING_2, MORNING, EVENING, BACK_TO_BACK, SINGLE }

/** [delta] and [effectSd] are rounded to 1 decimal (HALF_UP); all three nullable fields are null when [sampleSize] < 5. */
data class MetricEffect(
    val metric: EffectMetric,
    val sampleSize: Int,
    val delta: Double?,
    val effectSd: Double?,
    val sameDirection: Int?,
)

data class EffectGroup(val key: GroupKey, val sessionCount: Int, val effects: List<MetricEffect>)

data class Headline(val metric: EffectMetric, val delta: Double, val effectSd: Double, val valence: Valence?)

data class CardSession(val id: Long, val startTimeLocal: LocalDateTime, val group: GroupKey?)

data class InsightCard(
    /** `"<kind>:<typeKey>"`. */
    val id: String,
    val kind: CardKind,
    val typeKey: String,
    val status: CardStatus,
    val strength: Strength?,
    val sampleSize: Int,
    val excludedOverlap: Int,
    val headline: Headline?,
    val recoveredBy: RecoveredBy?,
    val groups: List<EffectGroup>,
    /** Eligible sessions behind the card, newest first. */
    val sessions: List<CardSession>,
    /** ADR 0008 amendment #337 point 5: only on a CLEAR card, when its headline metric falls on fixed weekdays, so it may also be those days. */
    val fixedDays: Boolean,
)

/**
 * ADR 0014 S12a: one session behind a card's headline metric. [delta] (1 decimal) and [z] (2 decimals) are rounded
 * from [exactDelta]/[exactZ], the unrounded values the card means are computed from.
 */
data class EffectPoint(
    val activityId: Long,
    val startTimeLocal: LocalDateTime,
    val morning: LocalDate,
    val group: GroupKey,
    val delta: Double,
    val z: Double,
    val exactDelta: Double,
    val exactZ: Double,
)

/** The ranked cards plus the per-session points of any of them (ADR 0014 S12a). */
class InsightsEvaluation internal constructor(
    val result: InsightsResult,
    private val pointsOf: (InsightCard) -> List<EffectPoint>,
    /** The series the cards were computed from; null when there were no typed sessions and nothing was read. */
    internal val series: EffectSeries? = null,
) {
    /** Oldest first; empty for a card kind without points (RECOVERY, BACK_TO_BACK) or without a headline. */
    fun sessionPoints(card: InsightCard): List<EffectPoint> = pointsOf(card)
}

data class InsightsResult(val asOf: LocalDate, val minSessions: Int, val cards: List<InsightCard>)
