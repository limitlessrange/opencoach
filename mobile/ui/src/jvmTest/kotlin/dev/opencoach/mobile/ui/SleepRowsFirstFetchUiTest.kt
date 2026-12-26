package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.today.SleepRowsCard
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** ADR 0048 R36 (#276): the Slaap row says one thing with the head of its page: before the first fetch the night does not "come with your sleep". */
@OptIn(ExperimentalTestApi::class)
class SleepRowsFirstFetchUiTest {
    @Test
    fun `the Slaap row says not in yet before the first fetch and comes with your sleep after one`() {
        val served = ApiJson.decodeFromString(Status.serializer(), read("adr33-status-first-sync"))
        assertEquals(null, served.lastSyncedAt)
        for ((lastSyncedAt, word) in listOf(null to "Nog niet binnen", "2026-12-05T06:12:00Z" to "Komt met je slaap")) runDesktopComposeUiTest(393, 600) {
            setContent {
                GcTheme(regular = false, darkOverride = false) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { SleepRowsCard(served.copy(lastSyncedAt = lastSyncedAt)) }
                }
            }
            waitForIdle()
            val shown = listOf("Nog niet binnen", "Komt met je slaap").filter { onAllNodes(hasText(it, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(listOf(word), shown)
        }
    }
}
