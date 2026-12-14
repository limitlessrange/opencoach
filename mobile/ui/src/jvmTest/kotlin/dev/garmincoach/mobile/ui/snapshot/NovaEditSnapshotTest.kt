package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.screens.food.novaEditTag
import dev.garmincoach.mobile.ui.screens.food.novaEstimateChipTag
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0042 section 8, the shot list of A1b: the estimate confirm list with chips (closed and with Aanpassen open), the entry editor with the NOVA control
 * (stored from OFF, from the estimate, chosen by the person, none) and the fixed meal editor with the control on each item. A snapshot only proves the state
 * renders; the decisions are [dev.garmincoach.mobile.NovaWriteTest] and [dev.garmincoach.mobile.ui.NovaEditUiTest]. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*NovaEditSnapshot*'`; PNGs in ui/build/snapshots/novaedit/<state>/.
 */
class NovaEditSnapshotTest {
    private val phone = listOf(Variant("iphone-long-light", 393, 2600), Variant("iphone-long-dark", 393, 2600, dark = true))
    private val ax5 = Variant("iphone-ax5", 393, 12000, ax5 = true)
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val gapId = "6f1c0a52-0000-4000-8000-0000000000a1"

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `the estimate confirm list with a chip per item with a group`() {
        val routes = mapOf("POST /api/food/estimate" to fx("adr42-estimate-photo"))
        val vs = listOf(Variant("iphone-long-light", 393, 1900), Variant("iphone-long-dark", 393, 1900, dark = true))
        check(Snapshots.render("novaedit/estimate-chips", "today", vs, detail = "food-add::DESCRIBE:confirm", routes = routes, onScreenTag = novaEstimateChipTag(0)))
        check(Snapshots.render("novaedit/estimate-chips-ax5", "today", listOf(Variant("iphone-ax5", 393, 7000, ax5 = true)), detail = "food-add::DESCRIBE:confirm", routes = routes, onScreenTag = novaEstimateChipTag(0)))
        check(Snapshots.render("novaedit/estimate-chips-open", "today", vs, detail = "food-add::DESCRIBE:confirm-open", routes = routes, onScreenTag = novaEstimateChipTag(0)))
    }

    @Test
    fun `the entry editor with the control for a group from the person and from Open Food Facts`() {
        val routes = mapOf("/api/food" to fx("adr42-food-day-partial"))
        check(Snapshots.render("novaedit/entry-user", "today", phone, detail = "food-edit:52", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.52")))
        check(Snapshots.render("novaedit/entry-user-open", "today", phone.take(1), detail = "food-edit:52!nova", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.52")))
        check(Snapshots.render("novaedit/entry-user-en", "today", phone.take(1), detail = "food-edit:52", lang = "en", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.52")))
        check(Snapshots.render("novaedit/entry-user-ax5", "today", listOf(ax5), detail = "food-edit:52!nova", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.52")))
        check(Snapshots.render("novaedit/entry-off", "today", phone.take(1), detail = "food-edit:51", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.51")))
    }

    @Test
    fun `the entry editor with the control for an entry without a group`() {
        val routes = mapOf("/api/food" to fx("adr42-food-day-partial"))
        check(Snapshots.render("novaedit/entry-none", "today", phone.take(1), detail = "food-edit:54", today = "2026-12-13", routes = routes, onScreenTag = novaEditTag("entry.54")))
    }

    @Test
    fun `the fixed meal editor with the control on each item`() {
        val raw = fx("fixed-meals-profile-gap")
        val profile = raw.replace(
            """{ "name": "Havermout", "amount": 60, "unit": "g", "kcal": 225, "proteinG": 8, "carbsG": 38, "fatG": 4 }""",
            """{ "name": "Havermout", "amount": 60, "unit": "g", "kcal": 225, "proteinG": 8, "carbsG": 38, "fatG": 4, "nova": { "group": 1, "source": "USER" } }""",
        )
        assertTrue(profile != raw && profile.contains("\"nova\""),"the replace found the Havermout item: the fixture changed if this fails")
        val routes = mapOf("/api/auth/session" to session, "/api/coach/profile" to profile)
        // N20: closed (one disclosure row per item), and open (`!nova` opens every item's group and the page's explain text).
        check(
            Snapshots.render(
                "novaedit/fixed-meal", "settings", listOf(Variant("iphone-long-light", 393, 3400), Variant("iphone-long-dark", 393, 3400, dark = true)),
                detail = "coach/fixed-meal:$gapId", auth = AuthState.Ready, session = true, routes = routes, onScreenTag = novaEditTag("fixed.0"),
            ),
        )
        check(
            Snapshots.render(
                "novaedit/fixed-meal-open", "settings", listOf(Variant("iphone-long-light", 393, 4200)),
                detail = "coach/fixed-meal:$gapId!nova", auth = AuthState.Ready, session = true, routes = routes, onScreenTag = novaEditTag("fixed.0"),
            ),
        )
        check(
            Snapshots.render(
                "novaedit/fixed-meal-ax5", "settings", listOf(Variant("iphone-ax5", 393, 20000, ax5 = true)),
                detail = "coach/fixed-meal:$gapId!nova", auth = AuthState.Ready, session = true, routes = routes, onScreenTag = novaEditTag("fixed.0"),
            ),
        )
    }
}
