package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0026 (the workout builder), the app's shot list: the workout page (with Gedaan, without, English, not found), Settings > Coach with
 * the Workouts and Focus groups (with data, empty), the workout editor, and the plan rows that link to the page (Vandaag, Week). Light
 * and dark. Synthetic fixtures only (`adr26-*.json`: the contract's own examples). Run with
 * `./gradlew :mobile-ui:snapshots --tests '*WorkoutBuilder*'`; PNGs in ui/build/snapshots/builder/<state>/.
 */
class WorkoutBuilderSnapshotTest {
    private val phone = listOf(Variant("iphone-long-light", 393, 2000), Variant("iphone-long-dark", 393, 2000, dark = true))
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val template = fx("adr26-workout-template")
    private val weekWithWorkout = fx("plan-week-accepted").replace("\"fixed\": true }", "\"fixed\": true, \"workoutId\": 1 }")
    private val builderRoutes = mapOf("/api/workouts/templates" to fx("adr26-workout-templates"), "/api/workouts/templates/1" to template, "/api/coach/focus" to fx("adr26-coach-focus"))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun page(name: String, routes: Map<String, String>, lang: String = "nl", variants: List<Variant> = phone) = Snapshots.render(
        "builder/$name", "today", variants, detail = "workout-template:1", lang = lang, auth = AuthState.Ready,
        routes = builderRoutes + routes,
        ready = { h -> h.stores.builder.page(1).state.value !is dev.garmincoach.mobile.state.LoadState.Loading && h.stores.plan.thisWeek.state.value !is dev.garmincoach.mobile.state.LoadState.Loading },
    )

    private fun settings(name: String, detail: String, routes: Map<String, String> = builderRoutes, lang: String = "nl", variants: List<Variant> = phone) = Snapshots.render(
        "builder/$name", "settings", variants, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
        routes = mapOf("/api/auth/session" to session) + routes,
    )

    @Test
    fun `the workout page shows library and own steps with Gedaan for today`() {
        check(page("page", mapOf("/api/week" to weekWithWorkout)))
        check(page("page-en", mapOf("/api/week" to weekWithWorkout), "en", phone.take(1)))
    }

    @Test
    fun `the workout page marks a step that loads an open spot`() {
        check(page("page-loads-spot", mapOf("/api/workouts/templates/1" to template.replace("\"photos\":2,", "\"photos\":2,\"loadsSpot\":\"linkerschouder\",")), variants = phone.take(1)))
    }

    @Test
    fun `the workout page without a planned workout today has no Gedaan`() {
        check(page("page-no-done", emptyMap(), variants = phone.take(1)))
    }

    @Test
    fun `the workout page of a missing workout says so`() {
        check(page("not-found", mapOf("/api/workouts/templates/1" to """404 {"code":"WORKOUT_NOT_FOUND","status":404}"""), variants = listOf(Variant("iphone-light", 393, 852))))
    }

    @Test
    fun `Settings Coach shows the Workouts and Focus groups with data and empty`() {
        check(settings("settings", "coach", variants = listOf(Variant("iphone-long-light", 393, 3000), Variant("iphone-long-dark", 393, 3000, dark = true))))
        check(settings("settings-empty", "coach", builderRoutes + mapOf("/api/workouts/templates" to """{"workouts":[]}""", "/api/coach/focus" to """{"focus":[]}"""), variants = listOf(Variant("iphone-long-light", 393, 3000))))
        check(settings("settings-en", "coach", lang = "en", variants = listOf(Variant("iphone-long-light", 393, 3000))))
    }

    @Test
    fun `the workout editor renders`() {
        check(settings("editor", "coach/workout-edit:1"))
        check(settings("editor-en", "coach/workout-edit:1", lang = "en", variants = phone.take(1)))
    }

    @Test
    fun `Vandaag and Week link a planned workout of the builder to its page`() {
        check(Snapshots.render("builder/today-link", "today", listOf(Variant("iphone-light", 393, 1500)), routes = mapOf("/api/week" to weekWithWorkout)))
        check(Snapshots.render("builder/week-link", "week", listOf(Variant("iphone-long-light", 393, 1800)), routes = mapOf("/api/week" to weekWithWorkout)))
    }
}
