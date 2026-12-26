package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.screens.food.Verb
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Fix round E of #327 / #323: a failed save with its retry, a back link with its word, and the meal picker, at the usual size and at AX5 on 320.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*FixRoundESnapshotTest'`; PNGs in ui/build/snapshots/fix-e-*.
 */
class FixRoundESnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val lang = dev.opencoach.mobile.i18n.Lang.parse(System.getProperty("gc.lang") ?: "nl")
    private val views = listOf(Variant("393", 393, 700), Variant("320-ax5", 320, 1800, ax5 = true), Variant("393-ax5", 393, 1500, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    @Test fun `a failed save with its retry under it and a back link with its word`() {
        check(views.map { v ->
            bare("fix-e-failed-and-back", v) {
                FailedRetry("Niet opgeslagen") { Verb("Opnieuw", onClick = {}) }
                FailedRetry("Opslaan lukte niet, probeer het straks opnieuw", polite = false) { Verb("Opnieuw proberen", onClick = {}) }
                Verb("\u2039 Beschrijven", spoken = "Beschrijven", onClick = {})
                BackLink("\u2039 Vandaag") {}
            }
        })
    }

    @Test fun `the meal picker of the Zoeken pane on a phone of 320 at AX5`() {
        val routes = mapOf(
            "/api/food" to fx("food-over"),
            "/api/food?date=2026-11-30" to fx("food-same-yesterday"),
        )
        check(Snapshots.render("fix-e-picker", "today", listOf(Variant("320-ax5", 320, 5200, ax5 = true)), detail = "food-add::SEARCH", routes = routes, minute = 7 * 60 + 40))
    }

    @Test fun `Wat werkt on a phone of 320 at AX5 and at the largest size under AX`() {
        check(Snapshots.render("fix-e-insights", "insights", listOf(Variant("320-ax5", 320, 9000, ax5 = true), Variant("393-xxxl", 393, 5000, xxxl = true))))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun bare(screen: String, v: Variant, content: @androidx.compose.runtime.Composable () -> Unit): File {
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            GcTheme(regular = false, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides lang, LocalRegular provides false) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { Column(Modifier.padding(16.dp)) { content() } }
                }
            }
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 800L) {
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
