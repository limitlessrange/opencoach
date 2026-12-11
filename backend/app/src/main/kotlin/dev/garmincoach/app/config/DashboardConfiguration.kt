package dev.garmincoach.app.config

import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.dashboard.DashboardService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Wires the dashboard use case (ADR 0004). The [DashboardInputs] adapter lives in `persistence`. */
@Configuration(proxyBeanMethods = false)
class DashboardConfiguration {

    @Bean
    fun dashboardService(inputs: DashboardInputs) = DashboardService(inputs)
}
