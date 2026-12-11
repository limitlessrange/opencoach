package dev.garmincoach.app.config

import dev.garmincoach.app.food.AppVersion
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.core.env.StandardEnvironment
import java.net.URI

/** ADR 0032 section 4: the switches, the start line and the secret token. */
class FeedbackPropertiesTest {

    private val token = "github_pat_FAKE_TOKEN_0123456789"

    private fun props(token: String? = this.token, repo: String? = "example-owner/opencoach", api: String = "https://api.github.com", publicUrl: String? = null) =
        FeedbackProperties(githubToken = token, githubRepo = repo, apiUrl = URI.create(api), publicUrl = publicUrl)

    @Test
    fun `toString hides the token`() {
        val text = props().toString()

        assertThat(text).doesNotContain(token, "FAKE_TOKEN", "github_pat").contains("<redacted>")
        assertThat(props(token = null).toString()).contains("githubToken=unset")
    }

    @Test
    fun `the token and the repo come from the environment names of the compose file`() {
        val env = StandardEnvironment().also {
            it.propertySources.addFirst(
                SystemEnvironmentPropertySource(
                    "test",
                    mapOf(
                        "GARMINCOACH_FEEDBACK_GITHUB_TOKEN" to token,
                        "GARMINCOACH_FEEDBACK_GITHUB_REPO" to "owner/name",
                        "GARMINCOACH_FEEDBACK_PUBLIC_URL" to "https://garmin.example.org/",
                    ),
                ),
            )
        }

        val bound = Binder(ConfigurationPropertySources.get(env)).bind("garmincoach.feedback", FeedbackProperties::class.java).get()

        assertThat(bound.token).isEqualTo(token)
        assertThat(bound.repo).isEqualTo("owner/name")
        assertThat(bound.publicBase).isEqualTo("https://garmin.example.org")
        assertThat(bound.status()).isEqualTo(FeedbackProperties.Status.On("owner/name"))
    }

    @Test
    fun `an invalid repo is off with the reason`() {
        for (repo in listOf("garmincoach", "a/b/c", "owner/na me", "../x", "ghp_x/", "owner/..", "owner/.", "owner/...")) {
            val status = props(repo = repo).status()

            assertThat(status).describedAs(repo).isInstanceOf(FeedbackProperties.Status.Off::class.java)
            assertThat(status.line).isEqualTo("Feedback to GitHub: off (OPENCOACH_FEEDBACK_GITHUB_REPO is not owner/name)")
            assertThat(status.line).describedAs("the bad value is not echoed").doesNotContain(repo)
        }
        assertThat(props(repo = null).status().line).isEqualTo("Feedback to GitHub: off (OPENCOACH_FEEDBACK_GITHUB_REPO is not set)")
        assertThat(props(repo = "Example-Owner/open.coach_2").status()).isEqualTo(FeedbackProperties.Status.On("Example-Owner/open.coach_2"))
    }

    @Test
    fun `no token or a blank token is off, and the start line says on or off without the token`() {
        for (blank in listOf(null, "", "   ")) {
            assertThat(props(token = blank).status().line).isEqualTo("Feedback to GitHub: off (OPENCOACH_FEEDBACK_GITHUB_TOKEN is not set)")
        }
        assertThat(props().status().line).isEqualTo("Feedback to GitHub: on (example-owner/opencoach)").doesNotContain(token)
    }

    @Test
    fun `http api-url is refused unless loopback`() {
        assertThatThrownBy { props(api = "http://api.github.com") }.isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("api-url")
        assertThatThrownBy { props(api = "http://192.168.1.5:8080") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { props(api = "ftp://api.github.com") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThat(props(api = "http://127.0.0.1:8089").apiUrl).isEqualTo(URI.create("http://127.0.0.1:8089"))
        assertThat(props(api = "https://ghe.example.org/api/v3").apiUrl.host).isEqualTo("ghe.example.org")
    }

    @Test
    fun `a blank public url means screenshots off and a trailing slash is dropped`() {
        assertThat(props(publicUrl = "  ").publicBase).isNull()
        assertThat(props(publicUrl = null).publicBase).isNull()
        assertThat(props(publicUrl = "https://x.example/").publicBase).isEqualTo("https://x.example")
    }

    @Test
    fun `a public url that is not an absolute https url turns screenshots off with a reason and does not echo the value`() {
        for (bad in listOf("http://garmin.example.org", "/settings", "garmin.example.org", "ftp://x.example", "https://", "https://u:secret@x.example", "https://bad host")) {
            val p = props(publicUrl = bad)

            assertThat(p.publicBase).describedAs(bad).isNull()
            assertThat(p.status().line).describedAs(bad)
                .isEqualTo("Feedback to GitHub: on (example-owner/opencoach); screenshots off: OPENCOACH_FEEDBACK_PUBLIC_URL is not an absolute https URL")
                .doesNotContain(bad)
        }
        assertThat(props(publicUrl = "https://garmin.example.org:8443/base/").publicBase).isEqualTo("https://garmin.example.org:8443/base")
        assertThat(props(publicUrl = null).status().line).isEqualTo("Feedback to GitHub: on (example-owner/opencoach)")
    }

    @Test
    fun `the server line is the version with the first 7 characters of the build sha`() {
        assertThat(AppVersion.serverVersion("0.1.0", "3f2a9c1d8e7b6a5")).isEqualTo("0.1.0 3f2a9c1")
        assertThat(AppVersion.serverVersion("0.1.0", null)).isEqualTo("0.1.0")
        assertThat(AppVersion.serverVersion("0.1.0", "  ")).isEqualTo("0.1.0")
        assertThat(AppVersion.shaOf(" abc ")).isEqualTo("abc")
    }
}
