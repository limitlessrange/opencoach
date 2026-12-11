package dev.garmincoach.app.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest

/** ADR 0018 R13. */
class ClientIpTest {
    private fun ip(peer: String = "172.18.0.5", vararg xff: String) =
        ClientIp.of(MockHttpServletRequest().also { r -> r.remoteAddr = peer; xff.forEach { r.addHeader("X-Forwarded-For", it) } })

    @Test
    fun `without X-Forwarded-For the TCP peer is the client`() {
        assertThat(ip()).isEqualTo("172.18.0.5")
    }

    @Test
    fun `the rightmost entry wins, whatever the client put on the left`() {
        assertThat(ip(xff = arrayOf("6.6.6.6, 7.7.7.7, 203.0.113.9"))).isEqualTo("203.0.113.9")
        assertThat(ip(xff = arrayOf("6.6.6.6", "203.0.113.9"))).describedAs("several header lines").isEqualTo("203.0.113.9")
    }

    @Test
    fun `a rightmost entry that is not an IP literal falls back to the TCP peer and never to the raw text`() {
        for (junk in listOf("evil.example.com", "999.1.1.1", "1.2.3", "<script>", "", "  ", "1.1.1.1:80", "fe80::1%eth0", "::g", "dead:beef", "a:b:c", "1:2:3:4:5:6:7:8:9")) {
            val key = ip(xff = arrayOf("203.0.113.9, $junk"))
            assertThat(key).describedAs(junk).isEqualTo("172.18.0.5")
        }
    }

    // The colon-junk entries above ("dead:beef", ...) prove only the fallback to the TCP peer. That they cause no NAME
    // LOOKUP comes from parsing them in brackets (ClientIp.key); the test JVM cannot resolve names anyway
    // (gradle/test-hosts), so no assertion here can observe a lookup.
    @Test
    fun `valid IPv6 literals still parse in brackets and key on their slash 64`() {
        assertThat(ClientIp.key("2001:db8::1")).isEqualTo("20010db800000000/64")
        assertThat(ClientIp.key("::")).isEqualTo("0000000000000000/64")
        assertThat(ClientIp.key("::ffff:1.2.3.4")).isEqualTo("1.2.3.4")
        assertThat(ClientIp.key("1:2:3:4:5:6:1.2.3.4")).isEqualTo("0001000200030004/64")
    }

    @Test
    fun `IPv6 is keyed on its slash 64 and v4-mapped addresses as v4`() {
        assertThat(ip(xff = arrayOf("2001:db8:1:2:aaaa:bbbb:cccc:dddd"))).isEqualTo(ip(xff = arrayOf("2001:db8:1:2::1"))).endsWith("/64")
        assertThat(ip(xff = arrayOf("2001:db8:1:3::1"))).isNotEqualTo(ip(xff = arrayOf("2001:db8:1:2::1")))
        assertThat(ip(xff = arrayOf("::ffff:203.0.113.9"))).isEqualTo("203.0.113.9")
    }

    @Test
    fun `an unparseable peer too lands in the one unknown bucket`() {
        assertThat(ip(peer = "not-an-ip")).isEqualTo("unknown")
    }
}
