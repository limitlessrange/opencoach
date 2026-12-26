package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.login.LoginSnapshotHook
import dev.opencoach.mobile.ui.screens.login.LoginTags
import kotlin.test.Test
import kotlin.test.assertTrue

/** ADR 0049 §3.6: the login's code step in its states. Run with `:mobile-ui:snapshots --tests '*LoginSecondStepSnapshotTest'`. */
class LoginSecondStepSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-light-ax5", 393, 2400, ax5 = true),
    )

    @Test
    fun `the code step renders in its states`() {
        val files = listOf("phone" to null, "recovery" to "recovery", "wrong" to "wrong", "empty" to "empty", "keyMissing" to "keyMissing").flatMap { (name, hook) ->
            LoginSnapshotHook.state = hook ?: "phone"
            try {
                Snapshots.render("login-second/$name-nl", "today", variants, lang = "nl", auth = AuthState.LoginRequired(), onScreenTag = LoginTags.CODE)
            } finally {
                LoginSnapshotHook.state = null
            }
        }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
