package dev.garmincoach.app.config

import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.energy.EnergyDayService
import dev.garmincoach.core.energy.EnergyPatternsService
import dev.garmincoach.core.port.EnergyQueries
import dev.garmincoach.core.port.EnergySettingsRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.InsightsQueries
import dev.garmincoach.core.port.JournalQueries
import dev.garmincoach.core.port.JournalRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wiring of the Energie day view (ADR 0034 section 6) and its insights (section 10); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class EnergyDayConfiguration {
    @Bean
    fun energyDayService(
        settings: EnergySettingsRepository,
        modes: GarminModes,
        queries: EnergyQueries,
        dashboard: DashboardService,
        inputs: DashboardInputs,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyDayService(settings, modes, queries, dashboard, inputs, clock, sync.zone)

    @Bean
    fun energyPatternsService(
        settings: EnergySettingsRepository,
        queries: EnergyQueries,
        journal: JournalRepository,
        journalQueries: JournalQueries,
        sessions: InsightsQueries,
        inputs: DashboardInputs,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyPatternsService(settings, queries, journal, journalQueries, sessions, inputs, clock, sync.zone)
}
