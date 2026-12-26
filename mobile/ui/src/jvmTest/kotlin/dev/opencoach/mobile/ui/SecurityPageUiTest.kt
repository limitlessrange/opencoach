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
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.SecurityGuide
import dev.opencoach.mobile.ui.screens.settings.LinksTags
import dev.opencoach.mobile.ui.screens.settings.MealieLinkPage
import dev.opencoach.mobile.ui.screens.settings.SettingsRootTags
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

    private val sessionAdmin = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val sessionOpen = """{"authEnabled":false,"authenticated":true}"""
    private val https = "https://coach.example.org"

    /** A security answer: the states of the database rights and the backup. */
    private fun sec(login: String, backup: String) =
        """{"loginRole":{"state":"$login"},"backup":{"state":"$backup","lastAt":${if (backup == "UNKNOWN") "null" else "\"2026-12-14T02:15:04Z\""}},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""

    /** What a page asked the shell to open: ("safari", url) pairs, and what went to the uri handler. */
    private class Opened { val native = mutableListOf<Pair<String, String>>(); val uri = mutableListOf<String>() }

    @Composable
    private fun Host(
        routes: Map<String, String>, seen: MutableList<String>, a11y: PlatformA11y? = null,
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
        serverUrl: String = "http://fixtures", session: String? = null, opened: Opened = Opened(), native: Boolean = true,
        content: @Composable (AppHost) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to serverUrl, AppSettings.LANG to "nl")))
            val all = if (session != null) routes + ("/api/auth/session" to session) else routes
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = all, seen = seen, gates = gates))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 }).also { if (session != null) it.auth.start() }
        }
        val handler = object : androidx.compose.ui.platform.UriHandler { override fun openUri(uri: String) { opened.uri += uri } }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(
                LocalLang provides Lang.NL, LocalUriHandler provides handler,
                LocalNativeNav provides if (native) NativeNav({ route, arg -> opened.native += route to arg }, {}) else null,
            ) { content(host) }
        }
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    private fun ComposeUiTest.texts(tag: String): List<String> =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun ComposeUiTest.loaded() = waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SecurityTags.ROW + "VERSION").fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.page(
        routes: Map<String, String>, seen: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null,
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
        serverUrl: String = "http://fixtures", opened: Opened = Opened(), native: Boolean = true,
    ) = setContent {
        Host(routes, seen, a11y, gates, serverUrl, opened = opened, native = native) { h -> SecurityPage(h.stores.admin, serverUrl, {}) }
    }

    /** The root of Instellingen as an admin of [session]; [routes] answer the reads. */
    private fun ComposeUiTest.root(
        routes: Map<String, String>, seen: MutableList<String> = mutableListOf(), session: String? = sessionAdmin, serverUrl: String = "http://fixtures",
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
    ) = setContent {
        Host(routes, seen, gates = gates, serverUrl = serverUrl, session = session) { h ->
            val s = h.stores
            SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
        }
    }

    private fun ComposeUiTest.described(tag: String): String? =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(", ")

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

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
        val user = """{"authEnabled":true,"authenticated":true,"user":{"username":"kim","role":"USER","mustChangePassword":false}}"""
        root(mapOf("/api/setup" to """{"steps":[{"id":"GARMIN_KEY","done":true}],"show":true}"""), seen, session = user)
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { "/api/setup" in seen && "/api/sync/status" in seen && "/api/auth/session" in seen } }
        waitForIdle()
        assertTrue(!present(SettingsRootTags.SECURITY), "no Veiligheid row for a non-admin")
        assertTrue(!present(SettingsRootTags.USERS), "no Beheer group either")
        assertTrue(synchronized(seen) { "/api/admin/security" !in seen }, "the security read is never requested: $seen")
    }

    @Test
    fun `Beheer has Veiligheid directly below Gebruikers`() = runDesktopComposeUiTest(393, 3200) {
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to example))
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.SECURITY) }
        val users = onNodeWithTag(SettingsRootTags.USERS).fetchSemanticsNode().boundsInRoot
        val security = onNodeWithTag(SettingsRootTags.SECURITY).fetchSemanticsNode().boundsInRoot
        assertTrue(security.top >= users.bottom - 1f, "Veiligheid sits below Gebruikers: $security under $users")
        assertTrue(security.top - users.bottom < 8f, "directly below: $security under $users")
    }

    // ---- The overview line (ADR 0046 section 5, 2026-12-21): directly under the intro, on a loaded page only ----

    private fun ComposeUiTest.assertSummary(routes: Map<String, String>, url: String, expected: String, a11y: PlatformA11y? = null) {
        page(routes, serverUrl = url, a11y = a11y)
        loaded()
        assertEquals(listOf(expected), texts(SecurityTags.SUMMARY))
        assertTrue(top(SecurityTags.GUIDE + SecurityGuide.DISK.name) > top(SecurityTags.INTRO), "the disk guide link sits under the intro")
        assertTrue(top(SecurityTags.SUMMARY) > top(SecurityTags.GUIDE + SecurityGuide.DISK.name), "the overview line under both (ADR 0046 section 5)")
        assertTrue(top(SecurityTags.SUMMARY) < top(SecurityTags.ROW + "HTTPS"), "and above the first item")
    }

    @Test
    fun `the overview line says 1 point needs action`() = runDesktopComposeUiTest(393, 3200) {
        assertSummary(mapOf("/api/admin/security" to example), https, "1 punt vraagt actie.")
    }

    @Test
    fun `the overview line counts the Verbinding among the points that need action`() = runDesktopComposeUiTest(393, 3200) {
        assertSummary(mapOf("/api/admin/security" to example), "http://fixtures", "2 punten vragen actie.")
    }

    @Test
    fun `the overview line says not everything can be seen when nothing needs action`() = runDesktopComposeUiTest(393, 3200) {
        assertSummary(mapOf("/api/admin/security" to sec("OK", "UNKNOWN")), https, "Geen punt vraagt actie, maar niet alles is te zien.")
    }

    @Test
    fun `the overview line says everything is in order`() = runDesktopComposeUiTest(393, 3200) {
        assertSummary(mapOf("/api/admin/security" to sec("OK", "OK")), https, "Alles wat hier staat, is in orde.")
    }

    @Test
    fun `the overview line keeps its place at AX5`() = runDesktopComposeUiTest(393, 12000) {
        assertSummary(mapOf("/api/admin/security" to example), "http://fixtures", "2 punten vragen actie.", a11y = PlatformA11y.Ax5)
    }

    @Test
    fun `no overview line while the page loads`()= runDesktopComposeUiTest(393, 3200) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        page(mapOf("/api/admin/security" to example), gates = mapOf("/api/admin/security" to gate))
        waitUntil(timeoutMillis = 10_000) { present(SecurityTags.LOADING) }
        assertTrue(!present(SecurityTags.SUMMARY), "loading: no line")
        gate.complete(Unit)
        loaded()
    }

    @Test
    fun `a failed read has no overview line and no guide`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to """500 {"code":"INTERNAL"}"""))
        waitUntil(timeoutMillis = 10_000) { present(SecurityTags.ERROR) }
        assertTrue(!present(SecurityTags.SUMMARY) && !present(SecurityTags.GUIDE + "DISK"), "the error replaces the page")
    }

    // ---- The guides: a link under the text, to the public README ----

    private fun ComposeUiTest.guides() = SecurityGuide.entries.filter { present(SecurityTags.GUIDE + it.name) }

    @Test
    fun `every guide shows for an item that needs action and opens its own page in the in app Safari`() = runDesktopComposeUiTest(393, 4000) {
        val opened = Opened()
        page(mapOf("/api/admin/security" to sec("ACT", "ACT")), serverUrl = "http://fixtures", opened = opened)
        loaded()
        assertEquals(SecurityGuide.entries, guides(), "intro, Verbinding, database rights, backup and version each have one")
        SecurityGuide.entries.forEach { g -> onNodeWithTag(SecurityTags.GUIDE + g.name).performClick() }
        assertEquals(
            listOf(
                "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#encrypt-the-servers-disk",
                "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#one-time-setup",
                "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#the-apps-rights-in-the-database",
                "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#backups",
                "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day",
            ).map { "safari" to it },
            opened.native,
        )
        assertTrue(opened.uri.isEmpty(), "under the native shell the Safari route is used, not the uri handler")
    }

    @Test
    fun `an item that is OK has no guide and the intro and the version keep theirs`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to sec("OK", "OK")), serverUrl = https)
        loaded()
        assertEquals(listOf(SecurityGuide.DISK, SecurityGuide.VERSION), guides())
    }

    @Test
    fun `an unknown item links to its guide and a state the app does not know does not`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to sec("UNKNOWN", "SOMETHING_NEW")), serverUrl = https)
        loaded()
        assertEquals(listOf(SecurityGuide.DISK, SecurityGuide.LOGIN_ROLE, SecurityGuide.VERSION), guides())
    }

    @Test
    fun `an address that is not https links to the guide for https and one that is does not`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to sec("OK", "OK")), serverUrl = "http://fixtures")
        loaded()
        assertEquals(listOf(SecurityGuide.DISK, SecurityGuide.HTTPS, SecurityGuide.VERSION), guides())
    }

    @Test
    fun `without a native shell a guide opens through the uri handler`() = runDesktopComposeUiTest(393, 3200) {
        val opened = Opened()
        page(mapOf("/api/admin/security" to sec("OK", "OK")), serverUrl = https, opened = opened, native = false)
        loaded()
        onNodeWithTag(SecurityTags.GUIDE + "VERSION").performClick()
        assertEquals(listOf("https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day"), opened.uri)
        assertTrue(opened.native.isEmpty())
    }

    private fun ComposeUiTest.assertGuidePlaced() {
        loaded()
        val min = with(density) { 44.dp.toPx() }
        SecurityGuide.entries.forEach { g ->
            val b = onNodeWithTag(SecurityTags.GUIDE + g.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(b.height >= min - 1f, "$g: a row of 44 pt at least, got ${b.height}")
        }
        assertTrue(top(SecurityTags.GUIDE + "DISK") > top(SecurityTags.INTRO) && top(SecurityTags.GUIDE + "DISK") < top(SecurityTags.SUMMARY), "the disk guide sits between the intro and the overview")
        listOf("HTTPS" to "LOGIN_ROLE", "LOGIN_ROLE" to "BACKUP", "BACKUP" to "SECOND_FACTOR").forEach { (item, next) ->
            assertTrue(top(SecurityTags.GUIDE + item) > top(SecurityTags.NOTE + item), "$item: the link sits under its sentence")
            assertTrue(top(SecurityTags.GUIDE + item) < top(SecurityTags.ROW + next), "$item: and above the next item")
        }
        assertTrue(top(SecurityTags.GUIDE + "VERSION") > top(SecurityTags.NOTE + "VERSION"), "the version's link sits under its sentence")
    }

    @Test
    fun `the guide links are rows of 44 points under their sentence at the default size`() = runDesktopComposeUiTest(393, 4000) {
        page(mapOf("/api/admin/security" to sec("ACT", "ACT")), serverUrl = "http://fixtures")
        assertGuidePlaced()
    }

    @Test
    fun `the guide links are rows of 44 points under their sentence at AX5`() = runDesktopComposeUiTest(393, 16000) {
        page(mapOf("/api/admin/security" to sec("ACT", "ACT")), serverUrl = "http://fixtures", a11y = PlatformA11y.Ax5)
        assertGuidePlaced()
    }

    // ---- #323 part B: the round of a state line and the out-arrow of a guide stand at the FIRST line ----

    /** The first text child (own Text) of an unmerged node, with its layout. */
    private fun ComposeUiTest.firstTextOf(tag: String): Pair<androidx.compose.ui.semantics.SemanticsNode, androidx.compose.ui.text.TextLayoutResult> {
        val parent = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val text = parent.children.first { it.config.getOrNull(SemanticsProperties.Text) != null }
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        text.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return text to out.first()
    }

    private fun ComposeUiTest.assertMidAtFirstLine(markTag: String, textOf: String, what: String) {
        val (text, layout) = firstTextOf(textOf)
        val first = text.boundsInRoot.top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
        val mark = onNodeWithTag(markTag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val d = text.layoutInfo.density.density
        assertTrue(kotlin.math.abs((mark.top + mark.bottom) / 2f - first) <= 2.5f * d, "$what: mark mid ${(mark.top + mark.bottom) / 2f}, first line mid $first")
    }

    @Test
    fun `the round of a state line stands level with the first line of its word at AX1 and AX5 in 393 and 320`() {
        for (a in listOf(PlatformA11y.Ax1, PlatformA11y.Ax5)) for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 16000) {
            page(mapOf("/api/admin/security" to sec("ACT", "ACT")), serverUrl = "http://fixtures", a11y = a)
            loaded()
            listOf("HTTPS", "LOGIN_ROLE", "BACKUP").forEach { assertMidAtFirstLine(SecurityTags.MARK + it, SecurityTags.STATE + it, "$a $w $it") }
        }
    }

    @Test
    fun `the out-arrow of a guide stands at the right of its words, level with their first line at AX5`() {
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 16000) {
            page(mapOf("/api/admin/security" to sec("ACT", "ACT")), serverUrl = "http://fixtures", a11y = PlatformA11y.Ax5)
            loaded()
            listOf("DISK", "HTTPS", "LOGIN_ROLE").forEach { g ->
                assertMidAtFirstLine(SecurityTags.GUIDE_OUT + g, SecurityTags.GUIDE + g, "$w $g")
                val (words, _) = firstTextOf(SecurityTags.GUIDE + g)
                val arrow = onNodeWithTag(SecurityTags.GUIDE_OUT + g, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val row = onNodeWithTag(SecurityTags.GUIDE + g, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertTrue(arrow.left >= words.boundsInRoot.right - 1f, "$w $g: the arrow is after the words (${arrow.left} vs ${words.boundsInRoot.right})")
                assertTrue(arrow.right <= row.right + 1f, "$w $g: and inside the row")
            }
        }
    }

    // ---- Beheer's row value: the verdict ----

    private fun ComposeUiTest.rowValue(security: String, url: String, session: String = sessionAdmin): String? {
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to security), session = session, serverUrl = url)
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.SECURITY) && described(SettingsRootTags.SECURITY) != "Veiligheid" }
        return described(SettingsRootTags.SECURITY)
    }

    @Test
    fun `the Veiligheid row says Actie nodig when an item needs action`() = runDesktopComposeUiTest(393, 3200) {
        assertEquals("Veiligheid, Actie nodig", rowValue(example, https))
    }

    @Test
    fun `the Veiligheid row counts the address of the app itself`() = runDesktopComposeUiTest(393, 3200) {
        assertEquals("Veiligheid, Actie nodig", rowValue(sec("OK", "OK"), "http://fixtures"))
    }

    @Test
    fun `the Veiligheid row says Onbekend when nothing needs action but something cannot be seen`() = runDesktopComposeUiTest(393, 3200) {
        assertEquals("Veiligheid, Onbekend", rowValue(sec("OK", "UNKNOWN"), https))
    }

    @Test
    fun `the Veiligheid row says In orde when all is in order`() = runDesktopComposeUiTest(393, 3200) {
        assertEquals("Veiligheid, In orde", rowValue(sec("OK", "OK"), https))
    }

    @Test
    fun `the Veiligheid row has no value while it loads and still opens the page`() = runDesktopComposeUiTest(393, 3200) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to example), gates = mapOf("/api/admin/security" to gate))
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.SECURITY) }
        waitForIdle()
        assertEquals("Veiligheid", described(SettingsRootTags.SECURITY), "loading: no value")
        onNodeWithTag(SettingsRootTags.SECURITY).assertHasClickAction()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { described(SettingsRootTags.SECURITY) != "Veiligheid" }
    }

    private fun ComposeUiTest.failedRow(failure: String) {
        val seen = mutableListOf<String>()
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to failure), seen)
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.SECURITY) && synchronized(seen) { "/api/admin/security" in seen } }
        waitForIdle()
        assertEquals("Veiligheid", described(SettingsRootTags.SECURITY), failure)
        onNodeWithTag(SettingsRootTags.SECURITY).assertHasClickAction()
        assertTrue(present(SettingsRootTags.USERS), "Gebruikers stays")
    }

    @Test
    fun `the Veiligheid row has no value after a failed read and still opens the page`() = runDesktopComposeUiTest(393, 3200) {
        failedRow("""500 {"code":"INTERNAL"}""")
    }

    @Test
    fun `the Veiligheid row has no value after a 403 ADMIN_REQUIRED and still opens the page`() = runDesktopComposeUiTest(393, 3200) {
        failedRow("""403 {"code":"ADMIN_REQUIRED"}""")
    }

    // ---- A server without logins (#43) ----

    @Test
    fun `a server without logins has no Gebruikers and no Veiligheid row and no security read but keeps the Mealie server row`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to example), seen, session = sessionOpen)
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.MEALIE_SERVER) && synchronized(seen) { "/api/auth/session" in seen } }
        waitForIdle()
        assertTrue(!present(SettingsRootTags.USERS), "no Gebruikers row")
        assertTrue(!present(SettingsRootTags.SECURITY), "no Veiligheid row")
        assertTrue(synchronized(seen) { "/api/admin/security" !in seen }, "the security read is never made: $seen")
    }

    @Test
    fun `a server with logins draws both rows next to the Mealie server row`() = runDesktopComposeUiTest(393, 3200) {
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to example))
        waitUntil(timeoutMillis = 10_000) { present(SettingsRootTags.SECURITY) }
        assertTrue(present(SettingsRootTags.USERS) && present(SettingsRootTags.MEALIE_SERVER))
    }

    @Test
    fun `a 404 AUTH_DISABLED on the security read takes both rows away and keeps the Mealie server row`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        root(mapOf("/api/setup" to setupAdmin, "/api/admin/security" to """404 {"code":"AUTH_DISABLED"}"""), seen)
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { "/api/admin/security" in seen } }
        waitUntil(timeoutMillis = 10_000) { !present(SettingsRootTags.SECURITY) }
        assertTrue(!present(SettingsRootTags.USERS), "no Gebruikers row either")
        assertTrue(present(SettingsRootTags.MEALIE_SERVER), "the Mealie server row stays")
    }

    @Test
    fun `a Veiligheid page opened by a deep link on a server without logins says the load error and never crashes`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/admin/security" to """404 {"code":"AUTH_DISABLED"}"""))
        waitUntil(timeoutMillis = 10_000) { present(SecurityTags.ERROR) }
        assertEquals(listOf(Lang.NL.plan["settings.loadError"]), texts(SecurityTags.ERROR))
        assertTrue(!present(SecurityTags.SUMMARY), "no overview line")
    }

    // ---- #60: the retry on Koppelingen reads the admin setup again ----

    @Test
    fun `the retry on the Mealie page reads the integrations and for an admin the admin setup again`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(mapOf("/api/integrations" to """500 {"code":"INTERNAL"}""", "/api/admin/setup" to """{"mealie":{"defaultUrl":"http://mealie:9000","managedBy":"UI"}}"""), seen) { h ->
                MealieLinkPage(h.stores.coach, h.stores.admin, isAdmin = true, open = { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(LinksTags.RETRY) }
        fun reads(path: String) = synchronized(seen) { seen.count { it == path } }
        waitUntil(timeoutMillis = 10_000) { reads("/api/admin/setup") >= 1 }
        val integrations = reads("/api/integrations")
        val setup = reads("/api/admin/setup")
        onNodeWithTag(LinksTags.RETRY).performClick()
        waitUntil(timeoutMillis = 10_000) { reads("/api/integrations") > integrations && reads("/api/admin/setup") > setup }
    }

    @Test
    fun `the retry on the Mealie page does not read the admin setup for a user`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(mapOf("/api/integrations" to """500 {"code":"INTERNAL"}"""), seen) { h ->
                MealieLinkPage(h.stores.coach, h.stores.admin, isAdmin = false, open = { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(LinksTags.RETRY) }
        val integrations = synchronized(seen) { seen.count { it == "/api/integrations" } }
        onNodeWithTag(LinksTags.RETRY).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.count { it == "/api/integrations" } } > integrations }
        waitForIdle()
        assertTrue(synchronized(seen) { "/api/admin/setup" !in seen }, "a user never reads the admin setup: $seen")
    }
}
