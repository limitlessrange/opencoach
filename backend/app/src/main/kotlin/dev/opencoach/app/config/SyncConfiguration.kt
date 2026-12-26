package dev.opencoach.app.config

import dev.opencoach.app.auth.UserAdminRepository
import dev.opencoach.app.connection.GarminConnectionRepository
import dev.opencoach.app.connection.GarminConnectionService
import dev.opencoach.app.connection.OrphanKeySweep
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.garmin.GarminClientDataSource
import dev.opencoach.app.scheduling.EnergyPullGate
import dev.opencoach.app.scheduling.StoredEnergyPullGate
import dev.opencoach.app.scheduling.SyncAvailabilityCheck
import dev.opencoach.app.scheduling.SyncUsers
import dev.opencoach.app.scheduling.UserSyncAvailability
import dev.opencoach.app.settings.GarminProperties
import dev.opencoach.app.settings.RetentionProperties
import dev.opencoach.app.settings.SchedulingProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.sync.port.ActivityRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.sync.port.GarminDataSources
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
import dev.opencoach.core.sync.port.StrengthBackfillRepository
import dev.opencoach.core.sync.port.StrengthDecoder
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.sync.port.WellnessRepository
import dev.opencoach.core.sync.FirstSyncProgress
import dev.opencoach.core.sync.StartupSkipCheck
import dev.opencoach.core.sync.StartupSkipRule
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.port.HistoryKeepFrom
import dev.opencoach.core.sync.port.RouteBackfillRepository
import dev.opencoach.core.sync.port.RouteDecoder
import dev.opencoach.garmin.ApiKeyStore
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.opencoach.garmin.GarminPersonalApiClient
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GarminProperties::class, SyncProperties::class, SchedulingProperties::class, RetentionProperties::class)
class SyncConfiguration {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    /** The owner's key sources (ADR 0002): the environment variable, else the key file. */
    @Bean
    fun apiKeySupplier(): EnvironmentOrFileApiKeySupplier = EnvironmentOrFileApiKeySupplier()

    /**
     * Every user's key and Garmin client (ADR 0019 U5). The owner keeps [ApiKeySupplier]/[ApiKeyStore]; the other
     * users' key files live next to the owner's key file ([EnvironmentOrFileApiKeySupplier.keyFile]).
     */
    @Bean
    fun userKeyStore(
        ownerSupplier: ApiKeySupplier,
        ownerStore: ApiKeyStore,
        ownerKeyFile: EnvironmentOrFileApiKeySupplier,
        users: SyncUsers,
        properties: GarminProperties,
        clock: Clock,
    ) = UserKeyStore(ownerSupplier, ownerStore, ownerKeyFile.keyFile(), { users.ownerId()?.value }) { supplier ->
        GarminPersonalApiClient(properties.toClientConfig(), supplier, clock)
    }

    /** Each user's data source uses that user's own client; a rejection or acceptance is recorded for that user only. */
    @Bean
    fun garminDataSources(keys: UserKeyStore, connections: GarminConnectionRepository, clock: Clock, sync: SyncProperties): GarminDataSources {
        // Once per user per local day (ADR 0034 3.3): the data source itself is made per call, so the memory lives here.
        val summaryLogged = ConcurrentHashMap<Long, LocalDate>()
        return GarminDataSources { userId ->
            GarminClientDataSource(
                keys.client(userId),
                clock,
                zone = sync.zone,
                bodyBatteryChunks = sync.bodyBatteryChunks,
                firstTodaySummaryLog = { day -> summaryLogged.put(userId.value, day) != day },
                onKeyAccepted = { startedAt -> connections.markAccepted(userId, startedAt) },
                onKeyRejected = { reason, startedAt -> connections.markRejected(userId, clock.instant(), reason, startedAt) },
            )
        }
    }

    @Bean
    fun garminConnectionService(
        keys: UserKeyStore,
        connections: GarminConnectionRepository,
        clock: Clock,
        properties: SyncProperties,
        users: UserAdminRepository,
    ) = GarminConnectionService(keys, connections, clock, properties.zone) { userId -> users.findUser(userId.value) != null }

    /** ADR 0019 U19.3: the orphan key sweep, before the web server starts ([OrphanKeySweep]). */
    @Bean
    fun orphanKeySweep(keys: UserKeyStore, users: UserAdminRepository) = OrphanKeySweep(keys) { id -> users.findUser(id) != null }
    @Bean
    fun syncAvailabilityCheck(properties: SyncProperties, users: SyncUsers, keys: UserKeyStore): SyncAvailabilityCheck =
        UserSyncAvailability(properties, users, keys)

    /** ADR 0001 A2.5: the startup round skips a user whose last completed run is recent and whose backfills are complete. */
    @Bean
    fun startupSkipCheck(
        runRepository: SyncRunRepository,
        stateRepository: SyncStateRepository,
        properties: SyncProperties,
        clock: Clock,
    ): StartupSkipCheck = StartupSkipRule(runRepository, stateRepository, properties.toSettings(), clock)

    /** ADR 0034 section 3.5: who gets the 15-minute pull. */
    @Bean
    fun energyPullGate(functions: ActiveFunctionsReader, settings: EnergySettingsRepository): EnergyPullGate =
        StoredEnergyPullGate(functions, settings)

    @Bean
    fun syncService(
        sources: GarminDataSources,
        wellness: WellnessRepository,
        activities: ActivityRepository,
        progressRepository: ProgressSnapshotRepository,
        stateRepository: SyncStateRepository,
        runRepository: SyncRunRepository,
        availability: SyncAvailabilityCheck,
        properties: SyncProperties,
        clock: Clock,
        routeRepository: RouteBackfillRepository,
        routeDecoder: RouteDecoder,
        strengthRepository: StrengthBackfillRepository,
        strengthDecoder: StrengthDecoder,
        garmin: GarminProperties,
        firstSync: FirstSyncProgress,
        historyKeepFrom: HistoryKeepFrom,
    ) = SyncService(
        sources = sources,
        wellness = wellness,
        activities = activities,
        progressRepo = progressRepository,
        stateRepo = stateRepository,
        runRepo = runRepository,
        availability = availability::check,
        // ADR 0031 A8.2: a rate-limited weigh-in refresh pauses all refreshes for the client's max back-off.
        settings = properties.toSettings().copy(refreshRateLimitPause = garmin.maxBackoff),
        clock = clock,
        routeRepository = routeRepository,
        routeDecoder = routeDecoder,
        strengthRepository = strengthRepository,
        strengthDecoder = strengthDecoder,
        firstSync = firstSync,
        historyKeepFrom = historyKeepFrom,
    )
}
