package dev.opencoach.app.push

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * ADR 0050 P4: the one push relay of the project (`garmincoach.push.relay`), which behaves as a Web Push service for the iPhone app.
 * [address] is the configured origin without a trailing slash, or null when the setting is `off` (or empty: no app notifications).
 *
 * A relay subscription is accepted only when its RAW TEXT is `<address>/v1/push/` followed by 64 to 200 characters `[0-9a-f]` and
 * nothing else: a comparison of text, never of parsed parts, so no spelling of a host, a port, user info, a dot segment or a query
 * can slip past a parser that reads it differently from the HTTP client.
 */
class PushRelay private constructor(val address: String?, private val host: String?) {

    /** `<address>/v1/push/`, the start of every address of this relay; null when there is no relay. */
    val endpointPrefix: String? get() = address?.let { "$it$PATH" }

    /** Whether [endpoint] is exactly an address of this relay. False when there is no relay. */
    fun matches(endpoint: String): Boolean {
        val base = address ?: return false
        val prefix = "$base$PATH"
        return endpoint.startsWith(prefix) && TOKEN.matches(endpoint.substring(prefix.length))
    }

    /** Whether [candidate] (a parsed host) is the relay's host: such an address never takes the path of the browsers' hosts (P4). */
    fun isRelayHost(candidate: String): Boolean = host != null && normalise(candidate) == host

    companion object {
        const val PATH = "/v1/push/"
        const val SETTING = "garmincoach.push.relay"
        const val OFF = "off"
        private val TOKEN = Regex("[0-9a-f]{64,200}")

        val NONE = PushRelay(null, null)

        /**
         * Reads the setting at start. Null, blank, `off` (any case) or `false` (YAML reads an unquoted `off` as false) = [NONE]. Else https (http only with [allowInsecure]), a host, no path, query,
         * fragment or user info; one trailing slash is taken off. Anything else is an [IllegalStateException] that names the setting
         * and the rule, never the value (it could hold a password).
         */
        fun parse(raw: String?, allowInsecure: Boolean): PushRelay {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || text.equals(OFF, ignoreCase = true) || text.equals("false", ignoreCase = true)) return NONE
            val base = text.removeSuffix("/")
            fun bad(reason: String): Nothing = throw IllegalStateException("$SETTING is not valid: $reason")
            if (base.any { it.isISOControl() || it.isWhitespace() }) bad("it holds a space or a control character")
            if (base.contains('?') || base.contains('#')) bad("it must not hold a query or a fragment")
            val uri = try {
                URI(base)
            } catch (_: URISyntaxException) {
                bad("it is not an address")
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "https" && !(allowInsecure && scheme == "http")) bad("it must start with https://")
            if (uri.host.isNullOrEmpty()) bad("it has no host")
            if (uri.rawUserInfo != null) bad("it must not hold user info")
            if (!uri.rawPath.isNullOrEmpty()) bad("it must not hold a path")
            if (uri.host.endsWith('.')) bad("the host must not end in a dot")
            return PushRelay(base, normalise(uri.host))
        }

        private fun normalise(host: String) = host.trim().trimEnd('.').lowercase(Locale.ROOT)
    }
}
