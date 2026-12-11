package dev.garmincoach.app.config

import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.journal.JournalInsightsService
import dev.garmincoach.core.journal.JournalService
import dev.garmincoach.core.port.InsightsQueries
import dev.garmincoach.core.port.JournalQueries
import dev.garmincoach.core.port.JournalRepository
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
