package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.BehindNormal
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #90 (p1-app-rulings): exactly one domain switcher on a domain page, at every size. Compose chrome: back and switcher as one bar. Under the
 * native shell: the bar's picker (the page draws none) or, when the shell says so, the segmented alone at the top of the page. Synthetic data only.
 */
@OptIn(ExperimentalTestApi::class)
class DomainSwitcherUiTest {
    private fun page(nativeShell: Boolean, inPage: Boolean, a11y: PlatformA11y? = null, width: Int = 393, body: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 3400) {
            setContent {
                val scope = rememberCoroutineScope()
                val h = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/status" to BehindNormal.json())))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(
                        LocalLang provides Lang.NL,
                        LocalNativeNav provides (if (nativeShell) NativeNav({ _, _ -> }, {}) else null),
                        LocalDomainSwitcherInPage provides inPage,
                        LocalInitialDetail provides "herstel",
                    ) {
                        val s = h.stores
                        TodayScreen(
                            s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                            foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach,
                        )
                    }
                }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERSTEL_CARD + "hrv").isNotEmpty() }
            waitForIdle()
            body()
        }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun ComposeUiTest.switchers() = tagged(TodayTags.DOMAIN_SWITCHER).size
    private fun ComposeUiTest.backSigns() = onAllNodesWithText("‹", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `under the shell with the picker in the bar the page draws no switcher`() = page(nativeShell = true, inPage = false) {
        assertEquals(0, switchers())
        assertEquals(0, backSigns())
    }

    @Test
    fun `under the shell with the switcher in the page it stands alone above the first card`() = page(nativeShell = true, inPage = true) {
        assertEquals(1, switchers())
        assertEquals(0, backSigns(), "the native bar has the back button")
        val switcher = tagged(TodayTags.DOMAIN_SWITCHER).single().boundsInRoot
        val card = tagged(TodayTags.HERSTEL_CARD + "hrv").single().boundsInRoot
        assertTrue(switcher.bottom <= card.top, "the switcher is above the cards: ${switcher.bottom} then ${card.top}")
        assertEquals(1, onAllNodesWithText("Slaap & stress", useUnmergedTree = true).fetchSemanticsNodes().size, "the three words stand whole")
    }

    @Test
    fun `under the shell at AX5 the switcher in the page keeps every word whole`() = page(nativeShell = true, inPage = true, a11y = PlatformA11y.Ax5) {
        assertEquals(1, switchers())
        listOf("Presteren", "Herstel", "Slaap & stress").forEach {
            // inside the switcher: the answer line under it says "Herstel" too
            val own = onAllNodes(hasText(it) and hasAnyAncestor(hasTestTag(TodayTags.DOMAIN_SWITCHER)), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(1, own.count { n -> n.boundsInRoot.top < tagged(TodayTags.HERSTEL_CARD + "hrv").single().boundsInRoot.top }, "$it stands above the first card")
        }
    }

    @Test
    fun `in Compose chrome the bar holds back and switcher`() = page(nativeShell = false, inPage = false) {
        assertEquals(1, switchers())
        assertEquals(1, backSigns())
    }
}
