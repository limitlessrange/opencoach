package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Redesign step B (ADR 0024, docs/redesign.md §6, §8.11): the new and changed states of the navigation layer as the Compose
 * chrome renders them: the Eten tab root, the regrouped Instellingen root (admin, with Beheer), the pages Koppelingen split
 * into (Garmin-sleutel, Agenda's, Mealie), Account, and the two new form pages (server address, rep range). Synthetic data
 * only. Run with `./gradlew :mobile-ui:snapshots --tests '*RedesignShell*'`; PNGs in ui/build/snapshots/redesign-shell/<state>/.
 */
class RedesignShellSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
    private val tall = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true), Variant("ipad-light", 820, 1500))
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val adminSetup = """{"mealie":{"defaultUrl":"http://mealie:9000","managedBy":"UI"}}"""

    private fun settings(name: String, detail: String?, vs: List<Variant> = phone, lang: String = "nl"): List<File> =
        Snapshots.render(
            "redesign-shell/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session, "/api/admin/setup" to adminSetup),
        )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the Instellingen root is regrouped with Beheer for an admin`() {
        check(settings("settings-root", null, tall) + settings("settings-root-en", null, phone, lang = "en"))
    }

    @Test
    fun `the pages Koppelingen split into and Account render`() {
        check(
            settings("settings-garmin", "garmin") + settings("settings-calendars", "calendars") + settings("settings-mealie", "mealie") +
                settings("settings-account", "account"),
        )
    }

    /** The rep range form page is `StrengthSnapshotTest` "strength-sheet" (it starts editing). */
    @Test
    fun `the server address is a form page`() {
        check(settings("settings-server", "server"))
    }

    @Test
    fun `Eten is a tab root`() {
        check(Snapshots.render("redesign-shell/food-tab", "food", phone + Variant("ipad-light", 1180, 820)))
    }

    // ---- ADR 0024 §4.2: the coach is the heart (step 1) ----

    /** The Coach tab root: the chat with the five-tab bar, Coach selected (Compose chrome: title only, no back). */
    @Test
    fun `the chat is the Coach tab root`() {
        check(Snapshots.render("redesign-shell/coach-tab", "coach", phone + Variant("ipad-light", 1180, 820)))
        check(Snapshots.render("redesign-shell/coach-tab-en", "coach", phone, lang = "en"))
    }

    /** Verloop's two segments: Overzicht (the former Verloop root) and Trainingen (the former Trainingen root, `-initialTab workouts`). */
    @Test
    fun `Verloop has the segments Overzicht and Trainingen`() {
        check(Snapshots.render("redesign-shell/verloop-overview", "days", phone + Variant("ipad-light", 1180, 820)))
        check(Snapshots.render("redesign-shell/verloop-trainingen", "workouts", phone + Variant("ipad-light", 1180, 820)))
        check(Snapshots.render("redesign-shell/verloop-overview-en", "days", phone, lang = "en"))
    }

    /** ADR 0024 §4.4: Dagboek is Verloop's third segment (`-initialTab journal` starts on it; `body` starts on its Lichaam scope). */
    @Test
    fun `Verloop has the third segment Dagboek`() {
        check(Snapshots.render("redesign-shell/verloop-dagboek", "journal", phone + Variant("ipad-light", 1180, 820)))
        check(Snapshots.render("redesign-shell/verloop-dagboek-lichaam", "body", phone.take(1)))
        check(Snapshots.render("redesign-shell/verloop-dagboek-en", "journal", phone.take(1), lang = "en"))
    }

    /** Vandaag with "Vraag je coach" as the first row of the doors card (BL-265; a tall window shows it; the fold is `TodayFoldTest`). */
    @Test
    fun `Vandaag has the coach row first in the doors card`() {
        check(Snapshots.render("redesign-shell/today-coach-line", "today", listOf(Variant("iphone-long-light", 393, 1500), Variant("iphone-long-dark", 393, 1500, dark = true), Variant("ipad-light", 1180, 820))))
    }
}
