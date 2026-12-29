package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.WeekTags
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * "Terugkijken" (#241, ADR 0034 section 23, design 2026-12-28-energy-week.md): the seven days and the twelve weeks in every state of the design's section 8 that
 * looks different, on iPhone and iPad, normal and large text, light and dark, and at the largest text of the app (AX5). Each shot passes the page's own root
 * tag, so a render of another tab does not pass. The ADR 0034 contract fixtures (synthetic data only); the zone is pinned.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*EnergyWeekSnapshot*'`; PNGs in ui/build/snapshots/energy-week/<state>/.
 */
class EnergyWeekSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""

    private val full = listOf(
        Variant("iphone-light", 393, 3000),
        Variant("iphone-dark", 393, 3000, dark = true),
        Variant("iphone-large-light", 393, 4200, large = true),
        Variant("ipad-light", 1180, 2400),
        Variant("ipad-large-dark", 1180, 3000, dark = true, large = true),
        Variant("iphone-ax5", 393, 9000, ax5 = true),
    )
    private val few = listOf(Variant("iphone-light", 393, 2600), Variant("iphone-ax5", 393, 7000, ax5 = true))
    private val short = listOf(Variant("iphone-light", 393, 1000), Variant("iphone-ax5", 393, 2200, ax5 = true))

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun week(state: String, fixture: String, v: List<Variant> = full, lang: String = "nl") = check(
        Snapshots.render(
            "energy-week/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-16", lang = lang, detail = "week",
            routes = mapOf(
                "/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to read("adr34-energy-day-ok-mixed"),
                "/api/energy/categories" to read("adr34-energy-categories"), "/api/energy/week" to read(fixture),
            ),
            onScreenTag = WeekTags.ROOT,
        ),
    )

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

    private fun tapOn(scene: SnapshotScene, tag: String) { checkNotNull(clickOf(waitFor(scene, tag))) { "$tag has no click" }.invoke(); frames(scene, 10) }

    private fun shot(state: String, v: List<Variant>, week: String, extra: Map<String, String> = emptyMap(), inspect: ((SnapshotScene) -> Unit)? = null) = check(
        Snapshots.render(
            "energy-week/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-16", detail = "week",
            routes = mapOf(
                "/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to read("adr34-energy-day-ok-mixed"),
                "/api/energy/categories" to read("adr34-energy-categories"), "/api/energy/week" to week,
            ) + extra,
            onScreenTag = WeekTags.ROOT, inspect = inspect,
        ),
    )

    private val ok = read("adr34-energy-week-ok")

    @Test fun `an ordinary week`() = week("ok", "adr34-energy-week-ok")

    @Test fun `an ordinary week at the largest normal size and on a narrow phone`() {
        week("ok-xxxl", "adr34-energy-week-ok", listOf(Variant("iphone-xxxl", 393, 4600, xxxl = true)))
        week("ok-narrow", "adr34-energy-week-ok", listOf(Variant("iphone-360-light", 360, 3000)))
    }

    @Test fun `an iPad mini and an iPad without a watch`() {
        week("ok-mini", "adr34-energy-week-ok", listOf(Variant("ipad-mini-light", 1133, 2400)))
        week("no-garmin-ipad", "adr34-energy-week-no-garmin", listOf(Variant("ipad-light", 1180, 1800)))
    }

    @Test fun `a long own name breaks with a hyphen`() {
        val long = ok.replace("\"name\" : \"Wandelen\"", "\"name\" : \"Ochtendwandelingenrondje\"").also { assertNotEquals(ok, it, "the fixture has the category Wandelen") }
        shot("long-name", listOf(Variant("iphone-light", 393, 3200), Variant("iphone-ax5", 393, 9000, ax5 = true), Variant("ipad-light", 1180, 2400)), long)
    }

    @Test fun `a step that failed keeps the page with its line and Opnieuw`() = shot(
        "step-failed", listOf(Variant("iphone-light", 393, 1100), Variant("iphone-ax5", 393, 2400, ax5 = true)), ok, mapOf("/api/energy/week?end=2026-12-08" to "500 {}"),
    ) { tapOn(it, WeekTags.EARLIER); waitFor(it, WeekTags.STEP_ERROR); frames(it, 6) }

    @Test fun `Wat is dit open`() = shot(
        "explain-open", listOf(Variant("iphone-light", 393, 3600), Variant("iphone-ax5", 393, 9000, ax5 = true)), ok,
    ) { tapOn(it, WeekTags.EXPLAIN); frames(it, 6) }

    @Test fun `an ordinary week in English`() = week("ok-en", "adr34-energy-week-ok", listOf(Variant("iphone-light", 393, 3000)), lang = "en")

    @Test fun `an earlier week with a part day and a day not measured`() = week("earlier", "adr34-energy-week-earlier", few)

    @Test fun `three days in all`() = week("little", "adr34-energy-week-little", few)

    @Test fun `no watch`() = week("no-garmin", "adr34-energy-week-no-garmin", few)

    @Test fun `nothing at all`() = week("empty", "adr34-energy-week-empty", short)

    @Test fun `nothing in the seven days and something in the twelve weeks`() = week("quiet", "adr34-energy-week-quiet", few)

    @Test fun `the week of the clock going back`() = week("clock", "adr34-energy-week-clock", few)

    @Test fun `consent missing`() = week("consent-missing", "adr34-energy-week-consent-missing", short)
}
