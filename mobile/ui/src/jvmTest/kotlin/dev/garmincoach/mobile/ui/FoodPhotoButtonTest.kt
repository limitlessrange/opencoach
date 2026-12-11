package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.AddMode
import dev.garmincoach.mobile.ui.screens.food.AddPanel
import dev.garmincoach.mobile.ui.screens.food.FoodAddRoute
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F17.4 (the Eten day's "Foto") and F17.1 (the dropped item by name) under the native shell. Synthetic fixtures; part of `jvmTest`. */
@OptIn(ExperimentalTestApi::class)
class FoodPhotoButtonTest {
    private class Picker(var next: PhotoResult) : PhotoPicker {
        val asked = mutableListOf<PhotoSource>()
        override val cameraAvailable = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) { asked += source; onResult(next) }
        override fun openSettings() {}
    }

    private val picked = PhotoResult.Picked(PhotoAttachment("image/jpeg", "AAEC"))

    @Composable
    private fun Native(picker: PhotoPicker, routes: Map<String, String> = emptyMap(), content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { it.photos.target = picker }
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    /** The Eten day, and the add sheet once the day asked for it (as the shell presents it). */
    @Composable
    private fun DayAndSheet(h: AppHost, opened: MutableList<String>) {
        var sheet by remember { mutableStateOf<String?>(null) }
        val hooks = AddHooks({}, {})
        val date = sheet
        if (date == null) FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, { opened += it; sheet = it }, {}, hooks), null, coach = h.stores.coach)
        else FoodAddRoute(h.stores.foodAdd, h.stores.food, hooks, date, step = false)
    }

    private val foto = hasContentDescription("Eten toevoegen met een foto") and hasClickAction()

    @Test
    fun `tapping Foto opens Beschrijven and asks the picker once`() = runDesktopComposeUiTest(393, 1400) {
        val picker = Picker(picked)
        val opened = mutableListOf<String>()
        var host: AppHost? = null
        setContent { Native(picker) { h -> host = h; DayAndSheet(h, opened) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(foto).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(foto).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.photo?.value != null }
        assertEquals(listOf("2026-12-01"), opened)
        assertEquals(AddMethod.DESCRIBE, host?.stores?.foodAdd?.effectiveMethod())
        assertEquals(1, picker.asked.size, "the picker was requested once: ${picker.asked}")
        assertEquals(PhotoSource.CAMERA, picker.asked.single())
    }

    @Test
    fun `cancelling the picker leaves Beschrijven open without a photo`() = runDesktopComposeUiTest(393, 1400) {
        val picker = Picker(PhotoResult.Cancelled)
        var host: AppHost? = null
        setContent { Native(picker) { h -> host = h; DayAndSheet(h, mutableListOf()) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(foto).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(foto).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { picker.asked.isNotEmpty() }
        waitForIdle()
        assertEquals(AddMethod.DESCRIBE, host?.stores?.foodAdd?.effectiveMethod())
        assertNull(host?.stores?.foodAdd?.photo?.value)
        assertEquals(1, picker.asked.size)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Schat in") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `with the coach off there is no Foto button`() = runDesktopComposeUiTest(393, 1400) {
        val off = mapOf("/api/coach/profile" to java.io.File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "plan-profile.json").readText().replace("\"enabled\": true", "\"enabled\": false"))
        setContent { Native(Picker(picked), off) { h -> DayAndSheet(h, mutableListOf()) } }
        val add = hasText("Eten toevoegen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(add).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(foto).fetchSemanticsNodes().isEmpty(), "no Foto while the coach is off")
    }

    @Test
    fun `the dropped line names the item and Zelf invullen opens Snel with the name`() = runDesktopComposeUiTest(393, 2000) {
        var host: AppHost? = null
        setContent {
            Native(Picker(picked)) { h ->
                host = h
                androidx.compose.runtime.LaunchedEffect(h) {
                    h.stores.food.open(null)
                    while (h.stores.food.day.state.value is dev.garmincoach.mobile.state.LoadState.Loading) kotlinx.coroutines.delay(20)
                    h.stores.foodAdd.open("2026-12-01")
                    h.stores.foodAdd.selectMethod(AddMethod.DESCRIBE)
                    h.stores.foodAdd.setEstimateText("een boterham en een glas wijn")
                    h.stores.foodAdd.submitEstimate()
                }
                AddPanel(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), AddMode.DOCKED)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.step?.value is AddStep.Estimate }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(dev.garmincoach.mobile.text.FoodText.droppedNamedLine(listOf("wijn"), Lang.NL).orEmpty(), substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val link = hasText("wijn zelf invullen") and hasClickAction()
        onAllNodes(link).onFirst().performClick()
        waitForIdle()
        val add = host?.stores?.foodAdd
        assertEquals(AddMethod.QUICK, add?.effectiveMethod())
        assertEquals("wijn", assertNotNull(add).quick.value.fields.name.value)
    }
}
