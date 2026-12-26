package dev.opencoach.app.config

import dev.opencoach.app.settings.FeedbackProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource

/** A real (minimal) boot: `META-INF/spring.factories` is picked up and an `OPENCOACH_*` env name reaches the bound properties. */
class OpenCoachEnvironmentBootTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(FeedbackProperties::class)
    class Minimal

    @Test
    fun `a booted application binds an OPENCOACH env name through the registered processor`() {
        val environment = StandardEnvironment()
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                mapOf("OPENCOACH_FEEDBACK_GITHUB_REPO" to "boot/name"),
            ),
        )

        SpringApplicationBuilder(Minimal::class.java).web(WebApplicationType.NONE).environment(environment).run().use { context ->
            assertThat(context.getBean(FeedbackProperties::class.java).githubRepo).isEqualTo("boot/name")
        }
    }
}
