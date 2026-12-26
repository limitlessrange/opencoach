package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.ui.screens.food.EstimateTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0029 P6: the estimate confirm step with a clear product, a doubt and an item without products, and with the products open. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*EstimateOptionsSnapshot*'`; PNGs in ui/build/snapshots/estimate-options/<state>/.
 */
class EstimateOptionsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val routes = mapOf("POST /api/food/estimate" to File(fixtures, "adr29-estimate-options.json").readText())
    private val phone = listOf(Variant("iphone-long-light", 393, 1500), Variant("iphone-long-dark", 393, 1500, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 7000, ax5 = true), Variant("320-ax5", 320, 8000, ax5 = true))

    private fun shoot(name: String, state: String, vs: List<Variant>, lang: String = "nl") {
        val files = Snapshots.render("estimate-options/$name", "today", vs, detail = "food-add::DESCRIBE:$state", routes = routes, lang = lang, onScreenTag = EstimateTags.choose(0))
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the items say which product they are`() = shoot("confirm", "confirm", phone)

    @Test
    fun `the products of an item are open`() {
        shoot("choose", "confirm-choose", phone)
        shoot("choose-en", "confirm-choose", phone.take(1), lang = "en")
        shoot("choose-ax5", "confirm-choose", ax5)
        shoot("choose-large", "confirm-choose", listOf(Variant("iphone-375-large", 375, 2000, large = true)))
    }

    @Test
    fun `a doubt answered with the coach's estimate says so`() = shoot("chosen", "confirm-chosen", phone.take(1))

    @Test
    fun `the products are open above the fields of Aanpassen`() = shoot("choose-edit", "confirm-choose-edit", listOf(Variant("iphone-long-light", 393, 2200)))
}
