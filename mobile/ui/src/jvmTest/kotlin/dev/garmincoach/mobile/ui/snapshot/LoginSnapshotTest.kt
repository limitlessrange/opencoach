package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.LoginError
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0018 login states on iPhone and iPad, light and dark, NL and EN (design review of the app login).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*Login*'`; PNGs in ui/build/snapshots/login/<state>-<lang>/.
 */
class LoginSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 1180, 820),
        Variant("ipad-dark", 1180, 820, dark = true),
        Variant("iphone-light-ax5", 393, 852, ax5 = true),
        Variant("iphone-dark-ax5", 393, 852, dark = true, ax5 = true),
        // Tall, so the whole scrolled page shows at AX5 (the 852 frames end at the password field): the Primary is in view.
        Variant("iphone-light-ax5-tall", 393, 2400, ax5 = true),
        Variant("iphone-dark-ax5-tall", 393, 2400, dark = true, ax5 = true),
    )

    private val states = mapOf(
        "idle" to AuthState.LoginRequired(),
        "invalid-credentials" to AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_CREDENTIALS)),
        "network-retry" to AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true),
        "too-many" to AuthState.LoginRequired(LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, minutes = 9)),
        "busy" to AuthState.LoginRequired(busy = true),
        "checking" to AuthState.Checking,
    )

    @Test
    fun `login and checking states render in both languages`() {
        val files = states.flatMap { (name, state) ->
            listOf("nl", "en").flatMap { lang -> Snapshots.render("login/$name-$lang", "today", variants, lang = lang, auth = state) }
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
