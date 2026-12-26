package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.RetentionTags
import dev.opencoach.mobile.text.RetentionGroup
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #46 (ADR 0049 section 2.6): Instellingen > Gegevens > "Hoe lang bewaren" in its states, at the default size and at AX5, light and dark, NL and
 * one EN. A snapshot proves only that the state renders (`RetentionUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*RetentionSnapshotTest'`; PNGs in ui/build/snapshots/retention/<state>/.
 */
class RetentionSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1000), Variant("iphone-dark", 393, 1000, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 4600, ax5 = true))
    private val ipad = listOf(Variant("ipad-light", 820, 1000))

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val read = "/api/account/retention"
    private val chosen = """{"history":24,"chats":3}"""

    private fun shoot(name: String, detail: String?, tag: String?, vs: List<Variant>, routes: Map<String, String> = emptyMap(), lang: String = "nl"): List<File> =
        Snapshots.render(
            "retention/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = tag, routes = mapOf("/api/auth/session" to session, read to chosen) + routes,
        )

    private fun check(files: List<File>) =
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the page renders everything chosen and a failed read`() {
        val all = phone + ax5
        check(
            listOf(
                shoot("chosen", "retention", RetentionTags.NEVER, all + ipad),
                shoot("everything", "retention", RetentionTags.NEVER, all, mapOf(read to """{"history":null,"chats":null}""")),
                shoot("chosen-en", "retention", RetentionTags.NEVER, phone.take(1), lang = "en"),
                shoot("read-error", "retention", RetentionTags.READ_ERROR, all, mapOf(read to """500 {"code":"INTERNAL"}""")),
            ).flatten(),
        )
    }

    @Test
    fun `the page renders the preview the cards and the notes`() {
        val all = phone + ax5
        val h = RetentionTags.card(RetentionGroup.HISTORY)
        val c = RetentionTags.card(RetentionGroup.CHATS)
        check(
            listOf(
                shoot("preview", "retention!preview", RetentionTags.NEVER, all),
                shoot("card-history", "retention!card", h, all + ipad),
                shoot("card-history-en", "retention!card", h, phone.take(1), lang = "en"),
                shoot("card-chats", "retention!cardchats", c, all),
                shoot("card-none", "retention!cardnone", h, all),
                shoot("card-one", "retention!cardone", h, all),
                shoot("card-saving", "retention!cardsaving", h, all),
                shoot("card-error", "retention!carderror", RetentionTags.cardError(RetentionGroup.HISTORY), all),
                shoot("saved", "retention!saved", RetentionTags.note(RetentionGroup.HISTORY), all),
                shoot("saved-longer", "retention!savedlonger", RetentionTags.note(RetentionGroup.HISTORY), all),
                shoot("failed", "retention!failed", RetentionTags.note(RetentionGroup.CHATS), all),
            ).flatten(),
        )
    }

    @Test
    fun `Instellingen renders Gegevens with the new row`() {
        val tall = listOf(Variant("iphone-light", 393, 1900), Variant("iphone-dark", 393, 1900, dark = true))
        val tallAx5 = listOf(Variant("iphone-ax5", 393, 9000, ax5 = true))
        check(listOf(shoot("root-gegevens", null, RetentionTags.ROW, tall + tallAx5)).flatten())
    }
}
