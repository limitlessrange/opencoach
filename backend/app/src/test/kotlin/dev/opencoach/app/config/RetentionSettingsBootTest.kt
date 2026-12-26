package dev.opencoach.app.config

import dev.opencoach.app.scheduling.GarminDataRetention
import dev.opencoach.app.scheduling.GarminRetentionResult
import dev.opencoach.app.scheduling.SyncUsers
import dev.opencoach.app.settings.RetentionProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * ADR 0046: the shipped `application.yml` itself supplies the three periods and the keys of `sync:` (the retention block once sat in the middle of
 * `sync:`), and the three `OPENCOACH_RETENTION_*` names at `0` (a host's only protection against a final delete) reach the plan as "no cutoff",
 * through `OpenCoachEnvironment`, the old `GARMINCOACH_*` names too.
 */
class RetentionSettingsBootTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RetentionProperties::class, SyncProperties::class)
    class Minimal

    private fun <T> boot(env: Map<String, String>, block: (ConfigurableApplicationContext) -> T): T {
        val environment = StandardEnvironment()
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env),
        )
        return SpringApplicationBuilder(Minimal::class.java).web(WebApplicationType.NONE).environment(environment).run().use(block)
    }

    private fun plan(context: ConfigurableApplicationContext) = GarminDataRetention(
        { _, _ -> GarminRetentionResult(0, 0) },
        object : SyncUsers {
            override fun enabledUserIds() = emptyList<UserId>()
            override fun allUserIds() = emptyList<UserId>()
            override fun isEnabled(userId: UserId) = false
            override fun ownerId(): UserId? = null
        },
        context.getBean(RetentionProperties::class.java), context.getBean(SyncProperties::class.java),
        Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC),
    ).plan()

    @Test
    fun `the file itself supplies the retention periods and the sync keys that follow them, and retention holds nothing of sync`() {
        boot(emptyMap()) { context ->
            val env = context.environment
            // The environment property exists only when application.yml has the key at this very path (a bound default would pass without it).
            assertThat(env.getProperty("garmincoach.retention.raw-days")).isEqualTo("90")
            assertThat(env.getProperty("garmincoach.retention.fit-file-days")).isEqualTo("1")
            assertThat(env.getProperty("garmincoach.retention.failed-fit-file-days")).isEqualTo("30")
            assertThat(env.getProperty("garmincoach.retention.garmin-cron")).isEqualTo("0 45 3 * * *")
            assertThat(env.getProperty("garmincoach.sync.frequent-cron")).isEqualTo("0 0 */2 * * *")
            assertThat(env.getProperty("garmincoach.sync.activity-poll.interval")).isEqualTo("20m")
            assertThat(env.getProperty("garmincoach.sync.snapshot-max-age")).isEqualTo("55m")
            assertThat(env.getProperty("garmincoach.retention.frequent-cron")).isNull()
            assertThat(env.getProperty("garmincoach.retention.activity-poll.interval")).isNull()
            val plan = plan(context)
            assertThat(plan.rawBefore).isNotNull()
            assertThat(plan.fitFileBefore).isNotNull()
            assertThat(plan.failedFitFileBefore).isNotNull()
        }
    }

    @Test
    fun `all three OPENCOACH_RETENTION names at 0 give a plan without any cutoff`() {
        boot(mapOf("OPENCOACH_RETENTION_RAW_DAYS" to "0", "OPENCOACH_RETENTION_FIT_FILE_DAYS" to "0", "OPENCOACH_RETENTION_FAILED_FIT_FILE_DAYS" to "0")) { context ->
            val plan = plan(context)
            assertThat(plan.rawBefore).isNull()
            assertThat(plan.rawBeforeDate).isNull()
            assertThat(plan.fitFileBefore).isNull()
            assertThat(plan.failedFitFileBefore).isNull()
        }
    }

    @Test
    fun `the old GARMINCOACH_RETENTION names keep working, and each name switches off its own part only`() {
        boot(mapOf("GARMINCOACH_RETENTION_RAW_DAYS" to "0", "GARMINCOACH_RETENTION_FIT_FILE_DAYS" to "0", "GARMINCOACH_RETENTION_FAILED_FIT_FILE_DAYS" to "0")) { context ->
            val plan = plan(context)
            assertThat(plan.rawBefore).isNull()
            assertThat(plan.fitFileBefore).isNull()
            assertThat(plan.failedFitFileBefore).isNull()
        }
        boot(mapOf("OPENCOACH_RETENTION_FIT_FILE_DAYS" to "0")) { context ->
            val plan = plan(context)
            assertThat(plan.fitFileBefore).isNull()
            assertThat(plan.rawBefore).isNotNull()
            assertThat(plan.failedFitFileBefore).isNotNull()
        }
    }
}
