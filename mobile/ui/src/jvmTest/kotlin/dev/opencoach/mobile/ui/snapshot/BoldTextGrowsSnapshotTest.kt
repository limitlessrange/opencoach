package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.body.BodyMap
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.screens.energy.EnergyStart
import dev.opencoach.mobile.ui.screens.journal.Zoomed
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * #327: the places that change because a bold label grows as far as its plain twin (tables A and B of the design brief). Each state at the usual
 * size (it must not change) and at AX5 on a phone of 393 and of 320 (the iPad row at 1180). Synthetic fixtures only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*BoldTextGrowsSnapshotTest'`; PNGs in ui/build/snapshots/<state>/.
 */
class BoldTextGrowsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val lang = Lang.parse(System.getProperty("gc.lang") ?: "nl")

    private fun phone(usual: Int, largest: Int) = listOf(Variant("393", 393, usual), Variant("393-ax5", 393, largest, ax5 = true), Variant("320-ax5", 320, largest, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) }; EnergyStart.sheet = null }

    @Test fun `Vandaag while the day is still learning with Bekend and the learning rows`() =
        check(Snapshots.render("today-learning", "today", phone(2600, 12000), status = "adr-t3-new"))

    @Test fun `a workout with its zones`() =
        check(Snapshots.render("workout-detail", "workouts", phone(3300, 14000), detail = "99002077801", routes = mapOf("/api/workouts/99002077801" to fx("workout-detail-basketball"))))

    @Test fun `the week list of Verloop`() =
        check(Snapshots.render("days", "days", listOf(Variant("iphone-long-ax5", 393, 12000, ax5 = true), Variant("320-long-ax5", 320, 14000, ax5 = true))))
    @Test fun `Wat werkt, the evidence of one card with its table`() {
        val said = mutableListOf<String>()
        fun read(n: androidx.compose.ui.semantics.SemanticsNode) {
            said += n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text }
            said += n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).orEmpty()
            n.children.forEach(::read)
        }
        check(Snapshots.render("insights-effect", "insights", phone(2400, 12000), detail = "TYPE:basketball", inspect = { scene -> scene.semanticsOwners.forEach { read(it.unmergedRootSemanticsNode) } }))
        // #145's neighbour (R5 nit 6): the back link of an opened effect names its page, like every other back link.
        assertTrue(said.none { "Terug" in it } && said.count { "Wat werkt" in it } >= 2, said.filter { "Wat werkt" in it || "Terug" in it }.toString())
    }

    @Test fun `Week on an iPad with the ledger`() =
        check(Snapshots.render("week-ipad", "week", listOf(Variant("1180", 1180, 1500), Variant("1180-ax5", 1180, 9000, ax5 = true)), auth = AuthState.Ready))

    @Test fun `the sheet Eigen activiteit`() {
        val allOn = fx("adr33-functions-all-on")
        val off = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
        val on = allOn.replace(off, "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }").also { assertNotEquals(allOn, it) }
        EnergyStart.sheet = "own"
        check(
            Snapshots.render(
                "energy-sheet", "energy", listOf(Variant("393", 393, 852), Variant("393-ax5", 393, 3200, ax5 = true), Variant("320-ax5", 320, 3600, ax5 = true)),
                auth = AuthState.Ready, today = "2026-12-07",
                routes = mapOf(
                    "/api/functions" to on, "/api/display" to """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}""",
                    "/api/energy/day" to fx("adr34-energy-day-ok-mixed"), "/api/energy/categories" to fx("adr34-energy-categories"),
                ),
            ),
        )
    }

    @Test fun `the zoomed body region with its way back`() {
        val zoom = checkNotNull(BodyMap.zoomRegion("front-knees")) { "the zoom window front-knees" }
        check(phone(1500, 5200).map { v -> bare("body-zoom", v) { Zoomed(zoom, emptyMap(), null, {}, {}, drawBack = true) } })
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun bare(screen: String, v: Variant, content: @androidx.compose.runtime.Composable () -> Unit): File {
        Snapshots.fresh(File(outDir, screen))
        val scene = SnapshotScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            GcTheme(regular = false, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides lang, LocalRegular provides false) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { Column(Modifier.padding(16.dp)) { content() } }
                }
            }
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 1500L) {
                scene.render(System.nanoTime() - start)
                Thread.sleep(50)
            }
            val png = scene.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            return File(outDir, "$screen/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
        }
    }
}
