package dev.opencoach.mobile

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.SecurityItem
import dev.opencoach.mobile.text.SecurityText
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
        val s = decode("""{"loginRole":{"state":"UNKNOWN"},"backup":{"state":"UNKNOWN","lastAt":null},"secondFactor":{"state":"OK","admins":1},"version":"1"}""")
        val rows = SecurityText.rows(s, "http://localhost:8080", Lang.NL, today = "2026-12-18")
        assertEquals("Onbekend", rows[0].badge)
        assertTrue(rows[0].text.startsWith("Je opent OpenCoach op de server zelf"))
        assertTrue(rows[1].text.startsWith("De server kon zijn eigen rechten"))
        assertTrue(rows[2].text.startsWith("Deze server heeft nog geen versleutelde back-up"))
        assertEquals("Onbekend", rows[3].badge)
        assertEquals("Deze versie van de app kent dit antwoord van de server nog niet. Werk de app bij.", rows[3].text)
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
