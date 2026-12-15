package dev.garmincoach.app.demo

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.config.CoachProperties
import dev.garmincoach.app.config.DemoProperties
import dev.garmincoach.app.config.DemoStartGuard
import dev.garmincoach.app.config.FeedbackProperties
import dev.garmincoach.app.config.GarminProperties
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.scheduling.support.CronExpression
import java.net.URI

/** ADR 0044 section 5.1 D2 without a database: the order of the conditions and the Garmin host rule. */
class DemoStartGuardTest {
    private val goodAuth = AuthProperties(enabled = true, username = "demo", password = "a long public password")

    private fun guard(
        auth: AuthProperties = goodAuth,
        provider: String = "fake",
        token: String? = null,
        baseUrl: String = "http://garmin-stub:8081",
    ) = DemoStartGuard(auth, CoachProperties(provider = provider), FeedbackProperties(githubToken = token), GarminProperties(baseUrl = URI.create(baseUrl)))

    @Test
    fun `a valid demo configuration passes`() {
        assertThatCode { guard().check() }.doesNotThrowAnyException()
    }

    @Test
    fun `the first unmet condition names itself, in the order of D2`() {
        val everythingWrong = guard(AuthProperties(enabled = false), provider = "none", token = "t", baseUrl = "https://personal.connectapi.garmin.com")
        assertThatThrownBy { everythingWrong.check() }.hasMessageContaining("OPENCOACH_AUTH_ENABLED")

        val fromBootstrap = guard(AuthProperties(enabled = true, username = "demo", password = "short"), provider = "none", token = "t", baseUrl = "https://garmin.com")
        assertThatThrownBy { fromBootstrap.check() }.hasMessageContaining("OPENCOACH_AUTH_USERNAME")

        assertThatThrownBy { guard(provider = "none", token = "t", baseUrl = "https://garmin.com").check() }.hasMessageContaining("OPENCOACH_COACH_PROVIDER")
        assertThatThrownBy { guard(token = "t", baseUrl = "https://garmin.com").check() }.hasMessageContaining("OPENCOACH_FEEDBACK_GITHUB_TOKEN")
        assertThatThrownBy { guard(baseUrl = "https://garmin.com").check() }.hasMessageContaining("OPENCOACH_GARMIN_BASEURL")
    }

    @ParameterizedTest
    @ValueSource(strings = ["https://garmin.com", "https://personal.connectapi.garmin.com", "https://PERSONAL.Connectapi.GARMIN.COM/x", "http://a.b.garmin.com:8080", "https://personal.connectapi.garmin.com./", "https://garmin.com."])
    fun `garmin dot com and its subdomains are refused, whatever the case`(url: String) {
        assertThatThrownBy { guard(baseUrl = url).check() }.hasMessageContaining("OPENCOACH_GARMIN_BASEURL")
    }

    @ParameterizedTest
    @ValueSource(strings = ["http://garmin-stub:8081", "http://notgarmin.com", "http://garmin.com.evil.example", "http://127.0.0.1:9"])
    fun `other hosts pass, also ones that merely contain garmin`(url: String) {
        assertThatCode { guard(baseUrl = url).check() }.doesNotThrowAnyException()
    }

    @Test
    fun `no message holds a configured value`() {
        val secret = "super-secret-LEAK"
        val failures = listOf(
            guard(AuthProperties(enabled = false, username = secret, password = secret)),
            guard(AuthProperties(enabled = true, username = "bad name", password = secret.take(8))),
            guard(provider = secret),
            guard(token = secret),
            guard(baseUrl = "https://$secret.garmin.com"),
        ).map { assertThatThrownBy { it.check() }.actual().message.orEmpty() }
        failures.forEach { assertThat(it).doesNotContain(secret) }
    }

    @Test
    fun `the default restart cron parses, and a bad one is refused at binding`() {
        assertThat(CronExpression.isValidExpression(DemoProperties().restartCron)).isTrue()
        assertThat(DemoProperties().enabled).isFalse()
        assertThatThrownBy { DemoProperties(restartCron = "not a cron") }.hasMessageContaining("restart-cron")
    }
}
