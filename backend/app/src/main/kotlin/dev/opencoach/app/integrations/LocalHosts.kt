package dev.opencoach.app.integrations

import java.net.InetAddress
import java.net.UnknownHostException

/**
 * ADR 0048 R34: "this host is local" in ONE place, read by `UrlPolicy.modelBase` (plain `http` for a language model) and by
 * `ModelPrices.isLocal` (the coach's costs). By its FORM, with no name lookup: `localhost`, `host.docker.internal`, a name
 * without a dot (not an address written as one number such as `134744072`: that is no name and is never local by form), a name
 * ending in `.local`, `.lan`, `.internal` or `.home.arpa`, or an IP literal of the machine or a private network (loopback, 10/8, 172.16/12, 192.168/16, link-local, fc00::/7 and 100.64/10, which VPNs such as Tailscale use).
 * Link-local counts as local here as it always did for the costs; the policy refuses it before this is asked.
 */
internal object LocalHosts {
    /** True when [rawHost] (as `URI.host` gives it: brackets around an IPv6 literal allowed) is local by its form. */
    fun isLocalByForm(rawHost: String?): Boolean {
        val host = rawHost?.lowercase()?.removeSurrounding("[", "]")?.trimEnd('.') ?: return false
        if (host.isEmpty()) return false
        // R34: an address written as one number (134744072, 0x08080808) is no name; the JDK reads it as the address it stands for
        if (ONE_NUMBER.matches(host)) return false
        if (host == "localhost" || host == "host.docker.internal" || !host.contains('.') && !host.contains(':')) return true
        if (IPV4.matches(host) || host.contains(':')) return literalIsLocal(host)
        return LOCAL_SUFFIXES.any { host.endsWith(it) }
    }

    /** True when [address] is of the machine or a private network (the same ranges as [isLocalByForm] names for a literal). */
    fun isLocalAddress(address: InetAddress): Boolean {
        val bytes = address.address
        val uniqueLocal = bytes.size == IPV6_BYTES && (bytes[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL_PREFIX
        val sharedSpace = bytes.size == IPV4_BYTES && (bytes[0].toInt() and BYTE) == SHARED_FIRST && (bytes[1].toInt() and SHARED_SECOND_MASK) == SHARED_SECOND_PREFIX
        return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || uniqueLocal || sharedSpace
    }

    private fun literalIsLocal(host: String): Boolean {
        val address = try {
            InetAddress.getByName(host) // an IP literal: parsed, never resolved
        } catch (_: UnknownHostException) {
            return false
        }
        return isLocalAddress(address)
    }

    private val IPV4 = Regex("""(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}""")
    private val ONE_NUMBER = Regex("""\d+|0x[0-9a-f]+""")
    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".internal", ".home.arpa")
    private const val IPV4_BYTES = 4
    private const val IPV6_BYTES = 16
    private const val BYTE = 0xff
    private const val UNIQUE_LOCAL_MASK = 0xfe
    private const val UNIQUE_LOCAL_PREFIX = 0xfc

    /** 100.64.0.0/10: first byte 100, the top two bits of the second byte are 01. */
    private const val SHARED_FIRST = 100
    private const val SHARED_SECOND_MASK = 0xc0
    private const val SHARED_SECOND_PREFIX = 0x40
}
