package dev.garmincoach.app.config

import dev.garmincoach.app.coach.MealieDefaultService
import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.integrations.UrlPolicy
import dev.garmincoach.app.mealie.MealieClient
import dev.garmincoach.app.mealie.MealieMealPlanWriter
import dev.garmincoach.app.persistence.JdbcIntegrationRepository
import dev.garmincoach.core.port.MealPlanWriter
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.garmincoach.app.scheduling.CoachTriggerHook
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Wires the calendar and Mealie integrations (ADR 0021 section 6). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecretsProperties::class, MealieProperties::class, IntegrationProperties::class)
class IntegrationsConfiguration {

    private companion object {
        const val SECRETS_KEY_FILE_NAME = "secrets.key"
    }

    /** One thread for every integration fetch, so a slow calendar never runs on a request or timer thread. */
    @Bean(destroyMethod = "shutdownNow")
    fun integrationsExecutor(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "garmincoach-integrations").apply { isDaemon = true }
    }

    /** The secrets key: env first, else `secrets.key` next to the owner's Garmin key file (ADR 0021 R15 item 1). */
    @Bean
    fun secretsKeyProvider(properties: SecretsProperties, ownerKeyFile: EnvironmentOrFileApiKeySupplier) = SecretsKeyProvider(
        environmentKey = properties.key,
        keyFile = properties.keyFile ?: ownerKeyFile.keyFile().toAbsolutePath().resolveSibling(SECRETS_KEY_FILE_NAME),
    )

    @Bean
    fun outboundHttp(properties: IntegrationProperties) = OutboundHttp(properties.fetchTimeout, properties.maxBodyBytes)

    @Bean
    fun urlPolicy(properties: IntegrationProperties, http: OutboundHttp) = UrlPolicy(properties.allowInsecureFeeds, http)

    @Bean
    fun mealieClient(http: OutboundHttp, mapper: JsonMapper) = MealieClient(http, mapper)

    @Bean
    @Suppress("LongParameterList")
    fun integrationsService(
        repository: JdbcIntegrationRepository,
        secrets: SecretsKeyProvider,
        urls: UrlPolicy,
        http: OutboundHttp,
        mealie: MealieClient,
        clock: Clock,
        sync: SyncProperties,
        mealieDefaults: MealieDefaultService,
        properties: IntegrationProperties,
        @Qualifier("integrationsExecutor") executor: ExecutorService,
        // Resolved at call time: the coach reads the calendar and the meal plan writer reads this service.
        coach: ObjectProvider<CoachTriggerHook>,
    ) = IntegrationsService(
        repository, secrets, urls, http, mealie, clock, sync.zone, { mealieDefaults.effective() },
        executor, Duration.ofDays(properties.horizonDays),
    ) { userId -> coach.ifAvailable?.afterCalendarRefresh(userId) }

    @Bean
    fun mealPlanWriter(integrations: IntegrationsService, mealie: MealieClient): MealPlanWriter = MealieMealPlanWriter(integrations, mealie)
}
