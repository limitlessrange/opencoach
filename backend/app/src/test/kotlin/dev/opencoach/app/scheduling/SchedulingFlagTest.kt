package dev.opencoach.app.scheduling

import dev.opencoach.app.config.SchedulingConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor

/** `garmincoach.scheduling.enabled` is read as the typed boolean: every spelling the binder knows switches the timers the same way. */
class SchedulingFlagTest {
    private fun timersOn(vararg properties: String): Boolean {
        var on = false
        ApplicationContextRunner().withUserConfiguration(SchedulingConfiguration::class.java).withPropertyValues(*properties).run { context ->
            assertThat(context).hasNotFailed()
            on = context.getBeansOfType(ScheduledAnnotationBeanPostProcessor::class.java).isNotEmpty()
        }
        return on
    }

    @Test
    fun `timers are on when the flag is unset or true in any spelling`() {
        assertThat(timersOn()).isTrue()
        for (value in listOf("true", "TRUE", "yes", "on", "1")) {
            assertThat(timersOn("garmincoach.scheduling.enabled=$value")).describedAs(value).isTrue()
        }
    }

    @Test
    fun `timers are off when the flag is false in any spelling`() {
        for (value in listOf("false", "FALSE", "no", "off", "0")) {
            assertThat(timersOn("garmincoach.scheduling.enabled=$value")).describedAs(value).isFalse()
        }
    }

    @Test
    fun `a value that is no boolean stops the start`() {
        ApplicationContextRunner().withUserConfiguration(SchedulingConfiguration::class.java)
            .withPropertyValues("garmincoach.scheduling.enabled=soms")
            .run { context -> assertThat(context).hasFailed() }
    }
}
