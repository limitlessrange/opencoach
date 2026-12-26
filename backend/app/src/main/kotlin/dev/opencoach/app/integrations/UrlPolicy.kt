package dev.opencoach.app.integrations

import java.net.URI
import java.net.URISyntaxException

/**
 * What a user may paste as a feed or Mealie URL (ADR 0021 section 6.1). Returns null for anything refused; the caller
 * answers a fixed `INVALID_URL`, never the value.
 */
class UrlPolicy(private val allowInsecureFeeds: Boolean, private val http: OutboundHttp) {

    /** ICS feeds are https only (`webcal://` is https); [allowInsecureFeeds] is for the stub stack and tests. */
    fun feedScheme(scheme: String?): Boolean = scheme?.lowercase().let { it == "https" || (allowInsecureFeeds && it == "http") }

    fun feed(raw: String?): URI? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URL_LENGTH && it.none(Char::isISOControl) } ?: return null
        val uri = parse(text.replaceFirst(WEBCAL, "https://")) ?: return null
        if (!feedScheme(uri.scheme) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return uri.takeUnless { http.isRefusedHost(checkNotNull(it.host)) }
    }

    /** Mealie may be plain http (home LAN). No credentials, query or fragment; a trailing slash is dropped. */
    fun mealieBase(raw: String?): URI? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URL_LENGTH && it.none(Char::isISOControl) } ?: return null
        val uri = parse(text) ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        if (http.isRefusedHost(checkNotNull(uri.host))) return null
        return URI(scheme, null, uri.host, uri.port, uri.path.trimEnd('/').ifEmpty { null }, null, null)
    }

    /**
     * A language model's base URL (ADR 0021 R16, ADR 0048 R34): http only for a host in your own network, or https; no credentials, query or
     * fragment. The path is kept and ends with `/`, so that `chat/completions` and `models` resolve below it. [checkHost] is false for a stored
     * address and for the one from the environment: R34 judges plain http once, when an address is GIVEN (save, check, model list), so an
     * address saved before R34 and the environment's stay allowed on purpose (refusing them would stop a coach without a word); the outbound
     * call only re-checks link-local. With [checkHost], link-local is refused for both schemes; for `http` a host that is not local by its
     * form is judged by its addresses (one lookup): ALL must be local. An address written as one number is judged as the address it stands for.
     */
    fun modelBase(raw: String?, checkHost: Boolean = true): URI? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URL_LENGTH && it.none(Char::isISOControl) } ?: return null
        val uri = parse(text) ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        if (checkHost && !modelHostAllowed(scheme, checkNotNull(uri.host))) return null
        return URI(scheme, null, uri.host, uri.port, (uri.path ?: "").trimEnd('/') + "/", null, null)
    }

    /** One lookup at most: a host that is local by its form needs only the link-local check, any other plain-http host its addresses. */
    private fun modelHostAllowed(scheme: String, host: String): Boolean {
        if (scheme == "https" || LocalHosts.isLocalByForm(host)) return !http.isRefusedHost(host)
        val addresses = http.addressesOf(host) ?: return false
        return addresses.none { it.isLinkLocalAddress } && addresses.all(LocalHosts::isLocalAddress)
    }

    private fun parse(text: String): URI? = try {
        URI(text)
    } catch (_: URISyntaxException) {
        null
    }

    private companion object {
        const val MAX_URL_LENGTH = 2048
        val WEBCAL = Regex("^webcal://", RegexOption.IGNORE_CASE)
    }
}
