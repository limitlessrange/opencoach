package dev.garmincoach.app.integrations

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.InetAddress

/** ADR 0021 section 6.1: https only for ICS, http allowed for Mealie, link-local hosts refused. */
class UrlPolicyTest {
    private val http = OutboundHttp(resolve = { host ->
        when (host) {
            "metadata.example" -> listOf(InetAddress.getByAddress(host, byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())))
            "calendar.example", "mealie.lan" -> listOf(InetAddress.getByAddress(host, byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
            else -> if (host.first().isDigit() || host.startsWith("[")) listOf(InetAddress.getByName(host)) else throw java.net.UnknownHostException()
        }
    })
    private val strict = UrlPolicy(allowInsecureFeeds = false, http = http)
    private val lenient = UrlPolicy(allowInsecureFeeds = true, http = http)

    @Test
    fun `a feed must be https, webcal counts as https, and http is refused unless the stub stack allows it`() {
        assertThat(strict.feed("https://calendar.example/a.ics")).isNotNull()
        assertThat(strict.feed("webcal://calendar.example/a.ics")?.scheme).isEqualTo("https")
        assertThat(strict.feed("WEBCAL://calendar.example/a.ics")?.scheme).isEqualTo("https")
        assertThat(strict.feed("HTTPS://calendar.example/a.ics")?.scheme).describedAs("the scheme is case-insensitive").isEqualToIgnoringCase("https")
        assertThat(strict.feed("http://calendar.example/a.ics")).isNull()
        assertThat(strict.feed("HTTP://calendar.example/a.ics")).isNull()
        assertThat(strict.mealieBase("HTTP://mealie.example:9000/")?.scheme).isEqualTo("http")
        assertThat(lenient.feedScheme("HTTP")).isTrue()
        assertThat(lenient.feed("http://calendar.example/a.ics")).isNotNull()
        assertThat(strict.feedScheme("http")).isFalse()
        assertThat(strict.feedScheme("https")).isTrue()
        assertThat(lenient.feedScheme("http")).isTrue()
        assertThat(strict.feedScheme(null)).isFalse()
    }

    @Test
    fun `a feed link with credentials, control characters, no host, too long or junk is refused`() {
        listOf(
            "https://user:pw@calendar.example/a.ics", "https://calendar.example/a\n.ics", "https:///a.ics", "https://", "ftp://calendar.example/a.ics",
            "calendar.example/a.ics", "", "   ", null, "https://calendar.example/" + "a".repeat(2100), "https://calendar.example/a b.ics",
        ).forEach { assertThat(strict.feed(it)).describedAs("$it".take(60)).isNull() }
    }

    @Test
    fun `a host that is or resolves to a link-local address is refused, an unresolvable one is accepted and fails later`() {
        assertThat(strict.feed("https://169.254.169.254/a.ics")).isNull()
        assertThat(strict.feed("https://metadata.example/a.ics")).isNull()
        assertThat(strict.feed("https://[fe80::1]/a.ics")).isNull()
        assertThat(strict.feed("https://unknown.example/a.ics")).isNotNull()
        assertThat(strict.mealieBase("http://metadata.example")).isNull()
    }

    @Test
    fun `Mealie may be http, its address is normalised and credentials, queries and fragments are refused`() {
        assertThat(strict.mealieBase("http://mealie.lan:9000")?.toString()).isEqualTo("http://mealie.lan:9000")
        assertThat(strict.mealieBase("  https://mealie.lan/mealie/  ")?.toString()).isEqualTo("https://mealie.lan/mealie")
        assertThat(strict.mealieBase("http://mealie.lan/")?.toString()).isEqualTo("http://mealie.lan")
        listOf("ftp://mealie.lan", "http://u:p@mealie.lan", "http://mealie.lan/?x=1", "http://mealie.lan/#x", "mealie.lan:9000", "", null).forEach {
            assertThat(strict.mealieBase(it)).describedAs("$it").isNull()
        }
    }

    @Test
    fun `a language model address may be http or https, keeps its path with a trailing slash, and refuses credentials, queries, fragments and link-local hosts`() {
        assertThat(strict.modelBase("https://generativelanguage.example/v1beta/openai")?.toString()).isEqualTo("https://generativelanguage.example/v1beta/openai/")
        assertThat(strict.modelBase("  http://mealie.lan:11434/v1/  ")?.toString()).isEqualTo("http://mealie.lan:11434/v1/")
        assertThat(strict.modelBase("http://mealie.lan")?.toString()).isEqualTo("http://mealie.lan/")
        assertThat(strict.modelBase("HTTP://mealie.lan/v1")?.scheme).isEqualTo("http")
        listOf("ftp://mealie.lan/v1/", "http://u:p@mealie.lan/v1/", "http://mealie.lan/v1/?key=x", "http://mealie.lan/v1/#x", "mealie.lan:11434/v1", "", null, "http://metadata.example/v1/", "http://169.254.169.254/v1/")
            .forEach { assertThat(strict.modelBase(it)).describedAs("$it").isNull() }
        // A stored address was checked when it was saved: it is only parsed again.
        assertThat(strict.modelBase("http://metadata.example/v1/", checkHost = false)?.toString()).isEqualTo("http://metadata.example/v1/")
    }
}
