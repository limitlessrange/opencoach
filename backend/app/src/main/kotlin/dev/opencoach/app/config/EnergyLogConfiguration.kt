package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.energy.BatteryService
import dev.opencoach.core.energy.EnergyCategoryService
import dev.opencoach.core.energy.EnergyMomentService
import dev.opencoach.core.energy.EnergyQuestionService
import dev.opencoach.core.energy.EnergySettingsService
import dev.opencoach.core.energy.ExerciseService
import dev.opencoach.core.energy.port.BatteryRepository
import dev.opencoach.core.energy.port.EnergyCategoryRepository
import dev.opencoach.core.energy.port.EnergyMomentRepository
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.energy.port.ExerciseRepository
import dev.opencoach.core.shared.TransactionRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wiring of the Energie log (ADR 0034 sections 4 and 5); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class EnergyLogConfiguration {
    @Bean
    fun energyCategoryService(settings: EnergySettingsService, categories: EnergyCategoryRepository, transactions: TransactionRunner, clock: Clock) =
        EnergyCategoryService(settings, categories, transactions, clock)

    @Bean
    @Suppress("LongParameterList")
    fun energyMomentService(
        settings: EnergySettingsService,
        categories: EnergyCategoryRepository,
        moments: EnergyMomentRepository,
        questions: EnergyQuestionRepository,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyMomentService(settings, categories, moments, questions, transactions, clock, sync.zone)

    /** ADR 0034 section 20.5: "niets bijzonders" and taking it back. */
    @Bean
    fun energyQuestionService(
        settings: EnergySettingsService,
        questions: EnergyQuestionRepository,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyQuestionService(settings, questions, transactions, clock, sync.zone)

    @Bean
    fun batteryService(
        settings: EnergySettingsService,
        batteries: BatteryRepository,
        exercises: ExerciseRepository,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = BatteryService(settings, batteries, exercises, transactions, clock, sync.zone)

    /** ADR 0035 section 12: the exercise PUT and the day's read of what is served. */
    @Bean
    @Suppress("LongParameterList")
    fun exerciseService(
        settings: EnergySettingsService,
        settingsRepository: EnergySettingsRepository,
        batteries: BatteryRepository,
        exercises: ExerciseRepository,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = ExerciseService(settings, settingsRepository, batteries, exercises, transactions, clock, sync.zone)
}
