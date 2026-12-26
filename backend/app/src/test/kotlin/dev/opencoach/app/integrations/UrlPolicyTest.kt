package dev.opencoach.app.integrations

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

    private fun address(literal: String) = InetAddress.getByName(literal)

    private val lookups = mutableListOf<String>()
    private val modelHttp = OutboundHttp(resolve = { host ->
        lookups += host
        when (host) {
            "public.example", "public.example." -> listOf(address("93.184.216.34"))
            "public6.example" -> listOf(address("2606:2800:220:1:248:1893:25c8:1946"))
            "mixed.example" -> listOf(address("192.168.1.5"), address("93.184.216.34"))
            "mixedlinklocal.example" -> listOf(address("192.168.1.5"), address("169.254.169.254"))
            "home.example" -> listOf(address("192.168.1.5"), address("10.1.2.3"))
            "vpn.example" -> listOf(address("100.100.1.1"))
            "ula.example" -> listOf(address("fd00::5"))
            "ollama.lan", "nas.local", "gpu" -> listOf(address("93.184.216.34")) // local by its form: whatever it resolves to
            "host.docker.internal" -> listOf(address("192.168.65.254"))
            "localhost" -> listOf(address("127.0.0.1"))
            "134744072." -> listOf(address("8.8.8.8")) // the closing dot would make the JDK ask a name server
            else -> if (host.first().isDigit() || host.startsWith("[")) listOf(InetAddress.getByName(host)) else throw java.net.UnknownHostException()
        }
    })
    private val models = UrlPolicy(allowInsecureFeeds = false, http = modelHttp)

    @Test
    fun `plain http for a language model is refused for a public name, a public literal, a mixed or an unresolvable name (R34)`() {
        listOf(
            "http://api.example.com/v1", "http://public.example/v1", "http://public6.example/v1", "http://mixed.example/v1", "http://mixedlinklocal.example/v1",
            "http://unknown.example/v1", "http://8.8.8.8/v1", "http://[2606:4700:4700::1111]/v1", "http://100.63.255.255/v1", "http://100.128.0.1/v1",
            "http://169.254.169.254/v1", "http://[fe80::1]/v1", "http://172.32.0.1/v1", "http://LOCALHOST.evil.com/v1",
        ).forEach { assertThat(models.modelBase(it)).describedAs(it).isNull() }
    }

    @Test
    fun `plain http for a language model is accepted for localhost, a private or shared-space address, a local name or a name that resolves only to private addresses (R34)`() {
        listOf(
            "http://LOCALHOST:11434/v1", "http://127.0.0.1:1234/v1", "http://192.168.1.20:8000/v1", "http://10.0.0.5/v1", "http://172.16.4.4/v1",
            "http://100.64.0.1/v1", "http://100.127.255.255/v1", "http://[fd00::1]/v1", "http://[::1]:8080/v1", "http://ollama.lan/v1", "http://nas.local/v1",
            "http://gpu:11434/v1", "http://host.docker.internal:11434/v1", "http://home.example/v1", "http://vpn.example/v1", "http://ula.example/v1",
        ).forEach { assertThat(models.modelBase(it)).describedAs(it).isNotNull() }
    }

    @Test
    fun `an address written as one number is no name, it is refused when it stands for a public address or none (R34)`() {
        // 134744072 = 8.8.8.8; 0x08080808 = 8.8.8.8 (the JDK refuses to parse it: it stands for no address)
        listOf("http://134744072/v1", "http://0x08080808/v1", "http://0X08080808/v1", "http://4294967295/v1", "http://134744072./v1", "http://99999999999999999999/v1")
            .forEach { assertThat(models.modelBase(it)).describedAs(it).isNull() }
    }

    @Test
    fun `an address written as one number is judged by the address it stands for, and a name that starts with a digit is still a name (R34)`() {
        assertThat(models.modelBase("http://2130706433/v1")).describedAs("127.0.0.1").isNotNull()
        assertThat(models.modelBase("http://3232235777/v1")).describedAs("192.168.1.1").isNotNull()
        assertThat(models.modelBase("http://4090box:11434/v1")).describedAs("a name, local by its form").isNotNull()
        assertThat(models.modelBase("http://134744072/v1", checkHost = false)).describedAs("a stored address is not judged again").isNotNull()
    }

    @Test
    fun `the odd forms of a public or unspecified address are refused, the private ones in an odd form are accepted (R34)`() {
        listOf(
            "http://[::ffff:8.8.8.8]/v1", "http://[::8.8.8.8]/v1", "http://[::127.0.0.1]/v1", "http://0.0.0.0/v1", "http://[::]/v1", "http://008.8.8.8/v1",
            "http://public.example./v1", "http://%38.8.8.8/v1", "http://LOCALHOST@8.8.8.8/v1",
        ).forEach { assertThat(models.modelBase(it)).describedAs(it).isNull() }
        listOf("http://[::ffff:192.168.1.5]/v1", "HTTP://NAS.LOCAL/v1").forEach { assertThat(models.modelBase(it)).describedAs(it).isNotNull() }
    }

    @Test
    fun `https for a language model to a public host is unchanged, and a stored address is not judged again`() {
        assertThat(models.modelBase("https://public.example/v1")?.toString()).isEqualTo("https://public.example/v1/")
        assertThat(models.modelBase("https://api.example.com/v1")?.toString()).describedAs("a name that does not resolve is not refused over https").isEqualTo("https://api.example.com/v1/")
        assertThat(models.modelBase("https://mixedlinklocal.example/v1")).isNull()
        assertThat(models.modelBase("http://public.example/v1", checkHost = false)?.toString()).isEqualTo("http://public.example/v1/")
        assertThat(models.modelBase("http://8.8.8.8/v1", checkHost = false)?.toString()).isEqualTo("http://8.8.8.8/v1/")
    }

    @Test
    fun `a model address is looked up once at most and a host with a local form is not judged by its addresses`() {
        lookups.clear()
        models.modelBase("http://public.example/v1")
        assertThat(lookups).describedAs("a public name over http").containsExactly("public.example")
        lookups.clear()
        models.modelBase("http://home.example/v1")
        assertThat(lookups).describedAs("a private name over http").containsExactly("home.example")
        lookups.clear()
        models.modelBase("https://public.example/v1")
        assertThat(lookups).describedAs("a public name over https").containsExactly("public.example")
        lookups.clear()
        assertThat(models.modelBase("http://ollama.lan/v1")).describedAs("local by its form although it resolves to a public address").isNotNull()
        assertThat(lookups).containsExactly("ollama.lan")
        lookups.clear()
        models.modelBase("http://stored.example/v1", checkHost = false)
        assertThat(lookups).describedAs("a stored address").isEmpty()
    }

    @Test
    fun `a feed and a Mealie address are as they were, plain http to a public name stays possible for Mealie`() {
        assertThat(models.mealieBase("http://public.example:9000")).isNotNull()
        assertThat(models.mealieBase("http://mixedlinklocal.example")).isNull()
        assertThat(models.feed("https://public.example/a.ics")).isNotNull()
    }
}
