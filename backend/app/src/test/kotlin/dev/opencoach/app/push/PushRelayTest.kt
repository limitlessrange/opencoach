package dev.opencoach.app.push

import dev.opencoach.app.config.NotificationConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.json.JsonMapper
import dev.opencoach.app.web.AppPushResponse

/**
 * ADR 0050 P4: `garmincoach.push.relay` is read at start. Wrong = the server does not start, with a message that names the setting (never its value, it
 * could hold a password); empty = no relay.
 */
class PushRelayTest {

    @Test
    fun `a good address is kept without its trailing slash, https only unless the test switch is on`() {
        assertThat(PushRelay.parse("https://push.opencoach.nl", allowInsecure = false).address).isEqualTo("https://push.opencoach.nl")
        assertThat(PushRelay.parse("  https://push.opencoach.nl/  ", allowInsecure = false).address).isEqualTo("https://push.opencoach.nl")
        assertThat(PushRelay.parse("https://relay.example:8443", allowInsecure = false).address).isEqualTo("https://relay.example:8443")
        assertThat(PushRelay.parse("http://127.0.0.1:9", allowInsecure = true).address).isEqualTo("http://127.0.0.1:9")
    }

    @Test
    fun `an empty or missing setting is no relay, and no address is the relay's`() {
        for (empty in listOf(null, "", "   ")) {
            val relay = PushRelay.parse(empty, allowInsecure = false)
            assertThat(relay.address).isNull()
            assertThat(relay.matches("https://push.opencoach.nl/v1/push/${"a".repeat(64)}")).isFalse()
            assertThat(relay.isRelayHost("push.opencoach.nl")).isFalse()
        }
    }

    @Test
    fun `off, in any case and trimmed, and false (what YAML makes of an unquoted off) turn the relay off`() {
        for (off in listOf("off", "OFF", "Off", "  off  ", "false", "FALSE", " False\t")) {
            val relay = PushRelay.parse(off, allowInsecure = false)
            assertThat(relay.address).describedAs("'$off'").isNull()
            assertThat(relay.endpointPrefix).isNull()
            assertThat(relay.matches("https://push.opencoach.nl/v1/push/${"a".repeat(64)}")).isFalse()
        }
        assertThatThrownBy { PushRelay.parse("offline", allowInsecure = false) }.hasMessageContaining("garmincoach.push.relay")
    }

    @Test
    fun `a wrong setting stops with a message that names the setting and does not repeat its value`() {
        val wrong = listOf(
            "http://push.opencoach.nl" to "http without the test switch",
            "push.opencoach.nl" to "no scheme",
            "ftp://push.opencoach.nl" to "another scheme",
            "https://" to "no host",
            "https://push.opencoach.nl/v1" to "a path",
            "https://push.opencoach.nl//" to "a path of slashes",
            "https://push.opencoach.nl?x=1" to "a query",
            "https://push.opencoach.nl/?" to "an empty query",
            "https://push.opencoach.nl#x" to "a fragment",
            "https://user:secret-pw@push.opencoach.nl" to "user info",
            "https://push opencoach.nl" to "a space",
            "https://push.opencoach.nl." to "a trailing dot",
        )
        for ((value, why) in wrong) {
            assertThatThrownBy { PushRelay.parse(value, allowInsecure = false) }
                .describedAs(why).isInstanceOf(IllegalStateException::class.java).hasMessageContaining("garmincoach.push.relay")
                .message().doesNotContain("secret-pw").doesNotContain(value)
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PushProperties::class)
    class RelayOnly {
        @Bean
        fun pushRelay(properties: PushProperties): PushRelay = NotificationConfiguration().pushRelay(properties)
    }

    private val runner = ApplicationContextRunner().withUserConfiguration(RelayOnly::class.java)

    @Test
    fun `the server does not start with a wrong relay setting, and starts with the right one, an empty one and the default of none`() {
        runner.withPropertyValues("garmincoach.push.relay=https://push.opencoach.nl/some/path").run { context ->
            assertThat(context.startupFailure).describedAs("the context fails").isNotNull()
            assertThat(generateSequence(context.startupFailure) { it.cause }.map { it.message.orEmpty() }.toList())
                .anyMatch { it.contains("garmincoach.push.relay") }
        }
        runner.withPropertyValues("garmincoach.push.relay=https://push.opencoach.nl").run { context ->
            assertThat(context.getBean(PushRelay::class.java).address).isEqualTo("https://push.opencoach.nl")
        }
        runner.withPropertyValues("garmincoach.push.relay=").run { context ->
            assertThat(context.getBean(PushRelay::class.java).address).describedAs("empty: no relay").isNull()
        }
        for (off in listOf("off", "OFF", "false")) {
            runner.withPropertyValues("garmincoach.push.relay=$off").run { context ->
                assertThat(context.getBean(PushRelay::class.java).address).describedAs("'$off'").isNull()
            }
        }
        runner.run { context -> assertThat(context.getBean(PushRelay::class.java).address).isNull() }
        runner.withPropertyValues("garmincoach.push.relay=http://127.0.0.1:9").run { context ->
            assertThat(context.startupFailure).describedAs("http without the test switch").isNotNull()
        }
        runner.withPropertyValues("garmincoach.push.relay=http://127.0.0.1:9", "garmincoach.push.allow-insecure-endpoints=true").run { context ->
            assertThat(context.getBean(PushRelay::class.java).address).isEqualTo("http://127.0.0.1:9")
        }
    }

    @Test
    fun `P6 the answer is relay as a string, or an explicit null`() {
        val mapper = JsonMapper.builder().build()
        assertThat(mapper.writeValueAsString(AppPushResponse("https://push.opencoach.nl"))).isEqualTo("""{"relay":"https://push.opencoach.nl"}""")
        assertThat(mapper.writeValueAsString(AppPushResponse(PushRelay.NONE.address))).isEqualTo("""{"relay":null}""")
    }
}
