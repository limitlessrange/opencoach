package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.garmincoach.mobile.ui.screens.strength.StrengthScreen
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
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
    fun `the rep range sheet opens over the exercise page`() {
        val files = listOf(variants[0], variants[2]).map { render("strength-sheet", "adr-strength-overview", it) { s -> StrengthExerciseScreen(s, key, {}, startEditing = true) } }
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(screen: String, strength: String, v: Variant, content: @Composable (StrengthStore) -> Unit): File {
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", strength))
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            val regular = v.width >= 700
            val scope = rememberCoroutineScope()
            val store = remember { StrengthStore(scope, api) }
            GcTheme(regular = regular, darkOverride = v.dark) {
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
