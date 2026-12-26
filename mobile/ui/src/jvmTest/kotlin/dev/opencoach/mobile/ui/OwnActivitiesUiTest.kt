package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.FormRegistry
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.LogGridSheet
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.ui.screens.settings.OwnActivitiesGroup
import dev.opencoach.mobile.ui.screens.settings.OwnActivityPage
import dev.opencoach.mobile.ui.screens.settings.OwnActivityTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #94 (p1-app-rulings): own Energie activities in Instellingen › Energie: the list in its states, the form page and Verwijderen, and the way from the
 * full grid. The category bodies are the ADR 0034 fixture shapes; every mocked answer is one the server can give after the one before it.
 */
@OptIn(ExperimentalTestApi::class)
class OwnActivitiesUiTest {
    private val fixed = """["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"]"""
    private fun list(vararg own: String) = """{"fixed": $fixed, "own": [${own.joinToString(",")}], "ownMax": 5}"""
    private val walk = """{"id": 3, "name": "Wandelen", "icon": "WALK"}"""
    private val garden = """{"id": 4, "name": "Tuinieren", "icon": "PLANT"}"""
    private val five = list(*(1..5).map { """{"id": $it, "name": "Activiteit $it", "icon": "STAR"}""" }.toTypedArray())
    private val getList = "/api/energy/categories"

    private class Shell {
        val opened = mutableListOf<Pair<String, String>>()
        val asked = mutableListOf<Triple<String, String, String?>>()
        var backs = 0
        /** Every path the app asked for, and the stores of the host. */
        val seen = mutableListOf<String>()
        var stores: dev.opencoach.mobile.state.AppStores? = null
        val forms = FormRegistry()
        val nav = dev.opencoach.mobile.ui.NativeNav({ k, a -> opened += k to a }, { backs++ }, forms, { t, v, m, run -> asked += Triple(t, v, m); run() })
    }

    @Composable
    private fun Host(shell: Shell, routes: MutableMap<String, String>, writes: MutableList<String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates, seen = shell.seen))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { shell.stores = it.stores }
        }
        GcTheme(regular = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) {
                Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { content(host) }
            }
        }
    }

    private fun group(routes: MutableMap<String, String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), shell: Shell = Shell(), a11y: PlatformA11y? = null, check: ComposeUiTest.(Shell) -> Unit) =
        runDesktopComposeUiTest(393, 1200) {
            setContent { Host(shell, routes, mutableListOf(), gates, a11y) { h -> androidx.compose.foundation.layout.Column { OwnActivitiesGroup(h.stores, { k, a -> shell.opened += k to a }) } } }
            waitForIdle()
            check(shell)
        }

    private fun ComposeUiTest.has(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.hasPart(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.rowsShown() = (1..9).count { tagged(OwnActivityTags.ROW + it).isNotEmpty() }
    private fun ComposeUiTest.untilRead() = waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.ADD).isNotEmpty() || tagged(OwnActivityTags.LIMIT).isNotEmpty() }

    @Test
    fun `with two the list has a row each in order then the add row`() = group(mutableMapOf(getList to list(walk, garden))) { shell ->
        untilRead()
        assertTrue(has("Eigen activiteiten${Char(0xA0)}· 2 van 5"), "the header counts")
        val a = tagged(OwnActivityTags.ROW + 3).single().boundsInRoot.top
        val b = tagged(OwnActivityTags.ROW + 4).single().boundsInRoot.top
        val add = tagged(OwnActivityTags.ADD).single().boundsInRoot.top
        assertTrue(a < b && b < add, "oldest first, then the add row: $a $b $add")
        assertTrue(tagged(OwnActivityTags.LIMIT).isEmpty(), "no limit sentence at two")
        assertTrue(tagged(OwnActivityTags.ROW + 3).single().boundsInRoot.height >= 56f * tagged(OwnActivityTags.ROW + 3).single().layoutInfo.density.density - 1f, "a row is at least 56 high")
        onNodeWithTag(OwnActivityTags.ROW + 4, useUnmergedTree = true).performClick()
        onNodeWithTag(OwnActivityTags.ADD, useUnmergedTree = true).performClick()
        assertEquals(listOf("energy-own" to "4", "energy-own" to ""), shell.opened, "a row opens its form and the add row a new one")
    }

    @Test
    fun `with none the header says 0 van 5 and only the add row stands under it`() = group(mutableMapOf(getList to list())) {
        untilRead()
        assertTrue(has("Eigen activiteiten${Char(0xA0)}· 0 van 5"))
        assertEquals(0, rowsShown())
        assertEquals(1, tagged(OwnActivityTags.ADD).size)
    }

    @Test
    fun `with five the add row goes and the limit sentence stands under the group`() = group(mutableMapOf(getList to five)) {
        untilRead()
        assertTrue(has("Eigen activiteiten${Char(0xA0)}· 5 van 5"))
        assertEquals(5, rowsShown())
        assertTrue(tagged(OwnActivityTags.ADD).isEmpty(), "no add row at five")
        assertTrue(hasPart("Je hebt 5 eigen activiteiten"), "the limit sentence")
        val last = tagged(OwnActivityTags.ROW + 5).single().boundsInRoot.bottom
        assertTrue(tagged(OwnActivityTags.LIMIT).single().boundsInRoot.top >= last, "under the rows")
    }

    @Test
    fun `while the list is read the header stands alone with no count`() {
        val gate = CompletableDeferred<Unit>()
        group(mutableMapOf(getList to list(walk)), mapOf(getList to gate)) {
            assertTrue(has("Eigen activiteiten"), "the header")
            assertFalse(hasPart("van 5"), "no count that would jump")
            assertTrue(tagged(OwnActivityTags.ADD).isEmpty() && rowsShown() == 0, "nothing under it")
            gate.complete(Unit)
            untilRead()
            assertTrue(has("Eigen activiteiten${Char(0xA0)}· 1 van 5"))
        }
    }

    @Test
    fun `a failed read says so with Opnieuw in the place of the rows and Opnieuw reads again`() {
        val routes = mutableMapOf(getList to """500 {"code":"INTERNAL"}""")
        group(routes) {
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.RETRY).isNotEmpty() }
            assertTrue(tagged(OwnActivityTags.ADD).isEmpty() && rowsShown() == 0, "no rows and no add row")
            routes[getList] = list(walk)   // the server answers after its failure
            onNodeWithTag(OwnActivityTags.RETRY, useUnmergedTree = true).performClick()
            untilRead()
            assertEquals(1, rowsShown())
        }
    }

    // ---- the form ----

    private fun page(id: String, routes: MutableMap<String, String>, writes: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null, shell: Shell = Shell(), check: ComposeUiTest.(Shell, MutableList<String>) -> Unit) =
        runDesktopComposeUiTest(393, if (a11y != null) 4000 else 1400) {
            setContent { Host(shell, routes, writes, emptyMap(), a11y) { h -> OwnActivityPage(h.stores.energyOwn, id, { shell.backs++ }) } }
            waitForIdle()
            check(shell, writes)
        }

    private fun ComposeUiTest.save(shell: Shell) {
        shell.forms.save { shell.backs += 100 }
        waitForIdle()
    }

    private fun ComposeUiTest.type(text: String) {
        onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(text)
        waitForIdle()
    }

    private fun ComposeUiTest.pick(icon: String) {
        onNodeWithTag(DayTags.ICON_PREFIX + icon, useUnmergedTree = true).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.settle(ms: Long = 400) { mainClock.advanceTimeBy(ms); waitForIdle(); Thread.sleep(150); waitForIdle() }

    private fun List<String>.writesTo(prefix: String) = synchronized(this) { filter { it.startsWith(prefix) } }

    @Test
    fun `saving with no name and no picture says both and sends nothing`() = page("", mutableMapOf(getList to list(walk))) { shell, writes ->
        waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
        assertTrue(has("Hooguit 24 tekens."), "the hint stands under the field before a refusal")
        save(shell)
        assertTrue(has("Geef de activiteit een naam."), "under the field")
        assertFalse(has("Hooguit 24 tekens."), "design review (nit): the hint goes while the name's error shows")
        assertTrue(has("Kies een plaatje."), "under the pictures")
        assertEquals(1, tagged(DayTags.ICON_ERROR).size)
        // Design review (item 8): "Plaatje" is a field label (16 in, as the name's label) and its error stands at the same inset.
        val density = tagged(DayTags.ICON_ERROR).first().layoutInfo.density.density
        val fieldLeft = tagged(OwnActivityTags.NAME).first().boundsInRoot.left
        val labelLeft = onAllNodesWithText("Plaatje", useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.left
        assertEquals(fieldLeft + 16f * density, labelLeft, 1f, "the label is inset like GcTextField's")
        assertEquals(labelLeft, tagged(DayTags.ICON_ERROR).first().boundsInRoot.left, 1f, "the picture's error shares the label's inset")
        assertEquals(0, writes.size, "nothing sent")
        assertEquals(0, shell.backs, "the page stays")
        pick("PLANT")
        assertTrue(tagged(DayTags.ICON_ERROR).isEmpty(), "choosing a picture takes its line away")
        assertTrue(has("Geef de activiteit een naam."), "the name's line stays until the name is typed")
    }

    @Test
    fun `a new one saves its name and picture and closes the page without logging it`() {
        val routes = mutableMapOf(getList to list(walk), "POST /api/energy/categories" to "201 $garden")
        page("", routes) { shell, writes ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
            type("Tuinieren"); pick("PLANT")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { shell.backs >= 100 }
            val post = writes.writesTo("POST /api/energy/categories").single()
            assertTrue(post.contains("\"name\":\"Tuinieren\"") && post.contains("\"icon\":\"PLANT\""), post)
            assertEquals(0, writes.writesTo("PUT /api/energy/moments").size, "making one here does not log it")
            assertTrue(tagged(OwnActivityTags.DELETE).isEmpty(), "no Verwijderen on a new one")
            assertEquals(listOf("Wandelen", "Tuinieren"), shell.stores?.energyDay?.categories?.value?.own?.map { it.name }, "the day's grid has the new list at once")
        }
    }

    @Test
    fun `a refusal for missing consent reads the functions again`() {
        val routes = mutableMapOf(getList to list(walk), "POST /api/energy/categories" to """409 {"code":"ENERGY_CONSENT_REQUIRED"}""")
        page("", routes) { shell, _ ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
            val before = synchronized(shell.seen) { shell.seen.count { it == "/api/functions" } }
            type("Tuinieren"); pick("PLANT")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { synchronized(shell.seen) { shell.seen.count { it == "/api/functions" } } > before }
            waitUntil(timeoutMillis = 10_000) { shell.backs >= 100 }
            waitForIdle()
            assertEquals(100, shell.backs, "the form leaves once; Instellingen falls back to its state without Energie")
            assertTrue(tagged(OwnActivityTags.FAILED).isEmpty(), "no saving-failed line")
        }
    }

    @Test
    fun `a name that exists sits under the field and the page and the typed name stay`() {
        val routes = mutableMapOf(getList to list(walk), "POST /api/energy/categories" to """409 {"code":"CATEGORY_EXISTS"}""")
        page("", routes) { shell, _ ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
            type("Wandelen"); pick("WALK")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { has("Die naam heb je al.") }
            assertEquals(0, shell.backs)
            assertTrue(has("Wandelen"), "what was typed stays")
        }
    }

    @Test
    fun `the limit answer sits under the pictures`() {
        val routes = mutableMapOf(getList to list(walk), "POST /api/energy/categories" to """409 {"code":"CATEGORY_LIMIT"}""")
        page("", routes) { shell, _ ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
            type("Tuinieren"); pick("PLANT")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { hasPart("Je hebt 5 eigen activiteiten") }
            assertEquals(0, shell.backs)
        }
    }

    @Test
    fun `no connection says Niet opgeslagen and keeps the page`() {
        val routes = mutableMapOf(getList to list(walk), "POST /api/energy/categories" to "NETWORK")
        page("", routes) { shell, _ ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.NAME).isNotEmpty() }
            type("Tuinieren"); pick("PLANT")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.FAILED).isNotEmpty() }
            assertTrue(has("Niet opgeslagen."))
            assertEquals(0, shell.backs)
        }
    }

    @Test
    fun `an existing one opens with its name and picture and Verwijderen asks first and removes it`() {
        val routes = mutableMapOf(getList to list(walk, garden), "DELETE /api/energy/categories/3" to "204 ")
        page("3", routes) { shell, writes ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.DELETE).isNotEmpty() }
            assertTrue(has("Wandelen"), "its name is in the field")
            onNodeWithTag(OwnActivityTags.DELETE, useUnmergedTree = true).performScrollTo()
            onAllNodesWithText("Verwijderen", useUnmergedTree = true).onFirst().performClick()
            waitUntil(timeoutMillis = 10_000) { shell.asked.isNotEmpty() }
            assertEquals(Triple("Verwijderen · Wandelen", "Verwijderen", "Wat je al vastlegde, blijft bewaard."), shell.asked.single())
            waitUntil(timeoutMillis = 10_000) { writes.writesTo("DELETE /api/energy/categories/3").size == 1 && shell.backs == 1 }
            // The list lost the row before the answer came: the "not there" effect must not pop a second time (it would pop Energie too).
            waitForIdle()
            Thread.sleep(500)
            waitForIdle()
            assertEquals(1, shell.backs, "exactly one back after Verwijderen")
        }
    }

    @Test
    fun `an existing one that was removed on another device closes the page when saved`() {
        val routes = mutableMapOf(getList to list(walk), "PUT /api/energy/categories/3" to """404 {"code":"CATEGORY_NOT_FOUND"}""")
        page("3", routes) { shell, writes ->
            waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.DELETE).isNotEmpty() }
            type("Lopen")
            save(shell)
            waitUntil(timeoutMillis = 10_000) { shell.backs >= 100 }
            assertEquals(1, writes.writesTo("PUT /api/energy/categories/3").size)
        }
    }

    @Test
    fun `a page opened on an id the list does not have goes back`() = page("99", mutableMapOf(getList to list(walk))) { shell, _ ->
        waitUntil(timeoutMillis = 10_000) { shell.backs == 1 }
    }

    @Test
    fun `the form at the largest text size still shows its fields and Verwijderen`() = page("3", mutableMapOf(getList to list(walk)), a11y = PlatformA11y.Ax5) { _, _ ->
        waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.DELETE).isNotEmpty() }
        assertTrue(tagged(OwnActivityTags.NAME).isNotEmpty())
        assertEquals(12, EnergyIcon.entries.count { it != EnergyIcon.UNKNOWN }.let { n -> (0 until n).count { i -> tagged(DayTags.ICON_PREFIX + EnergyIcon.entries[i].name).isNotEmpty() } })
    }

    // ---- the grid at five ----

    private fun grid(own: Int, onSettings: () -> Unit = {}, check: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 1400) {
        val cats = EnergyCategories(own = (1..own).map { EnergyOwnCategory(it, "Activiteit $it", EnergyIcon.STAR) })
        setContent { GcTheme { CompositionLocalProvider(LocalLang provides Lang.NL) { LogGridSheet(cats, false, {}, {}, {}, onSettings) } } }
        waitForIdle()
        check()
    }

    @Test
    fun `at five the grid offers the way to Instellingen Energie under its sentence`() {
        var went = 0
        grid(5, { went++ }) {
            assertEquals(1, tagged(DayTags.GRID_DOOR).size)
            onNodeWithTag(DayTags.GRID_DOOR, useUnmergedTree = true).performScrollTo().performClick()
            assertEquals(1, went)
            assertTrue(has("Instellingen voor Energie"))
        }
    }

    @Test
    fun `under five the grid has the add tile and no way to the settings`() = grid(4) {
        assertTrue(tagged(DayTags.GRID_DOOR).isEmpty())
        assertEquals(1, tagged(DayTags.ADD_OWN).size)
    }
}
