package dev.opencoach.core.body

import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalGroup
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.model.BodyPart
import java.time.LocalDate

enum class PatternStatus { OK, NOT_ENOUGH_DATA }

enum class PatternDirection { WORSE, BETTER, NO_PATTERN }

/**
 * `worse`/`better`: a pattern's typeKey, [PainPatterns.NO_WORKOUT] for the typeKey-null pattern,
 * `"JOURNAL:<ITEM>"` for a journal pattern (ADR 0010 section 6), null = no headline.
 */
data class PartHeadline(val worse: String?, val better: String?)

data class OtherDays(val n: Int, val worse: Int, val same: Int, val better: Int)

/** [outcome] is WORSE, SAME or BETTER; [activityId] only when [source] is TAGGED. */
data class PatternObservation(val date: LocalDate, val outcome: BodyAnswer, val source: OnsetSource, val activityId: Long?)

data class PainPattern(
    val typeKey: String?,
    /** ADR 0010 section 6: set for a journal pattern (then [typeKey] is null), null for every workout pattern. */
    val journalItem: JournalItem? = null,
    val status: PatternStatus,
    val direction: PatternDirection?,
    val n: Int,
    val worse: Int,
    val same: Int,
    val better: Int,
    val tagged: Int,
    val auto: Int,
    val otherDays: OtherDays,
    val observations: List<PatternObservation>,
)

data class PartPatterns(
    val part: BodyPart,
    val open: Boolean,
    val observations: Int,
    val headline: PartHeadline,
    val patterns: List<PainPattern>,
)

/** ADR 0009 section 4, pure. */
data class PainPatterns(val minObservations: Int, val parts: List<PartPatterns>) {
    companion object {
        const val MIN_OBSERVATIONS = 5
        const val NO_WORKOUT = "NO_WORKOUT"
        private const val MAX_OBSERVATIONS = 10

        /**
         * [rows] all body log rows (any order). [activitiesOn] = activities with a type_key whose local start date is
         * the argument; [activity] resolves a tag (null when unknown or without type_key: then not attributed).
         * [journalOn] = the journal entries of the argument date (ADR 0010 section 6); only RECOVERY_CARE entries of
         * D - 1 attribute AUTO observations.
         */
        fun of(
            rows: List<BodyLogRow>,
            today: LocalDate,
            activitiesOn: (LocalDate) -> List<BodyActivity>,
            activity: (Long) -> BodyActivity?,
            journalOn: (LocalDate) -> List<JournalEntry>,
        ): PainPatterns {
            val byPart = rows.sortedBy { it.date }.groupBy { it.part }
            val parts = BodyPart.entries.mapNotNull { part ->
                val rowsOfPart = byPart[part] ?: return@mapNotNull null
                val episodes = BodyEpisodes.of(rowsOfPart, today)
                if (episodes.observations.isEmpty()) return@mapNotNull null
                val attributed = episodes.observations.map { attribute(it, part, activitiesOn, activity, journalOn) }
                val patterns = patternsOf(attributed)
                val headline = PartHeadline(
                    worse = headline(patterns, PatternDirection.WORSE),
                    better = headline(patterns, PatternDirection.BETTER),
                )
                PartPatterns(part, episodes.openToday != null, attributed.size, headline, patterns)
            }
            val ordered = parts.sortedWith(
                compareBy<PartPatterns> { if (it.open) 0 else 1 }
                    .thenBy { if (it.headline.worse != null || it.headline.better != null) 0 else 1 }
                    .thenByDescending { it.observations }
                    .thenBy { it.part.ordinal },
            )
            return PainPatterns(MIN_OBSERVATIONS, ordered)
        }

        /** [types] = distinct attributed typeKeys (null = no workout); empty = not attributed. */
        private class Attributed(
            val raw: RawObservation,
            val types: List<String?>,
            val source: OnsetSource,
            /** Journal items attributed (ADR 0010 section 6); always empty for TAGGED. */
            val items: List<JournalItem> = emptyList(),
        )

        private fun attribute(
            rawObservation: RawObservation,
            part: BodyPart,
            activitiesOn: (LocalDate) -> List<BodyActivity>,
            activity: (Long) -> BodyActivity?,
            journalOn: (LocalDate) -> List<JournalEntry>,
        ): Attributed {
            val tag = rawObservation.tagActivityId
            // GONE counts as BETTER (section 4).
            val raw = rawObservation.takeIf { it.outcome != BodyAnswer.GONE } ?: rawObservation.copy(outcome = BodyAnswer.BETTER)
            if (tag != null) {
                return Attributed(raw, listOfNotNull(activity(tag)?.typeKey), OnsetSource.TAGGED)
            }
            val keys = activitiesOn(raw.date.minusDays(1)).map { it.typeKey }.distinct()
            val items = journalOn(raw.date.minusDays(1))
                .filter { it.item.group == JournalGroup.RECOVERY_CARE && (it.parts.isEmpty() || part in it.parts) }
                .map { it.item }.distinct().sortedBy { it.ordinal }
            return Attributed(raw, keys.ifEmpty { listOf(null) }, OnsetSource.AUTO, items)
        }

        /** The ADR 0009 order over all patterns; ties go to workout patterns first, then journal patterns in catalogue order (ADR 0010 section 6). */
        private fun patternsOf(all: List<Attributed>): List<PainPattern> {
            val keys = all.flatMap { it.types }.distinct()
            val workout = keys.map { key -> patternOf(all, key, null) { key in it.types } }
            val journal = all.flatMap { it.items }.distinct().sortedBy { it.ordinal }
                .map { item -> patternOf(all, null, item) { item in it.items } }
            return (workout + journal).sortedWith(patternOrder) // stable: equal rank keeps workout first, then catalogue order
        }

        private fun patternOf(all: List<Attributed>, key: String?, journalItem: JournalItem?, attributed: (Attributed) -> Boolean): PainPattern {
            val mine = all.filter(attributed)
            val others = all.filterNot(attributed)
            val n = mine.size
            val worse = mine.count { it.raw.outcome == BodyAnswer.WORSE }
            val better = mine.count { it.raw.outcome == BodyAnswer.BETTER }
            val other = OtherDays(
                others.size,
                others.count { it.raw.outcome == BodyAnswer.WORSE },
                others.count { it.raw.outcome == BodyAnswer.SAME },
                others.count { it.raw.outcome == BodyAnswer.BETTER },
            )
            val ok = n >= MIN_OBSERVATIONS
            return PainPattern(
                typeKey = key,
                journalItem = journalItem,
                status = if (ok) PatternStatus.OK else PatternStatus.NOT_ENOUGH_DATA,
                direction = if (ok) direction(n, worse, better, other) else null,
                n = n,
                worse = worse,
                same = mine.count { it.raw.outcome == BodyAnswer.SAME },
                better = better,
                tagged = mine.count { it.source == OnsetSource.TAGGED },
                auto = mine.count { it.source == OnsetSource.AUTO },
                otherDays = other,
                observations = mine.takeLast(MAX_OBSERVATIONS).map {
                    PatternObservation(
                        it.raw.date,
                        it.raw.outcome,
                        it.source,
                        it.raw.tagActivityId.takeIf { _ -> it.source == OnsetSource.TAGGED },
                    )
                },
            )
        }

        private fun direction(n: Int, worse: Int, better: Int, other: OtherDays): PatternDirection {
            val (hit, otherHit) = when {
                10 * worse >= 6 * n && worse > better -> PatternDirection.WORSE to other.worse
                10 * better >= 6 * n && better > worse -> PatternDirection.BETTER to other.better
                else -> return PatternDirection.NO_PATTERN
            }
            val count = if (hit == PatternDirection.WORSE) worse else better
            // B14/B11: needs a contrast (>= 3 other days) and it is one-sided: count/n - otherHit/other.n >= 0.2
            // (in integers). A part that is just as often worse on other days is not worse after this type.
            val contrasts = other.n >= 3 && 5 * (count * other.n - otherHit * n) >= n * other.n
            return if (contrasts) hit else PatternDirection.NO_PATTERN
        }

        private fun share(p: PainPattern): Int = if (p.direction == PatternDirection.WORSE) p.worse else p.better

        private val typeKeyAsc: Comparator<PainPattern> = compareBy(nullsLast<String>()) { it.typeKey }

        private val patternOrder: Comparator<PainPattern> = Comparator { a, b ->
            fun rank(p: PainPattern) = when {
                p.direction == PatternDirection.WORSE || p.direction == PatternDirection.BETTER -> 0
                p.direction == PatternDirection.NO_PATTERN -> 1
                else -> 2
            }
            val r = rank(a).compareTo(rank(b))
            if (r != 0) return@Comparator r
            when (rank(a)) {
                0 -> {
                    // share desc: share(a)/n(a) vs share(b)/n(b) by cross-multiplication
                    val c = (share(b) * a.n).compareTo(share(a) * b.n)
                    if (c != 0) c else b.n.compareTo(a.n).takeIf { it != 0 } ?: typeKeyAsc.compare(a, b)
                }
                2 -> b.n.compareTo(a.n).takeIf { it != 0 } ?: typeKeyAsc.compare(a, b)
                else -> typeKeyAsc.compare(a, b)
            }
        }

        /** The first pattern of [direction] in headline order: share desc, n desc, typeKey asc (null last). */
        private fun headline(patterns: List<PainPattern>, direction: PatternDirection): String? =
            patterns.filter { it.direction == direction }.minWithOrNull(patternOrder) // first on ties: workout, then catalogue
                ?.let { p -> p.journalItem?.let { "JOURNAL:$it" } ?: p.typeKey ?: NO_WORKOUT }
    }
}
