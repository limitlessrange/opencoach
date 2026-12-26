package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.effect.port.EffectDayQueries
import dev.opencoach.core.effect.port.InsightsQueries
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the effect cards (ADR 0008 section 1); the calendar zone is `garmincoach.sync.zone`, as for the dashboard. */
@Configuration(proxyBeanMethods = false)
class InsightsConfiguration {

    @Bean
    fun insightsService(queries: InsightsQueries, days: EffectDayQueries, inputs: DashboardInputs, clock: Clock, sync: SyncProperties) =
        InsightsService(queries, days, inputs, clock, sync.zone)
}
