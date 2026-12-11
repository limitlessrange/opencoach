package dev.garmincoach.app.scheduling

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.task.TaskSchedulingProperties
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource

/**
 * The snapshot tick makes Garmin HTTP calls on a scheduler thread; with Spring's default single scheduler thread it held back
 * the daily, frequent, Sunday and integration crons. The shipped `application.yml` must give the scheduler more than one thread,
 * and keep the Hikari connections fresh across a laptop sleep.
 */
class SchedulerPoolConfigTest {
    private val binder: Binder = StandardEnvironment().also { env ->
        YamlPropertySourceLoader().load("application", ClassPathResource("application.yml")).forEach { env.propertySources.addLast(it) }
    }.let { Binder(ConfigurationPropertySources.get(it)) }

    @Test
    fun `the task scheduler has several threads so a slow snapshot tick does not delay the crons`() {
        val scheduling = binder.bind("spring.task.scheduling", TaskSchedulingProperties::class.java).get()

        assertThat(scheduling.pool.size).isGreaterThan(1)
    }

    @Test
    fun `hikari pings idle connections and retires them before a sleep or an idle limit can kill them`() {
        val keepalive = binder.bind("spring.datasource.hikari.keepalive-time", Long::class.java).get()
        val lifetime = binder.bind("spring.datasource.hikari.max-lifetime", Long::class.java).get()

        assertThat(keepalive).isPositive().isLessThan(lifetime)
        assertThat(lifetime).isLessThan(DEFAULT_MAX_LIFETIME_MS)
    }

    private companion object {
        const val DEFAULT_MAX_LIFETIME_MS = 1_800_000L
    }
}
