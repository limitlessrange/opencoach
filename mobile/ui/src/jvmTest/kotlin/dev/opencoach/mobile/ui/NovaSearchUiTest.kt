package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.SEARCH_CHIP_TAG
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** #238 (ADR 0042, amendment 2026-12-26): the NOVA chip of a product on its search row and on its amount step. Synthetic products. */
@OptIn(ExperimentalTestApi::class)
class NovaSearchUiTest {
    private val products = """{"products":[
        {"code":"1","name":"Volle yoghurt","brand":"Campina","per100":{"kcal":62.0},"unit":"g","nova":{"group":1,"source":"OFF"}},
        {"code":"2","name":"Vruchtenyoghurt","brand":"Campina","per100":{"kcal":95.0},"unit":"g"}]}"""

    @Composable
    private fun Panel(onHost: (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/food/products" to products)))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also(onHost)
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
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
            }
        }
    }

    @Test
    fun `a search row with a group says it after its second line and the amount step shows the chip`() = runDesktopComposeUiTest(393, 1600) {
        setContent { Panel {} }
        val row = hasContentDescription("Volle yoghurt", substring = true) and hasContentDescription("NOVA-groep 1", substring = true)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodesWithTag(SEARCH_CHIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size, "no chip without a group")
        assertEquals(0, onAllNodes(hasContentDescription("Vruchtenyoghurt", substring = true) and hasContentDescription("NOVA", substring = true)).fetchSemanticsNodes().size)
        onAllNodes(row).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("NOVA-groep 1, Onbewerkt", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodesWithTag(SEARCH_CHIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
