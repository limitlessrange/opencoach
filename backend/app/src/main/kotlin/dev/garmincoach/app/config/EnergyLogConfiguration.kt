package dev.garmincoach.app.config

import dev.garmincoach.core.energy.BatteryService
import dev.garmincoach.core.energy.EnergyCategoryService
import dev.garmincoach.core.energy.EnergyMomentService
import dev.garmincoach.core.energy.EnergySettingsService
import dev.garmincoach.core.port.BatteryRepository
import dev.garmincoach.core.port.EnergyCategoryRepository
import dev.garmincoach.core.port.EnergyMomentRepository
import dev.garmincoach.core.port.TransactionRunner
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
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = EnergyMomentService(settings, categories, moments, transactions, clock, sync.zone)

    @Bean
    fun batteryService(
        settings: EnergySettingsService,
        batteries: BatteryRepository,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = BatteryService(settings, batteries, transactions, clock, sync.zone)
}
