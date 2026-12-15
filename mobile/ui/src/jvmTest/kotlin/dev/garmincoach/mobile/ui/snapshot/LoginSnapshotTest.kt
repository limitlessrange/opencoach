package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.LoginError
import dev.garmincoach.mobile.ui.screens.login.LoginTags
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

    private val demoVariants = variants.take(4)

    /** ADR 0044 D10, D11: a fresh install: the empty server field with its placeholder, and "Probeer de demo" with its subline. */
    @Test
    fun `the empty login screen with the placeholder and the demo button renders`() {
        val files = demoVariants.flatMap { Snapshots.render("login/empty-server-nl", "today", listOf(it), lang = "nl", auth = AuthState.LoginRequired(), noServer = true, onScreenTag = LoginTags.DEMO) } +
            Snapshots.render("login/empty-server-en", "today", listOf(variants[0]), lang = "en", auth = AuthState.LoginRequired(), noServer = true, onScreenTag = LoginTags.DEMO) +
            // The placeholder stays on one line at AX5 (design review Q1).
            Snapshots.render("login/empty-server-nl", "today", listOf(variants[4]), lang = "nl", auth = AuthState.LoginRequired(), noServer = true, onScreenTag = LoginTags.DEMO)
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /** ADR 0044 D11: while the demo runs the demo button spins and the Primary does not (the session read is held back). */
    @Test
    fun `the demo button busy state renders`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        try {
            val files = Snapshots.render(
                "login/demo-busy-nl", "today", listOf(variants[0], variants[1]), lang = "nl", auth = AuthState.LoginRequired(), noServer = true,
                gates = mapOf("/api/auth/session" to gate), prepare = { h -> h.auth.tryDemo("", "") }, onScreenTag = LoginTags.DEMO,
            )
            assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        } finally {
            gate.complete(Unit)
        }
    }

    /** ADR 0044 D11: the demo has no `demo` block or no answer: the result line says so. */
    @Test
    fun `the demo unreachable result line renders`() {
        val files = listOf("nl", "en").flatMap { lang ->
            Snapshots.render("login/demo-unreachable-$lang", "today", listOf(variants[0], variants[1]), lang = lang, auth = AuthState.LoginRequired(), noServer = true,
                prepare = { h -> h.auth.tryDemo("", "") }, ready = { h -> h.auth.demoFailed.value }, onScreenTag = LoginTags.DEMO_RESULT)
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /** ADR 0044 D17d: a failed demo after a network error leaves that error and its retry verb above the Primary. */
    @Test
    fun `the demo unreachable line after a network error renders`() {
        val files = Snapshots.render(
            "login/demo-unreachable-after-error-nl", "today", listOf(variants[0]), lang = "nl",
            auth = AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true), noServer = true,
            prepare = { h -> h.auth.tryDemo("", "") }, ready = { h -> h.auth.demoFailed.value }, onScreenTag = LoginTags.DEMO_RESULT,
        )
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
