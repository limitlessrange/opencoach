package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.i18n.security
import dev.opencoach.mobile.state.SECURITY_GUIDE_BACKUP_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_DISK_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_HTTPS_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_LOGIN_ROLE_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_VERSION_URL

/** The five items of the Veiligheid page, in the page's fixed order (ADR 0046 section 5). */
enum class SecurityItem { HTTPS, LOGIN_ROLE, BACKUP, SECOND_FACTOR, VERSION }

/** The guides under the page's text (ADR 0046 section 5): [wordKey] is the link's words. The URLs are the constants in `state/ServerNeed.kt`. */
enum class SecurityGuide(val wordKey: String, val url: String) {
    DISK("security.guide.disk", SECURITY_GUIDE_DISK_URL),
    HTTPS("security.guide.https", SECURITY_GUIDE_HTTPS_URL),
    LOGIN_ROLE("security.guide.loginRole", SECURITY_GUIDE_LOGIN_ROLE_URL),
    BACKUP("security.guide.backup", SECURITY_GUIDE_BACKUP_URL),
    VERSION("security.guide.version", SECURITY_GUIDE_VERSION_URL),
}

/** One item: its title, the state badge (null for the version), the sentence under it and its guide link (null = none). */
data class SecurityRow(val item: SecurityItem, val title: String, val state: SecurityState?, val badge: String?, val text: String, val guide: SecurityGuide? = null)

/** The page's verdict (ADR 0046 section 5): [ACT] with the number of items that need action, [UNKNOWN] (none needs action, but not all can be seen) or [OK]. */
sealed interface SecurityVerdict {
    data class Act(val n: Int) : SecurityVerdict
    data object Unknown : SecurityVerdict
    data object Ok : SecurityVerdict
}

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
            row(SecurityItem.HTTPS, https, "https", "security.https." + https.key()).copy(guide = SecurityGuide.HTTPS.takeIf { https == SecurityState.ACT }),
            s.loginRole.state.let { st ->
                row(SecurityItem.LOGIN_ROLE, st, "loginRole", st.key()?.takeIf { st.isOkActUnknown() }?.let { "security.loginRole.$it" }).copy(guide = SecurityGuide.LOGIN_ROLE.takeIf { st.needsGuide() })
            },
            s.backup.state.let { st ->
                row(SecurityItem.BACKUP, st, "backup", st.key()?.takeIf { st.isOkActUnknown() }?.let { "security.backup.$it" }, "date" to date).copy(guide = SecurityGuide.BACKUP.takeIf { st.needsGuide() })
            },
            secondFactorRow(s, lang),
            SecurityRow(SecurityItem.VERSION, w["security.version.title"], null, null, w.fill("security.version.text", "version" to s.version), SecurityGuide.VERSION),
        )
    }

    /**
     * The second-step item (ADR 0049 section 3.6): OK and ACT with their sentences (words in the second dict, `{n}` the active admins, `{without}` those
     * without a second step); NOT_AVAILABLE stays for an older server; any state this app does not know reads as Onbekend.
     */
    fun secondFactorRow(s: AdminSecurity, lang: Lang): SecurityRow {
        val sf = s.secondFactor
        val title = lang.security["security.secondFactor.title"]
        val text = when (sf.state) {
            SecurityState.OK -> lang.second.fill("security.secondFactor.ok", "n" to sf.admins.toString())
            SecurityState.ACT -> lang.second.fill("security.secondFactor.act", "n" to sf.admins.toString(), "without" to sf.adminsWithout.toString())
            SecurityState.NOT_AVAILABLE -> lang.security.fill("security.secondFactor.notAvailable", "n" to sf.admins.toString())
            else -> null
        }
        return if (text == null) SecurityRow(SecurityItem.SECOND_FACTOR, title, SecurityState.UNRECOGNISED, badge(SecurityState.UNRECOGNISED, lang), lang.security["security.unknownState"])
        else SecurityRow(SecurityItem.SECOND_FACTOR, title, sf.state, badge(sf.state, lang), text)
    }

    /** ACT and UNKNOWN (as the server says them) have a guide; OK, NOT_AVAILABLE and a state the app does not know have none. */
    private fun SecurityState.needsGuide() = this == SecurityState.ACT || this == SecurityState.UNKNOWN

    /**
     * The verdict over the items that can be ACT or UNKNOWN: the app's own Verbinding, the database rights, the backup and the second step
     * (NOT_AVAILABLE and the version do not count). ACT items counted; else any UNKNOWN or a state this app does not know; else OK.
     */
    fun verdict(s: AdminSecurity, serverUrl: String): SecurityVerdict {
        val states = listOf(httpsState(serverUrl), s.loginRole.state, s.backup.state, s.secondFactor.state)
        val act = states.count { it == SecurityState.ACT }
        return when {
            act > 0 -> SecurityVerdict.Act(act)
            states.any { it == SecurityState.UNKNOWN || it == SecurityState.UNRECOGNISED } -> SecurityVerdict.Unknown
            else -> SecurityVerdict.Ok
        }
    }

    /** The overview line under the intro. */
    fun summary(v: SecurityVerdict, lang: Lang): String {
        val w = lang.security
        return when (v) {
            is SecurityVerdict.Act -> if (v.n == 1) w["security.summary.actOne"] else w.fill("security.summary.act", "n" to v.n.toString())
            SecurityVerdict.Unknown -> w["security.summary.unknown"]
            SecurityVerdict.Ok -> w["security.summary.ok"]
        }
    }

    /** The value of the "Veiligheid" row in Beheer: the verdict in a word; null (loading, failed) = the row has no value. */
    fun rowValue(v: SecurityVerdict?, lang: Lang): String? = v?.let {
        lang.security[when (it) { is SecurityVerdict.Act -> "security.state.act"; SecurityVerdict.Unknown -> "security.state.unknown"; SecurityVerdict.Ok -> "security.state.ok" }]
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
