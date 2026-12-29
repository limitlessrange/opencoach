package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.components.GcDayToggles
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.KvRow
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.components.MiniStair
import dev.opencoach.mobile.ui.components.ROW_TICK_TAG
import dev.opencoach.mobile.ui.components.RowTick
import dev.opencoach.mobile.ui.components.STEP_GLYPH_TAG
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.StepGlyph
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.ui.components.Track
import dev.opencoach.mobile.ui.components.WORD_TICK_TAG
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.ui.screens.days.VerloopTags
import dev.opencoach.mobile.ui.screens.plan.PastRow
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.today.MarkedHead
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.components.dayToggleTag
import dev.opencoach.mobile.ui.screens.login.CheckingFrame
import dev.opencoach.mobile.ui.screens.settings.PROFILE_GOAL_DATE_TAG
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.SleepRowsCard
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.today.WeekPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #283, #322, #171 and the owner's "Hoe zwaar was het?" (2026-12-24): what grows, what stands under what and what stays whole at large text. */
@OptIn(ExperimentalTestApi::class)
class LargeTextDetailsUiTest {
    private val sizes = listOf(null, XxxLarge, PlatformA11y.Ax5)

    @Composable
    private fun Themed(width: Int, a11y: PlatformA11y?, probe: ((String, TextLayoutResult) -> Unit)? = null, content: @Composable () -> Unit) {
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalTextLayoutProbe provides probe) { Box(Modifier.width(width.dp)) { content() } }
        }
    }

    private fun TextLayoutResult.lines(): List<String> = (0 until lineCount).map { layoutInput.text.text.substring(getLineStart(it), getLineEnd(it)).trim() }

    private fun SemanticsNode.layout(): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.single()
    }

    private fun ComposeUiTest.textNode(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
    private fun ComposeUiTest.fontOf(text: String) = textNode(text).layout().layoutInput.style.fontSize.value

    // ---- "Hoe zwaar was het?" ----

    private val efforts = listOf("Rustig", "Gewoon", "Zwaar")

    private fun effort(width: Int, a11y: PlatformA11y?, selected: Int?, check: (options: List<Rect>, words: List<Rect>) -> Unit) = runDesktopComposeUiTest(480, 1200) {
        setContent { Themed(width, a11y) { GcSegmented(efforts, selected, {}, style = SegmentStyle.Answer, startWhenStacked = true, a11yLabel = "Hoe zwaar was het?") } }
        waitForIdle()
        check(onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.boundsInRoot }, efforts.map { textNode(it).boundsInRoot })
    }

    @Test
    fun `the three efforts stand in one row or all three under each other from the left and never two and one`() {
        val shapes = mutableSetOf<Int>()
        for (a11y in sizes) for (width in listOf(240, 288, 320, 353, 400)) for (selected in listOf(null, 1)) effort(width, a11y, selected) { options, words ->
            val where = "$width ax=${a11y?.accessibilitySize} chosen=$selected"
            assertEquals(3, options.size, where)
            val rows = options.map { it.top.toInt() }.distinct().size
            shapes += rows
            assertTrue(rows == 1 || rows == 3, "$where: $rows rows of $options")
            if (rows == 3) {
                val others = words.filterIndexed { i, _ -> i != selected }.map { it.left }
                assertTrue(others.max() - others.min() < 1.5f, "$where: one left edge, $words")
                assertTrue(others.max() < options.first().left + 32, "$where: at the left, not centred: $words in $options")
            }
        }
        assertEquals(setOf(1, 3), shapes, "both forms were drawn")
    }

    @Test
    fun `at the usual size on a phone of 393 the three efforts stay one row`() = effort(353, null, null) { options, _ -> assertEquals(1, options.map { it.top }.distinct().size) }

    // ---- Gepland, Gedaan, Overgeslagen ----

    @Test
    fun `no answer of the plan is cut inside its word and choosing one moves and grows nothing`() {
        val options = listOf("Gepland", "Gedaan", "Overgeslagen")
        for (a11y in sizes) for (width in listOf(288, 320, 353, 480)) {
            val places = options.indices.map { chosen ->
                val seen = mutableMapOf<String, TextLayoutResult>()
                var at = emptyList<Rect>()
                runDesktopComposeUiTest(480, 1200) {
                    setContent { Themed(width, a11y, { name, l -> seen[name] = l }) { Track(options, chosen, {}, "Stand") } }
                    waitForIdle()
                    at = onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.boundsInRoot }
                    assertEquals(1, tagged(WORD_TICK_TAG).size, "one drawn check")
                }
                options.forEach { o -> assertEquals(listOf(o), seen.getValue("track:$o").lines(), "$width ${a11y?.accessibilitySize}") }
                at
            }
            assertEquals(1, places.distinct().size, "$width ${a11y?.accessibilitySize}: $places")
        }
    }

    // ---- Vandaag ----

    @Test
    fun `on a phone the sport chip stands above a title that does not fit beside it and the title stays whole`() {
        for ((width, above) in listOf(320 to true, 393 to true, 440 to false)) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 12000) {
                setContent {
                    CompositionLocalProvider(LocalTextLayoutProbe provides { name, l -> seen[name] = l }) {
                        CheckinHarness.Today(read("status"), mutableMapOf("/api/week" to read("plan-week-accepted")), mutableListOf(), a11y = PlatformA11y.Ax5)
                    }
                }
                waitUntil(timeoutMillis = 10_000) { seen.containsKey("title:Basketbal") }
                waitForIdle()
                val lines = seen.getValue("title:Basketbal").lines()
                assertTrue(lines.any { it.endsWith("Basketbal") }, "$width: $lines")
                val chip = tagged(dev.opencoach.mobile.ui.screens.plan.PLAN_CHIP_TAG).first().boundsInRoot
                // The words are drawn only (the row speaks for itself), so the chip's own place tells the form: the row starts with it, or it leads a row of its own.
                assertEquals(above, seen.getValue("title:Basketbal").layoutInput.constraints.maxWidth > width - 90, "$width: the title has the chip's room, chip $chip")
            }
        }
    }

    @Test
    fun `at the largest usual size Opgeslagen stays whole beside or above the link to the sore spots`() {
        for (width in listOf(320, 393)) for (a11y in listOf(null, XxxLarge)) runDesktopComposeUiTest(width, 4000) {
            val status = CheckinHarness.threeSpots(energy = 3, done = false)
            setContent { CheckinHarness.Today(status, mutableMapOf(), mutableListOf(), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_STATUS).isNotEmpty() && tagged(TodayTags.CHECK_SPOTS).isNotEmpty() }
            waitForIdle()
            val line = tagged(TodayTags.CHECK_STATUS).first()
            val words = line.layout().layoutInput.text.text.split(' ')
            assertTrue(line.layout().lines().flatMap { it.split(' ') }.all { it in words }, "$width: ${line.layout().lines()}")
            val link = tagged(TodayTags.CHECK_SPOTS).first().boundsInRoot
            assertTrue(link.left >= line.boundsInRoot.right || link.top >= line.boundsInRoot.bottom - 1, "$width: the link $link does not lie over ${line.boundsInRoot}")
        }
    }

    // ---- Herstel, Slaap ----

    @Test
    fun `a value is never smaller than its label`() = runDesktopComposeUiTest(393, 1200) {
        setContent { Themed(353, PlatformA11y.Ax5) { KvRow("Je normaal", "52 ms") } }
        waitForIdle()
        assertTrue(fontOf("52 ms") >= fontOf("Je normaal"), "${fontOf("52 ms")} under ${fontOf("Je normaal")}")
    }

    @Test
    fun `at an accessibility size a sleep value stands under its name and the source under its words`() {
        val status = Json { ignoreUnknownKeys = true }.decodeFromString<Status>(read("adr-t4-morning-healing"))
        for (width in listOf(288, 353)) runDesktopComposeUiTest(393, 4000) {
            setContent { Themed(width, PlatformA11y.Ax5) { SleepRowsCard(status) } }
            waitForIdle()
            val name = textNode("Slaapscore").boundsInRoot
            val value = onAllNodes(hasText("64", substring = true) and hasAnyAncestor(hasTestTag(TodayTags.SLEEP_ROWS)), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            assertTrue(value.top >= name.bottom - 1, "$width: $value beside $name")
            val pill = textNode("Garmin").boundsInRoot
            val foot = onAllNodes(hasText("nodig volgens", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            assertTrue(pill.top >= foot.bottom - 1, "$width: $pill beside $foot")
            // The name is never smaller than the note under it: as large at 353, a step smaller only where the whole word would not fit (288).
            val note = onAllNodes(hasText("nodig volgens", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().layout().layoutInput.style.fontSize.value
            if (width == 353) for (it in listOf("Slaapscore", "Stress tot nu toe")) assertTrue(fontOf(it) >= note, "$it: ${fontOf(it)} over $note")
        }
    }

    // ---- the start frame ----

    @Test
    fun `the title of the start frame is never smaller than the text under it`() {
        for (a11y in sizes) runDesktopComposeUiTest(393, 2600) {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://192.168.1.18:8080", AppSettings.LANG to "nl")))
            setContent { Themed(393, a11y) { CheckingFrame(true, false, settings, {}, {}) } }
            waitForIdle()
            val title = fontOf("Kan 192.168.1.18:8080 niet bereiken.")
            val body = fontOf("Controleer of je op hetzelfde netwerk zit als de server, of vul een ander adres in.")
            assertTrue(title >= body, "$title over $body")
        }
    }

    // ---- ticks, steppers, stairs, lists ----

    @Test
    fun `the ticks and the stairs grow with the text and no tick is typed`() {
        val width = sizes.map { a11y ->
            var tick = 0f
            runDesktopComposeUiTest(393, 1600) {
                setContent { Themed(353, a11y) { Column { RowTick(true); StepGlyph(true); Box(Modifier.testTag("stair")) { MiniStair(2) } } } }
                waitForIdle()
                tick = tagged(ROW_TICK_TAG).single().boundsInRoot.width
                assertEquals(tick / 18f, tagged(STEP_GLYPH_TAG).single().boundsInRoot.width / 22f, 0.1f, "the + grows as the tick does")
                assertEquals(tick / 18f, tagged("stair").single().boundsInRoot.width / 22f, 0.1f, "the stair grows as the tick does")
            }
            tick
        }
        assertEquals(18f, width.first(), 0.5f)
        assertTrue(width[0] < width[1] && width[1] < width[2] && width[2] <= 36.5f, "$width")
        runDesktopComposeUiTest(393, 1600) {
            val days = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag")
            setContent { Themed(353, PlatformA11y.Ax5) { GcDayToggles(days.map { it.take(2) }, days, setOf(1, 3), {}) } }
            waitForIdle()
            assertEquals(2, tagged(ROW_TICK_TAG).size)
            assertTrue(onAllNodesWithText("✓", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no typed tick")
        }
    }

    @Test
    fun `ticking a weigh day on a narrow phone at the largest text changes no size and no place`() = runDesktopComposeUiTest(320, 2400) {
        val days = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag")
        var chosen by mutableStateOf(emptySet<Int>())
        setContent { Themed(280, PlatformA11y.Ax5) { GcDayToggles(days.map { it.take(2) }, days, chosen, {}) } }
        waitForIdle()
        fun rows() = (1..7).map { tagged(dayToggleTag(it)).single().boundsInRoot }
        val before = rows()
        chosen = (1..7).toSet()
        waitForIdle()
        assertEquals(7, tagged(ROW_TICK_TAG).size)
        assertEquals(before, rows())
    }

    @Test
    fun `the coach form draws its signs and shows the goal date in words`() {
        for (a11y in listOf(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 14000) {
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/coach/profile" to read("plan-profile"))))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                LaunchedEffect(host) { host.stores.coach.profile.reload() }
                CompositionLocalProvider(LocalNativeNav provides NativeNav({ _, _ -> }, {})) { Themed(393, a11y) { ProfileFormRoute(host.stores.coach, host.stores.plan, onClose = {}) } }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(PROFILE_GOAL_DATE_TAG).isNotEmpty() }
            waitForIdle()
            assertTrue(tagged(ROW_TICK_TAG).isNotEmpty(), "the chosen meal has the drawn tick")
            assertEquals(8, tagged(STEP_GLYPH_TAG).size, "− and + of the four steppers are drawn")
            val date = onAllNodes(hasAnyAncestor(hasTestTag(PROFILE_GOAL_DATE_TAG)) and hasText("1 mei 2027", substring = true), useUnmergedTree = true)
            assertTrue(date.fetchSemanticsNodes().isNotEmpty(), "the goal date in words")
            assertTrue(onAllNodesWithText("2027-05-01", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "never as a code")
        }
    }

    @Test
    fun `the note under a list starts where the rows start`() {
        val inset = listOf(null, PlatformA11y.Ax5).map { a11y ->
            var left = 0f
            runDesktopComposeUiTest(393, 1600) {
                setContent { Themed(353, a11y) { GcListSection(footer = "Een noot onder de lijst") { } } }
                waitForIdle()
                left = textNode("Een noot onder de lijst").boundsInRoot.left
            }
            left
        }
        assertEquals(listOf(16f, 0f), inset)
    }

    // ---- arrows ----

    /**
     * #322: every arrow of the app takes [dev.opencoach.mobile.ui.components.gcIconSize]; a fixed size stays small beside grown words. A line that names an
     * arrow names that size too, or it hands the arrow to a button of this file list that does ([handed], checked in the same way: [drawn]).
     * `TextWithGlyph` without a `glyphSize` of its own gives the arrow the size of its text, so that grows as well.
     */
    @Test
    fun `every arrow in the source is drawn and grows with the words`() {
        val root = File("src/commonMain/kotlin").takeIf { it.isDirectory } ?: File("ui/src/commonMain/kotlin")
        val lines = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().mapIndexed { i, l -> Triple(f.name, i + 1, l) }.filterNot { (_, _, l) -> l.trim().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") } }
        }.toList()
        assertTrue(lines.size > 5_000, "the source was read: ${root.absolutePath}")
        val arrow = Regex("""(GcIcons\.Chevron\w+|GcIcons\.ArrowUpRight|EnergyPaths\.CHEVRON\w*|"M9\.5 6l6 6-6 6"|"M6 9\.5l6 6 6-6")""")
        val handed = Regex("""(\b(PagerButton|StepButton)\(GcIcons|\bTextWithGlyph\((?!.*glyphSize)|^\s*val glyph = when|^\s*(chevron|disclosure != null) -> )""")
        val small = lines.filter { (_, _, l) -> arrow.containsMatchIn(l) && "gcIconSize(" !in l && !handed.containsMatchIn(l) }
        assertEquals(emptyList(), small.map { "${it.first}:${it.second}" }, "an arrow without gcIconSize")
        // An icon a button is given (it may be an arrow). Not arrows: the round and the outlined icon button. The glyph in a text has the text's size.
        val drawn = Regex("""\bIcon\((icon|glyph),""")
        val other = setOf("Basics.kt" to "Modifier.size(22.dp)", "FoodParts.kt" to "Modifier.size(22.dp)", "GcButtons.kt" to "InlineTextContent")
        val given = lines.filter { (f, _, l) -> drawn.containsMatchIn(l) && "gcIconSize(" !in l && other.none { (name, part) -> f == name && part in l } }
        assertEquals(emptyList(), given.map { "${it.first}:${it.second}" }, "an icon a button is given without gcIconSize")
        val typed = Regex(""""[^"]*[⌄⌃▾▴][^"]*"""")
        assertEquals(emptyList(), lines.filter { typed.containsMatchIn(it.third) }.map { "${it.first}:${it.second}" }, "a typed arrow")
    }

    // ---- the fix round of the design review ----

    private val fixedDays = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag")

    /** One smaller word ("donderdag") in a list of larger ones reads as another kind of row. */
    @Test
    fun `the names of a list have one size also where only the longest does not fit`() {
        val drawn = listOf(230, 256, 288, 353).map { width -> // 288 = a card on a 320 pt phone, 256 a card inside it
            var fonts = emptyList<Float>()
            runDesktopComposeUiTest(393, 2400) {
                setContent { Themed(width, PlatformA11y.Ax5) { GcDayToggles(fixedDays.map { it.take(2) }, fixedDays, setOf(4), {}) } }
                waitForIdle()
                fonts = fixedDays.map { fontOf(it) }
                fixedDays.forEach { assertEquals(1, textNode(it).layout().lineCount, "$width: $it is whole") }
            }
            assertEquals(1, fonts.distinct().size, "$width: $fonts")
            fonts.first()
        }
        assertTrue(drawn.first() < drawn.last(), "a narrow list is smaller as a whole: $drawn")
    }

    @Test
    fun `on Verloop the value of now is at least as large as that of then and a day stands above its sport and its readiness`() {
        for (a11y in listOf(null, PlatformA11y.Ax3, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 9000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), a11y = a11y, verloop = true) }
            waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.NOW).isNotEmpty() && tagged(VerloopTags.DAY_SPORT).isNotEmpty() }
            waitForIdle()
            fun size(tag: String) = tagged(tag).first().layout().layoutInput.style.fontSize.value
            assertTrue(size(VerloopTags.NOW) >= size(VerloopTags.THEN), "${a11y != null}: ${size(VerloopTags.NOW)} beside ${size(VerloopTags.THEN)}")
            if (a11y == null) return@runDesktopComposeUiTest
            val sport = tagged(VerloopTags.DAY_SPORT)
            val readiness = tagged(VerloopTags.DAY_READINESS)
            assertEquals(sport.size, readiness.size)
            sport.zip(readiness).forEach { (s, r) ->
                assertTrue(r.boundsInRoot.top >= s.boundsInRoot.bottom - 1f, "under it: ${s.boundsInRoot} ${r.boundsInRoot}")
                assertEquals(s.boundsInRoot.left, r.boundsInRoot.left, 0.5f)
            }
        }
    }

    @Test
    fun `the question and the link to the coach share a line only where both fit one`() {
        for ((a11y, beside) in listOf(null to true, XxxLarge to false, PlatformA11y.Ax5 to false)) runDesktopComposeUiTest(393, 9000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isNotEmpty() }
            waitForIdle()
            val title = textNode("Hoe voel je je?")
            val link = tagged(TodayTags.CHECK_ASK).first().boundsInRoot
            assertEquals(beside, link.top < title.boundsInRoot.bottom, "${title.boundsInRoot} $link")
            if (a11y !== PlatformA11y.Ax5) assertEquals(1, title.layout().lineCount, "the question is whole")
        }
    }

    /** "19:30" ran into "Basketbal" at the largest usual size: the column of 52 is as wide as the time there. */
    @Test
    fun `the time of a planned training keeps air before the title at every usual size`() {
        for (a11y in listOf(null, XxxLarge)) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(393, 9000) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val host = remember {
                        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                        AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                    }
                    CompositionLocalProvider(LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                        Themed(393, a11y, { name, l -> seen[name] = l }) { PlanScreen(host.stores.plan, host.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null) }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { seen.keys.any { it.startsWith("time:") } }
                waitForIdle()
            }
            val times = seen.filterKeys { it.startsWith("time:") }
            assertTrue(times.isNotEmpty())
            times.forEach { (name, l) ->
                assertEquals(1, l.lineCount, name)
                assertTrue(l.multiParagraph.maxIntrinsicWidth + 7f <= l.layoutInput.constraints.maxWidth, "$name: ${l.multiParagraph.maxIntrinsicWidth} in ${l.layoutInput.constraints.maxWidth}")
            }
        }
    }

    @Test
    fun `under each other the two answers of a proposal start where the card's words start`() = runDesktopComposeUiTest(393, 12000) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            CompositionLocalProvider(LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                Themed(393, PlatformA11y.Ax5) { PlanScreen(host.stores.plan, host.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null) }
            }
        }
        val keep = Lang.NL.plan["proposal.keep"]
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(keep, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val ask = textNode(Lang.NL.plan["proposal.ask"]).boundsInRoot
        assertEquals(ask.left, textNode(keep).boundsInRoot.left, 1f)
    }

    @Test
    fun `the day of a past row of the plan is never smaller than the names under it`() {
        val day = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted")).days[1]
        val seen = mutableListOf<TextLayoutResult>()
        runDesktopComposeUiTest(393, 1200) {
            setContent { Themed(353, PlatformA11y.Ax5, { _, l -> seen += l }) { PastRow(day, false, false, true) {} } }
            waitForIdle()
        }
        val sizes = seen.map { it.layoutInput.style.fontSize.value }.distinct()
        assertTrue(seen.size >= 2, "the day and the names are both drawn")
        assertEquals(1, sizes.size, "$sizes")
    }

    /** A day of the week, today's word and a past day are one size at the largest text: yesterday was larger than today for one commit. */
    @Test
    fun `today and its word are as large as a past day in the plan`() {
        val seen = mutableMapOf<String, TextLayoutResult>()
        runDesktopComposeUiTest(393, 12000) {
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                CompositionLocalProvider(LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    Themed(393, PlatformA11y.Ax5, { name, l -> seen[name] = l }) { PlanScreen(host.stores.plan, host.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null) }
                }
            }
            waitUntil(timeoutMillis = 10_000) { "Rustige dag" in seen }
            waitForIdle()
        }
        val sizes = listOf("Ma 30 nov", "Vandaag", "di 1 dec", "Rustige dag", "Wo 2 dec").associateWith { seen.getValue(it).layoutInput.style.fontSize.value }
        assertEquals(1, sizes.values.distinct().size, "$sizes")
    }

    /** "Wat meetelt" on the week page: a "+" in a column of 16 was cut, and the name was smaller than its own explanation. */
    @Test
    fun `a signal of the week is never smaller than its text and its mark is drawn whole`() {
        for (a11y in sizes) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(393, 9000) {
                val status = ApiJson.decodeFromString<Status>(read("adr20-status-watch"))
                setContent { Themed(393, a11y, { name, l -> seen[name] = l }) { WeekPage(status, {}, {}, {}) } }
                waitForIdle()
            }
            fun size(l: TextLayoutResult) = l.layoutInput.style.fontSize.value
            val names = seen.filterKeys { it.startsWith("name:") }
            assertEquals(6, names.size)
            // The style, not a word made smaller because it is wider than its line (that is the text layer's, #77): at most one name.
            val smaller = names.filter { (key, l) -> size(l) < size(seen.getValue(key.replace("name:", "text:"))) - 0.1f }.keys
            assertTrue(smaller.size <= 1, "$a11y: $smaller")
            // "Vorige week" stood in a column of one letter beside "voorzichtig": its week gets the whole line there.
            val weeks = seen.filterKeys { it.startsWith("week:") }
            assertEquals(8, weeks.size)
            weeks.forEach { (key, l) -> assertTrue(l.lineCount <= if (a11y == null) 1 else 2, "$key at $a11y: ${l.lines()}") }
            val marks = seen.filterKeys { it.startsWith("mark:") }
            assertTrue(marks.isNotEmpty())
            marks.forEach { (key, l) -> assertTrue(l.multiParagraph.maxIntrinsicWidth <= l.layoutInput.constraints.maxWidth, "$key at $a11y: ${l.multiParagraph.maxIntrinsicWidth} in ${l.layoutInput.constraints.maxWidth}") }
        }
    }

    /** A mark that belongs to a word grows with it; a mark in a plot stays (its place is a value). */
    @Test
    fun `the mark before a head grows with the head`() {
        val widths = sizes.map { a11y ->
            var width = 0f
            runDesktopComposeUiTest(393, 800) {
                setContent { Themed(353, a11y) { MarkedHead(Mark.SLEEP, "Slaap", Gc.type.takeaway, Gc.colors.ink) } }
                waitForIdle()
                width = tagged(TodayTags.MARKED_HEAD_MARK).single().boundsInRoot.width
            }
            width
        }
        assertEquals(11f, widths.first(), 0.5f)
        assertTrue(widths[1] > 13f && widths[2] in 21f..22.5f, "$widths")
    }
}
