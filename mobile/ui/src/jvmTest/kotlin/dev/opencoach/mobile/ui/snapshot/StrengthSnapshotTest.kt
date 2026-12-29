package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Kracht: `./gradlew :mobile-ui:snapshots --tests '*Strength*'`; PNGs in ui/build/snapshots/strength, strength-empty,
 * strength-exercise, strength-sheet (iPhone 393 and iPad 1180 wide), served from the ADR 0015 fixtures. The screens
 * are rendered bare (no tab bar): under the SwiftUI shell the navigation bar and the glass bar are native.
 */
class StrengthSnapshotTest {
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val lang = Lang.parse(System.getProperty("gc.lang") ?: "nl")
    private val key = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"

    private val variants = listOf(
        Variant("iphone-light", 393, 900),
        Variant("iphone-dark", 393, 900, dark = true),
        Variant("ipad-light", 1180, 820),
    )
    private val longVariants = listOf(Variant("iphone-long-light", 393, 2000), Variant("ipad-long-light", 1180, 1500))

    @Test
    fun `the Kracht page with advice renders on iPhone and iPad`() {
        val files = (variants + longVariants).map { render("strength", "adr-strength-overview", it) { s -> StrengthScreen(s, {}, {}) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `the Kracht page at the largest text size, a value under its name and the advice buttons under each other (#327)`() {
        val files = listOf(Variant("393-ax5", 393, 3200, ax5 = true), Variant("320-ax5", 320, 3600, ax5 = true))
            .map { render("strength", "adr-strength-overview", it) { s -> StrengthScreen(s, {}, {}) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `the Kracht page without any strength session shows the empty state`() {
        val files = variants.map { render("strength-empty", "adr-strength-empty", it) { s -> StrengthScreen(s, {}, {}) } }
        assertTrue(files.all { it.length() > 5_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `the exercise page shows both charts, the sessions and the rep range`() {
        val files = (variants + longVariants).map { render("strength-exercise", "adr-strength-overview", it) { s -> StrengthExerciseScreen(s, key, {}) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `the exercise page at the largest text size, the period above its key and the legend at 24 (#323)`() {
        val files = listOf(Variant("393-ax5", 393, 5200, ax5 = true), Variant("320-ax5", 320, 6200, ax5 = true))
            .map { render("strength-exercise", "adr-strength-overview", it) { s -> StrengthExerciseScreen(s, key, {}) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test
    fun `the rep range sheet opens over the exercise page`() {
        val files = listOf(variants[0], variants[2]).map { render("strength-sheet", "adr-strength-overview", it) { s -> StrengthExerciseScreen(s, key, {}, startEditing = true) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    /** #331: the sheet of a repetition range, and Kracht without data, at the largest text size on the narrowest phone. */
    @Test
    fun `the rep range sheet and the empty page at the largest text size`() {
        val narrow = Variant("320-ax5", 320, 3600, ax5 = true)
        val files = listOf(
            render("strength-sheet", "adr-strength-overview", narrow) { s -> StrengthExerciseScreen(s, key, {}, startEditing = true) },
            render("strength-empty", "adr-strength-empty", narrow) { s -> StrengthScreen(s, {}, {}) },
        )
        assertTrue(files.all { it.length() > 5_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(screen: String, strength: String, v: Variant, content: @Composable (StrengthStore) -> Unit): File {
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", strength))
        Snapshots.fresh(File(outDir, screen))
        val scene = SnapshotScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            val regular = v.width >= 700
            val scope = rememberCoroutineScope()
            val store = remember { StrengthStore(scope, api) }
            GcTheme(regular = regular, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides lang, LocalRegular provides regular, LocalBottomClearance provides 16.dp) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { content(store) }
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
