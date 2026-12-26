package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.history.HistoryService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the history series (ADR 0013); "today" is judged in `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class HistoryConfiguration {

    @Bean
    fun historyService(dashboards: DashboardService, clock: Clock, sync: SyncProperties) = HistoryService(dashboards, clock, sync.zone)
}
