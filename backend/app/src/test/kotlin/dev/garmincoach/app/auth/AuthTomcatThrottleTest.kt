package dev.garmincoach.app.auth

import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.atomic.AtomicInteger

/**
 * ADR 0018 R13 on a REAL Tomcat (MockMvc skips the connector and any valve): a client that spoofs `X-Forwarded-For`
 * cannot choose its throttle key, and junk headers cannot grow the throttle maps.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=correct horse battery",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@Import(PostgresTestContainer::class)
@ExtendWith(OutputCaptureExtension::class)
class AuthTomcatThrottleTest {
    @LocalServerPort var port: Int = 0
    @Autowired lateinit var throttle: LoginThrottle

    private val http = HttpClient.newHttpClient()
    private val names = AtomicInteger()

    private fun login(xff: String?, name: String = "nobody${names.incrementAndGet()}"): Int {
        val builder = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/auth/login"))
            .header("Content-Type", "application/json").header("Origin", ALLOWED_ORIGIN)
            .POST(HttpRequest.BodyPublishers.ofString("""{"username":"$name","password":"wrong wrong wrong","client":"WEB"}"""))
        if (xff != null) builder.header("X-Forwarded-For", xff)
        return http.send(builder.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    @Test
    fun `rotating the left entries of X-Forwarded-For does not escape the per-IP limit`() {
        // 203.0.113.50 is what the proxy appended; everything to its left is chosen by the attacker.
        repeat(5) { assertThat(login("10.0.0.$it, 203.0.113.50")).isEqualTo(401) }
        assertThat(login("10.9.9.9, 203.0.113.50")).isEqualTo(429)
        assertThat(login("1.2.3.4, 203.0.113.51")).describedAs("another proxy-appended client is not affected").isEqualTo(401)
    }

    @Test
    fun `junk X-Forwarded-For falls back to the peer and does not grow the maps`(output: CapturedOutput) {
        val before = throttle.trackedKeys()
        repeat(40) { login("evil-$it.example.com, <script>$it") }
        val after = throttle.trackedKeys()
        // the peer key (127.0.0.1) is the only new IP key; blocked attempts add no usernames beyond the 5 allowed
        assertThat(after.first - before.first).isLessThanOrEqualTo(1)
        assertThat(after.second - before.second).isLessThanOrEqualTo(5)
        assertThat(output.all).doesNotContain("evil-").doesNotContain("<script>")
    }
}
