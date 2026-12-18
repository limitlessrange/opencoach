package dev.opencoach.core.journal

import dev.opencoach.core.insights.InsightsResult
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.model.UserId

/** What `GET /api/insights` shows: the effect cards of the workouts and the journal's cards (ADR 0008 section 4, ADR 0010 section 7). */
data class InsightsPage(val effects: InsightsResult, val journal: JournalInsights)

/**
 * One request for the insights page. The daily series is read once, from the first workout or the first journal entry,
 * whichever is earlier; the journal cards are judged for the same day as the insights. Without any workout the insights
 * read nothing and the journal reads its own. It lives in `journal`: the journal already uses the insights, the other way
 * round would be a cycle.
 */
class InsightsPageService(private val insights: InsightsService, private val journal: JournalInsightsService) {

    fun page(userId: UserId): InsightsPage {
        val entries = journal.entries(userId)
        val evaluation = insights.evaluateReadingFrom(userId, entries.minOfOrNull { it.date })
        val result = evaluation.result
        return InsightsPage(result, journal.insights(userId, result.asOf, entries, evaluation.series))
    }
}
