package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.garmincoach.mobile.ui.screens.settings.SettingsRootTags
import dev.garmincoach.mobile.ui.screens.settings.SettingsScreen
import dev.garmincoach.mobile.ui.screens.settings.WorkoutSettingsTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * N17 (backlog batch 1): a failed read on Settings › Coach › Trainingen (the workouts and the focus list) and on the Settings root says
 * `settings.loadError` with "Opnieuw", which reads again; before, the groups said only the error and the root only "—". Synthetic
 * fixtures; the failing reads answer 500. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsRetryUiTest {
    private val broken = """500 {"code":"INTERNAL"}"""

    @Composable
    private fun Host(routes: Map<String, String>, seen: MutableList<String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, seen = seen))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun count(seen: MutableList<String>, path: String) = synchronized(seen) { seen.count { it == path } }

    @Test
    fun `a failed read of the workouts and the focus offers Opnieuw that reads again`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(mapOf("/api/workouts/templates" to broken, "/api/coach/focus" to broken), seen) { h ->
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}, builder = h.stores.builder)
            }
        }
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(WorkoutSettingsTags.RETRY).fetchSemanticsNodes().isNotEmpty() && onAllNodesWithTag(WorkoutSettingsTags.FOCUS_RETRY).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(onAllNodesWithText("Opnieuw", useUnmergedTree = true).fetchSemanticsNodes().size >= 2, "both groups offer Opnieuw")
        val workouts = count(seen, "/api/workouts/templates")
        val focus = count(seen, "/api/coach/focus")
        onAllNodesWithTag(WorkoutSettingsTags.RETRY).onFirst().performScrollTo().performClick()
        onAllNodesWithTag(WorkoutSettingsTags.FOCUS_RETRY).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { count(seen, "/api/workouts/templates") > workouts && count(seen, "/api/coach/focus") > focus }
    }

    @Test
    fun `a failed read behind the Settings root offers Opnieuw that reads again`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(mapOf("/api/integrations" to broken), seen) { h ->
                val s = h.stores
                SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SettingsRootTags.RETRY).fetchSemanticsNodes().isNotEmpty() }
        val before = count(seen, "/api/integrations")
        onAllNodesWithTag(SettingsRootTags.RETRY).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { count(seen, "/api/integrations") > before }
    }

    @Test
    fun `the Settings root says nothing about errors when every read answered`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        setContent {
            Host(emptyMap(), seen) { h ->
                val s = h.stores
                SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(seen, "/api/integrations") > 0 && count(seen, "/api/sync/status") > 0 }
        waitForIdle()
        assertTrue(onAllNodesWithTag(SettingsRootTags.RETRY).fetchSemanticsNodes().isEmpty(), "no retry without an error")
    }
}
