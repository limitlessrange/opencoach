package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.EnergySection
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Brief 339-E point 7 in pictures: Instellingen › Energie with the questions switch, on, off and after a failed save (light, dark, AX5, iPad). A snapshot
 * only proves that the state renders; the switch's behaviour stands in `EnergyQuestionsSwitchTest` and `EnergyQuestionsSwitchUiTest`. Run with
 * `:mobile-ui:snapshots --tests '*EnergyQuestionsSwitchSnapshot*'`; PNGs in ui/build/snapshots/energy-questions-switch/<state>/.
 */
class EnergyQuestionsSwitchSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it) }
    private val consent = read("adr35-energy-consent-current")
    private fun stored(on: Boolean) = """{"heartRateMedication":false,"threshold":25,"questions":$on}"""

    private val variants = listOf(
        Variant("iphone-light", 393, 1500),
        Variant("iphone-dark", 393, 1500, dark = true),
        Variant("iphone-ax5", 393, 6500, ax5 = true),
        Variant("ipad-light", 1180, 1300),
    )

    private fun shot(state: String, routes: Map<String, String>, ready: ((AppHost) -> Boolean)? = null) {
        val files = Snapshots.render(
            "energy-questions-switch/$state", "settings", variants, detail = "energy", auth = AuthState.Ready,
            routes = mapOf("/api/functions" to functionsEnergyOn, "/api/energy/consent" to consent) + routes, ready = ready,
        )
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())
    }

    @Test fun `the questions switch on`() = shot("on", mapOf("/api/energy/settings" to stored(true)))

    @Test fun `the questions switch off`() = shot("off", mapOf("/api/energy/settings" to stored(false)))

    @Test fun `the questions switch after a failed save`() {
        // one host per variant: each taps once, when the settings are on the store, then waits for the failure line
        val tapped = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AppHost, Boolean>())
        shot("failed", mapOf("/api/energy/settings" to stored(true), "PUT /api/energy/settings" to "500 {}")) { h ->
            val energy = h.stores.energy
            if (h !in tapped && (energy.settings.state.value as? LoadState.Data)?.value?.questions != null) { tapped += h; energy.setQuestions(false) }
            h in tapped && energy.failed.value == EnergySection.QUESTIONS
        }
    }
}
