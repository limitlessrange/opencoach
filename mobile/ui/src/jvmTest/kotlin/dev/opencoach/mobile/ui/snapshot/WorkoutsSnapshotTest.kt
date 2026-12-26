package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.WorkoutsStore
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.Tab
import dev.opencoach.mobile.ui.components.GcScaffold
import dev.opencoach.mobile.ui.components.NavItem
import dev.opencoach.mobile.ui.components.TabBarClearance
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Trainingen: `./gradlew :mobile-ui:snapshots --tests '*Workouts*'`; PNGs in ui/build/snapshots/workouts, workouts-detail, workouts-walk, workouts-404.
 * - `workouts`: the real app on Verloop › Trainingen (`-initialTab workouts`; iPhone list; iPad list + the newest workout, the stub walk with its
 *   route and both mornings still to come).
 * - `workouts-detail`: the detail pushed on iPhone / selected on iPad for the stub basketball session (invented
 *   fixture `workout-detail-basketball.json`: zones, morning 1 in, morning 2 to come, eight sessions to compare).
 *   A snapshot cannot tap, so this renders the same shell (scaffold, tab bar or rail) around a store with that
 *   workout opened.
 * - `workouts-404`: an unknown id.
 */
class WorkoutsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val lang = Lang.parse(System.getProperty("gc.lang") ?: "nl")

    @Test
    fun `the list renders on iPhone and the list with the newest workout on iPad`() {
        val files = Snapshots.render("workouts", "workouts")
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `a workout with zones, morning 1 and a comparison renders in every variant`() {
        val variants = listOf(
            Variant("iphone-light", 393, 852),
            Variant("iphone-dark", 393, 852, dark = true),
            Variant("iphone-long-light", 393, 3300),
            Variant("iphone-long-dark", 393, 3300, dark = true),
            Variant("iphone-long-ax3", 393, 8200, ax3 = true),
            Variant("ipad-light", 1180, 820),
            Variant("ipad-dark", 1180, 820, dark = true),
            Variant("ipad-long-light", 1180, 1700),
        )
        val files = variants.map { render("workouts-detail", BASKETBALL, it) }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `a workout with a route and both mornings to come, and an unknown workout`() {
        val files = listOf(
            render("workouts-walk", WALK, Variant("iphone-long-light", 393, 2200)),
            render("workouts-walk", WALK, Variant("iphone-long-dark", 393, 2200, dark = true)),
            // ADR 0046 (#41): the caption "route.cut" under the map, at the largest size.
            render("workouts-walk", WALK, Variant("iphone-long-ax5", 393, 9000, ax5 = true)),
            // ADR 0046 section 2.4: a route cut at both ends and in the middle; the line breaks at the gap.
            render("workouts-walk-cut", WALK_CUT, Variant("iphone-long-light", 393, 2200)),
            render("workouts-walk-cut", WALK_CUT, Variant("iphone-long-ax5", 393, 9000, ax5 = true)),
            render("workouts-404", 999L, Variant("iphone-light", 393, 852)),
        )
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(screen: String, id: Long, v: Variant): File {
        val api = OpenCoachApi("http://fixtures", fixtureClient())
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            Shell(api, id, v)
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 1500L) {
                scene.render(System.nanoTime() - start)
                Thread.sleep(50)
            }
            val png = scene.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            return File(outDir, "$screen/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
        }
    }

    /** The app's shell for the Trainingen tab, as App builds it (tab bar on iPhone, icon rail on iPad). */
    @Composable
    private fun Shell(api: OpenCoachApi, id: Long, v: Variant) {
        val regular = v.width >= 700
        val scope = rememberCoroutineScope()
        val store = remember { WorkoutsStore(scope, api).also { it.open(id) } }
        GcTheme(regular = regular, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else if (v.ax3) PlatformA11y.Ax3 else null) {
            CompositionLocalProvider(
                LocalLang provides lang,
                LocalRegular provides regular,
                LocalBottomClearance provides if (regular) 0.dp else TabBarClearance,
            ) {
                GcScaffold(
                    regular = regular,
                    rail = true,
                    items = Tab.entries.map { NavItem(it.key, it.label(lang), it.icon) },
                    // ADR 0024 §4.2: Trainingen is a segment of Verloop, so the Verloop item is the selected one.
                    selected = Tab.DAYS.key,
                    onSelect = {},
                    settings = NavItem("settings", lang.dict.common.nav.settings, GcIcons.Settings),
                    settingsSelected = false,
                    onSettings = {},
                    syncLine = null,
                ) {
                    WorkoutsScreen(store, api)
                }
            }
        }
    }

    /** The stub fixtures; a workout id picks its detail fixture, an unknown id answers 404 WORKOUT_NOT_FOUND. */
    private fun fixtureClient(): HttpClient = HttpClient(MockEngine { req ->
        val path = req.url.encodedPath
        if (path == "/api/workouts/$WALK_CUT") return@MockEngine respond(cutWalk(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        val (status, name) = when {
            path == "/api/workouts" -> HttpStatusCode.OK to "workouts"
            path == "/api/workouts/$BASKETBALL" -> HttpStatusCode.OK to "workout-detail-basketball"
            path == "/api/workouts/$WALK" -> HttpStatusCode.OK to "workout-detail"
            else -> HttpStatusCode.NotFound to "workout-404"
        }
        respond(File(fixtures, "$name.json").readText(), status, headersOf(HttpHeaders.ContentType, "application/json"))
    })

    /**
     * The stub walk as the server stores it (ADR 0046 section 2.4): 20 points cut off at the start and at the end, and a stretch in the middle where the
     * loop passed its start: a gap in place and in time (t 490 to 710 s), so the line must break there.
     */
    private fun cutWalk(): String {
        val root = Json.parseToJsonElement(File(fixtures, "workout-detail.json").readText()).jsonObject
        val route = root.getValue("route").jsonObject
        val kept = route.getValue("points").jsonArray.filterIndexed { i, _ -> i in 20..49 || i in 71..99 }
        val cut = JsonObject(route + mapOf("points" to JsonArray(kept), "pointCount" to JsonPrimitive(kept.size)))
        return JsonObject(root + ("route" to cut)).toString()
    }

    private companion object {
        const val WALK_CUT = 99002077901L
        const val BASKETBALL = 99002077801L
        const val WALK = 99002077900L
    }
}
