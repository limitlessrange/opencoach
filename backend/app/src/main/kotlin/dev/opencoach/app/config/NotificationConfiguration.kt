package dev.opencoach.app.config

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.integrations.SecretsKeyProvider
import dev.opencoach.app.persistence.JdbcActivityFeelRepository
import dev.opencoach.app.persistence.JdbcEnergyDataWipe
import dev.opencoach.app.persistence.JdbcNotificationLedger
import dev.opencoach.app.persistence.JdbcNotificationReads
import dev.opencoach.app.persistence.JdbcNotificationSettingsRepository
import dev.opencoach.app.persistence.JdbcPushDeviceRepository
import dev.opencoach.app.persistence.JdbcServerSettings
import dev.opencoach.app.push.PushProperties
import dev.opencoach.app.push.PushRelay
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.app.push.VapidKeyStore
import dev.opencoach.app.push.WebPushSender
import dev.opencoach.app.scheduling.NotificationRunner
import dev.opencoach.app.scheduling.NotificationTick
import dev.opencoach.app.scheduling.SyncUsers
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.notify.port.WeighInRefresher
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.weight.port.WeightQueries
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Wires push notifications (ADR 0031): the V36 repositories, the VAPID keys, the Web Push sender, the service and its two triggers. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PushProperties::class)
class NotificationConfiguration {

    @Bean fun notificationSettingsRepository(jdbc: NamedParameterJdbcTemplate) = JdbcNotificationSettingsRepository(jdbc)

    @Bean
    fun pushDeviceRepository(jdbc: NamedParameterJdbcTemplate, clock: Clock, relay: PushRelay, auth: AuthProperties) =
        JdbcPushDeviceRepository(jdbc, clock, relay.endpointPrefix, auth.enabled)

    @Bean fun notificationLedger(jdbc: NamedParameterJdbcTemplate) = JdbcNotificationLedger(jdbc)

    @Bean fun activityFeelRepository(jdbc: NamedParameterJdbcTemplate) = JdbcActivityFeelRepository(jdbc)

    @Bean fun energyDataWipe(jdbc: NamedParameterJdbcTemplate, clock: Clock, sync: SyncProperties) = JdbcEnergyDataWipe(jdbc, clock, sync.zone)

    @Bean fun notificationReads(jdbc: NamedParameterJdbcTemplate, sync: SyncProperties) = JdbcNotificationReads(jdbc, sync.zone)

    @Bean
    fun vapidKeyStore(settings: JdbcServerSettings, secrets: SecretsKeyProvider, properties: PushProperties, clock: Clock) =
        VapidKeyStore(settings, secrets, properties.keyFile(), clock)

    /** ADR 0050 P4: read at start; a wrong `garmincoach.push.relay` stops the server with a message that names the setting. */
    @Bean
    fun pushRelay(properties: PushProperties): PushRelay = PushRelay.parse(properties.relay, properties.allowInsecureEndpoints)

    @Bean
    fun pushSender(keys: VapidKeyStore, http: OutboundHttp, mapper: JsonMapper, properties: PushProperties, clock: Clock, relay: PushRelay): PushSender =
        WebPushSender(keys, http, mapper, properties, clock, relay)

    @Bean
    @Suppress("LongParameterList")
    fun notificationService(
        settings: JdbcNotificationSettingsRepository,
        devices: JdbcPushDeviceRepository,
        ledger: JdbcNotificationLedger,
        feels: JdbcActivityFeelRepository,
        reads: JdbcNotificationReads,
        weight: WeightQueries,
        profiles: CoachProfileRepository,
        body: BodyLogRepository,
        targets: TargetService,
        sender: PushSender,
        syncService: SyncService,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
        functions: ActiveFunctionsReader,
        modes: GarminModes,
        energySettings: EnergySettingsRepository,
        energyQueries: EnergyQueries,
    ) = NotificationService(
        settings, devices, ledger, feels, reads, weight, profiles, body, targets, sender,
        // ADR 0031 A6: one weight call for today, under the sync's Garmin lock, with the user's own key.
        WeighInRefresher { syncService.refreshWeightToday(it) },
        transactions, clock, sync.zone,
        // A8.3: the tick of NotificationTick, so the last tick before a plan window's end is known.
        tick = sync.snapshotCheckInterval,
        functions = functions, modes = modes, energySettings = energySettings, energyQueries = energyQueries,
    )

    @Bean
    fun notificationRunner(service: NotificationService) = NotificationRunner(service)

    @Bean
    fun notificationTick(runner: NotificationRunner, users: SyncUsers, auth: AuthProperties) = NotificationTick(runner, users, auth)
}
