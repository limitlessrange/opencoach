package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.energy.SmallTags
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Something small at a very low score (ADR 0035 section 12.12; sign-off `docs/design/energy/something-small-signoff.md` section 4, "App"): offered, open on the longest title,
 * closed after opening, "Niet nu" failed, "Nooit meer tonen" with the explanation open, open in English, and the switch at Energie-instellingen.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*SmallBlockSnapshot*'`; PNGs in ui/build/snapshots/small/<state>/ and energy-exercises-switch/.
 * The shots with a tap press the real control (its click action) and wait for what the tap brings; the open title (MIND, number 1) is the fixture of the offered day
 * with its part changed, and so is the answer of the open write (the server gives back what it was asked).
 */
class SmallBlockSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
    private val categories = read("adr34-energy-categories")
    private val consent = read("adr35-energy-consent-current")
    private val putLine = "PUT /api/energy/exercise/2026-12-07"

    private val offered = read("adr35-battery-exercise-offered")
    private val mindDay = offered.replace("\"part\" : \"BODY\"", "\"part\" : \"MIND\"").also { assertNotEquals(offered, it) }
    private val put200 = read("adr35-battery-exercise-put-200")
    private val mindOpened = put200.replace("\"part\" : \"BODY\"", "\"part\" : \"MIND\"").replace("\"number\" : 2", "\"number\" : 1").also { assertNotEquals(put200, it) }

    private val phone = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-ax5", 393, 4200, ax5 = true))
    private val light = phone.take(1)
    private val ax5 = phone.drop(1)
    private val four = phone + Variant("iphone-dark", 393, 1500, dark = true) + Variant("ipad-light", 1180, 1100)

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun find(scene: SnapshotScene, tag: String): SemanticsNode? {
        fun walk(n: SemanticsNode): SemanticsNode? =
            if (n.config.getOrNull(SemanticsProperties.TestTag) == tag) n else n.children.firstNotNullOfOrNull(::walk)
        return scene.semanticsOwners.firstNotNullOfOrNull { walk(it.unmergedRootSemanticsNode) }
    }

    private fun frames(scene: SnapshotScene, n: Int) { val start = System.nanoTime(); repeat(n) { scene.render(System.nanoTime() - start); Thread.sleep(50) } }

    private fun waitFor(scene: SnapshotScene, tag: String): SemanticsNode {
        val start = System.nanoTime()
        while (find(scene, tag) == null && (System.nanoTime() - start) / 1_000_000 < 10_000) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
        return checkNotNull(find(scene, tag)) { "$tag never came" }
    }

    private fun clickOf(n: SemanticsNode): (() -> Boolean)? = n.config.getOrNull(SemanticsActions.OnClick)?.action ?: n.children.firstNotNullOfOrNull(::clickOf)

    private fun tapOn(scene: SnapshotScene, tag: String) { checkNotNull(clickOf(waitFor(scene, tag))) { "$tag has no click" }.invoke(); frames(scene, 8) }

    private fun shot(
        state: String, day: String, v: List<Variant>, extra: Map<String, String> = emptyMap(), lang: String = "nl", tag: String = SmallTags.BLOCK,
        inspect: ((SnapshotScene) -> Unit)? = null,
    ) = check(
        Snapshots.render(
            "small/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-07", lang = lang, minute = 17 * 60,
            routes = mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to day, "/api/energy/categories" to categories) + extra,
            onScreenTag = tag, inspect = inspect,
        ),
    )

    @Test fun `offered`() = shot("offered", offered, phone) { frames(it, 6) }

    @Test fun `open on the longest title`() = shot("open-mind", mindDay, four, mapOf(putLine to mindOpened)) { tapOn(it, SmallTags.ROW); waitFor(it, SmallTags.BODY); frames(it, 6) }

    @Test fun `closed after opening`() = shot("closed-after-open", offered, light, mapOf(putLine to put200.replace("\"number\" : 2", "\"number\" : 1"))) {
        tapOn(it, SmallTags.ROW); waitFor(it, SmallTags.BODY); tapOn(it, SmallTags.ROW); frames(it, 10)
    }

    @Test fun `Niet nu failed`() = shot("not-now-failed", offered, phone, mapOf(putLine to "500 {}")) { tapOn(it, SmallTags.NOT_NOW); waitFor(it, SmallTags.FAIL); frames(it, 6) }

    @Test fun `never with the explanation open`() = shot("never-explain", read("adr35-battery-exercise-never"), ax5, tag = SmallTags.LINE) {
        tapOn(it, BatteryTags.EXPLAIN); frames(it, 6)
    }

    @Test fun `not now with the explanation open`() = shot("not-now-explain", read("adr35-battery-exercise-not-now"), ax5, tag = SmallTags.LINE) {
        tapOn(it, BatteryTags.EXPLAIN); frames(it, 6)
    }

    @Test fun `open in English`() = shot("open-en", offered, light, mapOf(putLine to put200.replace("\"number\" : 2", "\"number\" : 1")), lang = "en") {
        tapOn(it, SmallTags.ROW); waitFor(it, SmallTags.BODY); frames(it, 6)
    }

    @Test fun `the switch at Energie-instellingen`() = check(
        Snapshots.render(
            "energy-exercises-switch/on", "settings", listOf(Variant("iphone-light", 393, 1500), Variant("iphone-ax5", 393, 6500, ax5 = true)), detail = "energy", auth = AuthState.Ready,
            routes = mapOf("/api/functions" to functionsEnergyOn, "/api/energy/consent" to consent, "/api/energy/settings" to """{"heartRateMedication":false,"threshold":25,"questions":true,"exercises":true}"""),
            onScreenTag = EnergyTags.EXERCISES,
        ),
    )
}
