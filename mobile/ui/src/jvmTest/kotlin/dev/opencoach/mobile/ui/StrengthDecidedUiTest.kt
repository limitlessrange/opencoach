package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.opencoach.mobile.state.LoadState
import kotlin.test.assertNull
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.SavedFocus
import dev.opencoach.mobile.ui.screens.strength.ADVICE_LINES_TAG
import dev.opencoach.mobile.ui.screens.strength.DECIDED_TOGGLE_TAG
import dev.opencoach.mobile.ui.screens.strength.PUT_BACK_TAG
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** #252 (ADR 0015, amendment 2026-12-26): "Gedaan of genegeerd" on Kracht, with "Terugzetten". Synthetic fixture. */
@OptIn(ExperimentalTestApi::class)
class StrengthDecidedUiTest {
    private val id = "ADD_WEIGHT:LUNGE.DUMBBELL_LUNGE:24500000000"
    private val overview = Json.parseToJsonElement(
        File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "adr-strength-overview.json").readText(),
    ).jsonObject

    /** The overview after the DELETE: the decided suggestion is open again. */
    private val putBack = JsonObject(
        overview + mapOf(
            "advice" to JsonArray(overview.getValue("advice").jsonArray + overview.getValue("decided").jsonArray.first().jsonObject.getValue("advice")),
            "decided" to JsonArray(emptyList()),
        ),
    ).toString()

    @BeforeTest
    @AfterTest
    fun noWish() {
        SavedFocus.wanted.value = null
    }

    @Test
    fun `leaving Kracht drops the wish of Terugzetten, also when the answer comes later`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var here by mutableStateOf(true)
        lateinit var app: AppHost
        val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val gates = mapOf("/api/strength/advice/$id" to answer)
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("DELETE /api/strength/advice/$id" to putBack), writes = writes, gates = gates))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }).also { app = it }
            }
            GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { if (here) StrengthScreen(host.stores.strength, {}, {}) } }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(DECIDED_TOGGLE_TAG).fetchSemanticsNodes().isNotEmpty() }
        // A wish no suggestion took (the rules make it no more) goes; another page's wish stays.
        runOnIdle { SavedFocus.wanted.value = "advice:gone"; here = false }
        waitForIdle()
        assertNull(SavedFocus.wanted.value)
        runOnIdle { here = true }
        waitForIdle()
        runOnIdle { SavedFocus.wanted.value = "profile"; here = false }
        waitForIdle()
        assertEquals("profile", SavedFocus.wanted.value)
        // "Terugzetten", and away before the answer.
        runOnIdle { SavedFocus.wanted.value = null; here = true }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(DECIDED_TOGGLE_TAG).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(DECIDED_TOGGLE_TAG).performScrollTo().performClick()
        onNodeWithTag(PUT_BACK_TAG + id).performScrollTo().performClick()
        runOnIdle { here = false }
        waitForIdle()
        answer.complete(Unit)
        // The answer is in the store (nothing decided is left) and asked for no focus.
        waitUntil(timeoutMillis = 10_000) { (app.stores.strength.overview.state.value as? LoadState.Data)?.value?.decided?.isEmpty() == true }
        waitForIdle()
        assertNull(SavedFocus.wanted.value)
    }

    @Test
    fun `the decided list is closed, opens on a tap and putting back reopens the suggestion with the focus`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("DELETE /api/strength/advice/$id" to putBack), writes = writes))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
            }
            GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { StrengthScreen(host.stores.strength, {}, {}) } }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(DECIDED_TOGGLE_TAG).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(DECIDED_TOGGLE_TAG).assertContentDescriptionEquals("Gedaan of genegeerd, 1")
        assertEquals(0, onAllNodesWithTag(PUT_BACK_TAG + id).fetchSemanticsNodes().size, "closed at first")
        onNodeWithTag(DECIDED_TOGGLE_TAG).performScrollTo().performClick()
        onNode(hasContentDescription("Je tikte op Negeren", substring = true)).assertExists()
        onNodeWithTag(PUT_BACK_TAG + id).performScrollTo().assertContentDescriptionEquals("Terugzetten: Dumbbell lunge")
        onNodeWithTag(PUT_BACK_TAG + id).performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(ADVICE_LINES_TAG + id).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(ADVICE_LINES_TAG + id).assertIsFocused() }.isSuccess }
        assertEquals(0, onAllNodesWithTag(DECIDED_TOGGLE_TAG).fetchSemanticsNodes().size, "no row when nothing is decided")
        assertEquals(1, writes.count { it.startsWith("DELETE /api/strength/advice/") })
    }
}
