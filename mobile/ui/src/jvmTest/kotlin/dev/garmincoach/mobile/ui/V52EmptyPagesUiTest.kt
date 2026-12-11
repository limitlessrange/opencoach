package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.components.DOMAIN_BAND_LEDE_TAG
import dev.garmincoach.mobile.ui.components.DOMAIN_BAND_TAG
import dev.garmincoach.mobile.ui.components.EMPTY_FRAME_TAG
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FOOD_ADD
import dev.garmincoach.mobile.ui.screens.food.FOOD_ADD_PHOTO
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.today.ManualWeightTags
import dev.garmincoach.mobile.ui.screens.today.WeightPage
import dev.garmincoach.mobile.ui.screens.today.WeightTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-2 §15.6 in the app (task M2b): the empty Eten and Gewicht pages: a domain band with the lede, ONE Primary per screen (Gewicht: the form's
 * save, with a text link in the band that focuses the weight field; Eten: the add Primary in the band, hugging its label, with the outline
 * "Foto" beside it), an empty frame in the chart's place with one caption. Existing words only. The empty weight is the ADR 0021 contract shape
 * with `latestKg` null (and `canEnter` ADR 0033 section 5.3); the empty day is the ADR 0022 day with no target, no intake and no entries.
 */
@OptIn(ExperimentalTestApi::class)
class V52EmptyPagesUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nog = Lang.NL.noGarmin

    private fun weightJson(canEnter: Boolean) =
        """{"latestKg":null,"latestDate":null,"avg7Kg":null,"changePerWeekKg":null,"goalKg":null,"goalSource":null,"points":[],"canEnter":$canEnter}"""
    private val emptyDay =
        """{ "date": "2026-12-01", "target": null, "totals": { "kcal": 0, "proteinG": null, "carbsG": null, "fatG": null }, "remaining": null, "intakeSource": "NONE", "incomplete": false, "entries": [], "plannedMeals": [], "offAttribution": false }"""

    private class Picker : PhotoPicker {
        override val cameraAvailable = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) {}
        override fun openSettings() {}
    }

    @Composable
    private fun Host(routes: Map<String, String>, native: Boolean, content: @Composable (AppHost, NoGarminEnv) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr33-status-checkin-none", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { it.photos.target = Picker() }
        }
        val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides (if (native) NativeNav({ _, _ -> }, {}) else null), LocalNoGarmin provides env) { content(host, env) }
        }
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun inBand() = hasAnyAncestor(hasTestTag(DOMAIN_BAND_TAG))
    private fun ComposeUiTest.inBandClickables() = onAllNodes(inBand() and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()

    private fun ComposeUiTest.weight(canEnter: Boolean, native: Boolean = true) {
        val routes = mapOf("/api/functions" to read("adr33-functions-none"), "/api/weight" to weightJson(canEnter))
        setContent { Host(routes, native) { h, _ -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { } } }
        waitUntil(timeoutMillis = 10_000) { tagged(DOMAIN_BAND_TAG).isNotEmpty() }
        waitForIdle()
    }

    private fun ComposeUiTest.eten(native: Boolean = true, regular: Boolean = false) {
        val routes = mapOf("/api/food" to emptyDay)
        setContent {
            Host(routes, native) { h, _ ->
                FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, { }, {}, AddHooks({}, {})), null, coach = h.stores.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(DOMAIN_BAND_TAG).isNotEmpty() }
        waitForIdle()
    }

    // ---- Gewicht ----

    @Test
    fun `the empty Gewicht page has a band with the lede and an empty frame with one caption`() = runDesktopComposeUiTest(393, 1600) {
        weight(canEnter = true)
        assertEquals(listOf(nog["nog.weight.none"]), onAllNodesWithTag(DOMAIN_BAND_LEDE_TAG, useUnmergedTree = true).fetchSemanticsNodes().map { n -> n.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text } })
        assertEquals(1, tagged(EMPTY_FRAME_TAG).size)
        assertEquals(1, onAllNodesWithText(Lang.NL.plan["weight.noTrend"], useUnmergedTree = true).fetchSemanticsNodes().size)
        val band = tagged(DOMAIN_BAND_TAG).single().boundsInRoot
        val frame = tagged(EMPTY_FRAME_TAG).single().boundsInRoot
        val form = tagged(ManualWeightTags.FORM).single().boundsInRoot
        assertTrue(band.bottom <= frame.top + 0.5f && frame.bottom <= form.top + 0.5f, "band, then the frame, then the form: $band $frame $form")
    }

    @Test
    fun `with entry possible the Gewicht band holds one text link and the form save is the one Primary`() = runDesktopComposeUiTest(393, 1600) {
        weight(canEnter = true)
        val clickables = inBandClickables()
        assertEquals(1, clickables.size, "the band holds the link alone")
        assertEquals(1, tagged(WeightTags.ADD_LINK).size)
        assertEquals(1, tagged(ManualWeightTags.SAVE).size, "the form's save is the page's one Primary")
    }

    @Test
    fun `the Gewicht band link focuses the weight field`() = runDesktopComposeUiTest(393, 1600) {
        weight(canEnter = true)
        onNodeWithTag(WeightTags.ADD_LINK, useUnmergedTree = true).performClick()
        waitForIdle()
        onNode(isFocused() and hasAnyAncestor(hasTestTag(ManualWeightTags.KG)), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `without entry the Gewicht band has no link and no Primary`() = runDesktopComposeUiTest(393, 1600) {
        weight(canEnter = false)
        assertTrue(inBandClickables().isEmpty(), "nothing to tap in the band")
        assertTrue(tagged(ManualWeightTags.FORM).isEmpty() && tagged(ManualWeightTags.SAVE).isEmpty())
        assertEquals(listOf(Lang.NL.plan["weight.none"]), onAllNodesWithTag(DOMAIN_BAND_LEDE_TAG, useUnmergedTree = true).fetchSemanticsNodes().map { n -> n.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text } })
    }

    @Test
    fun `the Gewicht eyebrow shows only where the page has no title of its own`() {
        runDesktopComposeUiTest(393, 1600) {
            weight(canEnter = true, native = true)
            assertTrue(onAllNodes(hasText(Lang.NL.plan["weight.title"]) and inBand(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the bar names the page")
        }
        runDesktopComposeUiTest(393, 1600) {
            weight(canEnter = true, native = false)
            assertEquals(1, onAllNodes(hasText(Lang.NL.plan["weight.title"]) and inBand(), useUnmergedTree = true).fetchSemanticsNodes().size, "no bar: the band names it")
        }
    }

    // ---- Eten ----

    @Test
    fun `the empty Eten page has the add Primary hugging its label with Foto beside it in the band`() = runDesktopComposeUiTest(393, 1600) {
        eten()
        waitUntil(timeoutMillis = 10_000) { tagged(FOOD_ADD_PHOTO).isNotEmpty() }
        val band = tagged(DOMAIN_BAND_TAG).single().boundsInRoot
        val add = tagged(FOOD_ADD).single().boundsInRoot
        val photo = tagged(FOOD_ADD_PHOTO).single().boundsInRoot
        assertTrue(add.top >= band.top && add.bottom <= band.bottom && photo.top >= band.top && photo.bottom <= band.bottom, "both inside the band")
        assertTrue(add.width < band.width * 0.6f, "the Primary hugs its label: ${add.width} of ${band.width}")
        assertTrue(photo.left >= add.right - 0.5f && kotlin.math.abs(photo.center.y - add.center.y) < 12f, "Foto sits next to it on the same row")
        assertEquals(1, tagged(FOOD_ADD).size, "one add Primary on the page")
    }

    @Test
    fun `the empty Eten page has the lede in the band and an empty frame with one caption`() = runDesktopComposeUiTest(393, 1600) {
        eten()
        val lede = onAllNodesWithTag(DOMAIN_BAND_LEDE_TAG, useUnmergedTree = true).fetchSemanticsNodes().single().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text }
        assertTrue(lede.isNotBlank())
        assertEquals(1, tagged(EMPTY_FRAME_TAG).size)
        assertEquals(1, onAllNodesWithText(Lang.NL.food["target.ledeNone"], useUnmergedTree = true).fetchSemanticsNodes().size)
        val band = tagged(DOMAIN_BAND_TAG).single().boundsInRoot
        val frame = tagged(EMPTY_FRAME_TAG).single().boundsInRoot
        assertTrue(band.bottom <= frame.top + 0.5f, "the frame follows the band")
    }

    @Test
    fun `the empty Eten band carries the Eten eyebrow like the web`() = runDesktopComposeUiTest(393, 1600) {
        eten()
        assertEquals(1, onAllNodes(hasText(Lang.NL.food["food.title"]) and inBand(), useUnmergedTree = true).fetchSemanticsNodes().size, "the band names the page")
        val band = tagged(DOMAIN_BAND_TAG).single().boundsInRoot
        val eyebrow = onAllNodes(hasText(Lang.NL.food["food.title"]) and inBand(), useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot
        val lede = tagged(DOMAIN_BAND_LEDE_TAG).single().boundsInRoot
        assertTrue(eyebrow.top >= band.top && eyebrow.bottom <= lede.top + 0.5f, "the eyebrow sits above the lede inside the band")
    }

    @Test
    fun `without a bar the empty Eten page names itself once in the band and not again above it`() = runDesktopComposeUiTest(393, 1600) {
        eten(native = false)
        assertTrue(onAllNodesWithText(Lang.NL.food["food.eyebrow.today"], useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no second eyebrow above the pager")
        assertEquals(1, onAllNodes(hasText(Lang.NL.food["food.title"]) and inBand(), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `a day with data keeps the lede the meter and the add row without a band`() = runDesktopComposeUiTest(393, 1600) {
        val routes = mapOf("/api/food" to read("food-day"))
        setContent {
            Host(routes, true) { h, _ ->
                FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, { }, {}, AddHooks({}, {})), null, coach = h.stores.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(FOOD_ADD).isNotEmpty() }
        waitForIdle()
        assertTrue(tagged(DOMAIN_BAND_TAG).isEmpty() && tagged(EMPTY_FRAME_TAG).isEmpty(), "no band and no frame with data")
        assertEquals(1, tagged(FOOD_ADD).size)
    }
}
