package dev.garmincoach.app.config

import dev.garmincoach.app.coach.SyncFirstSync
import dev.garmincoach.app.connection.GarminConnectionService
import dev.garmincoach.app.connection.StoredKeyGarminModes
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.core.energy.DisplayService
import dev.garmincoach.core.energy.EnergySettingsService
import dev.garmincoach.core.energy.EnergyWipeService
import dev.garmincoach.core.onboarding.ActiveFunctionsReader
import dev.garmincoach.core.onboarding.FunctionDefaults
import dev.garmincoach.core.onboarding.FunctionsService
import dev.garmincoach.core.onboarding.OnboardingService
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.DisplayRepository
import dev.garmincoach.core.port.EnergyDataWipe
import dev.garmincoach.core.port.EnergySettingsRepository
import dev.garmincoach.core.port.FirstSync
import dev.garmincoach.core.port.FunctionEvidence
import dev.garmincoach.core.port.FunctionsRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.OnboardingRepository
import dev.garmincoach.core.port.SleepDays
import dev.garmincoach.core.port.SyncStateRepository
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.sync.FirstSyncProgress
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wiring of the ADR 0033 ports, services and the first-sync progress. The calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class OnboardingConfiguration {
    @Bean
    fun garminModes(keys: UserKeyStore, onboarding: OnboardingRepository): GarminModes =
        StoredKeyGarminModes({ userId -> keys.hasKey(userId) }, onboarding)

    @Bean
    fun functionDefaults(modes: GarminModes, evidence: FunctionEvidence, clock: Clock, sync: SyncProperties) =
        FunctionDefaults(modes, evidence, clock, sync.zone)

    /** Ruling E17: the one entry point every consumer of the switches reads. */
    @Bean
    fun activeFunctionsReader(functions: FunctionsRepository, defaults: FunctionDefaults) = ActiveFunctionsReader(functions, defaults)

    @Bean
    fun functionsService(
        functions: FunctionsRepository,
        onboarding: OnboardingRepository,
        modes: GarminModes,
        coachProfiles: CoachProfileRepository,
        energySettings: EnergySettingsRepository,
        defaults: FunctionDefaults,
        transactions: TransactionRunner,
        clock: Clock,
    ) = FunctionsService(functions, onboarding, modes, coachProfiles, energySettings, defaults, transactions, clock)

    /** ADR 0034 section 2: the consent and the person's Energie settings. */
    @Bean
    fun energySettingsService(settings: EnergySettingsRepository, transactions: TransactionRunner, clock: Clock) =
        EnergySettingsService(settings, transactions, clock)

    /** ADR 0034 sections 1.3 and 1.5: the large text and the start screen; the effective start screen reads the same switches as everyone (ruling E17). */
    @Bean
    fun displayService(display: DisplayRepository, reader: ActiveFunctionsReader, transactions: TransactionRunner, clock: Clock) =
        DisplayService(display, reader, transactions, clock)

    /** ADR 0034 section 2.3: "Wis mijn energiegegevens". */
    @Bean
    fun energyWipeService(wipe: EnergyDataWipe, functions: FunctionsService, display: DisplayService, transactions: TransactionRunner) =
        EnergyWipeService(wipe, functions, display, transactions)

    @Bean
    fun onboardingService(onboarding: OnboardingRepository, functions: FunctionsService, transactions: TransactionRunner, clock: Clock) =
        OnboardingService(onboarding, functions, transactions, clock)

    /** Ruling E18: the one answer to "is the first sync running" (the sync status's `backfill.active` and the daily note's wait). */
    @Bean
    fun firstSync(
        modes: GarminModes,
        onboarding: OnboardingRepository,
        connections: GarminConnectionService,
        states: SyncStateRepository,
        clock: Clock,
    ): FirstSync = SyncFirstSync(modes, onboarding, { userId -> connections.connection(userId).keySetAt }, states, clock)

    @Bean
    fun firstSyncProgress(modes: GarminModes, sleepDays: SleepDays, sync: SyncProperties, clock: Clock, firstSync: FirstSync) =
        FirstSyncProgress(modes, sleepDays, sync.backfillDays, clock, sync.zone, firstSync)
}
