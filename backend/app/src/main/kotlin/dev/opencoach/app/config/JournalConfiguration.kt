package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.effect.port.EffectDayQueries
import dev.opencoach.core.journal.InsightsPageService
import dev.opencoach.core.journal.JournalInsightsService
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.journal.port.ClosedQuestionQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.JournalRepository
import dev.opencoach.core.effect.port.InsightsQueries
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the journal use cases (ADR 0010); the calendar zone is `garmincoach.sync.zone`, as for the insights. */
@Configuration(proxyBeanMethods = false)
class JournalConfiguration {

    @Bean
    fun journalService(
        repo: JournalRepository,
        queries: JournalQueries,
        insights: InsightsQueries,
        answered: ClosedQuestionQueries,
        clock: Clock,
        sync: SyncProperties,
    ) = JournalService(repo, queries, insights, answered, clock, sync.zone)

    /** The body coach's way into the journal (ADR 0016 section 4). */
    @Bean
    fun stretchingJournal(repo: JournalRepository) = StretchingJournal(repo)

    @Bean
    fun journalInsightsService(
        repo: JournalRepository,
        queries: JournalQueries,
        insights: InsightsQueries,
        days: EffectDayQueries,
        inputs: DashboardInputs,
        clock: Clock,
        sync: SyncProperties,
    ) = JournalInsightsService(repo, queries, insights, days, inputs, clock, sync.zone)

    /** `GET /api/insights`: the effect cards and the journal cards from one read of the daily series. */
    @Bean
    fun insightsPageService(insights: InsightsService, journal: JournalInsightsService) = InsightsPageService(insights, journal)
}
