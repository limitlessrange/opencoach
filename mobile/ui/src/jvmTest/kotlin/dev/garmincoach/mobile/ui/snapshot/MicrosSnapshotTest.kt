package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0041 section 8, the shot list: the Eten day section (none known, partial, full), the estimate confirm row collapsed and open, the
 * logged entry's block, and a fixed meal item with micros. Synthetic fixtures only. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*MicrosSnapshot*'`; PNGs in ui/build/snapshots/micros/<state>/.
 */
class MicrosSnapshotTest {
    // The section is after the meal list now (design review A1 M1): tall canvases.
    private val phone = listOf(Variant("iphone-long-light", 393, 3400), Variant("iphone-long-dark", 393, 3400, dark = true))
    private val pad = Variant("ipad-light", 1180, 2200)
    private val ax5 = Variant("iphone-ax5", 393, 12000, ax5 = true)
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val gapId = "6f1c0a52-0000-4000-8000-0000000000a1"

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun day(name: String, fixture: String, vs: List<Variant>, lang: String = "nl") = check(
        Snapshots.render(
            "micros/$name", "today", vs, detail = "food", lang = lang, today = "2026-12-13",
            routes = mapOf("/api/food" to fx(fixture)), onScreenTag = MICROS_DAY,
        ),
    )

    @Test
    fun `the Eten day section when no logged item has micros`() = day("day-none", "adr41-food-day-none-known", phone + pad)

    @Test
    fun `the Eten day section when some items have micros`() {
        day("day-partial", "adr41-food-day-partial", phone + pad)
        day("day-partial-en", "adr41-food-day-partial", phone.take(1), lang = "en")
        day("day-partial-ax5", "adr41-food-day-partial", listOf(ax5))
    }

    @Test
    fun `the Eten day section when every item has micros and salt is above its maximum`() = day("day-full", "food-day-micros-full", phone + pad)

    @Test
    fun `the estimate confirm row collapsed and open`() {
        val routes = mapOf("POST /api/food/estimate" to fx("adr41-estimate-photo"))
        val vs = listOf(Variant("iphone-long-light", 393, 1900), Variant("iphone-long-dark", 393, 1900, dark = true))
        check(Snapshots.render("micros/estimate-collapsed", "today", vs, detail = "food-add::DESCRIBE:confirm", routes = routes))
        check(Snapshots.render("micros/estimate-open", "today", vs, detail = "food-add::DESCRIBE:confirm-open!micros", routes = routes))
        check(Snapshots.render("micros/estimate-open-ax5", "today", listOf(Variant("iphone-ax5", 393, 7000, ax5 = true)), detail = "food-add::DESCRIBE:confirm-open!micros", routes = routes))
    }

    @Test
    fun `the logged entry shows its micros block`() {
        val routes = mapOf("/api/food" to fx("adr41-food-day-partial"))
        check(Snapshots.render("micros/entry", "today", phone, detail = "food-edit:52!micros", today = "2026-12-13", routes = routes))
    }

    @Test
    fun `a fixed meal item with micros shows its block`() {
        val profile = fx("fixed-meals-profile-gap").replace(
            """{ "name": "Havermout", "amount": 60, "unit": "g", "kcal": 225, "proteinG": 8, "carbsG": 38, "fatG": 4 }""",
            """{ "name": "Havermout", "amount": 60, "unit": "g", "kcal": 225, "proteinG": 8, "carbsG": 38, "fatG": 4, "micros": { "fibre": 6.0, "iron": 2.4, "magnesium": 84.0 } }""",
        )
        check(
            Snapshots.render(
                "micros/fixed-meal", "settings", listOf(Variant("iphone-long-light", 393, 2200), Variant("iphone-long-dark", 393, 2200, dark = true)),
                detail = "coach/fixed-meal:$gapId!micros", auth = AuthState.Ready, session = true,
                routes = mapOf("/api/auth/session" to session, "/api/coach/profile" to profile),
            ),
        )
    }
}
