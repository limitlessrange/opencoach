package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.energy.EnergyDayService
import dev.opencoach.core.energy.EnergyPatternsService
import dev.opencoach.core.energy.EnergyQuestionFinder
import dev.opencoach.core.energy.EnergyWeekService
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.shared.TransactionRunner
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
        questions: EnergyQuestionFinder,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyDayService(settings, modes, queries, dashboard, inputs, questions, clock, sync.zone)

    /** Section 20.4: finds, stores and hands out the questions of the day view. */
    @Bean
    @Suppress("LongParameterList")
    fun energyQuestionFinder(
        settings: EnergySettingsRepository,
        questions: EnergyQuestionRepository,
        queries: EnergyQueries,
        journal: JournalEntryQueries,
        journalQueries: JournalQueries,
        sessions: InsightsQueries,
        inputs: DashboardInputs,
        transactions: TransactionRunner,
        sync: SyncProperties,
    ) = EnergyQuestionFinder(settings, questions, queries, journal, journalQueries, sessions, inputs, transactions, sync.zone)

    /** ADR 0034 section 23: looking back, seven days and twelve weeks. */
    @Bean
    fun energyWeekService(
        settings: EnergySettingsRepository,
        modes: GarminModes,
        queries: EnergyQueries,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyWeekService(settings, modes, queries, clock, sync.zone)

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
