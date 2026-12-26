package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.DevicesTags
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #47 (ADR 0049 section 3.6): Instellingen > Account > Apparaten, at the default size and at AX5, light and dark, NL and one EN.
 * A snapshot proves only that the state renders (`DevicesUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*DevicesSnapshotTest'`; PNGs in ui/build/snapshots/devices/<state>/.
 */
class DevicesSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1000), Variant("iphone-dark", 393, 1000, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true))

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val whole = Json.parseToJsonElement(File(fixtures, "sessions.json").readText()).jsonObject
    private val several = whole.getValue("several").toString()
    private val onlyThis = whole.getValue("onlyThis").toString()

    private fun shoot(name: String, detail: String, vs: List<Variant>, sessions: String = several, lang: String = "nl"): List<File> =
        Snapshots.render(
            "devices/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = DevicesTags.INTRO, routes = mapOf("/api/auth/session" to session, "/api/auth/sessions" to sessions),
        )

    @Test
    fun `the devices page renders its list and its states`() {
        val all = phone + ax5
        val files = listOf(
            shoot("several", "devices", all),
            shoot("only-this", "devices", all, onlyThis),
            shoot("confirm", "devices!confirm", all),
            shoot("ending", "devices!ending", all),
            shoot("line", "devices!line", all),
            shoot("several-en", "devices", phone.take(1), lang = "en"),
        ).flatten()
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")
    }
}
