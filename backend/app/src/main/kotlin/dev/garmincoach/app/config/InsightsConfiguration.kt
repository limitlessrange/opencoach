package dev.garmincoach.app.config

import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.insights.InsightsService
import dev.garmincoach.core.port.InsightsQueries
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the effect cards (ADR 0008 section 1); the calendar zone is `garmincoach.sync.zone`, as for the dashboard. */
@Configuration(proxyBeanMethods = false)
class InsightsConfiguration {

    @Bean
    fun insightsService(queries: InsightsQueries, inputs: DashboardInputs, clock: Clock, sync: SyncProperties) =
        InsightsService(queries, inputs, clock, sync.zone)
}
