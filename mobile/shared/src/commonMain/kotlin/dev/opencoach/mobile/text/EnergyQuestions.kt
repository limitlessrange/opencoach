package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyQuestionKind
import dev.opencoach.mobile.format.instantEpochSeconds
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy

/** One line of the list under the chart (ADR 0034 section 20.14 "The list"). */
sealed interface ListItem {
    data class Moment(val moment: EnergyMoment) : ListItem {
        override fun toString(): String = "Moment(redacted)" // it holds the activity and the time
    }
    data class Question(val question: EnergyQuestion) : ListItem

    /** The place of a question that is gone and whose line ("Goed, deze vraag is weg.") stands where its row was. */
    data class Ghost(val start: String) : ListItem {
        override fun toString(): String = "Ghost(redacted)" // it holds a time
    }
}

/**
 * Pure rules of the questions about a moment that stands out (ADR 0034 section 20; a port of the question parts of `frontend/lib/energy.ts` and
 * `parseQuestions` of `frontend/lib/api.ts`). Health data: nothing here logs a value, a kind or a time.
 */
object EnergyQuestions {
    /**
     * The questions a screen may draw: null (an older server) and an empty list give none. Left out (section 20.14, review S6): a kind this app does not
     * know, a time that is no instant, a level kind (DOWN, UP) without both levels, an end that is not after its start, and a second one with the same id.
     */
    fun usable(raw: List<EnergyQuestion>?): List<EnergyQuestion> {
        if (raw == null) return emptyList()
        val seen = mutableSetOf<String>()
        val out = mutableListOf<EnergyQuestion>()
        for (q in raw) {
            if (q.kind == EnergyQuestionKind.UNKNOWN) continue
            val start = instantEpochSeconds(q.start) ?: continue
            val end = instantEpochSeconds(q.end) ?: continue
            if (end <= start || q.id in seen) continue
            if ((q.kind == EnergyQuestionKind.DOWN || q.kind == EnergyQuestionKind.UP) && (q.before == null || q.after == null)) continue
            seen.add(q.id)
            out.add(q)
        }
        return out
    }

    /** A question's length in whole minutes: the body of its answer (`minutes` = end - start; the server keeps both on 5 minutes). */
    fun minutes(q: EnergyQuestion): Int {
        val start = instantEpochSeconds(q.start) ?: return 0
        val end = instantEpochSeconds(q.end) ?: return 0
        return ((end - start + 30L).floorDiv(60L)).toInt()
    }

    /** The sentence about what stood out (section 12.13): the kind's own words, with the levels for a fall or a rise. */
    fun sentence(lang: Lang, q: EnergyQuestion): String =
        lang.energy.fill("energy.question.${q.kind.name}", "before" to (q.before?.toString() ?: ""), "after" to (q.after?.toString() ?: ""))

    /** "Van ongeveer 14:00 tot 14:45." / "Gisteren, van ongeveer ...". */
    fun whenText(lang: Lang, q: EnergyQuestion, yesterday: Boolean, offset: UtcOffset = DeviceOffset): String =
        lang.energy.fill(if (yesterday) "energy.question.whenYesterday" else "energy.question.when", "from" to EnergyChart.hhmm(q.start, offset), "to" to EnergyChart.hhmm(q.end, offset))

    /** The reading of a dot or a row aloud: "Wat deed je hier? Rond 14:15. Je energie zakte van 52 naar 43." */
    fun aloud(lang: Lang, q: EnergyQuestion, offset: UtcOffset = DeviceOffset): String =
        lang.energy.fill("energy.question.marker", "time" to EnergyChart.hhmm(q.start, offset), "what" to sentence(lang, q))

    /** Moments and questions by time (a question by `start`, at the same time first); [ghost] is the place of a question that is gone. */
    fun listItems(moments: List<EnergyMoment>, questions: List<EnergyQuestion>, ghost: String? = null): List<ListItem> {
        val items = mutableListOf<ListItem>()
        moments.forEach { items.add(ListItem.Moment(it)) }
        questions.forEach { items.add(ListItem.Question(it)) }
        if (ghost != null) items.add(ListItem.Ghost(ghost))
        fun time(i: ListItem) = when (i) {
            is ListItem.Moment -> instantEpochSeconds(i.moment.at) ?: 0L
            is ListItem.Question -> instantEpochSeconds(i.question.start) ?: 0L
            is ListItem.Ghost -> instantEpochSeconds(i.start) ?: 0L
        }
        return items.sortedWith(compareBy<ListItem> { time(it) }.thenBy { if (it is ListItem.Moment) 1 else 0 })
    }

    /**
     * The cap of 8 counts moments (section 20.14 "The list"): a moment is shown within the first [cap], when "Nog {n}" was tapped, or when it was
     * pinned (shown because a line stood under it). Question rows are never capped. Returns the ids shown, in order of the moments.
     */
    fun shownMomentIds(moments: List<EnergyMoment>, showAll: Boolean, pinned: Set<String>, cap: Int): Set<String> =
        moments.filterIndexed { i, m -> showAll || i < cap || m.id in pinned }.map { it.id }.toSet()
}
