package dev.opencoach.mobile

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.security
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.SecurityGuide
import dev.opencoach.mobile.text.SecurityItem
import dev.opencoach.mobile.text.SecurityText
import dev.opencoach.mobile.text.SecurityVerdict
import dev.opencoach.mobile.text.SettingsView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0046 section 5: the Veiligheid page's decisions (the Verbinding item, the five rows, the DTO) as pure functions. */
class SecurityTextTest {
    /** The example of ADR 0046 section 5, verbatim. */
    private val example = """{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""

    private fun decode(json: String) = ApiJson.decodeFromString<AdminSecurity>(json)

    @Test
    fun `https is OK and a local host is UNKNOWN and any other address is ACT`() {
        assertEquals(SecurityState.OK, SecurityText.httpsState("https://coach.example.org"))
        assertEquals(SecurityState.OK, SecurityText.httpsState("HTTPS://coach.example.org:8443"))
        assertEquals(SecurityState.UNKNOWN, SecurityText.httpsState("http://localhost:8080"))
        assertEquals(SecurityState.UNKNOWN, SecurityText.httpsState("http://127.0.0.1:8080"))
        assertEquals(SecurityState.UNKNOWN, SecurityText.httpsState("http://[::1]:8080"))
        assertEquals(SecurityState.UNKNOWN, SecurityText.httpsState("http://localhost"))
        assertEquals(SecurityState.ACT, SecurityText.httpsState("http://coach.example.org"))
        assertEquals(SecurityState.ACT, SecurityText.httpsState("http://192.168.1.20:8080"))
        assertEquals(SecurityState.ACT, SecurityText.httpsState("http://localhost.example.org"))
        assertEquals(SecurityState.ACT, SecurityText.httpsState("coach.local"))
    }

    @Test
    fun `the example of the ADR decodes`() {
        val s = decode(example)
        assertEquals(SecurityState.OK, s.loginRole.state)
        assertEquals(SecurityState.ACT, s.backup.state)
        assertEquals("2026-12-14T02:15:04Z", s.backup.lastAt)
        assertEquals(SecurityState.NOT_AVAILABLE, s.secondFactor.state)
        assertEquals(2, s.secondFactor.admins)
        assertEquals("0.1.0 461a6a8", s.version)
    }

    @Test
    fun `an extra field is ignored and an unknown state is not the servers UNKNOWN`() {
        val s = decode("""{"loginRole":{"state":"SOMETHING_NEW","extra":1},"backup":{"state":"UNKNOWN","lastAt":null},"secondFactor":{"state":"OK","admins":1,"adminsWithout":0},"version":"1","more":{}}""")
        assertEquals(SecurityState.UNRECOGNISED, s.loginRole.state)
        assertEquals(SecurityState.UNKNOWN, s.backup.state)
        assertNull(s.backup.lastAt)
        assertEquals(SecurityState.OK, s.secondFactor.state)
    }

    @Test
    fun `the rows come in the fixed order with the words of the table`() {
        val rows = SecurityText.rows(decode(example), "http://coach.example.org", Lang.NL, today = "2026-12-18")
        assertEquals(
            listOf(SecurityItem.HTTPS, SecurityItem.LOGIN_ROLE, SecurityItem.BACKUP, SecurityItem.SECOND_FACTOR, SecurityItem.VERSION),
            rows.map { it.item },
        )
        assertEquals(listOf("Verbinding", "Rechten in de database", "Back-up", "Tweede stap bij inloggen", "Versie"), rows.map { it.title })
        assertEquals(listOf("Actie nodig", "In orde", "Actie nodig", "Nog niet in OpenCoach", null), rows.map { it.badge })
        assertTrue(rows[0].text.startsWith("Je verbinding met deze server is niet versleuteld"))
        assertEquals("De server werkt met een eigen databaserol die alleen gegevens mag lezen en schrijven.", rows[1].text)
        val date = PlanText.when_("2026-12-14T02:15:04Z", "2026-12-18", Lang.NL)
        assertTrue(rows[2].text.startsWith("De laatste versleutelde back-up is van $date, meer dan twee dagen geleden."), rows[2].text)
        assertFalse(rows[2].text.contains("{"))
        assertTrue(rows[3].text.contains("Beheerders op deze server: 2."), rows[3].text)
        assertTrue(rows[4].text.startsWith("0.1.0 461a6a8. De server kijkt niet zelf"), rows[4].text)
    }

    @Test
    fun `the english rows use the english words`() {
        val rows = SecurityText.rows(decode(example), "https://coach.example.org", Lang.EN, today = "2026-12-18")
        assertEquals("OK", rows[0].badge)
        assertEquals("Your connection to this server is encrypted (https).", rows[0].text)
        assertEquals("Needs action", rows[2].badge)
        assertEquals("Not in OpenCoach yet", rows[3].badge)
    }

    @Test
    fun `an unknown backup has no date and an unrecognised state reads as unknown with the update sentence`() {
        val s = decode("""{"loginRole":{"state":"UNKNOWN"},"backup":{"state":"UNKNOWN","lastAt":null},"secondFactor":{"state":"SOMETHING_NEW","admins":1},"version":"1"}""")
        val rows = SecurityText.rows(s, "http://localhost:8080", Lang.NL, today = "2026-12-18")
        assertEquals("Onbekend", rows[0].badge)
        assertTrue(rows[0].text.startsWith("Je opent OpenCoach op de server zelf"))
        assertTrue(rows[1].text.startsWith("De server kon zijn eigen rechten"))
        assertTrue(rows[2].text.startsWith("Deze server heeft nog geen versleutelde back-up"))
        assertEquals("Onbekend", rows[3].badge)
        assertEquals("Deze versie van de app kent dit antwoord van de server nog niet. Werk de app bij.", rows[3].text)
    }

    private fun sec(login: String, backup: String, second: String = "NOT_AVAILABLE") = decode(
        """{"loginRole":{"state":"$login"},"backup":{"state":"$backup","lastAt":${if (backup == "UNKNOWN") "null" else "\"2026-12-14T02:15:04Z\""}},"secondFactor":{"state":"$second","admins":2},"version":"1"}""",
    )

    private val https = "https://coach.example.org"
    private val http = "http://coach.example.org"

    // ADR 0046 section 5, the overview line: items with state ACT (the client's own Verbinding included), else UNKNOWN, else OK.
    @Test
    fun `the verdict counts the items that need action with the Verbinding included`() {
        assertEquals(SecurityVerdict.Act(2), SecurityText.verdict(decode(example), http), "Verbinding and Back-up")
        assertEquals(SecurityVerdict.Act(1), SecurityText.verdict(decode(example), https), "Back-up alone")
        assertEquals(SecurityVerdict.Act(3), SecurityText.verdict(sec("ACT", "ACT"), http))
        assertEquals(SecurityVerdict.Act(1), SecurityText.verdict(sec("OK", "OK"), http), "only the address")
    }

    @Test
    fun `the verdict is unknown when nothing needs action but something cannot be seen`() {
        assertEquals(SecurityVerdict.Unknown, SecurityText.verdict(sec("UNKNOWN", "OK"), https))
        assertEquals(SecurityVerdict.Unknown, SecurityText.verdict(sec("OK", "UNKNOWN"), https))
        assertEquals(SecurityVerdict.Unknown, SecurityText.verdict(sec("OK", "OK"), "http://localhost:8080"), "the server's own machine cannot be judged")
        assertEquals(SecurityVerdict.Unknown, SecurityText.verdict(sec("SOMETHING_NEW", "OK"), https), "a state the app does not know")
        assertEquals(SecurityVerdict.Act(1), SecurityText.verdict(sec("UNKNOWN", "ACT"), https), "an ACT item wins over an UNKNOWN one")
    }

    @Test
    fun `the verdict is OK when everything is OK and not available and the version do not count`() {
        assertEquals(SecurityVerdict.Ok, SecurityText.verdict(sec("OK", "OK"), https))
        assertEquals(SecurityVerdict.Ok, SecurityText.verdict(sec("OK", "OK", "NOT_AVAILABLE"), https), "NOT_AVAILABLE is not counted")
    }

    @Test
    fun `the overview line and the row value are the words of the table`() {
        val nl = Lang.NL
        assertEquals("1 punt vraagt actie.", SecurityText.summary(SecurityVerdict.Act(1), nl))
        assertEquals("2 punten vragen actie.", SecurityText.summary(SecurityVerdict.Act(2), nl))
        assertEquals("Geen punt vraagt actie, maar niet alles is te zien.", SecurityText.summary(SecurityVerdict.Unknown, nl))
        assertEquals("Alles wat hier staat, is in orde.", SecurityText.summary(SecurityVerdict.Ok, nl))
        assertEquals("1 item needs action.", SecurityText.summary(SecurityVerdict.Act(1), Lang.EN))
        assertEquals("3 items need action.", SecurityText.summary(SecurityVerdict.Act(3), Lang.EN))
        assertEquals("Actie nodig", SecurityText.rowValue(SecurityVerdict.Act(2), nl), "the row says the state, not the number")
        assertEquals("Onbekend", SecurityText.rowValue(SecurityVerdict.Unknown, nl))
        assertEquals("In orde", SecurityText.rowValue(SecurityVerdict.Ok, nl))
        assertNull(SecurityText.rowValue(null, nl), "loading or failed: no value")
    }

    // The guides: https ACT; loginRole and backup ACT and UNKNOWN; the version always; OK and a state the client does not know have none.
    @Test
    fun `a guide stands under the item that needs one and nowhere else`() {
        fun guides(s: AdminSecurity, url: String) = SecurityText.rows(s, url, Lang.NL, "2026-12-18").associate { it.item to it.guide }
        assertEquals(
            mapOf(SecurityItem.HTTPS to SecurityGuide.HTTPS, SecurityItem.LOGIN_ROLE to SecurityGuide.LOGIN_ROLE, SecurityItem.BACKUP to SecurityGuide.BACKUP, SecurityItem.SECOND_FACTOR to null, SecurityItem.VERSION to SecurityGuide.VERSION),
            guides(sec("ACT", "ACT"), http),
        )
        assertEquals(
            mapOf(SecurityItem.HTTPS to null, SecurityItem.LOGIN_ROLE to SecurityGuide.LOGIN_ROLE, SecurityItem.BACKUP to SecurityGuide.BACKUP, SecurityItem.SECOND_FACTOR to null, SecurityItem.VERSION to SecurityGuide.VERSION),
            guides(sec("UNKNOWN", "UNKNOWN"), "http://localhost:8080"),
            "UNKNOWN links for the database and the backup, never for the address of the server's own machine",
        )
        assertEquals(
            mapOf(SecurityItem.HTTPS to null, SecurityItem.LOGIN_ROLE to null, SecurityItem.BACKUP to null, SecurityItem.SECOND_FACTOR to null, SecurityItem.VERSION to SecurityGuide.VERSION),
            guides(sec("OK", "OK"), https),
            "an item that is OK has no link",
        )
        assertEquals(null, guides(sec("SOMETHING_NEW", "OK"), https)[SecurityItem.LOGIN_ROLE], "a state the client does not know has no link")
    }

    @Test
    fun `the guides lead to the public README at the part the text used to name`() {
        val readme = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md"
        assertEquals(
            listOf("#encrypt-the-servers-disk", "#one-time-setup", "#the-apps-rights-in-the-database", "#backups", "#day-to-day"),
            SecurityGuide.entries.map { it.url.removePrefix(readme) },
        )
        assertEquals(listOf("security.guide.disk", "security.guide.https", "security.guide.loginRole", "security.guide.backup", "security.guide.version"), SecurityGuide.entries.map { it.wordKey })
        assertEquals("Lees hoe je de schijf versleutelt", Lang.NL.security[SecurityGuide.DISK.wordKey])
    }

    // ADR 0046 section 5 (#43): a server without logins has no Gebruikers and no Veiligheid row.
    @Test
    fun `a server without logins is known from the session and from a 404 AUTH_DISABLED`() {
        val disabled = ApiException(ApiException.Kind.HTTP, status = 404, code = "AUTH_DISABLED")
        assertTrue(SettingsView.noLogins(sessionReady = true, canLogOut = false, readError = null), "authEnabled=false: the session is Ready and cannot log out")
        assertFalse(SettingsView.noLogins(sessionReady = true, canLogOut = true, readError = null), "a server with logins")
        assertFalse(SettingsView.noLogins(sessionReady = false, canLogOut = false, readError = null), "the session is not read yet: nothing is known")
        assertTrue(SettingsView.noLogins(sessionReady = true, canLogOut = true, readError = disabled), "404 AUTH_DISABLED says so itself")
        assertTrue(SettingsView.noLogins(sessionReady = false, canLogOut = false, readError = disabled))
        assertFalse(SettingsView.noLogins(true, true, ApiException(ApiException.Kind.HTTP, status = 404)), "a 404 of a proxy has no code")
        assertFalse(SettingsView.noLogins(true, true, ApiException(ApiException.Kind.HTTP, status = 403, code = "ADMIN_REQUIRED")))
    }

    @Test
    fun `Beheer without logins keeps only the Mealie server row`() {
        assertEquals(SettingsView.AdminRows(users = false, security = false, mealieServer = true), SettingsView.adminRows(noLogins = true, hasCoach = true))
        assertEquals(SettingsView.AdminRows(users = true, security = true, mealieServer = true), SettingsView.adminRows(noLogins = false, hasCoach = true))
        assertFalse(SettingsView.adminRows(noLogins = true, hasCoach = false).any, "nothing left: the group is not drawn")
    }

    @Test
    fun `only an item that needs action is ringed`() {
        assertTrue(SecurityText.ringed(SecurityState.ACT))
        listOf(SecurityState.OK, SecurityState.UNKNOWN, SecurityState.NOT_AVAILABLE, SecurityState.UNRECOGNISED, null).forEach {
            assertFalse(SecurityText.ringed(it), "$it has no ring")
        }
    }

    @Test
    fun `only a 403 is the not an admin case`() {
        assertTrue(SecurityText.forbidden(ApiException(ApiException.Kind.HTTP, status = 403, code = "ADMIN_REQUIRED")))
        assertFalse(SecurityText.forbidden(ApiException(ApiException.Kind.HTTP, status = 403, code = "ORIGIN_NOT_ALLOWED")), "a 403 of the /api filter is a load error")
        assertFalse(SecurityText.forbidden(ApiException(ApiException.Kind.HTTP, status = 403)), "a 403 of a proxy has no code")
        assertFalse(SecurityText.forbidden(ApiException(ApiException.Kind.HTTP, status = 500, code = "ADMIN_REQUIRED")))
        assertFalse(SecurityText.forbidden(ApiException(ApiException.Kind.HTTP, status = 500)))
        assertFalse(SecurityText.forbidden(ApiException(ApiException.Kind.NETWORK)))
    }
}
