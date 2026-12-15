package dev.garmincoach.app.demo

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.config.CoachProperties
import dev.garmincoach.app.config.DemoProperties
import dev.garmincoach.app.config.DemoStartGuard
import dev.garmincoach.app.config.FeedbackProperties
import dev.garmincoach.app.config.FoodProperties
import dev.garmincoach.app.config.GarminProperties
import dev.garmincoach.app.config.OpenCoachEnvironment
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.web.SecurityProperties
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.boot.context.properties.bind.BindHandler
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.logging.DeferredLogs
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.yaml.snakeyaml.Yaml
import java.nio.file.Files
import java.nio.file.Path

/**
 * ADR 0044 D2/D15 against the real `deploy/demo/compose.yml`: its backend environment, bound through the application's own
 * OPENCOACH_ to GARMINCOACH_ post-processor, turns demo mode on, passes the start guard, holds no key outside an allowlist (nothing that
 * could switch scheduling or Flyway off, which would end the nightly reset or the wipe) and no OPENCOACH_ name is a typo that is
 * silently ignored. The compose file is the lead's; this test only reads it.
 */
class DemoComposeTest {
    private val compose: Path = Path.of("../../deploy/demo/compose.yml")
    private val sections = listOf("demo", "sync", "auth", "garmin", "food", "coach", "feedback", "security")
    private val otherKeys = setOf("SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_PASSWORD", "GARMIN_PERSONAL_API_KEY")

    @Suppress("UNCHECKED_CAST")
    private fun backendEnvironment(): Map<String, String> {
        val yaml = Yaml().load<Map<String, Any?>>(Files.readString(compose))
        val env = ((yaml["services"] as Map<String, Any?>)["backend"] as Map<String, Any?>)["environment"] as Map<String, Any?>
        return env.mapValues { (_, v) ->
            v.toString().replace(Regex("""\$\{DEMO_PASSWORD[^}]*}"""), "a long public password").replace(Regex("""\$\{DEMO_HOST[^}]*}"""), "demo.example.test")
        }
    }

    /** The real post-processor on an environment whose systemEnvironment is the compose map. */
    private fun binder(env: Map<String, String>): Binder {
        val environment = StandardEnvironment()
        // The test JVM's own system properties (a dead loopback Garmin URL) must not shadow the compose values.
        environment.propertySources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME)
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env),
        )
        OpenCoachEnvironment(DeferredLogs()).postProcessEnvironment(environment, SpringApplication())
        ConfigurationPropertySources.attach(environment)
        return Binder.get(environment)
    }

    private fun <T : Any> Binder.strict(prefix: String, type: Class<T>): T {
        val handler: BindHandler = NoUnboundElementsBindHandler(BindHandler.DEFAULT)
        return bind(prefix, Bindable.of(type), handler).orElse(null) ?: error("nothing bound for $prefix")
    }

    private inline fun <reified T : Any> Binder.strict(prefix: String): T = strict(prefix, T::class.java)

    private fun guardOf(env: Map<String, String>): Pair<DemoProperties, DemoStartGuard> {
        val b = binder(env)
        val demo = b.strict<DemoProperties>("garmincoach.demo")
        val auth = b.strict<AuthProperties>("garmincoach.auth")
        val coach = b.strict<CoachProperties>("garmincoach.coach")
        // Sections with no compose key keep their defaults, as in the application.
        val garmin = b.bind("garmincoach.garmin", Bindable.of(GarminProperties::class.java)).orElseGet { GarminProperties() }
        val feedback = b.bind("garmincoach.feedback", Bindable.of(FeedbackProperties::class.java)).orElseGet { FeedbackProperties() }
        return demo to DemoStartGuard(auth, coach, feedback, garmin)
    }

    /** Every backend key must be an allowed one: a key that could turn scheduling or Flyway off would break D15 silently. */
    private fun unknownKeys(env: Map<String, String>): List<String> =
        env.keys.filter { key -> key !in otherKeys && sections.none { key.startsWith("OPENCOACH_${it.uppercase()}_") } }

    @Test
    fun `the compose backend environment turns demo mode on and passes the start guard`() {
        val (demo, guard) = guardOf(backendEnvironment())
        assertThat(demo.enabled).isTrue()
        guard.check()
    }

    @Test
    fun `the compose backend environment holds only allowed keys`() {
        val env = backendEnvironment()
        assertThat(unknownKeys(env)).isEmpty()
        assertThat(unknownKeys(env + ("GARMINCOACH_SCHEDULING_ENABLED" to "false"))).containsExactly("GARMINCOACH_SCHEDULING_ENABLED")
        assertThat(unknownKeys(env + ("SPRING_FLYWAY_ENABLED" to "false"))).containsExactly("SPRING_FLYWAY_ENABLED")
    }

    @Test
    fun `every OPENCOACH_ name in the compose backend environment binds to a property`() {
        val env = backendEnvironment()
        assertThat(env.keys.filter { it.startsWith("OPENCOACH_") }).isNotEmpty()
        val b = binder(env)
        // NoUnboundElementsBindHandler throws for a key under the section that no property of the class takes (a typo).
        b.strict<DemoProperties>("garmincoach.demo")
        b.strict<AuthProperties>("garmincoach.auth")
        b.strict<CoachProperties>("garmincoach.coach")
        b.strict<GarminProperties>("garmincoach.garmin")
        b.strict<FoodProperties>("garmincoach.food")
        b.strict<SyncProperties>("garmincoach.sync")
        b.strict<SecurityProperties>("garmincoach.security")
        assertThat(b.strict<GarminProperties>("garmincoach.garmin").baseUrl.toString()).isEqualTo("http://stub:8090")
        assertThat(b.strict<FoodProperties>("garmincoach.food").dailyEstimateLimit).isEqualTo(1000)
        assertThat(b.strict<CoachProperties>("garmincoach.coach").dailyChatLimit).isEqualTo(1000)
    }

    @Test
    fun `a misspelled OPENCOACH_ name is caught by the strict binding and named`() {
        val env = backendEnvironment() + ("OPENCOACH_COACH_PROVDER" to "fake")
        assertThatThrownBy { binder(env).strict<CoachProperties>("garmincoach.coach") }
            .hasCauseInstanceOf(UnboundConfigurationPropertiesException::class.java)
            .hasStackTraceContaining("garmincoach.coach.provder")
    }

    @Test
    fun `a GitHub feedback token added to the compose environment makes the guard fail`() {
        val env = backendEnvironment() + ("OPENCOACH_FEEDBACK_GITHUBTOKEN" to "x")
        assertThatThrownBy { guardOf(env).second.check() }.hasMessageContaining("OPENCOACH_FEEDBACK_GITHUB_TOKEN")
    }

    @Test
    fun `changing the model in the compose environment makes the guard fail`() {
        val env = backendEnvironment() + ("OPENCOACH_COACH_PROVIDER" to "openai-compatible")
        assertThatThrownBy { guardOf(env).second.check() }.hasMessageContaining("OPENCOACH_COACH_PROVIDER=fake")
    }
}
