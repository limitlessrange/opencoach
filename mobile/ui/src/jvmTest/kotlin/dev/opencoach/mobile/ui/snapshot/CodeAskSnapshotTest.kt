package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.components.CodeAskTags
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #47 (ADR 0049 section 3.6): the code field under the password of Je gegevens downloaden, Account verwijderen and Wachtwoord wijzigen, once the
 * server asked; at the default size and at AX5, light and dark. A snapshot proves only that the state renders (`CodeAskUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*CodeAskSnapshotTest'`; PNGs in ui/build/snapshots/code-ask/<state>/.
 */
class CodeAskSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1000), Variant("iphone-dark", 393, 1000, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true))
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val allowed = mapOf("/api/account" to """{"delete":"ALLOWED"}""")

    private fun shoot(name: String, detail: String, vs: List<Variant>, routes: Map<String, String> = emptyMap()) = Snapshots.render(
        "code-ask/$name", "settings", vs, detail = detail, auth = AuthState.Ready, session = true, onScreenTag = CodeAskTags.FIELD,
        routes = mapOf("/api/auth/session" to session) + routes,
    )

    @Test
    fun `the three password pages render with the code field and with its wrong code line`() {
        val all = phone + ax5
        val files = listOf(
            shoot("export", "export!code", all),
            shoot("export-wrong", "export!code-wrong", phone.take(1)),
            shoot("delete", "delete-account!code", all, allowed),
            shoot("password", "password!code", all),
            shoot("password-wrong", "password!code-wrong", phone.take(1)),
        ).flatten()
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")
    }
}
