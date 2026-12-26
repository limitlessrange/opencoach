package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.FormRegistry
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.NativeNav
import dev.opencoach.mobile.ui.screens.settings.OwnActivityPage
import dev.opencoach.mobile.ui.screens.settings.OwnActivityTags
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * #94 (p1-app-rulings): own Energie activities in Instellingen › Energie. The settings page with two, none and five; the form new, with both
 * errors and of an existing one with Verwijderen; iPad 834 with two. A snapshot proves only that the state renders (`OwnActivitiesUiTest` measures).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*OwnActivitiesSnapshotTest'`; PNGs in ui/build/snapshots/own-activities/.
 */
@OptIn(ExperimentalTestApi::class)
class OwnActivitiesSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it) }
    private val consent = read("adr35-energy-consent-current")
    private val energySettings = """{"heartRateMedication":false,"threshold":25}"""

    private val fixed = """["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"]"""
    private fun list(vararg own: String) = """{"fixed": $fixed, "own": [${own.joinToString(",")}], "ownMax": 5}"""
    private val walk = """{"id": 3, "name": "Wandelen", "icon": "WALK"}"""
    private val garden = """{"id": 4, "name": "Tuinieren", "icon": "PLANT"}"""
    private val five = list(*(1..5).map { """{"id": $it, "name": "Activiteit $it", "icon": "STAR"}""" }.toTypedArray())

    private val phone = listOf(Variant("iphone-light", 393, 1400), Variant("iphone-dark", 393, 1400, dark = true))
    private val phoneAx5 = Variant("iphone-ax5", 393, 3400, ax5 = true)

    private fun settings(state: String, cats: String, v: List<Variant>) {
        val files = Snapshots.render(
            "own-activities/$state", "settings", v, detail = "energy", auth = AuthState.Ready,
            routes = mapOf("/api/functions" to functionsEnergyOn, "/api/energy/consent" to consent, "/api/energy/settings" to energySettings, "/api/energy/categories" to cats),
        )
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())
    }

    @Test fun `Instellingen Energie with two own activities`() = settings("settings-two", list(walk, garden), phone + phoneAx5 + Variant("ipad-light", 834, 1200))

    @Test fun `Instellingen Energie with no own activity`() = settings("settings-none", list(), phone)

    @Test fun `Instellingen Energie with five own activities`() = settings("settings-five", five, phone + phoneAx5)

    private fun form(name: String, id: String, dark: Boolean, ax5: Boolean, steps: (androidx.compose.ui.test.ComposeUiTest, FormRegistry) -> Unit = { _, _ -> }) =
        runDesktopComposeUiTest(393, if (ax5) 3400 else 1000) {
            val forms = FormRegistry()
            val nav = NativeNav({ _, _ -> }, {}, forms, { _, _, _, run -> run() })
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    AppHost(s, { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/energy/categories" to list(walk, garden)))) }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                GcTheme(regular = false, darkOverride = dark, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides nav) {
                        Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { OwnActivityPage(host.stores.energyOwn, id, {}) }
                    }
                }
            }
            if (id.isNotEmpty()) waitUntil(timeoutMillis = 10_000) { tagged(OwnActivityTags.DELETE).isNotEmpty() }
            waitForIdle()
            steps(this, forms)
            waitForIdle()
            val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
            val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "own-activities/$name.png")
            if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
            assertTrue(file.exists() && file.length() > 500, "$name rendered")
        }

    @Test fun `the new activity form renders light`() = form("form-new-light", "", dark = false, ax5 = false)

    @Test fun `the new activity form renders dark`() = form("form-new-dark", "", dark = true, ax5 = false)

    @Test fun `the new activity form with both errors renders light`() = form("form-errors-light", "", dark = false, ax5 = false) { t, forms ->
        forms.save {}
        t.waitForIdle()
    }

    @Test fun `the new activity form with both errors renders at the largest text size`() = form("form-errors-ax5", "", dark = false, ax5 = true) { t, forms ->
        forms.save {}
        t.waitForIdle()
    }

    @Test fun `the form of an existing activity with Verwijderen renders light`() = form("form-existing-light", "3", dark = false, ax5 = false)

    @Test fun `the form of an existing activity with Verwijderen renders dark`() = form("form-existing-dark", "3", dark = true, ax5 = false)

    @Test fun `the form of an existing activity with Verwijderen renders at the largest text size`() = form("form-existing-ax5", "3", dark = false, ax5 = true)
}
