package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.PlanInfo
import dev.garmincoach.mobile.api.PlanSource
import dev.garmincoach.mobile.api.PlanStatus
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.api.MealieSync
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.text.WhatWorksText
import dev.garmincoach.mobile.ui.screens.insights.InsightsScreen
import dev.garmincoach.mobile.ui.screens.journal.JournalScreen
import dev.garmincoach.mobile.ui.screens.plan.draftDoor
import dev.garmincoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.garmincoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.garmincoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Redesign step B (R4, R7, R3): under the SwiftUI shell (a [NativeNav] is present) the doors that used to swap a page in place
 * or switch tab ask the shell for a native push, and a page whose title comes with its data hands it to the bar. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class NativeRoutesTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val titles = mutableListOf<String>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {}, title = { titles += it })
    }

    @Composable
    private fun Native(shell: Shell?, routes: Map<String, String> = emptyMap(), content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell?.nav) { content(host) }
        }
    }

    @Test
    fun `a workout row pushes its own route under the native shell`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        setContent { Native(shell) { h -> WorkoutsScreen(h.stores.workouts, h.stores.api, held = h.pages.workouts) } }
        val walk = formatTypeKey("walking", Lang.NL)
        val row = hasClickAction() and hasContentDescription(walk, substring = true)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(row).onFirst().performClick()
        assertEquals(listOf("workout" to "99002077900"), shell.pushed)
    }

    @Test
    fun `a workout row swaps the page in place under the Compose chrome`() = runDesktopComposeUiTest(393, 852) {
        var host: AppHost? = null
        setContent {
            Native(null) { h ->
                host = h
                WorkoutsScreen(h.stores.workouts, h.stores.api, held = h.pages.workouts)
            }
        }
        val walk = formatTypeKey("walking", Lang.NL)
        val row = hasClickAction() and hasContentDescription(walk, substring = true)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(row).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { host?.stores?.workouts?.selected?.value == 99002077900L }
    }

    @Test
    fun `the pushed workout hands its name to the native bar`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        // workout-detail.json is the stub walk (id 99002077900, name "Stub walk"), as sent.
        setContent { Native(shell) { h -> WorkoutDetailPage(h.stores.workouts, h.pages.workouts, 99002077900L) {} } }
        waitUntil(timeoutMillis = 10_000) { shell.titles.isNotEmpty() }
        assertEquals("Stub walk", shell.titles.last())
    }

    @Test
    fun `an effect card pushes its evidence under the native shell`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        setContent { Native(shell) { h -> InsightsScreen(h.stores.insights, h.stores.today, onSettings = {}) } }
        val insights = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        val card = WhatWorksText.build(insights, home.painPatterns, Lang.NL).ranked.first { it.clear }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(card.a11y)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription(card.a11y)).onFirst().performScrollTo().performClick()
        assertEquals(listOf("insight" to card.id), shell.pushed)
    }

    @Test
    fun `the rep range opens as a form route under the native shell`() = runDesktopComposeUiTest(393, 1600) {
        val shell = Shell()
        val key = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
        setContent { Native(shell) { h -> StrengthExerciseScreen(h.stores.strength, key, onBack = {}) } }
        val edit = hasText("Aanpassen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(edit, useUnmergedTree = false).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(edit).onFirst().performScrollTo().performClick()
        assertEquals(listOf("strength-reprange" to key), shell.pushed)
    }

    @Test
    fun `a body region pushes its zoom under the native shell`() = runDesktopComposeUiTest(393, 1600) {
        val shell = Shell()
        setContent { Native(shell) { h -> JournalScreen(h.stores.journal, h.stores.api, heldExtras = h.pages.dagboek, heldBody = h.pages.body, bodyArg = "add") } }
        // "Plek toevoegen" opened the region chips (journal:body:add); a chip zooms in, which is its own page now.
        val chip = hasText("Nek") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(chip).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(chip).onFirst().performScrollTo().performClick()
        assertEquals(1, shell.pushed.size, "one push: ${shell.pushed}")
        assertEquals("journal", shell.pushed[0].first)
        assertTrue(shell.pushed[0].second.startsWith("body:") && shell.pushed[0].second.endsWith("-neck"), "a zoom route: ${shell.pushed}")
    }

    @Test
    fun `the draft door pushes next week instead of switching tab`() = runDesktopComposeUiTest(393, 852) {
        val accepted = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted"))
        val draft = accepted.copy(
            view = WeekView.DRAFT, accepted = null, proposals = emptyList(), acceptedToday = emptyList(), week = "2026-W50", from = "2026-12-07", to = "2026-12-13",
            draft = PlanInfo(12, PlanStatus.DRAFT, PlanSource.MODEL, "Rustig.", "2026-11-29T17:00:02Z", MealieSync.NONE, null),
        )
        val routes = mapOf("/api/week?week=2026-W50" to ApiJson.encodeToString(WeekResponse.serializer(), draft))
        val opened = mutableListOf<String>()
        var door: dev.garmincoach.mobile.ui.components.DoorItem? = null
        setContent {
            Native(Shell(), routes) { h ->
                androidx.compose.runtime.LaunchedEffect(Unit) { h.stores.plan.reload() }
                door = draftDoor(h.stores.plan) { opened += it }
            }
        }
        waitUntil(timeoutMillis = 10_000) { door != null }
        door?.onOpen?.invoke()
        assertEquals(listOf("week:next"), opened)
    }

    @Test
    fun `the Instellingen root has the redesign groups in order and nothing destructive`() = runDesktopComposeUiTest(393, 2400) {
        val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "settings")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/auth/session" to session)))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.garmincoach.mobile.state.AuthState.Ready).also { it.auth.start() } }
            App(settings, apiFor = { api }, host = host, darkOverride = false)
        }
        val groups = listOf("Account", "Coach", "Koppelingen", "Gegevens", "Taal", "Beheer", "Over")
        waitUntil(timeoutMillis = 10_000) { groups.all { onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        val tops = groups.map { g -> onAllNodesWithText(g, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top } }
        assertEquals(tops.sorted(), tops, "groups in order $groups: $tops")
        // No destructive item on the root (§8.11): the key removal lives on Koppelingen › Garmin-sleutel now.
        assertTrue(onAllNodesWithText("Sleutel verwijderen", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }
}
