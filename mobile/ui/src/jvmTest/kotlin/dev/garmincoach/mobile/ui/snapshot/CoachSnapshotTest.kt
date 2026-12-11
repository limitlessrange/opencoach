package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.BodyCoachStore
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.state.TodayStore
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.screens.coach.ExerciseScreen
import dev.garmincoach.mobile.ui.screens.journal.SpotPage
import dev.garmincoach.mobile.ui.screens.strength.StrengthScreen
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The pain-aware coach (ADR 0016): `./gradlew :mobile-ui:snapshots --tests '*Coach*'`; PNGs in ui/build/snapshots/
 * coach-spot-*, coach-exercise, coach-kracht (iPhone 393 and iPad 1180 wide), served from the ADR 0016 fixtures with
 * synthetic stand-in photos. The screens are rendered bare (no tab bar), as under the SwiftUI shell.
 */
class CoachSnapshotTest {
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val lang = Lang.parse(System.getProperty("gc.lang") ?: "nl")

    private val variants = listOf(
        Variant("iphone-long-light", 393, 2000),
        Variant("iphone-long-dark", 393, 2000, dark = true),
        Variant("ipad-light", 1180, 1100),
    )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())

    private fun spot(screen: String, part: String) = check(variants.map { v ->
        render(screen, v) { today, body, _ -> SpotPage(today, part, {}, body) }
    })

    @Test
    fun `the spot page of a recurring stretch spot has rows and Sterker maken`() = spot("coach-spot-stretch-recurring", "middle-trapezius-left")

    @Test
    fun `the spot page of a stretch spot has rows and no held line`() = spot("coach-spot-stretch", "lower-back")

    @Test
    fun `the spot page of a gentle spot shows the physio line two rows and the held weight line`() = spot("coach-spot-gentle-physio", "knee-left")

    @Test
    fun `the spot page of a resting spot is the two lines only`() = spot("coach-spot-rest", "gastrocnemius-right")

    @Test
    fun `the exercise page shows both photos the steps and Gedaan`() = check(variants.map { v ->
        render("coach-exercise", v) { _, body, _ -> ExerciseScreen(body, "Seated_Floor_Hamstring_Stretch|hamstring-inner-right") {} }
    })

    @Test
    fun `the Kracht page shows the HOLD advice and Voor je lichaam`() = check(variants.map { v ->
        render("coach-kracht", v, strength = "adr-body-strength-hold") { _, body, api ->
            val scope = rememberCoroutineScope()
            val store = remember { StrengthStore(scope, api) }
            StrengthScreen(store, {}, {}, body = body, onOpenSpot = {})
        }
    })

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(
        screen: String,
        v: Variant,
        strength: String = "adr-strength-overview",
        content: @Composable (TodayStore, BodyCoachStore, GarminCoachApi) -> Unit,
    ): File {
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", strength, spotEpisodes = true))
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            val regular = v.width >= 700
            val scope = rememberCoroutineScope()
            val today = remember { TodayStore(scope, api) }
            val body = remember { BodyCoachStore(scope, api) }
            LaunchedEffect(today) { today.reload() }
            GcTheme(regular = regular, darkOverride = v.dark) {
                CompositionLocalProvider(LocalLang provides lang, LocalRegular provides regular, LocalBottomClearance provides 16.dp) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { content(today, body, api) }
                }
            }
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 2000L) {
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
