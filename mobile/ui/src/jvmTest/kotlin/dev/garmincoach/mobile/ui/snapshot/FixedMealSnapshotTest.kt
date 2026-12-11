package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F15 (fixed meals), the app's shot list: the Eten day with a fixed meal (logged, with its note, and open for one tap), the
 * Settings > Coach group "Vaste maaltijden" (with meals, empty), its editor, and the week with fixed meals. Light and dark. Synthetic
 * fixtures only (`fixed-meals-*.json`). Run with `./gradlew :mobile-ui:snapshots --tests '*FixedMeal*'`; PNGs in ui/build/snapshots/fixed/<state>/.
 */
class FixedMealSnapshotTest {
    private val phone = listOf(Variant("iphone-long-light", 393, 1750), Variant("iphone-long-dark", 393, 1750, dark = true))
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val breakfastId = "6f1c2d3e-0000-4000-8000-000000000001"

    private val week: String = fx("plan-week-accepted").replace(
        """"meals": [ { "id": 40, "slot": "DINNER", "recipeId": "r2", "recipeName": "Pasta met spinazie", "servings": 2, "kcalPerServing": 540, "mealieStatus": "DONE" } ]""",
        """"meals": [ { "id": null, "fixed": true, "fixedMealId": "$breakfastId", "slot": "BREAKFAST", "recipeId": null, "recipeName": "Havermout met melk", "kcal": 317 },
                      { "id": 40, "slot": "DINNER", "recipeId": "r2", "recipeName": "Pasta met spinazie", "servings": 2, "kcalPerServing": 540, "mealieStatus": "DONE" } ]""",
    )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun settings(name: String, detail: String, profile: String, lang: String = "nl", vs: List<Variant> = phone, extra: Map<String, String> = emptyMap()) = Snapshots.render(
        "fixed/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
        routes = mapOf("/api/auth/session" to session, "/api/coach/profile" to profile) + extra,
    )

    private val gapId = "6f1c0a52-0000-4000-8000-0000000000a1"

    /** ADR 0022 F34.6: the gap editor (Banaan kcal-only: the marker joins its line and the link sits under it), then after a tap (`!fill`: the harness has no touch). */
    @Test
    fun `the gap editor before and after a fill at the default size and AX5`() {
        val vs = listOf(Variant("iphone-long-light", 393, 1900), Variant("iphone-long-ax5", 393, 4200, ax5 = true))
        val gap = fx("fixed-meals-profile-gap")
        check(settings("gap-editor", "coach/fixed-meal:$gapId", gap, vs = vs))
        check(settings("gap-filled", "coach/fixed-meal:$gapId!fill", gap, vs = vs, extra = mapOf("POST /api/food/estimate-macros" to fx("adr22-item-macro-estimate"))))
        check(settings("gap-refused", "coach/fixed-meal:$gapId!fill", gap, vs = vs.take(1), extra = mapOf("POST /api/food/estimate-macros" to """422 {"code":"MACROS_NOT_ESTIMATED"}""")))
    }

    @Test
    fun `the Eten day shows a fixed meal logged and open and the action under a slot`() {
        val routes = mapOf("/api/food" to fx("fixed-meals-food-day"), "/api/coach/profile" to fx("fixed-meals-profile"))
        check(Snapshots.render("fixed/day", "today", phone, detail = "food", routes = routes))
        check(Snapshots.render("fixed/day-en", "today", phone.take(1), detail = "food", lang = "en", routes = routes))
    }

    @Test
    fun `Settings Coach shows the fixed meals group with meals and empty`() {
        check(settings("settings-meals", "coach", fx("fixed-meals-profile")))
        check(settings("settings-empty", "coach", fx("plan-profile")))
        check(settings("settings-meals-en", "coach", fx("fixed-meals-profile"), "en").take(1))
    }

    @Test
    fun `the fixed meal editor renders`() {
        check(settings("editor", "coach/fixed-meal:$breakfastId", fx("fixed-meals-profile")))
        check(settings("editor-en", "coach/fixed-meal:$breakfastId", fx("fixed-meals-profile"), "en").take(1))
    }

    @Test
    fun `the week shows a fixed meal with its note`() {
        check(Snapshots.render("fixed/week", "week", phone, routes = mapOf("/api/week" to week)))
    }
}
