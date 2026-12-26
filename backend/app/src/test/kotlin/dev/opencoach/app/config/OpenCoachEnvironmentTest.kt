package dev.opencoach.app.config

import dev.opencoach.app.food.AppVersion
import dev.opencoach.app.persistence.AppLogin
import dev.opencoach.app.push.PushRelay
import dev.opencoach.app.settings.CoachProperties
import dev.opencoach.app.settings.FeedbackProperties
import org.apache.commons.logging.Log
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.logging.DeferredLogFactory
import org.springframework.boot.SpringApplication
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.core.io.support.SpringFactoriesLoader
import java.lang.reflect.Proxy

/** ADR 0039 phase 2 rulings R1 and R4: `OPENCOACH_*` env names, `GARMINCOACH_*` as the fallback, one WARN line. */
class OpenCoachEnvironmentTest {

    private val secret = "github_pat_FAKE_TOKEN_0123456789"

    private class Warnings {
        val lines = mutableListOf<String>()
        val log: Log = Proxy.newProxyInstance(Log::class.java.classLoader, arrayOf(Log::class.java)) { _, method, args ->
            if (method.name == "warn") lines += args[0].toString()
            if (method.name.startsWith("is")) true else null
        } as Log
    }

    private fun processed(env: Map<String, String>, warnings: Warnings = Warnings()): StandardEnvironment {
        val environment = StandardEnvironment()
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env),
        )
        OpenCoachEnvironment(DeferredLogFactory { warnings.log }).postProcessEnvironment(environment, org.springframework.boot.SpringApplication())
        return environment
    }

    private fun feedback(environment: StandardEnvironment): FeedbackProperties =
        Binder(ConfigurationPropertySources.get(environment)).bind("garmincoach.feedback", FeedbackProperties::class.java).get()

    @Test
    fun `an OPENCOACH name binds the garmincoach key`() {
        val bound = feedback(processed(mapOf("OPENCOACH_FEEDBACK_GITHUB_REPO" to "owner/name", "OPENCOACH_FEEDBACK_GITHUB_TOKEN" to secret)))

        assertThat(bound.repo).isEqualTo("owner/name")
        assertThat(bound.token).isEqualTo(secret)
    }

    @Test
    fun `an old GARMINCOACH name alone still binds`() {
        assertThat(feedback(processed(mapOf("GARMINCOACH_FEEDBACK_GITHUB_REPO" to "old/name"))).repo).isEqualTo("old/name")
    }

    @Test
    fun `with both names set the OPENCOACH value wins and the old name is reported as ignored`() {
        val warnings = Warnings()

        val bound = feedback(processed(mapOf("OPENCOACH_FEEDBACK_GITHUB_REPO" to "new/name", "GARMINCOACH_FEEDBACK_GITHUB_REPO" to "old/name"), warnings))

        assertThat(bound.repo).isEqualTo("new/name")
        assertThat(warnings.lines).containsExactly(
            "Old environment names in use: GARMINCOACH_FEEDBACK_GITHUB_REPO (rename them to OPENCOACH_*; they still work)" +
                "; ignored because the OPENCOACH_ name is set: GARMINCOACH_FEEDBACK_GITHUB_REPO",
        )
    }

    @Test
    fun `a blank OPENCOACH name counts as unset and the old value stays`() {
        val bound = feedback(processed(mapOf("OPENCOACH_FEEDBACK_GITHUB_REPO" to "  ", "GARMINCOACH_FEEDBACK_GITHUB_REPO" to "old/name")))

        assertThat(bound.repo).isEqualTo("old/name")
    }

    @Test
    fun `a literal placeholder on the old name resolves from the OPENCOACH name`() {
        val environment = processed(mapOf("OPENCOACH_ONE_VOICE_CHECK" to "true"))

        assertThat(environment.resolvePlaceholders("\${GARMINCOACH_ONE_VOICE_CHECK:false}")).isEqualTo("true")
        assertThat(processed(emptyMap()).resolvePlaceholders("\${GARMINCOACH_ONE_VOICE_CHECK:false}")).isEqualTo("false")
    }

    @Test
    fun `ADR 0050 P4 OPENCOACH_PUSH_RELAY=off turns the relay off, an empty name leaves the default, an address is kept`() {
        val placeholder = "\${GARMINCOACH_PUSH_RELAY:https://push.opencoach.nl}"
        fun relayFor(env: Map<String, String>) = PushRelay.parse(processed(env).resolvePlaceholders(placeholder), allowInsecure = false).address

        assertThat(relayFor(mapOf("OPENCOACH_PUSH_RELAY" to "off"))).isNull()
        assertThat(relayFor(mapOf("OPENCOACH_PUSH_RELAY" to " OFF "))).isNull()
        assertThat(relayFor(mapOf("OPENCOACH_PUSH_RELAY" to "false"))).isNull()
        assertThat(relayFor(mapOf("OPENCOACH_PUSH_RELAY" to ""))).describedAs("empty counts as not set: the default").isEqualTo("https://push.opencoach.nl")
        assertThat(relayFor(emptyMap())).isEqualTo("https://push.opencoach.nl")
        assertThat(relayFor(mapOf("OPENCOACH_PUSH_RELAY" to "https://relay.example"))).isEqualTo("https://relay.example")
    }

    @Test
    fun `OPENCOACH_COACH_APIKEY binds the coach api key`() {
        val environment = processed(mapOf("OPENCOACH_COACH_APIKEY" to secret))

        val bound = Binder(ConfigurationPropertySources.get(environment)).bind("garmincoach.coach", CoachProperties::class.java).get()

        assertThat(bound.apiKey).isEqualTo(secret)
    }

    @Test
    fun `AppLogin reads OPENCOACH_DB_APP_USERNAME from the environment`() {
        val login = AppLogin.from(processed(mapOf("OPENCOACH_DB_APP_USERNAME" to "coach_app", "OPENCOACH_DB_APP_PASSWORD" to "pw-Secret-1")))

        assertThat(login.username).isEqualTo("coach_app")
        assertThat(login.password()).isEqualTo("pw-Secret-1")
    }

    @Test
    fun `exactly one WARN lists the old names sorted without values, and none without old names`() {
        val warnings = Warnings()
        processed(
            mapOf(
                "GARMINCOACH_SYNC_ZONE" to "Europe/Amsterdam",
                "GARMINCOACH_FEEDBACK_GITHUB_TOKEN" to secret,
                "GARMINCOACH_BLANK" to "",
                "GARMINCOACH_BUILD_SHA" to "abc1234",
                "OPENCOACH_AUTH_USERNAME" to "someone",
            ),
            warnings,
        )

        assertThat(warnings.lines).containsExactly(
            "Old environment names in use: GARMINCOACH_FEEDBACK_GITHUB_TOKEN, GARMINCOACH_SYNC_ZONE (rename them to OPENCOACH_*; they still work)",
        )
        assertThat(warnings.lines.single()).doesNotContain(secret, "Europe/Amsterdam", "someone", "abc1234")

        val quiet = Warnings()
        processed(mapOf("OPENCOACH_SYNC_ZONE" to "UTC", "GARMINCOACH_BUILD_SHA" to "abc1234", "PATH" to "/bin"), quiet)
        assertThat(quiet.lines).isEmpty()
    }

    @Test
    fun `a source ahead of systemEnvironment (command line, SPRING_APPLICATION_JSON) beats the OPENCOACH name`() {
        val environment = StandardEnvironment()
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, mapOf("OPENCOACH_FEEDBACK_GITHUB_REPO" to "env/name")),
        )
        environment.propertySources.addFirst(MapPropertySource("commandLineArgs", mapOf("garmincoach.feedback.github-repo" to "cli/name")))

        OpenCoachEnvironment(DeferredLogFactory { Warnings().log }).postProcessEnvironment(environment, SpringApplication())

        assertThat(feedback(environment).repo).isEqualTo("cli/name")
    }

    @Test
    fun `without a systemEnvironment source nothing throws and nothing is logged`() {
        val environment = StandardEnvironment()
        environment.propertySources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)
        val warnings = Warnings()

        OpenCoachEnvironment(DeferredLogFactory { warnings.log }).postProcessEnvironment(environment, SpringApplication())

        assertThat(warnings.lines).isEmpty()
        assertThat(environment.propertySources.contains(OpenCoachEnvironment.ALIAS_SOURCE)).isFalse()
    }

    @Test
    fun `the processor is registered in spring factories`() {
        // Boot's own processors need other constructor arguments: their failures are ignored, ours must load.
        val loaded = SpringFactoriesLoader.forDefaultResourceLocation(javaClass.classLoader).load(
            EnvironmentPostProcessor::class.java,
            SpringFactoriesLoader.ArgumentResolver.of(DeferredLogFactory::class.java, DeferredLogFactory { Warnings().log }),
            SpringFactoriesLoader.FailureHandler.handleMessage { _, _ -> },
        )

        assertThat(loaded).hasAtLeastOneElementOfType(OpenCoachEnvironment::class.java)
    }

    @Test
    fun `the build sha comes from OPENCOACH_BUILD_SHA, else from the old name`() {
        assertThat(AppVersion.buildShaFrom(mapOf("OPENCOACH_BUILD_SHA" to "new1234", "GARMINCOACH_BUILD_SHA" to "old1234"))).isEqualTo("new1234")
        assertThat(AppVersion.buildShaFrom(mapOf("OPENCOACH_BUILD_SHA" to " ", "GARMINCOACH_BUILD_SHA" to "old1234"))).isEqualTo("old1234")
        assertThat(AppVersion.buildShaFrom(mapOf("GARMINCOACH_BUILD_SHA" to "old1234"))).isEqualTo("old1234")
        assertThat(AppVersion.buildShaFrom(emptyMap())).isNull()
    }
}
