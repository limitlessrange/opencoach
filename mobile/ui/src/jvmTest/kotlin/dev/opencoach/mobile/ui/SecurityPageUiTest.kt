package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.SecurityPage
import dev.opencoach.mobile.ui.screens.settings.SecurityTags
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0046 section 5: the Veiligheid page. The five items come in a fixed order under the intro, each with its badge and its sentence
 * (the version without a badge); a failed read says the load error with Opnieuw, a 403 says `err.ADMIN_REQUIRED`; Beheer has the row
 * directly below Gebruikers. Synthetic fixtures (the ADR example). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class SecurityPageUiTest {
    /** The example of ADR 0046 section 5, verbatim. */
    private val example = """{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""
    private val setupAdmin = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"MEALIE_SERVER","done":false}],"show":true}"""
    private val order = listOf("HTTPS", "LOGIN_ROLE", "BACKUP", "SECOND_FACTOR", "VERSION")

    @Composable
    private fun Host(
        routes: Map<String, String>, seen: MutableList<String>, a11y: PlatformA11y? = null,
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(), content: @Composable (AppHost) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, seen = seen, gates = gates))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    private fun ComposeUiTest.texts(tag: String): List<String> =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun ComposeUiTest.loaded() = waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.ROW + "VERSION").fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.page(
        routes: Map<String, String>, seen: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null,
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
    ) = setContent {
        Host(routes, seen, a11y, gates) { h -> SecurityPage(h.stores.admin, "http://fixtures", {}) }
    }

    private fun ComposeUiTest.assertPlaced() {
        loaded()
        val tops = order.map { top(SecurityTags.ROW + it) }
        assertEquals(tops.sorted(), tops, "the five items come in the fixed order: $tops")
        assertTrue(top(SecurityTags.INTRO) < tops.first(), "the intro sits above the first item")
        order.forEach { assertTrue(top(SecurityTags.NOTE + it) > top(SecurityTags.ROW + it), "$it: its sentence sits under its row") }
        assertTrue(top(SecurityTags.NOTE + "HTTPS") < top(SecurityTags.ROW + "LOGIN_ROLE"), "a sentence sits above the next item")
        // The state line (word only in the merged tree: the mark is decorative) is the card's first line under the title, above the sentence.
        assertEquals(listOf("Actie nodig"), texts(SecurityTags.STATE + "HTTPS"), "an http address is Actie nodig")
        assertEquals(listOf("In orde"), texts(SecurityTags.STATE + "LOGIN_ROLE"))
        assertEquals(listOf("Nog niet in OpenCoach"), texts(SecurityTags.STATE + "SECOND_FACTOR"))
        listOf("HTTPS", "LOGIN_ROLE", "BACKUP", "SECOND_FACTOR").forEach {
            assertTrue(top(SecurityTags.STATE + it) > top(SecurityTags.ROW + it), "$it: the state line sits under the title")
            assertTrue(top(SecurityTags.STATE + it) < top(SecurityTags.NOTE + it), "$it: the state line sits above the sentence")
        }
        assertEquals(listOf("Versie"), texts(SecurityTags.ROW + "VERSION"))
        assertTrue(onAllNodesWithTag(SecurityTags.STATE + "VERSION", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the version has no state line")
        assertTrue(texts(SecurityTags.NOTE + "VERSION").single().startsWith("0.1.0 461a6a8. De server kijkt niet zelf"))
    }

    @Test
    fun `the five items sit in the fixed order under the intro at the default size`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to example))
        assertPlaced()
    }

    @Test
    fun `the five items sit in the fixed order under the intro at AX5`() = runDesktopComposeUiTest(393, 12000) {
        page(mapOf("/api/admin/security" to example), a11y = PlatformA11y.Ax5)
        assertPlaced()
    }

    @Test
    fun `a failed read says the load error and Opnieuw reads again`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        page(mapOf("/api/admin/security" to """500 {"code":"INTERNAL"}"""), seen)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.ERROR).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Opnieuw", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "a retry is offered")
        val before = synchronized(seen) { seen.count { it == "/api/admin/security" } }
        onAllNodesWithText("Opnieuw", useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.count { it == "/api/admin/security" } } > before }
    }

    @Test
    fun `a 403 says only an admin can do this and offers no retry`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to """403 {"code":"ADMIN_REQUIRED"}"""))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.ERROR).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("Alleen een beheerder kan dit."), texts(SecurityTags.ERROR))
        assertTrue(onAllNodesWithText("Opnieuw", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no retry for a 403")
    }

    @Test
    fun `a 403 with another code than ADMIN_REQUIRED is the load error with Opnieuw`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to """403 {"code":"ORIGIN_NOT_ALLOWED"}"""))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.ERROR).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(Lang.NL.plan["settings.loadError"]), texts(SecurityTags.ERROR), "the usual load error, not err.ADMIN_REQUIRED")
        assertTrue(onAllNodesWithText("Opnieuw", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "a retry is offered")
    }

    @Test
    fun `while the read is on its way the page shows the loading bands then the items`() = runDesktopComposeUiTest(393, 3200) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        page(mapOf("/api/admin/security" to example), gates = mapOf("/api/admin/security" to gate))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.LOADING).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(SecurityTags.ROW + "HTTPS").fetchSemanticsNodes().isEmpty(), "no items before the answer")
        gate.complete(Unit)
        loaded()
        assertTrue(onAllNodesWithTag(SecurityTags.LOADING).fetchSemanticsNodes().isEmpty(), "the bands are gone once the items are in")
    }

    @Test
    fun `a session without the Mealie server step sees no Veiligheid row and the security read is never made`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(mapOf("/api/setup" to """{"steps":[{"id":"GARMIN_KEY","done":true}],"show":true}"""), seen) { h ->
                val s = h.stores
                SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { "/api/setup" in seen } && synchronized(seen) { "/api/sync/status" in seen } }
        waitForIdle()
        assertTrue(onAllNodesWithContentDescription("Veiligheid").fetchSemanticsNodes().isEmpty(), "no Veiligheid row for a non-admin")
        assertTrue(onAllNodesWithContentDescription("Gebruikers").fetchSemanticsNodes().isEmpty(), "no Beheer group either")
        assertTrue(synchronized(seen) { "/api/admin/security" !in seen }, "the security read is never requested: $seen")
    }

    @Test
    fun `Beheer has Veiligheid directly below Gebruikers`() = runDesktopComposeUiTest(393, 3200) {
        setContent {
            Host(mapOf("/api/setup" to setupAdmin), mutableListOf()) { h ->
                val s = h.stores
                SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Veiligheid").fetchSemanticsNodes().isNotEmpty() }
        val users = onAllNodesWithContentDescription("Gebruikers").onFirst().fetchSemanticsNode().boundsInRoot
        val security = onAllNodesWithContentDescription("Veiligheid").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(security.top >= users.bottom - 1f, "Veiligheid sits below Gebruikers: $security under $users")
        assertTrue(security.top - users.bottom < 8f, "directly below: $security under $users")
    }
}
