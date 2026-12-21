package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.text.BurnedState
import dev.opencoach.mobile.ui.screens.today.BurnedSeed
import dev.opencoach.mobile.ui.screens.today.BurnedTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * "Gegeten en verbrand" on Gewicht (design D98 docs/design/v4/burned-eaten.md section 7 pictures a to e), from the ADR's contract fixture
 * (`food-history-burned.json`, today is Wednesday 2026-12-09). A picture cannot tap, so the week and the open days are the section's starting
 * state ([BurnedSeed]); every shot waits for the section's week label, so a page with the chart fails instead of passing.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*BurnedEatenSnapshot*'`; PNGs in ui/build/snapshots/burned/<state>/.
 * (a) last week with its mean, (b) the running week with Monday open, (c) AX5 stacked with one day open, (d) the widest values and a day with
 * neither, (e) (a) on the iPad.
 */
class BurnedEatenSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val history = "/api/food/target/history"

    private val light = Variant("iphone-light", 393, 1500)
    private val dark = Variant("iphone-dark", 393, 1500, dark = true)
    private val ax5 = Variant("ax5-light", 393, 12500, ax5 = true)
    private val ipad = Variant("ipad-light", 1180, 1100)
    private val xxxl = Variant("iphone-xxxl-light", 393, 2200, xxxl = true)

    private fun shoot(name: String, start: BurnedState, vs: List<Variant>, lang: String = "nl") {
        BurnedSeed.start = start
        try {
            val files = Snapshots.render("burned/$name", "weight", vs, routes = mapOf(history to fx("food-history-burned")), lang = lang, today = "2026-12-09", onScreenTag = BurnedTags.LABEL)
            assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        } finally {
            BurnedSeed.start = BurnedState()
        }
    }

    @Test
    fun `a last week with its mean light and dark`() = shoot("a-last-week", BurnedState(week = "2026-11-30"), listOf(light, dark))

    @Test
    fun `a last week at the largest normal text size`() = shoot("a-last-week-xxxl", BurnedState(week = "2026-11-30"), listOf(xxxl))

    @Test
    fun `b the running week with Monday open light and dark`() = shoot("b-running-week-open", BurnedState(week = "2026-12-07", open = setOf("2026-12-07")), listOf(light, dark))

    @Test
    fun `c AX5 stacked rows with one day open`() = shoot("c-ax5-open", BurnedState(week = "2026-11-30", open = setOf("2026-11-30")), listOf(ax5))

    @Test
    fun `d the widest values and a day with neither`() = shoot("d-widest", BurnedState(week = "2026-11-09", open = setOf("2026-11-10")), listOf(light))

    @Test
    fun `e last week on the iPad`() = shoot("e-ipad", BurnedState(week = "2026-11-30"), listOf(ipad))

    /** (f) and (g) of design 8: from `food-history-said.json`; a failed state is reached by the section's own PUT, as a person gets there. */
    private fun shootSaid(name: String, vs: List<Variant>, open: Set<String>, put: String? = null, history: String? = null, phase: dev.opencoach.mobile.text.LogPhase? = null) {
        BurnedSeed.start = BurnedState(week = "2026-12-07", open = open)
        try {
            val routes = mutableMapOf(this.history to fx("food-history-said"), "PUT /api/food/days/2026-12-07" to (put ?: "204 "))
            var tapped = false
            val ready: ((dev.opencoach.mobile.ui.AppHost) -> Boolean)? = if (phase == null) null else { h ->
                val food = h.stores.food
                if (!tapped && food.history.state.value is dev.opencoach.mobile.state.LoadState.Data) {
                    tapped = true
                    history?.let { routes[this.history] = it }
                    food.tapLog("2026-12-07", dev.opencoach.mobile.text.LogSend.COMPLETE)
                }
                food.logSaving.value?.phase == phase
            }
            val files = Snapshots.render("burned/$name", "weight", vs, routes = routes, today = "2026-12-09", onScreenTag = BurnedTags.LABEL, ready = ready)
            assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        } finally {
            BurnedSeed.start = BurnedState()
        }
    }

    @Test
    fun `f a low day and a confirmed day open light and dark`() = shootSaid("f-said-open", listOf(light, dark), setOf("2026-12-07", "2026-12-08"))

    @Test
    fun `g a failed save at AX5 light`() = shootSaid("g-save-failed-ax5", listOf(ax5), setOf("2026-12-07"), put = "500 {\"code\":\"INTERNAL\"}", phase = dev.opencoach.mobile.text.LogPhase.SAVE_FAILED)

    @Test
    fun `g a failed save at the default size light`() = shootSaid("g-save-failed", listOf(light), setOf("2026-12-07"), put = "500 {\"code\":\"INTERNAL\"}", phase = dev.opencoach.mobile.text.LogPhase.SAVE_FAILED)

    @Test
    fun `h a failed read at the default size light`() = shootSaid(
        "h-read-failed", listOf(light), setOf("2026-12-07"), history = "500 {\"code\":\"INTERNAL\"}", phase = dev.opencoach.mobile.text.LogPhase.READ_FAILED,
    )

    @Test
    fun `a last week in English`() = shoot("a-last-week-en", BurnedState(week = "2026-11-30", open = setOf("2026-11-30")), listOf(light), lang = "en")
}
