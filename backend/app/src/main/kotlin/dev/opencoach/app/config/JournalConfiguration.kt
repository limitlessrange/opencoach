package dev.opencoach.app.config

import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.journal.JournalInsightsService
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.port.InsightsQueries
import dev.opencoach.core.port.JournalQueries
import dev.opencoach.core.port.JournalRepository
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
        clock: Clock,
        sync: SyncProperties,
    ) = JournalService(repo, queries, insights, clock, sync.zone)

    @Bean
    fun journalInsightsService(
        repo: JournalRepository,
        queries: JournalQueries,
        insights: InsightsQueries,
        inputs: DashboardInputs,
        clock: Clock,
        sync: SyncProperties,
    ) = JournalInsightsService(repo, queries, insights, inputs, clock, sync.zone)
}
