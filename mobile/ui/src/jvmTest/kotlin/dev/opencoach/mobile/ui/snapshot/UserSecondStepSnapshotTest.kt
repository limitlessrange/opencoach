package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.UsersTags
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #47 (ADR 0049 section 3.6): Gebruikers with the second-step badge in the list and on a person's page with its reset row, at the default size
 * and at AX5, light and dark. A snapshot proves only that the state renders (`UserSecondStepUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*UserSecondStepSnapshotTest'`; PNGs in ui/build/snapshots/users-second/<state>/.
 */
class UserSecondStepSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 900), Variant("iphone-dark", 393, 900, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 3600, ax5 = true))
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val users = """[{"id":1,"username":"demo","role":"ADMIN","secondFactor":true},{"id":2,"username":"ada","role":"USER","secondFactor":true},{"id":3,"username":"bob","role":"USER","secondFactor":false}]"""

    private fun shoot(name: String, detail: String, vs: List<Variant>, tag: String?) = Snapshots.render(
        "users-second/$name", "settings", vs, detail = detail, auth = AuthState.Ready, session = true, onScreenTag = tag,
        routes = mapOf("/api/auth/session" to session, "/api/admin/users" to users),
    )

    @Test
    fun `the users list and a user page show the second step badge and the reset`() {
        val all = phone + ax5
        val files = listOf(shoot("list", "users", all, null), shoot("user-on", "user:2", all, UsersTags.SECOND_ON), shoot("user-off", "user:3", phone.take(1), null)).flatten()
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")
    }
}
