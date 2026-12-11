package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0019 U9: the blocking "choose your own password first" screen, phone and iPad, light and dark, NL and EN.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*MustChange*'`; PNGs in ui/build/snapshots/login/must-change-<lang>/.
 */
class MustChangeSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 1180, 820),
        Variant("ipad-dark", 1180, 820, dark = true),
        // Grote letters: tall enough to show the block, the intro and the three fields.
        Variant("iphone-ax5", 393, 2400, ax5 = true),
    )

    @Test
    fun `must change password state renders in both languages`() {
        val files = listOf("nl", "en").flatMap { lang ->
            Snapshots.render("login/must-change-$lang", "today", variants, lang = lang, auth = AuthState.PasswordChangeRequired)
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
