package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.PlanInfo
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.screens.days.DayDetail
import dev.opencoach.mobile.ui.screens.coach.ExerciseScreen
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The pages nobody had looked at with the largest text before 2026-12-25 (#323, retro 075): the day with its score, "Alle cijfers", the coach chat, a week
 * that is still a proposal, a workout of the person's own and its form, an exercise. Two of them had numbers that stood digit under digit.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*LargeTextMoreScreensSnapshotTest'`; PNGs in ui/build/snapshots/large-text-more/<page>.
 */
class LargeTextMoreScreensSnapshotTest {
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()

    private fun views(height: Int) = listOf(Variant("393", 393, height / 3), Variant("393-ax5", 393, height, ax5 = true), Variant("320-ax5", 320, height + 2000, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    @Test fun `Alle cijfers`() = check(Snapshots.render("large-text-more/cijfers", "today", views(14_000), detail = "cijfers"))

    @Test fun `the day with its score`() = check(views(14_000).map { v ->
        bare("large-text-more/day", v) { h ->
            val scope = rememberCoroutineScope()
            val browser = remember { DaysBrowser(scope, h.stores.api) }
            LaunchedEffect(browser) { browser.start() }
            DayDetail(browser, null)
        }
    })

    /**
     * Not through [Snapshots.render]: its scene runs a coroutine inside the frame that woke it, so the chat's own scroll asks for a layout during a
     * layout, that fails, and the list is never composed again (no day headings, no card, words cut). In the app a coroutine waits for its turn.
     */
    @Test fun `the coach chat with a proposal`() = check(views(9_000).map { v ->
        bare("large-text-more/chat", v) { h -> CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}) }
    })

    @Test fun `a week that is still a proposal`() {
        val accepted = ApiJson.decodeFromString(WeekResponse.serializer(), fx("plan-week-accepted"))
        val draft = accepted.copy(
            view = WeekView.DRAFT, accepted = null, proposals = emptyList(), acceptedToday = emptyList(),
            draft = PlanInfo(12, PlanStatus.DRAFT, PlanSource.MODEL, "Twee keer kracht, basketbal op dinsdag, vrijdag rustig.", "2026-11-29T17:00:02Z", MealieSync.NONE, null),
            days = accepted.days.map { d -> d.copy(workouts = d.workouts.map { it.copy(status = ItemStatus.PLANNED, activityId = null) }) },
        )
        check(Snapshots.render("large-text-more/week-proposal", "week", views(14_000), routes = mapOf("/api/week" to ApiJson.encodeToString(WeekResponse.serializer(), draft))))
    }

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val workouts = mapOf(
        "/api/workouts/templates" to fx("adr26-workout-templates"), "/api/workouts/templates/1" to fx("adr26-workout-template"), "/api/coach/focus" to fx("adr26-coach-focus"),
        "/api/week" to fx("plan-week-accepted").replace("\"fixed\": true }", "\"fixed\": true, \"workoutId\": 1 }"), "/api/auth/session" to session,
    )

    @Test fun `a workout of the person's own and its form`() {
        check(Snapshots.render(
            "large-text-more/workout", "today", views(9_000), detail = "workout-template:1", auth = AuthState.Ready, routes = workouts,
            ready = { h -> h.stores.builder.page(1).state.value !is LoadState.Loading && h.stores.plan.thisWeek.state.value !is LoadState.Loading },
        ))
        check(Snapshots.render("large-text-more/workout-form", "settings", views(9_000), detail = "coach/workout-edit:1", auth = AuthState.Ready, session = true, routes = workouts))
    }

    @Test fun `an exercise`() = check(views(7_000).map { v ->
        bare("large-text-more/exercise", v) { h -> ExerciseScreen(h.stores.body, "Seated_Floor_Hamstring_Stretch|hamstring-inner-right") {} }
    })

    @OptIn(ExperimentalComposeUiApi::class)
    private fun bare(screen: String, v: Variant, page: @Composable (AppHost) -> Unit): File {
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = if (v.ax5) PlatformA11y.Ax5 else null, page = page)
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 3000L) {
                scene.render(System.nanoTime() - start)
                Thread.sleep(50)
            }
            val png = scene.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            return File(outDir, "$screen/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
        }
    }
}
