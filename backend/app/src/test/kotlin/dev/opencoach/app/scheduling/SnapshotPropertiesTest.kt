package dev.opencoach.app.scheduling

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.core.sync.SyncAvailability
import dev.opencoach.core.sync.SyncService
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.MapPropertySource
import org.springframework.core.io.ClassPathResource
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.config.FixedDelayTask
import org.springframework.scheduling.config.ScheduledTaskHolder
import java.util.concurrent.ExecutorService
import java.util.function.Supplier
import java.time.Clock
import java.time.Duration

class SnapshotPropertiesTest {
    private fun bind(vararg entries: Pair<String, String>): SyncProperties =
        Binder(MapConfigurationPropertySource(entries.toMap())).bind("garmincoach.sync", SyncProperties::class.java).get()

    @Test
    fun `snapshot check interval and max age bind to Durations in the simple style`() {
        val properties = bind("garmincoach.sync.snapshot-check-interval" to "2m", "garmincoach.sync.snapshot-max-age" to "40m")

        assertThat(properties.snapshotCheckInterval).isEqualTo(Duration.ofMinutes(2))
        assertThat(properties.snapshotMaxAge).isEqualTo(Duration.ofMinutes(40))
    }

    @Test
    fun `snapshot failure back-off binds to a Duration`() {
        val properties = bind("garmincoach.sync.snapshot-failure-backoff" to "3m")

        assertThat(properties.snapshotFailureBackoff).isEqualTo(Duration.ofMinutes(3))
    }

    @Test
    fun `defaults are 5 minutes, 55 minutes and a 15 minute failure back-off`() {
        val properties = bind("garmincoach.sync.enabled" to "true")

        assertThat(properties.snapshotCheckInterval).isEqualTo(Duration.ofMinutes(5))
        assertThat(properties.snapshotMaxAge).isEqualTo(Duration.ofMinutes(55))
        assertThat(properties.snapshotFailureBackoff).isEqualTo(Duration.ofMinutes(15))
    }

    private fun scheduledSnapshotTask(vararg overrides: Pair<String, String>): FixedDelayTask {
        val context = AnnotationConfigApplicationContext()
        try {
            val yml = YamlPropertySourceLoader().load("application", ClassPathResource("application.yml")).first()
            context.environment.propertySources.addFirst(yml)
            context.environment.propertySources.addFirst(MapPropertySource("overrides", overrides.toMap()))
            context.registerBean(SyncService::class.java, Supplier { mockk<SyncService>(relaxed = true) })
            // Disabled: even if a cron were to fire during the test, it would not start a run.
            context.registerBean(SyncAvailabilityCheck::class.java, Supplier { SyncAvailabilityCheck { SyncAvailability.Disabled("test") } })
            context.registerBean("syncExecutor", ExecutorService::class.java, Supplier { mockk<ExecutorService>(relaxed = true) })
            context.registerBean(SyncUsers::class.java, Supplier { FakeSyncUsers(emptyList()) })
            context.registerBean(AuthProperties::class.java, Supplier { AuthProperties() })
            context.registerBean(Clock::class.java, Supplier { Clock.systemUTC() })
            context.registerBean(EnergyPullGate::class.java, Supplier { EnergyPullGate.NEVER })
            context.registerBean(SyncProperties::class.java, Supplier { Binder.get(context.environment).bind("garmincoach.sync", SyncProperties::class.java).get() })
            context.register(SchedulingOnly::class.java, SyncScheduler::class.java)
            context.refresh()

            val tasks = context.getBean(ScheduledTaskHolder::class.java).scheduledTasks.map { it.task }
            return tasks.filterIsInstance<FixedDelayTask>().single {
                it.runnable.toString() == "${SyncScheduler::class.java.name}.snapshotRun"
            }
        } finally {
            context.close()
        }
    }

    @Test
    fun `snapshotRun is scheduled with a 5 minute fixed delay and initial delay from the default properties`() {
        val task = scheduledSnapshotTask()

        assertThat(task.intervalDuration).isEqualTo(Duration.ofMinutes(5))
        assertThat(task.initialDelayDuration).isEqualTo(Duration.ofMinutes(5))
    }

    @Test
    fun `an overridden snapshot-check-interval changes the scheduled interval and initial delay`() {
        val task = scheduledSnapshotTask("garmincoach.sync.snapshot-check-interval" to "2m")

        assertThat(task.intervalDuration).isEqualTo(Duration.ofMinutes(2))
        assertThat(task.initialDelayDuration).isEqualTo(Duration.ofMinutes(2))
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    class SchedulingOnly
}
