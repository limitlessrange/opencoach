package dev.opencoach.app.config

import dev.opencoach.app.coach.SyncFirstSync
import dev.opencoach.app.connection.GarminConnectionService
import dev.opencoach.app.connection.StoredKeyGarminModes
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.settings.DemoProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.onboarding.PlanningHelpReader
import dev.opencoach.core.energy.DisplayService
import dev.opencoach.core.energy.EnergySettingsService
import dev.opencoach.core.energy.EnergyWipeService
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.onboarding.FunctionDefaults
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.FunctionsService
import dev.opencoach.core.onboarding.OnboardingService
import dev.opencoach.core.profile.ProfileReads
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.energy.port.DisplayRepository
import dev.opencoach.core.energy.port.EnergyDataWipe
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.sync.port.FirstSyncQueries
import dev.opencoach.core.onboarding.port.FunctionEvidence
import dev.opencoach.core.onboarding.port.FunctionsRepository
import dev.opencoach.core.onboarding.port.OnboardingRepository
import dev.opencoach.core.sync.port.SleepDays
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.sync.FirstSyncProgress
import dev.opencoach.core.sync.port.HistoryKeepFrom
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
        sync: SyncProperties,
        demo: DemoProperties,
    ) = FunctionsService(functions, onboarding, modes, ProfileReads(coachProfiles), energySettings, defaults, transactions, clock, sync.zone, demo.enabled)

    /** ADR 0051 H13: the Sunday job's one reader of the answer. */
    @Bean
    fun planningHelpReader(functions: FunctionsRepository) = PlanningHelpReader(functions)

    /** ADR 0034 section 2: the consent and the person's Energie settings. */
    @Bean
    fun energySettingsService(settings: EnergySettingsRepository, transactions: TransactionRunner, clock: Clock) =
        EnergySettingsService(settings, transactions, clock)

    /** ADR 0034 sections 1.3 and 1.5: the large text and the start screen; the effective start screen reads the same switches as everyone (ruling E17). */
    @Bean
    fun displayService(display: DisplayRepository, reader: ActiveFunctionsReader, transactions: TransactionRunner, clock: Clock) =
        DisplayService(display, { reader.read(it).energy }, transactions, clock)

    /** ADR 0034 section 2.3: "Wis mijn energiegegevens". */
    @Bean
    fun energyWipeService(wipe: EnergyDataWipe, functions: FunctionsService, display: DisplayService, transactions: TransactionRunner) =
        EnergyWipeService(wipe, { functions.set(it, FunctionName.ENERGY, false) }, display, transactions)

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
    ): FirstSyncQueries = SyncFirstSync(modes, onboarding, { userId -> connections.connection(userId).keySetAt }, states, clock)

    @Bean
    fun firstSyncProgress(modes: GarminModes, sleepDays: SleepDays, sync: SyncProperties, clock: Clock, firstSync: FirstSyncQueries, keepFrom: HistoryKeepFrom) =
        FirstSyncProgress(modes, sleepDays, sync.backfillDays, clock, sync.zone, keepFrom, firstSync)
}
