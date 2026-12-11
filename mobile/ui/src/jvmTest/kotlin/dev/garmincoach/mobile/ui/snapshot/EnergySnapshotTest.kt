package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ADR 0034 E11a in the app: Functies with Energie, the consent sheet, the medication step, Weergave and Instellingen › Energie with the wipe
 * confirmation, and the Energie tab. iPhone light and dark, normal and large text ("Grote letters en veel contrast"). The JVM renders the
 * Compose chrome; synthetic data only (ADR 0033 fixtures with the Energie part switched, ADR 0034 section 9 shapes).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*EnergySnapshot*'`; PNGs in ui/build/snapshots/energy/<state>/.
 */
class EnergySnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }

    private val consent = read("adr35-energy-consent-current")
    private val consentNone = read("adr35-energy-consent-none")
    private val consentOutdated = read("adr35-energy-consent-outdated")
    private val energySettings = """{"heartRateMedication":false,"threshold":25}"""

    private val states = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-large-light", 393, 2200, large = true),
        Variant("iphone-large-dark", 393, 2200, dark = true, large = true),
    )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun page(state: String, detail: String, routes: Map<String, String> = emptyMap(), v: List<Variant> = states, lang: String = "nl", prepare: ((dev.garmincoach.mobile.ui.AppHost) -> Unit)? = null) =
        check(Snapshots.render("energy/$state", "settings", v, detail = detail, auth = AuthState.Ready, routes = routes, lang = lang, prepare = prepare))

    @Test fun `Functies with Energie off`() = page("functions-off", "functions", mapOf("/api/functions" to allOn))

    @Test fun `Functies with Energie on and its start row`() = page("functions-on", "functions", mapOf("/api/functions" to functionsEnergyOn, "/api/display" to """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY"}"""))

    @Test fun `Functies with Energie on in English`() = page("functions-on-en", "functions", mapOf("/api/functions" to functionsEnergyOn), listOf(Variant("iphone-light", 393, 852)), lang = "en")

    @Test fun `the consent sheet`() = page("consent", "energy-consent", mapOf("/api/functions" to allOn, "/api/energy/consent" to consentNone)) { it.stores.energy.openConsent() }

    @Test fun `the consent sheet after the terms changed`() = page("consent-changed", "energy-consent", mapOf("/api/energy/consent" to consentNone), listOf(Variant("iphone-light", 393, 1400))) {
        it.stores.energy.openConsent()
        it.stores.energy.forSnapshotChanged()
    }

    // B3: an earlier consent (energie-1) stored: the sheet says the terms changed, with the new "what" paragraph (ADR 0035 section 4.1)
    @Test fun `the consent sheet when the earlier terms were accepted`() =
        page("consent-outdated", "energy-consent", mapOf("/api/energy/consent" to consentOutdated), listOf(Variant("iphone-light", 393, 1400), Variant("iphone-large-dark", 393, 2600, dark = true, large = true))) { it.stores.energy.openConsent() }

    @Test fun `the medication step`() = page("medication", "energy-consent", mapOf("/api/functions" to allOn, "/api/energy/consent" to consent)) { it.stores.energy.forSnapshotMedication() }

    @Test fun `the medication step after Weet ik niet`() = page("medication-unsure", "energy-consent", mapOf("/api/energy/consent" to consent)) { it.stores.energy.forSnapshotMedication(unsure = true) }

    @Test fun `the Afspraken text read only`() = page("consent-read", "energy-consent:read", mapOf("/api/energy/consent" to consent), listOf(Variant("iphone-light", 393, 1400), Variant("iphone-large-dark", 393, 2200, dark = true, large = true)))

    @Test fun `Weergave with normal text`() = page("display", "display", mapOf("/api/functions" to functionsEnergyOn, "/api/display" to """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""))

    @Test fun `Weergave with Energie off`() = page("display-no-energy", "display", mapOf("/api/functions" to allOn), listOf(Variant("iphone-light", 393, 852), Variant("iphone-large-dark", 393, 1200, dark = true, large = true)))

    // V5-2 M1: the two new rows (Licht of donker, Kleur); the page shot sets the colours from darkOverride, the accent comes from the answer
    @Test fun `Weergave with Licht of donker and Kleur on Flare`() =
        page("display-appearance-flare", "display", mapOf("/api/functions" to allOn, "/api/display" to """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY","colourMode":"LIGHT","accent":"FLARE"}"""), listOf(Variant("iphone-light", 393, 852), Variant("iphone-large-dark", 393, 1400, dark = true, large = true)))

    @Test fun `Weergave with Kleur on Pulse in English`() =
        page("display-appearance-pulse-en", "display", mapOf("/api/functions" to allOn, "/api/display" to """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY","colourMode":"DARK","accent":"PULSE"}"""), listOf(Variant("iphone-dark", 393, 852, dark = true)), lang = "en")

    @Test fun `Instellingen Energie`() = page("settings", "energy", mapOf("/api/functions" to functionsEnergyOn, "/api/energy/consent" to consent, "/api/energy/settings" to energySettings))

    @Test fun `Instellingen Energie with the wipe confirmation`() =
        page("settings-wipe", "energy", mapOf("/api/functions" to functionsEnergyOn, "/api/energy/consent" to consent, "/api/energy/settings" to energySettings)) { it.stores.energy.askWipe() }

    @Test fun `Instellingen Energie with Energie off`() = page("settings-off", "energy", mapOf("/api/functions" to allOn), listOf(Variant("iphone-light", 393, 852)))

    @Test fun `the Instellingen root with Weergave and Energie`() =
        check(Snapshots.render("energy/root", "settings", listOf(Variant("iphone-light", 393, 1100), Variant("iphone-large-light", 393, 1800, large = true)), auth = AuthState.Ready, routes = mapOf("/api/functions" to functionsEnergyOn)))

    @Test fun `Meldingen with the low energy row`() = page("notify", "notifications", emptyMap(), listOf(Variant("iphone-long-light", 393, 3000), Variant("iphone-long-large-dark", 393, 4200, dark = true, large = true)))

    // Step 2 of the first-login flow (ADR 0034 section 1.1): Energie with its start row, and the consent that takes the list's place.
    private fun step2(state: String, functions: String, v: List<Variant>, prepare: ((dev.garmincoach.mobile.ui.AppHost) -> Unit)? = null) =
        check(Snapshots.render("energy/$state", "today", v, auth = AuthState.Ready, today = "2026-12-05", routes = mapOf("/api/onboarding" to read("adr33-onboarding-functions"), "/api/functions" to functions, "/api/energy/consent" to consentNone, "/api/display" to """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY"}"""), prepare = prepare))

    @Test fun `first login step 2 with Energie on`() =
        step2("onboarding-on", functionsEnergyOn, listOf(Variant("iphone-light", 393, 1700), Variant("iphone-large-dark", 393, 3200, dark = true, large = true)))

    @Test fun `first login step 2 with Energie off`() = step2("onboarding-off", allOn, listOf(Variant("iphone-light", 393, 1700)))

    @Test fun `first login step 2 with the consent open`() =
        step2("onboarding-consent", allOn, listOf(Variant("iphone-light", 393, 1700))) { it.stores.energy.openConsent() }

    // The Energie tab itself (E11a's placeholder is gone): EnergyDaySnapshotTest renders its states.
}
