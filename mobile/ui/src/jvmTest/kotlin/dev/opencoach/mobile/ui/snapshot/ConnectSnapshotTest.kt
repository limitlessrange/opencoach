package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.screens.login.AuthIntro
import dev.opencoach.mobile.ui.screens.login.CheckingFrame
import dev.opencoach.mobile.ui.screens.login.LocalAuthIntro
import dev.opencoach.mobile.ui.screens.login.SERVER_OLD_TITLE_TAG
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The checking frame when the server does not answer: the unreachable state, the address editor open, and one frame of the waiting
 * mark (stones half settled), light, dark and AX5, in both languages. PNGs in ui/build/snapshots/connect/<state>-<lang>/.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*Connect*'`.
 */
class ConnectSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 1180, 820),
        Variant("ipad-dark", 1180, 820, dark = true),
        // Tall, so the whole scrolled page shows (the buttons sit far down at this size).
        Variant("iphone-ax5", 393, 2200, ax5 = true),
    )

    @Test
    fun `the unreachable state renders in light dark and AX5`() {
        val files = listOf("nl", "en").flatMap { lang -> Snapshots.render("connect/unreachable-$lang", "today", variants, lang = lang, auth = AuthState.Unreachable()) }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the update your server screen renders in light dark and AX5`() {
        val old = AuthState.ServerTooOld("0.2.0", "0.3.0")
        val files = listOf("nl", "en").flatMap { lang ->
            Snapshots.render("connect/server-old-$lang", "today", variants, lang = lang, auth = old, onScreenTag = SERVER_OLD_TITLE_TAG)
        } + Snapshots.render("connect/server-old-unknown-nl", "today", listOf(variants[0], variants[4]), lang = "nl", auth = AuthState.ServerTooOld(null, "0.3.0"), onScreenTag = SERVER_OLD_TITLE_TAG)
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the update your server screen with the address field open renders`() {
        val files = frame("connect/server-old-address-nl", "nl") {
            CheckingFrame(unreachable = false, invalidUrl = false, settings = it, onRetry = {}, onSave = {}, startEditing = true, tooOld = AuthState.ServerTooOld("0.2.0", "0.3.0"))
        }.filter { it.parentFile.name == "server-old-address-nl" && it.nameWithoutExtension in setOf("iphone-light", "iphone-ax5") }
        assertTrue(files.size == 2 && files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the address editor open and a wrong address render in light dark and AX5`() {
        val files = listOf("nl", "en").flatMap { lang ->
            frame("connect/address-$lang", lang) { CheckingFrame(unreachable = true, invalidUrl = false, settings = it, onRetry = {}, onSave = {}, startEditing = true) } +
                frame("connect/address-invalid-$lang", lang) { CheckingFrame(unreachable = true, invalidUrl = true, settings = it, onRetry = {}, onSave = {}, startEditing = true) }
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the waiting line with its spinner renders in light dark and AX5`() {
        val files = listOf("nl", "en").flatMap { lang ->
            frame("connect/mark-$lang", lang) { CheckingFrame(unreachable = false, invalidUrl = false, settings = it, onRetry = {}, onSave = {}) }
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private fun frame(name: String, lang: String, content: @androidx.compose.runtime.Composable (AppSettings) -> Unit): List<File> {
        val out = File(System.getProperty("gc.out") ?: "build/snapshots")
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://192.168.1.18:8080", AppSettings.LANG to lang)))
        return variants.map { v ->
            val scene = ImageComposeScene(v.width * 2, v.height * 2, Density(2f)) {
                GcTheme(darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else null) {
                    // The final state of the entry animation (docs/design/brand/login.md): it has already played.
                    CompositionLocalProvider(LocalLang provides (if (lang == "en") Lang.EN else Lang.NL), LocalAuthIntro provides AuthIntro.alreadyPlayed()) { content(settings) }
                }
            }
            try {
                var t = 0L
                repeat(30) { scene.render(t); t += 50_000_000; Thread.sleep(50) }
                val png = scene.render(t).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for $name/${v.name}")
                File(out, "$name/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
            } finally {
                scene.close()
            }
        }
    }
}
