package dev.opencoach.mobile

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.AdminUser
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.text.SecurityItem
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import dev.opencoach.mobile.text.SecurityText
import dev.opencoach.mobile.text.SecurityVerdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 section 3.2 and 3.6 (#47) Veiligheid and Gebruikers: `secondFactor` with `adminsWithout`, OK and ACT with their words, the user's flag. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SecondSecurityTest {
    private fun sec(second: String) = ApiJson.decodeFromString<AdminSecurity>(
        """{"loginRole":{"state":"OK"},"backup":{"state":"OK","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":$second,"version":"1"}""",
    )

    private val ok = """{"state":"OK","admins":3,"adminsWithout":0}"""
    private val act = """{"state":"ACT","admins":3,"adminsWithout":2}"""
    private val https = "https://coach.example.org"

    private fun row(second: String, lang: Lang = Lang.NL) = SecurityText.rows(sec(second), https, lang, "2026-12-22").single { it.item == SecurityItem.SECOND_FACTOR }

    @Test
    fun `adminsWithout is read and an older server without it is zero`() {
        assertEquals(2, sec(act).secondFactor.adminsWithout)
        assertEquals(0, sec("""{"state":"NOT_AVAILABLE","admins":2}""").secondFactor.adminsWithout)
    }

    @Test
    fun `OK says all admins use a second step with their number`() {
        val r = row(ok)
        assertEquals(SecurityState.OK, r.state)
        assertEquals("Alle beheerders op deze server (3) loggen in met een tweede stap.", r.text)
        assertEquals("All admins on this server (3) log in with a second step.", row(ok, Lang.EN).text)
    }

    @Test
    fun `ACT names how many admins are without and of how many`() {
        val r = row(act)
        assertEquals(SecurityState.ACT, r.state)
        assertTrue(r.text.startsWith("Beheerders zonder tweede stap: 2 van de 3."), r.text)
        assertTrue(row(act, Lang.EN).text.startsWith("Admins without a second step: 2 of 3."))
        assertTrue(SecurityText.ringed(r.state))
    }

    @Test
    fun `NOT_AVAILABLE keeps its older-server sentence and an unknown state reads as unknown`() {
        assertTrue(row("""{"state":"NOT_AVAILABLE","admins":2}""").text.startsWith("OpenCoach kent nog geen tweede stap"))
        val unknown = row("""{"state":"SOMETHING_NEW","admins":2}""")
        assertEquals(SecurityState.UNRECOGNISED, unknown.state)
        assertEquals("Onbekend", unknown.badge)
    }

    @Test
    fun `an ACT second step counts in the overview line`() {
        assertEquals(SecurityVerdict.Act(1), SecurityText.verdict(sec(act), https))
        assertEquals(SecurityVerdict.Ok, SecurityText.verdict(sec(ok), https))
    }

    private fun user(second: Boolean, must: Boolean = false) = ApiJson.decodeFromString<AdminUser>(
        """{"id":2,"username":"ada","role":"USER","secondFactor":$second,"mustChangePassword":$must}""",
    )

    @Test
    fun `a person with the second step on shows its badge before the start password flag`() {
        assertEquals(listOf("Tweede stap aan", "Heeft het beginwachtwoord nog niet gewijzigd"), FormText.userNotes(user(true, true), Lang.NL))
        assertEquals(listOf("Second step on"), FormText.userNotes(user(true), Lang.EN))
        assertEquals(emptyList(), FormText.userNotes(user(false), Lang.NL))
    }

    @Test
    fun `one person's page has the second step as a facts row and keeps only the flag as a note`() {
        assertEquals("Aan", FormText.secondFactorFact(user(true, true), Lang.NL))
        assertEquals("On", FormText.secondFactorFact(user(true), Lang.EN))
        assertNull(FormText.secondFactorFact(user(false), Lang.NL))
        assertEquals(listOf("Heeft het beginwachtwoord nog niet gewijzigd"), FormText.userPageNotes(user(true, true), Lang.NL))
        assertEquals(emptyList(), FormText.userPageNotes(user(true), Lang.NL), "no grey 'Tweede stap aan' line above the actions")
    }

    @Test
    fun `the reset is for another person with the second step on and never for yourself`() {
        assertTrue(FormText.mayResetSecondFactor(user(true), own = false))
        assertFalse(FormText.mayResetSecondFactor(user(true), own = true))
        assertFalse(FormText.mayResetSecondFactor(user(false), own = false))
    }

    @Test
    fun `turning a second step off deletes it and reads the users again`() = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Get) respond("""[{"id":2,"username":"ada","role":"USER","secondFactor":false}]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            else respond("", HttpStatusCode.NoContent)
        }
        val admin = AdminStore(scope, h.api)
        admin.resetSecondFactor(2)
        withContext(Dispatchers.Default) { withTimeout(10_000) { admin.busy.first { !it }; while (h.requests.size < 2) kotlinx.coroutines.delay(5) } }
        assertEquals(listOf("DELETE /api/admin/users/2/second-factor", "GET /api/admin/users"), h.requests.map { "${it.method.value} ${it.url.encodedPath}" })
    }

    @Test
    fun `a user row says whether the second step is on and a server of before says no`() {
        val on = ApiJson.decodeFromString<AdminUser>("""{"id":2,"username":"ada","role":"ADMIN","secondFactor":true}""")
        val old = ApiJson.decodeFromString<AdminUser>("""{"id":3,"username":"bob","role":"USER"}""")
        assertTrue(on.secondFactor)
        assertFalse(old.secondFactor)
    }
}
