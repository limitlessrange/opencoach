package dev.opencoach.core.body

import dev.opencoach.core.model.BodyPart
import java.time.LocalDate

enum class HealingState { NEW, IMPROVING, ON_TRACK, UNCHANGED, WORSE, SLOWER_THAN_USUAL, NEARLY_GONE }

/** How long the person's earlier episodes of a kind lasted, in days (ADR 0014 S15). */
data class Usual(val low: Int, val median: Int, val high: Int, val episodes: Int)

data class SpotDay(val date: LocalDate, val severity: BodySeverity?, val answer: BodyAnswer?)

/** One open spot of the body as [HealingRules] reads it from the log (ADR 0014 S13). */
data class Spot(
    val part: BodyPart,
    val kind: BodyKind,
    val severity: BodySeverity,
    val onsetSeverity: BodySeverity,
    val since: LocalDate,
    val day: Int,
    val lastEntryDate: LocalDate,
    val trend: BodyAnswer?,
    val healingState: HealingState,
    val usual: Usual?,
    val earlierEpisodes: Int,
    val answeredToday: Boolean,
    val days: List<SpotDay>,
    val flags: List<BodyFlag>,
)
