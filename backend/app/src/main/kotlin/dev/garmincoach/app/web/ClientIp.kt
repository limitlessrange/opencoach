package dev.garmincoach.app.web

import jakarta.servlet.http.HttpServletRequest
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * The throttle key for a request's client (ADR 0018 R13). The backend trusts no forwarded-headers machinery: the
 * client is the RIGHTMOST `X-Forwarded-For` entry (the one Nginx Proxy Manager appends) when it is an IP literal,
 * otherwise the TCP peer. IPv6 is keyed on its /64. Anything unparseable shares one `unknown` key. Never does a DNS
 * lookup and never returns raw header text, so it is safe to log.
 */
object ClientIp {
    const val UNKNOWN = "unknown"
    private const val FORWARDED_FOR = "X-Forwarded-For"
    private val IPV4 = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private val IPV6_CHARS = Regex("""[0-9a-fA-F:.]{2,45}""")

    fun of(request: HttpServletRequest): String {
        val rightmost = request.getHeaders(FORWARDED_FOR).toList().flatMap { it.split(',') }.lastOrNull()
        return rightmost?.let { key(it) } ?: key(request.remoteAddr) ?: UNKNOWN
    }

    /** The key for an IP literal, or null when [text] is not one. */
    fun key(text: String?): String? {
        val t = text?.trim() ?: return null
        val address = when {
            IPV4.matchEntire(t)?.groupValues?.drop(1)?.all { it.toInt() <= 255 } == true -> literal(t)
            // In brackets the JDK parses a literal only and never falls back to a name lookup: without them, text like
            // "dead:beef" that is not a valid IPv6 literal would be resolved as a host name.
            ':' in t && IPV6_CHARS.matches(t) -> literal("[$t]")
            else -> null
        } ?: return null
        return when (address) {
            is Inet4Address -> address.hostAddress
            is Inet6Address -> address.address.take(8).joinToString("") { "%02x".format(it) } + "/64"
            else -> null
        }
    }

    /** Only called with text that is made of digits, dots, colons and hex digits, so this never resolves a name. */
    private fun literal(text: String): InetAddress? = try {
        InetAddress.getByName(text)
    } catch (_: java.net.UnknownHostException) {
        null
    }
}
