package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.ui.screens.strength.E1RM_EXPLAIN_TAG
import dev.opencoach.mobile.ui.screens.strength.PINNED_ROW_TAG
import dev.opencoach.mobile.ui.screens.strength.PINNED_TAG
import dev.opencoach.mobile.ui.screens.strength.PIN_FAILED_TAG
import dev.opencoach.mobile.ui.screens.strength.PIN_LIMIT_TAG
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.snapshot.PinFixtures
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B19 (ADR 0015 K14-K17, D86) on Kracht and the exercise page: the Vastgezet section above the list with the estimate and the last sets,
 * the switch row that saves on tap (a failure reverts, a sixth pin says why), the estimate per session and its one-line explanation.
 * Shots (light, dark, AX5) go to ui/build/snapshots/b5/b19-*.
 */
@OptIn(ExperimentalTestApi::class)
class StrengthPinUiTest {
    private val NB = Char(0xA0).toString()
    private val out = File(System.getProperty("gc.out") ?: "build/snapshots", "b5")
    private val bench = PinFixtures.BENCH

    private fun run(
        routes: Map<String, String>, height: Int = 2200, dark: Boolean = false, a11y: PlatformA11y? = null,
        writes: MutableList<String> = mutableListOf(),
        content: @androidx.compose.runtime.Composable (StrengthStore) -> Unit,
        body: ComposeUiTest.(writes: MutableList<String>) -> Unit,
    ) = runDesktopComposeUiTest(393, height) {
        setContent {
            val scope = rememberCoroutineScope()
            val store = remember { StrengthStore(scope, OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))) }
            GcTheme(regular = false, darkOverride = dark, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { content(store) } }
            }
        }
        body(writes)
    }

    private fun ComposeUiTest.shoot(name: String) {
        waitForIdle()
        val png = org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
        val file = File(out, "$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $name" }.bytes)
        assertTrue(file.length() > 10_000, "$name has content")
    }

    private fun ComposeUiTest.tags(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun ComposeUiTest.text(t: String) = onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private val isSwitch = SemanticsMatcher("is a switch") { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }

    private val kracht: @androidx.compose.runtime.Composable (StrengthStore) -> Unit = { s -> StrengthScreen(s, {}, {}) }
    private val exercise: @androidx.compose.runtime.Composable (StrengthStore) -> Unit = { s -> StrengthExerciseScreen(s, bench, {}) }

    @Test
    fun `Kracht shows the pinned section with the estimate and the last sets and the list leaves them out`() =
        run(mapOf("/api/strength" to PinFixtures.overview()), content = kracht) { _ ->
            waitUntil(timeoutMillis = 10_000) { tags(PINNED_TAG).isNotEmpty() }
            assertTrue(text("Vastgezet"))
            val benchRow = tags(PINNED_ROW_TAG + bench).single()
            assertEquals(
                "Dumbbell bench press, geschat max 21,5${NB}kg. Laatste 5 trainingen: 16${NB}kg${NB}× 10, 16${NB}kg${NB}× 10, 18${NB}kg${NB}× 10, 18${NB}kg${NB}× 10, 18${NB}kg${NB}× 6.",
                benchRow.config[SemanticsProperties.ContentDescription].single(),
            )
            val plank = tags(PINNED_ROW_TAG + PinFixtures.PLANK).single()
            assertTrue(plank.config[SemanticsProperties.ContentDescription].single().contains("Eigen${NB}gewicht${NB}× 45"))
            // Not repeated under Oefeningen: the bench press appears once as a tapped row.
            assertEquals(0, tags(PINNED_ROW_TAG + "ROW.DUMBBELL_ROW").size, "an unpinned lift is no pinned row")
            assertTrue(text("Oefeningen"))
            shoot("b19-kracht-pins")
        }

    @Test
    fun `Kracht reads Voorstellen then Vastgezet then Voor je lichaam then Oefeningen`() = runDesktopComposeUiTest(393, 3200) {
        setContent {
            val scope = rememberCoroutineScope()
            val api = remember { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", "adr-body-strength-hold", spotEpisodes = true, routes = mapOf("/api/strength" to PinFixtures.overview()))) }
            val store = remember { StrengthStore(scope, api) }
            val body = remember { dev.opencoach.mobile.state.BodyCoachStore(scope, api) }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { StrengthScreen(store, {}, {}, body = body) } }
            }
        }
        // #201.3: the head of "Voor je lichaam" carries its note beside it.
        fun head() = onAllNodesWithText("plekken die je meldde", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        waitUntil(timeoutMillis = 10_000) { tags(PINNED_TAG).isNotEmpty() && head() && text("Oefeningen") }
        waitForIdle()
        fun y(label: String) = onAllNodesWithText(label, substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        val order = listOf("Vastgezet", "Voor je lichaam", "Oefeningen").map(::y)
        assertTrue(order == order.sorted() && order.toSet().size == 3, "Vastgezet, Voor je lichaam, Oefeningen from top to bottom: $order")
        assertTrue(y("Voorstellen") < order.first(), "Voorstellen comes first")
    }

    /** #202.3: a changed workout is "Aangepast", an added weight stays "Gedaan". */
    @Test
    fun `the button of a workout change says Aangepast`() = run(emptyMap(), content = kracht) { _ ->
        waitUntil(timeoutMillis = 10_000) { text("Aangepast") }
        assertTrue(text("Gedaan"), "the advice to add weight keeps Gedaan")
    }

    @Test
    fun `Kracht without a pin has no Vastgezet section`() = run(mapOf("/api/strength" to PinFixtures.overview(pinned = false)), content = kracht) { _ ->
        waitUntil(timeoutMillis = 10_000) { text("Oefeningen") }
        assertEquals(0, tags(PINNED_TAG).size)
        assertTrue(!text("Vastgezet"))
    }

    @Test
    fun `Kracht with pins in dark and at AX5`() {
        run(mapOf("/api/strength" to PinFixtures.overview()), dark = true, content = kracht) { _ ->
            waitUntil(timeoutMillis = 10_000) { tags(PINNED_TAG).isNotEmpty() }
            shoot("b19-kracht-pins-dark")
        }
        run(mapOf("/api/strength" to PinFixtures.overview()), height = 6000, a11y = PlatformA11y.Ax5, content = kracht) { _ ->
            waitUntil(timeoutMillis = 10_000) { tags(PINNED_TAG).isNotEmpty() }
            shoot("b19-kracht-pins-ax5")
        }
    }

    private val exercisePath = "/api/strength/exercises/$bench"

    @Test
    fun `the exercise page has the switch the estimate per session and the explanation`() =
        run(mapOf(exercisePath to PinFixtures.exercise(pinned = false), "/api/strength" to PinFixtures.overview(pinned = false)), content = exercise) { _ ->
            waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
            assertTrue(text("Geschat max: wat je volgens je beste set één keer zou kunnen tillen."))
            assertEquals(1, tags(E1RM_EXPLAIN_TAG).size)
            assertTrue(onAllNodesWithText("geschat max", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size >= 5, "an estimate on the session rows")
            val toggle = onAllNodes(isSwitch, useUnmergedTree = true).fetchSemanticsNodes().single()
            assertEquals(ToggleableState.Off, toggle.config[SemanticsProperties.ToggleableState])
            shoot("b19-exercise")
        }

    @Test
    fun `the estimate explanation is absent when no shown session has an estimate`() =
        run(mapOf(exercisePath to PinFixtures.exerciseOldestEstimateOnly(), "/api/strength" to PinFixtures.overview(pinned = false)), content = exercise) { _ ->
            waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
            waitForIdle()
            assertEquals(0, tags(E1RM_EXPLAIN_TAG).size)
            assertEquals(0, onAllNodesWithText("geschat max", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        }

    @Test
    fun `a tap on the switch PUTs the pin and the switch is on`() {
        // The server answers the stored state: the GETs after the PUT say pinned.
        val sent = mutableListOf<String>()
        val live = object : AbstractMap<String, String>() {
            override val entries: Set<Map.Entry<String, String>>
                get() {
                    val put = synchronized(sent) { sent.any { it.startsWith("PUT $exercisePath/pin") } }
                    return mapOf(
                        exercisePath to PinFixtures.exercise(pinned = put),
                        "PUT $exercisePath/pin" to PinFixtures.exercise(pinned = true),
                        "/api/strength" to PinFixtures.overview(pinned = put),
                    ).entries
                }
        }
        run(live, content = exercise, writes = sent) { writes ->
        waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
        onAllNodes(isSwitch, useUnmergedTree = true)[0].performClick()
        waitForIdle()
        waitUntil(timeoutMillis = 10_000) { writes.any { it.startsWith("PUT $exercisePath/pin") } }
        assertEquals(ToggleableState.On, onAllNodes(isSwitch, useUnmergedTree = true).fetchSemanticsNodes().single().config[SemanticsProperties.ToggleableState])
        assertEquals(0, tags(PIN_LIMIT_TAG).size)
        }
    }

    @Test
    fun `a sixth pin is refused with the limit line and the switch stays off`() = run(
        mapOf(exercisePath to PinFixtures.exercise(pinned = false), "PUT $exercisePath/pin" to "409 {\"code\":\"PIN_LIMIT\"}", "/api/strength" to PinFixtures.overview(pinned = false)),
        content = exercise,
    ) { _ ->
        waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
        onAllNodes(isSwitch, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 10_000) { tags(PIN_LIMIT_TAG).isNotEmpty() }
        assertTrue(text("Je kunt 5 oefeningen vastzetten. Maak er eerst een los."))
        assertEquals(ToggleableState.Off, onAllNodes(isSwitch, useUnmergedTree = true).fetchSemanticsNodes().single().config[SemanticsProperties.ToggleableState])
        shoot("b19-exercise-limit")
    }

    @Test
    fun `a pin that does not arrive reverts the switch and offers Opnieuw`() = run(
        mapOf(exercisePath to PinFixtures.exercise(pinned = false), "PUT $exercisePath/pin" to "500 {\"code\":\"BOOM\"}", "/api/strength" to PinFixtures.overview(pinned = false)),
        content = exercise,
    ) { _ ->
        waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
        onAllNodes(isSwitch, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 10_000) { tags(PIN_FAILED_TAG).isNotEmpty() }
        assertTrue(text("Opnieuw"))
        assertEquals(ToggleableState.Off, onAllNodes(isSwitch, useUnmergedTree = true).fetchSemanticsNodes().single().config[SemanticsProperties.ToggleableState])
    }

    @Test
    fun `the exercise page in dark and at AX5`() {
        run(mapOf(exercisePath to PinFixtures.exercise(pinned = true), "/api/strength" to PinFixtures.overview()), dark = true, content = exercise) { _ ->
            waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
            shoot("b19-exercise-dark")
        }
        run(mapOf(exercisePath to PinFixtures.exercise(pinned = true), "/api/strength" to PinFixtures.overview()), height = 6000, a11y = PlatformA11y.Ax5, content = exercise) { _ ->
            waitUntil(timeoutMillis = 10_000) { text("Vastzetten bovenaan Kracht") }
            shoot("b19-exercise-ax5")
        }
    }
}
