package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.plan.WeightRow
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #83: a part with a spoken label of its own says it once. The JVM's merged tree hides this fault: there a node's description replaces the
 * words under it. Compose on iOS builds the label itself (`Accessibility.ios.kt`, 1.12.2: `collectContentDescription`): the node's own
 * description and then the words of every node under it, so VoiceOver got " · Bijgewerkt 07:12, Dinsdag 1 december · Bijgewerkt 07:12, ↻".
 */
@OptIn(ExperimentalTestApi::class)
class SpokenOnceUiTest {
    private val nbsp = Char(0xA0)

    private fun ComposeUiTest.shows(text: String) = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.buttonLabel(word: String): String =
        onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().map { IosSpoken.label(it) }.single { word in it }

    /** The parts VoiceOver stops on whose label says words again that stood earlier in it. */
    private fun ComposeUiTest.saidTwice(): List<String> = IosSpoken.nodes(this).filter { it.config.isMergingSemanticsOfDescendants }.filter { n ->
        val parts = (listOfNotNull(IosSpoken.own(n)) + IosSpoken.under(n)).map { it.replace(nbsp, ' ').trim() }.filter { p -> p.any { it.isLetter() } }
        parts.withIndex().any { (i, p) -> parts.take(i).any { p in it } }
    }.map { IosSpoken.label(it) }

    /** "Alle cijfers en antwoorden" stays closed until a tap: the answers are read too. */
    private fun ComposeUiTest.openMore() {
        onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.ANSWERS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }

    @Test
    fun `the top line of Vandaag says the date and the age once`() = runDesktopComposeUiTest(393, 2400) {
        setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        assertEquals("Zondag 22 november · Bijgewerkt 07:12", buttonLabel("Bijgewerkt"))
        // #304: the advice and its step are the verdict's first words, not a stop of their own above it.
        assertEquals(1, IosSpoken.stops(this).count { it.startsWith("Advies: ") && ", stap " in it }, "the advice is said once: ${IosSpoken.stops(this)}")
    }

    @Test
    fun `the top line of Verloop says the age once`() = runDesktopComposeUiTest(393, 2400) {
        setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), verloop = true) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        assertEquals("Bijgewerkt 07:12", buttonLabel("Bijgewerkt"))
    }

    @Test
    fun `nothing on Vandaag is said twice on the phone and on the iPad`() {
        for ((width, regular) in listOf(393 to false, 1180 to true)) runDesktopComposeUiTest(width, 4000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), regular = regular) }
            waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
            openMore()
            assertEquals(emptyList(), saidTwice(), "at $width")
            assertEquals(emptyList(), IosSpoken.nested(this), "a merged part inside a merged part, at $width")
        }
    }

    /** Compose on iOS stops on a merged part inside a merged part too: the same words twice (#304, the receipt of a day did). */
    @Test
    fun `no page of the app has a merged part inside a merged part`() {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        // Each start page with a stop only it has: a door that falls back to Vandaag must not pass for the page it names.
        val doors = mapOf(
            "today" to "Hoe voel je je?", "coach" to "Eerdere berichten", "food" to "Eten toevoegen", "week" to "Hou het plan", "days" to "HRV: 54, 62, hoger",
            "workouts" to "Nieuwste eerst", "insights" to "Zo lees je een kaart", "weight" to "Streefgewicht, 80,0 kg vóór 1 mei", "settings" to "Nu ophalen",
        )
        val found = doors.mapValues { (door, only) ->
            var nested = emptyList<String>()
            runDesktopComposeUiTest(393, 6000) {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to door)))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", spotEpisodes = true))
                setContent {
                    val scope = rememberCoroutineScope()
                    val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }) }
                    App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-01" })
                }
                // The page has loaded when it holds the same stops for a second.
                var last = emptyList<String>()
                var since = System.nanoTime()
                waitUntil(timeoutMillis = 15_000) {
                    val now = IosSpoken.stops(this)
                    if (now != last) { last = now; since = System.nanoTime() }
                    only in now && System.nanoTime() - since > 1_000_000_000L
                }
                nested = IosSpoken.nested(this)
            }
            nested
        }.filterValues { it.isNotEmpty() }
        assertEquals(emptyMap(), found)
    }

    @Test
    fun `an answer row is one button that says its answer once`() = runDesktopComposeUiTest(393, 4000) {
        setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        openMore()
        val answer = StatusText.recovery(ApiJson.decodeFromString<Status>(read("status")), Lang.NL) { true }.spoken.replace(nbsp, ' ')
        assertEquals(answer, buttonLabel(answer))
    }

    @Test
    fun `without a weigh-in the weight part still says what it is about`() = runDesktopComposeUiTest(393, 400) {
        setContent {
            val scope = rememberCoroutineScope()
            val weight = remember { Loader(scope) { WeightResponse() }.also { it.set(WeightResponse()) } }
            GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { WeightRow(weight, card = false, wide = false) } }
        }
        val label = "Gewicht. Nog geen weegmomenten in Garmin Connect."
        val node = onNode(hasContentDescription(label)).fetchSemanticsNode()
        assertEquals(label, IosSpoken.label(node))
        assertTrue(SemanticsProperties.Heading in node.config, "it stays a heading to jump to")
    }

    /**
     * A label on a merged part (`semantics(mergeDescendants = true)`, or `semantics` after a click modifier, which merges) over drawn words is
     * the fault; `Modifier.spokenOnce` is the way. What stands here, file and label (without quotes and `$`), was checked by hand: only an
     * icon under it, its words cleared one by one or by the `stepper` around it, or (DagboekPage's openBody) words that say something else.
     * Not found by this scan: a click call whose arguments or lambda run over several lines, a click modifier kept in a value, and a label
     * that stands after a nested `}` in its block.
     */
    private val checkedByHand = """
        Basics.kt: label
        BatteryCard.kt: BatteryShown.spoken(lang, screen, saved)
        BatteryCard.kt: r.spoken
        CoachSettings.kt: +
        CoachSettings.kt: lang.forms[form.saving]
        CoachSettings.kt: −
        DagboekPage.kt: lang.dagboek.openBody
        DagboekPage.kt: t.partsTitle(name)
        DayDetail.kt: label
        EnergyDayScreen.kt: level {words[energy.unit.of100]
        EnergyPatternsScreen.kt: words.fill(energy.patterns.progress, item to names.inline, n to n.toString())
        EnergySheets.kt: label
        EnergySheets.kt: words[energy.own.icon.{k.name
        EntryEditor.kt: spoken
        FoodParts.kt: label
        FoodParts.kt: spoken
        Forms.kt: label +
        Forms.kt: label −
        LinksPages.kt: remove: {f.label
        NovaParts.kt: o.spoken
        PortionParts.kt: word
        StrengthExerciseScreen.kt: description
        TodayScreen.kt: reason.spoken ?: plain
        TodayScreen.kt: spoken
        WeekStrip.kt: spoken
        WorkoutTemplatePage.kt: lang.builder[workout.done]
    """.trimIndent().lines()

    @Test
    fun `no screen gives a merged part a label without taking its words out of the spoken tree`() {
        val root = listOf(File("src/commonMain/kotlin"), File("ui/src/commonMain/kotlin")).firstOrNull { it.isDirectory } ?: fail("ui sources not found from ${File(".").absolutePath}")
        val clickThenLabel = """(?:gcClickable|pressable|clickable|selectable|toggleable)\((?:[^\n]|\n\s*\.(?!semantics))*?\n?\s*\.semantics(?:\([^)]*\))?"""
        val label = Regex("""(?:$clickThenLabel|semantics\((?:mergeDescendants = )?true[^)]*\)) \{[^}]*?contentDescription = ([^\n;}]*)""")
        val found = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            label.findAll(f.readText()).map { m -> "${f.name}: ${m.groupValues[1].filter { it != '"' && it != '$' }.trim()}" }
        }.toList()
        assertEquals(checkedByHand, found.sorted(), "use Modifier.spokenOnce, or clear the words under it and name it here")
    }
}
