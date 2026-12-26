package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.RetentionTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #41 (ADR 0046 section 2.3): the switch "Routes bewaren" on "Hoe lang bewaren" in its states, at the default size and at AX5, light and dark, NL and
 * one EN. A snapshot proves only that the state renders (`RoutesSwitchUiTest` measures). The caption under the map is in `WorkoutsSnapshotTest` (walk).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*RoutesSnapshotTest'`; PNGs in ui/build/snapshots/routes/<state>/.
 */
class RoutesSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1300), Variant("iphone-dark", 393, 1300, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 5600, ax5 = true))

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val read = "/api/account/retention"
    private val chosen = """{"history":24,"chats":3}"""

    private fun shoot(name: String, state: String, tag: String, vs: List<Variant>, lang: String = "nl", retention: String = chosen): List<File> =
        Snapshots.render(
            "routes/$name", "settings", vs, detail = "retention!$state", lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = tag, routes = mapOf("/api/auth/session" to session, read to retention),
        )

    private fun check(files: List<File>) =
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the switch renders on and off`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("on", "routes-on", RetentionTags.ROUTES, all),
                shoot("off", "routes-off", RetentionTags.ROUTES, all),
                shoot("on-en", "routes-on", RetentionTags.ROUTES, phone.take(1), lang = "en"),
            ).flatten(),
        )
    }

    @Test
    fun `the switch renders the question busy and a failed write`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("ask", "routes-ask", RetentionTags.ROUTES_CARD, all),
                shoot("ask-en", "routes-ask", RetentionTags.ROUTES_CARD, phone.take(1), lang = "en"),
                shoot("busy", "routes-busy", RetentionTags.ROUTES_CARD, all),
                shoot("failed", "routes-failed", RetentionTags.ROUTES_LINE, all),
            ).flatten(),
        )
    }

    @Test
    fun `the page renders a failed read with its line and no switch`() {
        check(shoot("read-error", "routes-readerror", RetentionTags.ROUTES_READ_ERROR, phone + ax5))
    }

    @Test
    fun `the switch renders under a failed read of the periods`() {
        check(shoot("retention-fail", "routes-retentionfail", RetentionTags.ROUTES, phone + ax5, retention = """503 {"code":"UNAVAILABLE"}"""))
    }
}
