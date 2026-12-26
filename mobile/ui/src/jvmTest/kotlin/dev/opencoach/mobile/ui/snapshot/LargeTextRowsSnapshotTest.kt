package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #323 / #327 fix round, part A (design review S3, S14): the list rows with a name and a verb or a state, at the largest text size on a phone (393) and
 * the narrowest one (320): Settings > Coach with two workouts and one active focus ("Bewerken" and "Afsluiten" under their names, on the names' left
 * edge), and "Aan de slag" (the state under the name, the square of "klaar" at the first line). Synthetic fixtures. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*LargeTextRows*'`; PNGs in ui/build/snapshots/large-text-rows/<state>/.
 */
class LargeTextRowsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val ax5 = listOf(Variant("393-ax5", 393, 5200, ax5 = true), Variant("320-ax5", 320, 6000, ax5 = true))
    private val builderRoutes = mapOf("/api/workouts/templates" to fx("adr26-workout-templates"), "/api/workouts/templates/1" to fx("adr26-workout-template"), "/api/coach/focus" to fx("adr26-coach-focus"))
    private val setup = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"COACH_MODEL","done":false},{"id":"MEALIE_SERVER","done":false},{"id":"CALENDAR","done":true}],"show":true}"""

    private fun check(files: List<File>) = assertTrue(files.size == 2 && files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `Settings Coach with two workouts and an active focus at the largest text size`() = check(
        Snapshots.render(
            // Taller than the setup page: the workouts and the active focus, what this picture is for, stand under the times and the meals.
            "large-text-rows/coach-workouts", "settings", ax5.map { it.copy(height = it.height + 5000) }, detail = "coach", auth = AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session) + builderRoutes,
        ),
    )

    @Test
    fun `Aan de slag with a step done and a step open at the largest text size`() = check(
        Snapshots.render(
            "large-text-rows/setup", "settings", ax5, detail = "setup", auth = AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session, "/api/setup" to setup),
        ),
    )
}
