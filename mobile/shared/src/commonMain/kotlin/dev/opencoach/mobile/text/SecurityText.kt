package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.security

/** The five items of the Veiligheid page, in the page's fixed order (ADR 0046 section 5). */
enum class SecurityItem { HTTPS, LOGIN_ROLE, BACKUP, SECOND_FACTOR, VERSION }

/** One item: its title, the state badge (null for the version) and the sentence under it. */
data class SecurityRow(val item: SecurityItem, val title: String, val state: SecurityState?, val badge: String?, val text: String)

/** ADR 0046 section 5 in pure functions: every decision the Veiligheid page makes. The words come from [dev.opencoach.mobile.i18n.SecurityDict]. */
object SecurityText {
    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "[::1]")

    /**
     * The Verbinding item, from the address the app talks to: `https://` is OK; the server's own machine (localhost, 127.0.0.1, [::1])
     * cannot be judged (UNKNOWN); any other address is ACT.
     */
    fun httpsState(serverUrl: String): SecurityState {
        val url = serverUrl.trim()
        if (url.startsWith("https://", ignoreCase = true)) return SecurityState.OK
        val host = url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        val bare = if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')
        return if (bare.lowercase() in LOCAL_HOSTS) SecurityState.UNKNOWN else SecurityState.ACT
    }

    /** The five rows in order. [today] is the device's date, for the backup's `{date}` (the users page's "Laatst opgehaald" format). */
    fun rows(s: AdminSecurity, serverUrl: String, lang: Lang, today: String?): List<SecurityRow> {
        val w = lang.security
        fun row(item: SecurityItem, state: SecurityState, key: String, text: String?, vararg values: Pair<String, String>): SecurityRow {
            val title = w["security.$key.title"]
            return if (text == null) SecurityRow(item, title, SecurityState.UNRECOGNISED, badge(SecurityState.UNRECOGNISED, lang), w["security.unknownState"])
            else SecurityRow(item, title, state, badge(state, lang), w.fill(text, *values))
        }
        val https = httpsState(serverUrl)
        val date = PlanText.when_(s.backup.lastAt, today, lang)
        return listOf(
            row(SecurityItem.HTTPS, https, "https", "security.https." + https.key()),
            s.loginRole.state.let { st -> row(SecurityItem.LOGIN_ROLE, st, "loginRole", st.key()?.takeIf { st.isOkActUnknown() }?.let { "security.loginRole.$it" }) },
            s.backup.state.let { st -> row(SecurityItem.BACKUP, st, "backup", st.key()?.takeIf { st.isOkActUnknown() }?.let { "security.backup.$it" }, "date" to date) },
            s.secondFactor.state.let { st ->
                row(SecurityItem.SECOND_FACTOR, st, "secondFactor", "security.secondFactor.notAvailable".takeIf { st == SecurityState.NOT_AVAILABLE }, "n" to s.secondFactor.admins.toString())
            },
            SecurityRow(SecurityItem.VERSION, w["security.version.title"], null, null, w.fill("security.version.text", "version" to s.version)),
        )
    }

    private fun SecurityState.isOkActUnknown() = this == SecurityState.OK || this == SecurityState.ACT || this == SecurityState.UNKNOWN

    private fun SecurityState.key(): String? = when (this) {
        SecurityState.OK -> "ok"
        SecurityState.ACT -> "act"
        SecurityState.UNKNOWN -> "unknown"
        SecurityState.NOT_AVAILABLE -> "notAvailable"
        SecurityState.UNRECOGNISED -> null
    }

    /** The badge word of a state; a state this app does not know reads as Onbekend. */
    fun badge(state: SecurityState, lang: Lang): String = lang.security["security.state." + (state.key() ?: "unknown")]

    /** An item that needs action gets a 2 px ink ring round its card (design review: told apart by form, never by colour); no other state does. */
    fun ringed(state: SecurityState?): Boolean = state == SecurityState.ACT

    /**
     * A failed read: only a 403 with the code `ADMIN_REQUIRED` (not an admin, as the web's SecuritySettings reads it) shows
     * `err.ADMIN_REQUIRED`; anything else, a 403 from a proxy or the /api filter included, the usual load error with a retry.
     */
    fun forbidden(e: ApiException): Boolean = e.status == 403 && e.code == "ADMIN_REQUIRED"
}
