package dev.garmincoach.app.config

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.persistence.JdbcActivityFeelRepository
import dev.garmincoach.app.persistence.JdbcEnergyDataWipe
import dev.garmincoach.app.persistence.JdbcNotificationLedger
import dev.garmincoach.app.persistence.JdbcNotificationReads
import dev.garmincoach.app.persistence.JdbcNotificationSettingsRepository
import dev.garmincoach.app.persistence.JdbcPushDeviceRepository
import dev.garmincoach.app.persistence.JdbcServerSettings
import dev.garmincoach.app.push.PushProperties
import dev.garmincoach.core.onboarding.ActiveFunctionsReader
import dev.garmincoach.core.port.EnergyQueries
import dev.garmincoach.core.port.EnergySettingsRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.app.push.VapidKeyStore
import dev.garmincoach.app.push.WebPushSender
import dev.garmincoach.app.scheduling.NotificationRunner
import dev.garmincoach.app.scheduling.NotificationTick
import dev.garmincoach.app.scheduling.SyncUsers
import dev.garmincoach.core.food.TargetService
import dev.garmincoach.core.notify.NotificationService
import dev.garmincoach.core.port.BodyLogRepository
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.PushSender
import dev.garmincoach.core.port.WeighInRefresher
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.sync.SyncService
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Wires push notifications (ADR 0031): the V36 repositories, the VAPID keys, the Web Push sender, the service and its two triggers. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PushProperties::class)
class NotificationConfiguration {

    @Bean fun notificationSettingsRepository(jdbc: NamedParameterJdbcTemplate) = JdbcNotificationSettingsRepository(jdbc)

    @Bean fun pushDeviceRepository(jdbc: NamedParameterJdbcTemplate) = JdbcPushDeviceRepository(jdbc)

    @Bean fun notificationLedger(jdbc: NamedParameterJdbcTemplate) = JdbcNotificationLedger(jdbc)

    @Bean fun activityFeelRepository(jdbc: NamedParameterJdbcTemplate) = JdbcActivityFeelRepository(jdbc)

    @Bean fun energyDataWipe(jdbc: NamedParameterJdbcTemplate, clock: Clock, sync: SyncProperties) = JdbcEnergyDataWipe(jdbc, clock, sync.zone)

    @Bean fun notificationReads(jdbc: NamedParameterJdbcTemplate, sync: SyncProperties) = JdbcNotificationReads(jdbc, sync.zone)

    @Bean
    fun vapidKeyStore(settings: JdbcServerSettings, secrets: SecretsKeyProvider, properties: PushProperties, clock: Clock) =
        VapidKeyStore(settings, secrets, properties.keyFile(), clock)

    @Bean
    fun pushSender(keys: VapidKeyStore, http: OutboundHttp, mapper: JsonMapper, properties: PushProperties, clock: Clock): PushSender =
        WebPushSender(keys, http, mapper, properties, clock)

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
        clock, sync.zone,
        // A8.3: the tick of NotificationTick, so the last tick before a plan window's end is known.
        tick = sync.snapshotCheckInterval,
        functions = functions, modes = modes, energySettings = energySettings, energyQueries = energyQueries,
    )

    @Bean
    fun notificationRunner(service: NotificationService, manager: PlatformTransactionManager) = NotificationRunner(service, TransactionTemplate(manager))

    @Bean
    fun notificationTick(runner: NotificationRunner, users: SyncUsers, auth: AuthProperties) = NotificationTick(runner, users, auth)
}
