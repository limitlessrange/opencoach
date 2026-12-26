package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.calendar.CalendarAccess
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.FakeDeviceCalendars
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #217: the keyboard focus ring of `gcClickable` on a real page (the settings home: a list row; the calendar checklist: a checkbox row),
 * light, dark and at AX5. The keyboard (Tab) moves the focus; nothing is drawn by touch. Synthetic data only.
 * `./gradlew :mobile-ui:snapshots --tests '*FocusRingSnapshot*'`; PNGs in ui/build/snapshots/focus-ring/<page>/.
 */
class FocusRingSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-light-ax5", 393, 1800, ax5 = true),
        Variant("iphone-dark-ax5", 393, 1800, dark = true, ax5 = true),
    )
    // The pages that are longer than a phone: the AX5 shots are taller so the part in focus is on the picture.
    private val tall = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-light-ax5", 393, 3200, ax5 = true),
        Variant("iphone-dark-ax5", 393, 3200, dark = true, ax5 = true),
    )
    private val session ="""{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val own = "11111111-1111-4111-8111-111111111111"
    private val phoneFeed = """{"id":9,"label":"iPhone","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T07:12:00Z","kind":"DEVICE","stale":false,"installId":"$own"}"""
    private val integrations =
        """{"secretsReady":true,"calendar":{"feeds":[$phoneFeed]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":true,"enabled":true}}"""
    private val on = mapOf("deviceCal.http://fixtures|user:demo.installId" to own, "deviceCal.http://fixtures|user:demo.unticked" to "holidays")

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    // The selected tab (Eten, filled) of the bottom bar: after the page's own 15 stops come Vandaag, Coach and Eten (the 16th to 18th).
    @Test
    fun `the selected tab shows the ring in the label colour clear of its edge`() {
        check(
            Snapshots.render(
                "focus-ring/tab-selected", "food",
                listOf(
                    Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true),
                    Variant("iphone-light-ax5", 393, 3600, ax5 = true), Variant("iphone-dark-ax5", 393, 3600, dark = true, ax5 = true),
                ),
                detail = "food-add::DESCRIBE:confirm", tabs = 18,
            ),
        )
    }

    // #295: Vandaag is the longest word of the bar; at the largest text it fills almost the whole selected tab.
    @Test
    fun `the ring of the selected Vandaag tab leaves its word whole`() {
        check(
            Snapshots.render(
                "focus-ring/tab-vandaag", "today",
                listOf(Variant("iphone-light", 393, 852), Variant("iphone-light-ax5", 393, 852, ax5 = true), Variant("iphone-small-ax5", 375, 667, ax5 = true)), focusSelectedTab = true,
            ),
        )
    }

    @Test
    fun `a settings list row shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/settings-row", "settings", variants, auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations), tabs = 4,
            ),
        )
    }

    // Tab 1 on the settings home is the bar's Klaar button (not a list row): its picture set is named for what it shows.
    @Test
    fun `the Klaar button of the settings bar shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/bar-button", "settings", variants, auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations), tabs = 1,
            ),
        )
    }

    // A true middle row: Agenda's, between Garmin-sleutel above and Mealie below (#217 designer M1: 4 pt inside, the panel corner never cuts it).
    @Test
    fun `a middle settings list row shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/settings-row-middle", "settings", variants, auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations), tabs = 10,
            ),
        )
    }

    // A text button inside a padded panel: Gereedheid in the Vandaag hero (ring 4 pt outside the text, left and right).
    @Test
    fun `a text button in a padded panel shows the ring outside its text`() {
        check(Snapshots.render("focus-ring/text-button", "today", tall, tabs = 2))
    }

    // A domain tile (Eten): the ring runs round the tile's own corner.
    @Test
    fun `a tile of Vandaag shows the ring round its corner`() {
        // At an accessibility size the tiles stack below the cards, so the Eten tile is the 12th stop, not the 4th.
        check(Snapshots.render("focus-ring/tile", "today", tall.take(2), tabs = 4) + Snapshots.render("focus-ring/tile", "today", tall.drop(2), tabs = 12))
    }

    // A selected chip (Alles, filled): the ring takes the label colour so it shows on the fill, in the light and the dark set.
    @Test
    fun `a selected chip shows the ring in the label colour`() {
        check(Snapshots.render("focus-ring/chip-selected", "insights", tall, tabs = 2))
    }

    // The filled commit capsule (3 toevoegen) of the estimate confirmation.
    @Test
    fun `the commit capsule shows the ring in the label colour`() {
        val detail = "food-add::DESCRIBE:confirm"
        // At an accessibility size the capsule stacks above Annuleren, so it is the 14th stop, not the 15th.
        check(
            Snapshots.render("focus-ring/commit-capsule", "food", listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true)), detail = detail, tabs = 15) +
                Snapshots.render(
                    "focus-ring/commit-capsule", "food",
                    listOf(Variant("iphone-light-ax5", 393, 3600, ax5 = true), Variant("iphone-dark-ax5", 393, 3600, dark = true, ax5 = true)), detail = detail, tabs = 14,
                ),
        )
    }

    @Test
    fun `a later settings list row shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/settings-row-later", "settings", variants, auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations), tabs = 7,
            ),
        )
    }

    // Tab 2 on the checklist page is the bar's Opslaan button (not a checklist row).
    @Test
    fun `the Opslaan button of the checklist bar shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/bar-button-checklist", "settings", variants, detail = "links-device", auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations),
                deviceCalendars = FakeDeviceCalendars(CalendarAccess.FULL), prefs = on, tabs = 2,
            ),
        )
    }

    @Test
    fun `a checklist row shows the ring with the keyboard in focus`() {
        check(
            Snapshots.render(
                "focus-ring/checklist-row", "settings", variants, detail = "links-device", auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/integrations" to integrations),
                deviceCalendars = FakeDeviceCalendars(CalendarAccess.FULL), prefs = on, tabs = 3,
            ),
        )
    }
}
