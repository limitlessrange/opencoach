package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.login.LoginTags
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.OwnDataTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #45 (ADR 0049 section 1.4): Instellingen > Gegevens > "Je gegevens downloaden" and Instellingen > Account > "Account verwijderen", each at the
 * default size and at AX5, light and dark, NL and one EN. A snapshot proves only that the state renders (`OwnDataUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*OwnDataSnapshotTest'`; PNGs in ui/build/snapshots/own-data/<state>/.
 */
class OwnDataSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1000), Variant("iphone-dark", 393, 1000, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 4600, ax5 = true))
    private val ipad = listOf(Variant("ipad-light", 820, 1000))

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""

    private fun shoot(name: String, detail: String?, tag: String?, vs: List<Variant>, routes: Map<String, String> = emptyMap(), lang: String = "nl"): List<File> =
        Snapshots.render(
            "own-data/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = tag, routes = mapOf("/api/auth/session" to session) + routes,
        )

    private fun check(files: List<File>) =
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the download page renders idle busy refused and ready`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("export-idle", "export", OwnDataTags.EXPORT_SUBMIT, all + ipad),
                shoot("export-fetching", "export!fetching", OwnDataTags.EXPORT_FETCHING, all),
                shoot("export-error", "export!error", OwnDataTags.EXPORT_ERROR, all),
                shoot("export-ready", "export!ready", OwnDataTags.EXPORT_READY, all),
                shoot("export-idle-en", "export", OwnDataTags.EXPORT_SUBMIT, phone.take(1), lang = "en"),
            ).flatten(),
        )
    }

    private val allowed = mapOf("/api/account" to """{"delete":"ALLOWED"}""")

    @Test
    fun `the delete page renders for an allowed account with its confirmation busy and refused`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("delete-allowed", "delete-account", OwnDataTags.DELETE_SUBMIT, all + ipad, allowed),
                shoot("delete-confirm", "delete-account!confirm", CONFIRM_VERB_TAG, all, allowed),
                shoot("delete-busy", "delete-account!busy", OwnDataTags.DELETE_SUBMIT, all, allowed),
                shoot("delete-error", "delete-account!error", OwnDataTags.DELETE_ERROR, all, allowed),
                shoot("delete-allowed-en", "delete-account", OwnDataTags.DELETE_SUBMIT, phone.take(1), allowed, lang = "en"),
            ).flatten(),
        )
    }

    @Test
    fun `the delete page renders the owner the last admin and a failed read`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("delete-owner", "delete-account", OwnDataTags.DELETE_SENTENCE, all, mapOf("/api/account" to """{"delete":"OWNER"}""")),
                shoot("delete-last-admin", "delete-account", OwnDataTags.DELETE_SENTENCE, all, mapOf("/api/account" to """{"delete":"LAST_ADMIN"}""")),
                shoot("delete-read-error", "delete-account", OwnDataTags.DELETE_ERROR, all, mapOf("/api/account" to """500 {"code":"INTERNAL"}""")),
            ).flatten(),
        )
    }

    @Test
    fun `Instellingen and Account render with the new rows`() {
        val tall = listOf(Variant("iphone-light", 393, 1900), Variant("iphone-dark", 393, 1900, dark = true))
        val tallAx5 = listOf(Variant("iphone-ax5", 393, 9000, ax5 = true))
        check(
            listOf(
                shoot("root-gegevens", null, OwnDataTags.ROW_EXPORT, tall + tallAx5),
                shoot("account-delete-row", "account", OwnDataTags.ROW_DELETE, phone + ax5),
            ).flatten(),
        )
    }

    @Test
    fun `the login page renders with the deleted line`() {
        val vs = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-light-ax5-tall", 393, 2400, ax5 = true))
        val files = listOf("nl", "en").flatMap { lang ->
            Snapshots.render("own-data/login-deleted-$lang", "today", vs, lang = lang, auth = AuthState.LoginRequired(), prepare = { it.auth.deleted() }, onScreenTag = LoginTags.DELETED)
        }
        check(files)
    }
}
