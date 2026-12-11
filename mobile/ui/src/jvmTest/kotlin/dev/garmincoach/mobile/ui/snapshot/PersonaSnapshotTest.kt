package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The persona user test's app fixes as pictures (docs/user-tests/2026-12-02-persona-test-decisions.md UX1, UX2, UX4, UX7); run with
 * `./gradlew :mobile-ui:snapshots --tests '*Persona*'`, PNGs in ui/build/snapshots/persona/.
 */
class PersonaSnapshotTest {
    private val ax3 = Variant("iphone-long-ax3", 393, 5200, ax3 = true)
    private val ax5 = Variant("iphone-long-ax5", 393, 7600, ax5 = true)
    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `Verloop Overzicht at AX3 and AX5 keeps the values whole`() {
        check(Snapshots.render("persona/verloop-overview", "days", listOf(Variant("iphone-light", 393, 852), ax3, ax5)))
    }

    @Test
    fun `Instellingen with the honest privacy line at default and AX3`() {
        val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
        check(
            Snapshots.render(
                "persona/settings-privacy", "settings", listOf(Variant("iphone-long-light", 393, 1700), ax3),
                auth = AuthState.Ready, session = true, routes = mapOf("/api/auth/session" to session),
            ),
        )
    }

    @Test
    fun `Dagdoel shows the doctor line under the pace row`() {
        check(Snapshots.render("persona/target-medical", "today", listOf(Variant("iphone-long-light", 393, 1900), ax3), detail = "food-target"))
    }

    @Test
    fun `Gewicht shows the Garmin Connect footnote with and without data`() {
        check(Snapshots.render("persona/weight", "weight", listOf(Variant("iphone-long-light", 393, 1700), ax3)))
        check(
            Snapshots.render(
                "persona/weight-none", "weight", listOf(Variant("iphone-light", 393, 852), ax3),
                routes = mapOf("/api/weight" to """{"points":[]}"""),
            ),
        )
    }

    @Test
    fun `the profile form hint renders under Verder nog`() {
        check(Snapshots.render("persona/profile-form", "settings", listOf(Variant("iphone-long-light", 393, 1600)), detail = "coach-edit", auth = AuthState.Ready))
    }
}
