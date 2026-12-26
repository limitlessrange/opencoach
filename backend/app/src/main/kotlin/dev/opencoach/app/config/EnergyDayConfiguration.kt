package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.energy.EnergyDayService
import dev.opencoach.core.energy.EnergyPatternsService
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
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
        journal: JournalEntryQueries,
        journalQueries: JournalQueries,
        sessions: InsightsQueries,
        inputs: DashboardInputs,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyPatternsService(settings, queries, journal, journalQueries, sessions, inputs, clock, sync.zone)
}
