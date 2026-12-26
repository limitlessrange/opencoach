package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.SecondTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #47 (ADR 0049 section 3.6): Instellingen > Account > "Tweede stap" in every state, light and dark at the default size and at AX5 (NL), one EN.
 * A snapshot proves only that the state renders (`SecondStepUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*SecondStepSnapshotTest'`; PNGs in ui/build/snapshots/second-step/<state>/.
 */
class SecondStepSnapshotTest {
    private fun phone(h: Int) = listOf(Variant("iphone-light", 393, h), Variant("iphone-dark", 393, h, dark = true))
    private fun ax5(h: Int) = listOf(Variant("iphone-ax5", 393, h, ax5 = true))

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""

    private fun shoot(state: String, tag: String, h: Int, hAx5: Int, lang: String = "nl", both: Boolean = true): List<File> =
        Snapshots.render(
            "second-step/$state" + if (lang == "en") "-en" else "", "settings", phone(h).take(if (both) 2 else 1) + if (both) ax5(hAx5) else emptyList(),
            detail = "second-step!$state", lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = tag, routes = mapOf("/api/auth/session" to session),
        )

    private fun check(files: List<File>) =
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the off page renders its states`() = check(
        listOf(
            shoot("off", SecondTags.START, 1000, 5600),
            shoot("off-error", SecondTags.LINE, 1000, 6200),
            shoot("off-busy", SecondTags.START, 1000, 5600),
            shoot("read-error", SecondTags.READ_ERROR, 800, 3000),
            shoot("off", SecondTags.START, 1000, 5600, lang = "en", both = false),
        ).flatten(),
    )

    @Test
    fun `the key step renders its states`() = check(
        listOf(
            shoot("key", SecondTags.KEY, 1500, 9000),
            shoot("key-error", SecondTags.CLOCK, 1700, 10000),
            shoot("key-noapp", SecondTags.NO_APP, 1600, 9500),
            shoot("key-busy", SecondTags.KEY, 1500, 9000),
            shoot("key", SecondTags.KEY, 1500, 9000, lang = "en", both = false),
        ).flatten(),
    )

    @Test
    fun `the ten codes render`() = check(
        listOf(
            shoot("codes", SecondTags.CODES, 1700, 13000),
            shoot("codes", SecondTags.CODES, 1700, 13000, lang = "en", both = false),
        ).flatten(),
    )

    @Test
    fun `the on page renders its states`() = check(
        listOf(
            shoot("on", SecondTags.ON_SINCE, 1000, 5600),
            shoot("on-few", SecondTags.CODES_LEFT, 1000, 5600),
            shoot("on-one", SecondTags.CODES_LEFT, 1000, 5600),
            shoot("on-none", SecondTags.CODES_LEFT, 1000, 5600),
            shoot("on-unseen", SecondTags.CODES_UNSEEN, 1100, 6400),
            shoot("on", SecondTags.ON_SINCE, 1000, 5600, lang = "en", both = false),
        ).flatten(),
    )

    @Test
    fun `the two asks and the turn off question render`() = check(
        listOf(
            shoot("ask-new", SecondTags.ASK, 1400, 8000),
            shoot("ask-off", SecondTags.ASK, 1400, 8000),
            shoot("ask-error", SecondTags.ASK, 1600, 9000),
            shoot("confirm", CONFIRM_VERB_TAG, 1400, 8000),
        ).flatten(),
    )

    @Test
    fun `the asks with a recovery code a wrong one and a missing server key render`() = check(
        listOf(
            shoot("ask-recovery", SecondTags.ASK, 1500, 9000),
            shoot("ask-new-recovery", SecondTags.ASK, 1600, 9500),
            shoot("ask-recovery-wrong", SecondTags.ASK, 1600, 9500),
            shoot("ask-nokey", SecondTags.ASK, 1700, 10000),
            shoot("ask-error-other", SecondTags.ASK, 1600, 9500),
            shoot("ask-recovery", SecondTags.ASK, 1500, 9000, lang = "en", both = false),
        ).flatten(),
    )
}
