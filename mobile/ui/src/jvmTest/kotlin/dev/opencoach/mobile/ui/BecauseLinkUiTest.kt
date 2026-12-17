package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.BehindNormal
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0014 S9a (B23): the because line on Vandaag is ONE link to the first mover's page: a node with the plain line plus
 * "Opent {page}." as its label, a 44 pt target, not hidden from accessibility; a tap opens `herstel:hrv`. A line without a target
 * (an energy mover) stays plain text. And `herstel:rhr` opens the Herstel page with the resting-heart-rate card in view.
 */
@OptIn(ExperimentalTestApi::class)
class BecauseLinkUiTest {
    private fun run(
        status: String, height: Int = 1400, lang: Lang = Lang.NL, detail: String? = null, clearance: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(0f),
        body: androidx.compose.ui.test.ComposeUiTest.(pushed: MutableList<Pair<String, String>>) -> Unit,
    ) = runDesktopComposeUiTest(393, height) {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/status" to status)))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides lang, LocalNativeNav provides nav, LocalInitialDetail provides detail, LocalBottomClearance provides clearance) {
                    val s = h.stores
                    TodayScreen(
                        s.today, h.settings.jargon, {}, { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) },
                        regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach,
                    )
                }
            }
        }
        body(pushed)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.becauseNodes() =
        onAllNodesWithTag(TodayTags.BECAUSE, useUnmergedTree = true).fetchSemanticsNodes()

    private fun androidx.compose.ui.test.ComposeUiTest.heroNodes() =
        onAllNodesWithTag(TodayTags.HERO_REASON, useUnmergedTree = true).fetchSemanticsNodes()

    // ADR 0014 S31 (ruling U3, list B, words U4): the headline of this day (HRV far off, NORMAL) already names its only cause, so there is
    // no hero line and the why card keeps its own "Vooral door" line, the S9a link, now in the mover words "lagere HRV".
    @Test
    fun `the because line is one link with its spoken label and a 44 pt target and a tap opens Herstel at HRV`() =
        run(BehindNormal.json()) { pushed ->
            waitUntil(timeoutMillis = 10_000) { becauseNodes().isNotEmpty() }
            val node = becauseNodes().single()
            assertEquals(listOf("Vooral door lagere HRV. Opent Herstel."), node.config.getOrNull(SemanticsProperties.ContentDescription))
            assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
            assertTrue(node.size.height >= 44, "a 44 pt target (was ${node.size.height})")
            assertNull(node.config.getOrNull(SemanticsProperties.HideFromAccessibility), "no longer hidden from accessibility")
            assertTrue(heroNodes().isEmpty(), "one place for the reason: the headline names it, so the hero has no second line")
            onAllNodesWithTag(TodayTags.BECAUSE, useUnmergedTree = true)[0].performClick()
            assertEquals("today" to "herstel:hrv", pushed.last())
        }

    // The hero line of a careful day is the same kind of link: a 44 pt target, spoken with the page it opens, a tap opens Herstel at HRV,
    // and the why card then has no "Vooral door" (one place for the reason).
    @Test
    fun `the hero reason is one link and a tap opens Herstel at HRV`() {
        val careful = BehindNormal.json(
            dev.opencoach.mobile.api.CallLevel.EASY,
            because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = dev.opencoach.mobile.api.EffectMetric.HRV), CallReason(CallReasonCode.SIGN_WORSE, metric = dev.opencoach.mobile.api.EffectMetric.RESTING_HR)),
        )
        run(careful) { pushed ->
            waitUntil(timeoutMillis = 10_000) { heroNodes().isNotEmpty() }
            val node = heroNodes().single()
            assertEquals(listOf("Door lagere HRV en hogere rusthartslag. Opent Herstel."), node.config.getOrNull(SemanticsProperties.ContentDescription))
            assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
            assertTrue(node.size.height >= 44, "a 44 pt target (was ${node.size.height})")
            assertTrue(becauseNodes().isEmpty(), "no Vooral door in the why card while the hero keeps the line")
            onAllNodesWithTag(TodayTags.HERO_REASON, useUnmergedTree = true)[0].performClick()
            assertEquals("today" to "herstel:hrv", pushed.last())
        }
    }

    @Test
    fun `an energy mover leaves the because line plain text`() =
        run(BehindNormal.json(because = listOf(CallReason(CallReasonCode.ENERGY_LOW)))) { _ ->
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            assertTrue(becauseNodes().isEmpty(), "no link node for an energy mover")
        }

    @Test
    fun `the focused herstel card ends above the tab bar clearance`() {
        val clearance = 90f
        run(BehindNormal.json(), height = 480, detail = "herstel:rhr", clearance = androidx.compose.ui.unit.Dp(clearance)) { _ ->
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().single().positionInRoot.y < 480
            }
            waitForIdle()
            val node = onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().single()
            val bottom = node.positionInRoot.y + node.size.height
            assertTrue(bottom <= 480 - clearance + 1, "the card's bottom is above the bar (bottom=$bottom, bar from ${480 - clearance})")
        }
    }

    @Test
    fun `herstel with a focus brings that card into view and plain herstel does not`() {
        // A window shorter than the page: without a focus the second card is below the fold.
        run(BehindNormal.json(), height = 480, detail = "herstel") { _ ->
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            val y = onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().single().positionInRoot.y
            assertTrue(y > 480,"without a focus the resting heart rate card starts below the fold (y=$y)")
        }
        run(BehindNormal.json(), height = 480, detail = "herstel:rhr") { _ ->
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().single().positionInRoot.y < 480
            }
            val node = onAllNodesWithTag(TodayTags.HERSTEL_CARD + "rhr", useUnmergedTree = true).fetchSemanticsNodes().single()
            assertTrue(node.positionInRoot.y + node.size.height <= 480 + 1 &&node.positionInRoot.y >= 0f, "the card is fully in view (y=${node.positionInRoot.y})")
        }
    }
}
