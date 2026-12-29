package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.energy.MOMENT_PICK_TAG
import dev.opencoach.mobile.ui.screens.energy.MomentSheet
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.CommitCapsule
import dev.opencoach.mobile.ui.screens.settings.LocalTimePicker
import dev.opencoach.mobile.ui.screens.settings.TimePicker
import dev.opencoach.mobile.ui.screens.strength.DECIDED_TOGGLE_TAG
import dev.opencoach.mobile.ui.screens.strength.PUT_BACK_TAG
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.PlatformA11y
import androidx.compose.ui.test.hasText
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.SetupPage
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The pressed state (#system.md 2.5), and the three small features in states a plain render does not reach: #242 the moment sheet without and
 * with a time (the picker is a stand-in: UIKit draws the real one), #238 the NOVA chip on search rows and the amount step, #252 the decided
 * suggestions opened. Run with `./gradlew :mobile-ui:snapshots --tests '*NewParts*'`; PNGs in ui/build/snapshots/{pressed,time-pick,nova-search,strength-decided}/.
 */
@OptIn(ExperimentalTestApi::class)
class NewPartsSnapshotTest {
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")

    private data class Look(val name: String, val width: Int, val dark: Boolean = false, val a11y: PlatformA11y? = null, val height: Int = 1800)

    private val looks = listOf(
        Look("375-light", 375), Look("375-dark", 375, dark = true),
        Look("393-ax3", 393, a11y = PlatformA11y.Ax3, height = 3600), Look("320-ax5", 320, a11y = PlatformA11y.Ax5, height = 5200),
    )

    private fun ComposeUiTest.picture(screen: String, name: String) {
        Snapshots.fresh(File(outDir, screen))
        waitForIdle()
        val png = org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
        val file = File(outDir, "$screen/$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $screen/$name" }.bytes)
        assertTrue(file.length() > 3_000, "$screen/$name has content")
    }

    private fun each(height: Int? = null, routes: Map<String, String> = emptyMap(), page: @Composable (AppHost) -> Unit, act: ComposeUiTest.(Look, AppHost) -> Unit) {
        looks.forEach { look ->
            runDesktopComposeUiTest(look.width, height ?: look.height) {
                lateinit var host: AppHost
                setContent { PageHost(routes.toMutableMap(), mutableListOf(), emptyMap(), { host = it }, dark = look.dark, a11y = look.a11y, page = page) }
                waitForIdle()
                act(look, host)
            }
        }
    }

    /** Each pair: the part at rest, then the same part with a finger on it. */
    @Test
    fun `the pressed state of buttons and rows`() = each(height = 1800, page = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("rest", "down").forEach { s -> GcButton("Opslaan", {}, Modifier.fillMaxWidth().testTag("primary-$s"), kind = ActionKind.Primary, fill = true) }
            listOf("rest", "down").forEach { s -> GcButton("Gedaan", {}, Modifier.testTag("secondary-$s"), kind = ActionKind.Secondary) }
            listOf("rest", "down").forEach { s -> Box(Modifier.testTag("capsule-$s")) { CommitCapsule("Toevoegen", busy = false, onClick = {}) } }
            listOf("rest", "down").forEach { s -> Row("Rij op de pagina", "bare-$s") }
            Panel(padding = false) { listOf("rest", "down").forEach { s -> Row("Rij in een paneel", "row-$s") } }
        }
    }) { look, _ ->
        val down = listOf("primary-down", "secondary-down", "capsule-down", "bare-down", "row-down")
            .map { onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.center }
        onRoot().performTouchInput { down.forEachIndexed { i, at -> down(i, at) } }
        mainClock.advanceTimeBy(200)
        picture("pressed", look.name)
    }

    @Composable
    private fun Row(word: String, tag: String) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag).gcClickable(role = Role.Button) {}.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            Text(word, style = Gc.type.body, color = Gc.colors.ink)
        }
    }

    @Test
    fun `the moment sheet of yesterday before and after a time is picked`() {
        val picker: TimePicker = { value, _, _ ->
            Box(Modifier.size(dev.opencoach.mobile.ui.screens.energy.momentPickerSize()).border(1.dp, Gc.colors.edge, Gc.shapes.control), contentAlignment = Alignment.Center) { Text(value, style = Gc.type.body, color = Gc.colors.ink) }
        }
        // onDelete: the sheet's last verb ("Verwijderen") is in the picture too, for its size beside the title.
        each(page = { CompositionLocalProvider(LocalTimePicker provides picker) { MomentSheet("Moment", null, "2026-12-01", { _, _ -> }, {}, {}) } }) { look, _ ->
            picture("time-pick", "${look.name}-before")
            onNodeWithTag(MOMENT_PICK_TAG).performScrollTo().performClick()
            waitForIdle()
            picture("time-pick", "${look.name}-picked")
        }
    }

    private val products = """{"products":[
        {"code":"1","name":"Volle yoghurt","brand":"Campina","per100":{"kcal":62.0},"unit":"g","nova":{"group":1,"source":"OFF"}},
        {"code":"2","name":"Vruchtenyoghurt met aardbei en vanille","brand":"Melkunie","per100":{"kcal":95.0},"unit":"g","nova":{"group":4,"source":"OFF"}},
        {"code":"3","name":"Kwark","brand":"Arla","per100":{"kcal":60.0},"unit":"g"}]}"""

    @Test
    fun `the NOVA chip on search rows and on the amount step`() = each(routes = mapOf("/api/food/products" to products), page = { host ->
        LaunchedEffect(host) {
            host.stores.food.open(null)
            while (host.stores.food.day.state.value !is LoadState.Data) kotlinx.coroutines.delay(20)
            host.stores.foodAdd.open("2026-12-01")
            kotlinx.coroutines.delay(300)
            host.stores.foodAdd.selectMethod(AddMethod.QUICK)
            kotlinx.coroutines.delay(300)
            host.stores.foodAdd.selectMethod(AddMethod.SEARCH)
            kotlinx.coroutines.delay(300)
            host.stores.foodAdd.setQuery("yoghurt")
            host.stores.foodAdd.submit()
        }
        Page(maxWidth = 580.dp) { AddPanel(host.stores.foodAdd, host.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
    }) { look, _ ->
        val row = hasContentDescription("Volle yoghurt", substring = true) and hasContentDescription("NOVA-groep 1", substring = true)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        picture("nova-search", "${look.name}-results")
        onAllNodes(row).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("NOVA-groep 1, Onbewerkt")).fetchSemanticsNodes().isNotEmpty() }
        picture("nova-search", "${look.name}-amount")
    }

    /** "Niet meer tonen" (Aan de slag) and "Vaste training toevoegen" (the profile form), each scrolled into view. */
    @Test
    fun `the two text verbs of the coach settings`() {
        each(page = { host -> SetupPage(host.stores.coach, { _, _ -> }, {}) }) { look, _ ->
            val verb = hasText("Niet meer tonen")
            waitUntil(timeoutMillis = 10_000) { onAllNodes(verb).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(verb).onFirst().performScrollTo()
            picture("coach-verbs", "${look.name}-setup")
        }
        each(page = { host -> CoachSettingsPage(host.stores.coach, host.stores.plan, { _, _ -> }, startPage = "edit", onBack = {}) }) { look, _ ->
            val verb = hasText("Vaste training toevoegen")
            waitUntil(timeoutMillis = 10_000) { onAllNodes(verb).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(verb).onFirst().performScrollTo()
            picture("coach-verbs", "${look.name}-fixed")
        }
    }

    @Test
    fun `the decided suggestions opened on Kracht`()= each(page = { host -> StrengthScreen(host.stores.strength, {}, {}) }) { look, _ ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(DECIDED_TOGGLE_TAG).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(DECIDED_TOGGLE_TAG).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(PUT_BACK_TAG + "ADD_WEIGHT:LUNGE.DUMBBELL_LUNGE:24500000000").fetchSemanticsNodes().isNotEmpty() }
        picture("strength-decided", look.name)
    }
}
