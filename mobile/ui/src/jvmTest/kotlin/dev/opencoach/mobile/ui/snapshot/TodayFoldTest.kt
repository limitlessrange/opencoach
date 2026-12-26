package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.NativeNav
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.ui.screens.days.VerloopScreen
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.TargetNav
import dev.opencoach.mobile.ui.screens.food.TargetScreen
import dev.opencoach.mobile.ui.screens.settings.NotificationsPage
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The fold rule of the redesign (R12, ADR 0024 §2 row D40, docs/redesign.md §8.1, §7.5): at the default text size the FOUR answers end
 * at least 8 pt above the tab bar: the date and the stair word (date + verdict), today's plan, both readouts (Eten | Gewicht) and the
 * prompt slot's header. At an accessibility size only their ORDER is pinned (they may scroll, nothing may be cut).
 * Exception (ADR 0027 §6, ruling N2): with the coach's three-line note above the verdict this holds on iPhone 17 only; on the iPhone SE
 * the plan, readouts and prompt slot may sit below the fold (the note, the date and the stair word stay above, and the order holds).
 *
 * The page is rendered as the native shell hosts it (a [NativeNav], so no Compose chrome) in the content area under the `.inlineLarge`
 * bar, with the tab bar's bottom clearance. iPhone 17 numbers are MEASURED on the simulator (iOS 26.3, `TodayRedesignUITests.
 * testFoldMetrics`, 2026-11-30): screen 402 x 874, bar bottom 116, tab bar top 791. iPhone SE (3rd generation, 375 x 667) is also
 * MEASURED (simulator created with simctl, iOS 26.3): content from 74, tab bar top 584. Worst case data:
 * the `status` story (check-in open, two spots, the early-watch week row) and an open planned meal. Part of `jvmTest`; never delete it.
 */
@OptIn(ExperimentalTestApi::class)
class TodayFoldTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    private val lunchOpen: String = run {
        val day = Json.parseToJsonElement(File(fixtures, "food-day.json").readText()).jsonObject
        val meals = JsonArray(day.getValue("plannedMeals").jsonArray.map { m ->
            val o = m.jsonObject
            if (o["slot"]?.jsonPrimitive?.content == "LUNCH") JsonObject(o + ("logged" to JsonPrimitive(false))) else o
        })
        JsonObject(day + ("plannedMeals" to meals)).toString()
    }

    /**
     * ADR 0022 F22 (D76): the same worst-case day with the carb guide ON: the target and the remaining of `food-carbs-on.json` (the carbs
     * as a second footnote line of the Eten readout) over the day above, so the open planned meal and the entries stay.
     */
    private val lunchOpenCarbs: String = run {
        val carbs = Json.parseToJsonElement(File(fixtures, "food-carbs-on.json").readText()).jsonObject
        JsonObject(Json.parseToJsonElement(lunchOpen).jsonObject + ("target" to carbs.getValue("target")) + ("remaining" to carbs.getValue("remaining"))).toString()
    }

    /**
     * ADR 0027 §6: Vandaag is measured with the coach's note card above the verdict. The fold rule is written for a note of THREE lines
     * (about 100 characters at 402 pt); `the note is three lines` pins that, so a longer fixture cannot loosen the test.
     */
    private val note = """{"status":"READY","date":"2026-12-01","partOfDay":"MORNING","text":"Je herstel is goed en vanavond staat basketbal op het plan. Eet rond de middag extra koolhydraten.","writtenAt":"2026-12-01T06:40:00Z"}"""

    /** A device: its width, height, the bottom of the navigation bar and the top of the tab bar, in points. */
    private data class Device(val name: String, val width: Int, val height: Int, val barBottom: Float, val tabTop: Float)

    private val iphone17 = Device("iPhone 17", 402, 874, 116f, 791f)
    // Measured 2026-11-30 on an "iPhone SE (3rd generation)" simulator, iOS 26.3 (`testFoldMetrics`): bar bottom 74, and the floating
    // tab bar starts at 584 (the step-C1 estimate of 618 assumed the old 49 pt bar).
    private val iphoneSE = Device("iPhone SE", 375, 667, 74f, 584f)

    /** The coach profile fixtures: HOLD = day order (the tests of before B6), LOSE = goal order (ADR 0024 section 4.5, D78). */
    private val HOLD = "plan-profile-hold"
    private val LOSE = "plan-profile"

    private val answers = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.PLAN, TodayTags.FOOD, TodayTags.WEIGHT, TodayTags.PROMPT)

    /** Design v5 section 13.4: at large text (day order) the prompt stands right after the stair word, the plan before the readouts. */
    private val axDayOrder = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.PROMPT, TodayTags.PLAN, TodayTags.FOOD, TodayTags.WEIGHT)

    /** Renders Vandaag on [d] and answers each answer's (top, bottom) in device points, or fails when one is missing. */
    private fun measure(
        d: Device, a11y: PlatformA11y? = null, foodJson: String = lunchOpen, profile: String = HOLD, lang: Lang = Lang.NL,
        /** Another status and week than the worst case's. */
        day: Map<String, String> = emptyMap(),
    ): Map<String, Pair<Float, Float>> {
        val found = linkedMapOf<String, Pair<Float, Float>>()
        val contentHeight = (d.height - d.barBottom).toInt()
        runDesktopComposeUiTest(d.width, contentHeight) {
            var hostRef: AppHost? = null
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
                    val api = OpenCoachApi(
                        "http://fixtures",
                        Snapshots.fixtureClient(
                            "status", week = "adr20-status-early-watch",
                            routes = mapOf("/api/food" to foodJson, "/api/coach/note" to note, "/api/coach/profile" to File(fixtures, "$profile.json").readText()) + day,
                        ),
                    )
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { hostRef = it }
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(
                        LocalLang provides lang,
                        LocalNativeNav provides NativeNav({ _, _ -> }, {}),
                        // ScreenViewController: the bottom safe area (the tab bar) + 16.
                        LocalBottomClearance provides (d.height - d.tabTop + 16f).dp,
                    ) {
                        val s = host.stores
                        TodayScreen(s.today, host.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
                    }
                }
            }
            // The profile (the order's direction) and the weight (the goal line) have answered, and the page has drawn the order.
            waitUntil(timeoutMillis = 10_000) {
                (answers + TodayTags.ENERGY + TodayTags.NOTE).all { onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } &&
                    hostRef?.stores?.let { it.coach.profile.state.value is LoadState.Data && it.plan.weight.state.value is LoadState.Data } == true
            }
            waitForIdle()
            waitForIdle()
            val optional = listOf(TodayTags.HERO, TodayTags.HERO_VERDICT, TodayTags.HERO_REASON, TodayTags.GOAL_LINE, TodayTags.TREND_LINE).filter { onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            (answers + TodayTags.ENERGY + TodayTags.NOTE + optional).forEach { tag ->
                // Position and size, not boundsInRoot: those are clipped to the window, so a node below the fold would read as 0 high.
                val n = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().first()
                val top = n.positionInRoot.y / density.density
                found[tag] = (d.barBottom + top) to (d.barBottom + top + n.size.height / density.density)
            }
        }
        println("fold ${d.name}${if (a11y != null) " AX" else ""}: " + found.entries.joinToString { (k, v) -> "$k ${v.first.toInt()}..${v.second.toInt()}" } + " (tab bar ${d.tabTop})")
        return found
    }

    /** The four answers' first lines: the stair word row, the plan section's header and first row, the readouts' values, the prompt header. */
    private fun assertAboveTheFold(d: Device, foodJson: String = lunchOpen, profile: String = HOLD, lang: Lang = Lang.NL) {
        val m = measure(d, foodJson = foodJson, profile = profile, lang = lang)
        val limit = d.tabTop - 8f
        // The plan block and the prompt slot run on below the fold; their header and first line must not: 120 pt covers
        // "Gepland" + one row, 44 pt the prompt card's padding and title row; a readout's value sits in its first 80 pt.
        val firstLines = mapOf(
            TodayTags.DATE to m.getValue(TodayTags.DATE).second,
            TodayTags.STAIR to m.getValue(TodayTags.STAIR).second,
            TodayTags.PLAN to minOf(m.getValue(TodayTags.PLAN).second, m.getValue(TodayTags.PLAN).first + 120f),
            TodayTags.FOOD to minOf(m.getValue(TodayTags.FOOD).second, m.getValue(TodayTags.FOOD).first + 80f),
            TodayTags.WEIGHT to minOf(m.getValue(TodayTags.WEIGHT).second, m.getValue(TodayTags.WEIGHT).first + 80f),
            TodayTags.PROMPT to m.getValue(TodayTags.PROMPT).first + 44f,
            // v5 §13.4 (2026-12-16, part 2): the row of five words, the check-in's energy track, ends above the tab bar (the target the
            // compact card's Primary was in between, ADR 0024 §4.3.3).
            TodayTags.ENERGY to m.getValue(TodayTags.ENERGY).second,
        )
        firstLines.forEach { (tag, bottom) -> assertTrue(bottom <= limit, "${d.name}: $tag ends at $bottom pt, less than 8 pt above the tab bar top at ${d.tabTop} pt") }
        // D78: in goal order the goal line is one of the first lines and never drops; day order has none.
        val goal = m[TodayTags.GOAL_LINE]
        if (profile == LOSE) {
            assertTrue(goal != null, "${d.name}: the goal line is on the page in goal order: $m")
            assertTrue(goal.second <= limit, "${d.name}: the goal line ends at ${goal.second} pt, less than 8 pt above the tab bar top at ${d.tabTop} pt")
        } else {
            assertTrue(goal == null, "${d.name}: day order has no goal line: $m")
        }
    }

    /** A day with a heavy session in the evening: its plan row carries the sign "Zwaarder dan je advies" on a careful day. */
    private fun heavyEvening(status: String): Map<String, String> {
        val base = ApiJson.decodeFromString<WeekResponse>(File(fixtures, "plan-week-accepted.json").readText())
        val heavy = base.acceptedToday.single().copy(intensity = PlanIntensity.HARD, start = "19:30", fixed = false, why = null)
        return mapOf("/api/status" to status, "/api/week" to ApiJson.encodeToString(WeekResponse.serializer(), base.copy(acceptedToday = listOf(heavy))))
    }

    private val twoMovers = listOf(
        CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV),
        CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR),
    )

    /**
     * v5 §13.4 (check after the fix, 2026-12-16): the day the page is for. A careful day, a heavy session tonight and a meal still to eat: the
     * advice AND the reason stay in the hero on iPhone 17, with the check-in above the tab bar; the readout charts give way for them.
     */
    @Test
    fun `on a careful day with a heavy session and an open meal the reason stays in the hero on iPhone 17`() {
        val day = heavyEvening(BehindNormal.json(CallLevel.EASY, twoMovers))
        for (profile in listOf(HOLD, LOSE)) for (lang in listOf(Lang.NL, Lang.EN)) {
            val m = measure(iphone17, profile = profile, lang = lang, day = day)
            val reason = m[TodayTags.HERO_REASON]
            assertTrue(reason != null, "$profile $lang: the hero has its reason line: $m")
            assertTrue(reason.second <= m.getValue(TodayTags.HERO).second, "$profile $lang: the line is inside the hero: $m")
            assertTrue(m.getValue(TodayTags.ENERGY).second <= iphone17.tabTop - 8f, "$profile $lang: the five words end above the tab bar: $m")
        }
    }

    /** The advice ("Beweeg vandaag licht.") is the last to leave the hero: on the worst-case day and on a good day the headline is whole. */
    @Test
    fun `the advice stays in the hero on iPhone 17 on the fullest day and on a good day with an open meal`() {
        // Nothing gives way on a screen this tall, so its headline is the whole one.
        val tall = Device("tall", 402, 1700, 116f, 1617f)
        for (day in listOf(emptyMap(), heavyEvening(File(fixtures, "adr-t1-good-day.json").readText()))) for (profile in listOf(HOLD, LOSE)) {
            fun headline(d: Device) = measure(d, profile = profile, day = day).getValue(TodayTags.HERO_VERDICT).let { it.second - it.first }
            assertEquals(headline(tall), headline(iphone17), 1f, "$profile: the headline keeps its advice")
        }
    }

    /** D78: goal order (profile LOSE, weight with a goal) keeps the same items above the fold with the three-line note, plus the goal line. */
    @Test
    fun `the four answers and the goal line sit above the tab bar on iPhone 17 in goal order`() = assertAboveTheFold(iphone17, profile = LOSE)

    @Test
    fun `the four answers and the goal line sit above the tab bar on iPhone 17 in goal order with the carb line`() = assertAboveTheFold(iphone17, lunchOpenCarbs, profile = LOSE)

    /**
     * V5-2 §13.1 (ADR 0024 §4.5 Amendment V5-2): the hero is first for everyone; goal order puts Eten | Gewicht directly under it, before the
     * plan; the check-in follows the plan; the coach's note is fifth, below Even checken (it left the top of the page).
     */
    @Test
    fun `in goal order the readouts sit under the verdict before the plan and the note comes after the prompt`() {
        val m = measure(iphone17, profile = LOSE)
        val goalOrder = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.FOOD, TodayTags.WEIGHT, TodayTags.PLAN, TodayTags.PROMPT, TodayTags.NOTE)
        val tops = goalOrder.map { m.getValue(it).first }
        assertEquals(tops.sorted(), tops, "date, stair word, Eten, Gewicht, plan, prompt, note: $m")
        assertTrue(m.getValue(TodayTags.STAIR).first < m.getValue(TodayTags.FOOD).first, "the verdict is above Eten in goal order: $m")
    }

    /** The day order: the hero, the plan, then Eten | Gewicht, the prompt, and the note after it (the HOLD profile). */
    @Test
    fun `in day order the verdict and the plan come before the readouts and the note comes after the prompt`() {
        val m = measure(iphone17, profile = HOLD)
        val dayOrder = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.PLAN, TodayTags.FOOD, TodayTags.WEIGHT, TodayTags.PROMPT, TodayTags.NOTE)
        val tops = dayOrder.map { m.getValue(it).first }
        assertEquals(tops.sorted(), tops, "date, stair word, plan, Eten, Gewicht, prompt, note: $m")
    }

    /** D78 AX: only the order is pinned: stair word, Eten, Gewicht (goal line), plan, prompt, note; the goal line is there. */
    @Test
    fun `at AX5 the goal order is the stair word then the prompt then Eten then Gewicht then the plan then the note`() {
        val m = measure(iphone17, PlatformA11y.Ax5, profile = LOSE)
        // Design v5 section 13.4: at large text the check-in card stands directly under the advice.
        val order = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.PROMPT, TodayTags.FOOD, TodayTags.WEIGHT, TodayTags.PLAN, TodayTags.NOTE)
        val tops = order.map { m.getValue(it).first }
        assertEquals(tops.sorted(), tops, "goal order at AX5: $m")
        assertTrue(m[TodayTags.GOAL_LINE] != null, "the goal line is drawn at AX5: $m")
        assertTrue(m.getValue(TodayTags.FOOD).second <= m.getValue(TodayTags.WEIGHT).first + 1f, "at AX5 the readouts stack: $m")
    }

    /** The note left the top, so the iPhone SE keeps the date, the stair word and the goal line above the tab bar again (no N2 exception). */
    @Test
    fun `on iPhone SE in goal order the date the verdict and the goal line stay above the tab bar`() {
        val m = measure(iphoneSE, profile = LOSE)
        val limit = iphoneSE.tabTop - 8f
        listOf(TodayTags.DATE, TodayTags.GOAL_LINE, TodayTags.STAIR).forEach { tag ->
            assertTrue(m.getValue(tag).second <= limit, "iPhone SE: $tag ends at ${m.getValue(tag).second} pt, less than 8 pt above the tab bar top at ${iphoneSE.tabTop} pt")
        }
    }

    @Test
    fun `the note of the fold tests is three lines on iPhone 17`() {
        val lines = lineBreaks(402, PlatformA11y(), { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        }) { h -> (h.stores.today.note.state.value as? LoadState.Data)?.value?.text != null && h.stores.food.row.state.value is LoadState.Data }
        val shown = lines.single { (t, _) -> t.startsWith("Je herstel is goed") }
        assertEquals(3, shown.second.size, "the note's lines: ${shown.second}")
    }

    @Test
    fun `the four answers sit above the tab bar on iPhone 17`() = assertAboveTheFold(iphone17)

    /** A-M1 (design review): in English the five words are ONE row too, so the fold holds in English as in Dutch (it was 130 pt high, two rows). */
    @Test
    fun `the four answers sit above the tab bar on iPhone 17 in English`() = assertAboveTheFold(iphone17, lang = Lang.EN)

    /** The same in goal order, the tightest case in Dutch (778 of 783): the English words must fit as well (BL-206 review nit). */
    @Test
    fun `the four answers and the goal line sit above the tab bar on iPhone 17 in goal order in English`() = assertAboveTheFold(iphone17, profile = LOSE, lang = Lang.EN)

    /** ADR 0022 F22 (D76): the Eten readout's second footnote line (the carbs) must not push the four answers below the fold. */
    @Test
    fun `the four answers sit above the tab bar on iPhone 17 with the carb line`() = assertAboveTheFold(iphone17, lunchOpenCarbs)

    @Test
    fun `the carb line makes the Eten readout taller and the answers keep their order at AX5`() {
        val plain = measure(iphone17, PlatformA11y.Ax5)
        val carbs = measure(iphone17, PlatformA11y.Ax5, lunchOpenCarbs)
        val food = { m: Map<String, Pair<Float, Float>> -> m.getValue(TodayTags.FOOD).second - m.getValue(TodayTags.FOOD).first }
        assertTrue(food(carbs) > food(plain) + 10f, "the carb line is one more line in the readout: ${food(plain)} -> ${food(carbs)} pt")
        val tops = axDayOrder.map { carbs.getValue(it).first }
        assertEquals(tops.sorted(), tops, "date, stair word, prompt, plan, Eten, Gewicht in this order with the carb line: $carbs")
    }

    /**
     * V5-2: the note moved below Even checken, so the iPhone SE exception of ADR 0027 §6 (N2) no longer applies: the date and the stair
     * word stay above the tab bar and the answers keep their order. (Whether all four answers also fit on the SE is measured by the
     * `fold iPhone SE` line this test prints; the lead reads it.)
     */
    @Test
    fun `on iPhone SE the stair stays above the tab bar and the answers keep their order`() {
        val m = measure(iphoneSE)
        val limit = iphoneSE.tabTop - 8f
        listOf(TodayTags.DATE, TodayTags.STAIR).forEach { tag ->
            assertTrue(m.getValue(tag).second <= limit, "iPhone SE: $tag ends at ${m.getValue(tag).second} pt, less than 8 pt above the tab bar top at ${iphoneSE.tabTop} pt")
        }
        val tops = answers.map { m.getValue(it).first }
        assertEquals(tops.sorted(), tops, "date, verdict, plan, readouts, prompt stay in this order: $m")
    }

    /**
     * The line breaks of every text a page drew: the list rows, headers, readouts and buttons tell [LocalTextLayoutProbe] (a tappable row
     * clears its children's semantics), the other texts are read from the semantics tree. Rendered at [width] pt at [a11y].
     */
    private fun lineBreaks(width: Int, a11y: PlatformA11y, content: @androidx.compose.runtime.Composable (AppHost) -> Unit, until: (AppHost) -> Boolean): List<Pair<String, List<String>>> {
        val found = java.util.Collections.synchronizedList(mutableListOf<Pair<String, TextLayoutResult>>())
        val out = mutableListOf<Pair<String, List<String>>>()
        runDesktopComposeUiTest(width, 760) {
            var host: AppHost? = null
            setContent {
                val scope = rememberCoroutineScope()
                val h = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", week = "adr20-status-early-watch", routes = mapOf("/api/food" to lunchOpen, "/api/coach/note" to note)))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                host = h
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(
                        LocalLang provides Lang.NL,
                        LocalNativeNav provides NativeNav({ _, _ -> }, {}),
                        LocalTextLayoutProbe provides { text, layout -> found += text to layout },
                    ) { content(h) }
                }
            }
            waitUntil(timeoutMillis = 10_000) { host?.let(until) == true }
            waitForIdle()
            val semantic = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { n ->
                val results = mutableListOf<TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                results.firstOrNull()?.let { r -> r.layoutInput.text.text to r }
            }
            // The last layout per text (a text is laid out again as data arrives).
            (synchronized(found) { found.toList() } + semantic).associate { it }.forEach { (text, r) ->
                // A line that ends at a typed line break keeps it ("Per week" / "dezelfde ..." under each other, D1): that is no break inside a word.
                val whole = r.layoutInput.text.text
                out += text to (0 until r.lineCount).map { i ->
                    val end = r.getLineEnd(i)
                    whole.substring(r.getLineStart(i), if (end < whole.length && whole[end] == '\n') end + 1 else end)
                }
            }
        }
        return out
    }

    /** A line that ends inside a word: its last character and the next line's first are both letters (no space, hyphen or soft hyphen). */
    private fun brokenWords(lines: List<String>): List<String> = lines.zipWithNext().mapNotNull { (a, b) ->
        val end = a.lastOrNull()
        val next = b.firstOrNull()
        if (end != null && next != null && end.isLetterOrDigit() && next.isLetterOrDigit()) "${a.takeLast(12)}|${b.take(12)}" else null
    }

    /**
     * Design pass S1 (lead ruling): at AX5 on a 393 pt iPhone no word breaks inside itself on Vandaag or the Gewicht page. The yardsticks
     * are the plan row's "Lunch · Pompoensoep" (346 pt at AX5) and the Gewicht page's "Streefgewicht" (323 pt): a grouped section draws
     * flat at an accessibility size and a row's › follows its last word, so both get the column's full 353 pt. (Skia, the text engine on
     * iOS and the JVM, does not hyphenate: `Hyphens.Auto` has no effect, so the width is the fix.)
     */
    @Test
    fun `at AX5 no word breaks inside itself on Vandaag or the Gewicht page`() {
        val today = lineBreaks(393, PlatformA11y.Ax5, { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        }) { h -> h.stores.food.row.state.value is LoadState.Data && h.stores.plan.thisWeek.state.value is LoadState.Data }
        val weight = lineBreaks(393, PlatformA11y.Ax5, { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, {}) }) { h ->
            (h.stores.coach.profile.state.value as? LoadState.Data)?.value != null && h.stores.plan.weight.state.value is LoadState.Data
        }
        assertTrue(today.any { (t, _) -> "Pompoensoep" in t }, "the yardstick plan row is on Vandaag: ${today.map { it.first }}")
        assertTrue(weight.any { (t, _) -> t == "Streefgewicht" }, "the yardstick row is on the Gewicht page: ${weight.map { it.first }}")
        val broken = (today + weight).flatMap { (t, lines) -> brokenWords(lines).map { "\"$t\": $it" } }
        assertTrue(broken.isEmpty(), "words broken inside at AX5: $broken")
    }

    @Test
    fun `at AX5 the four answers keep their order`() {
        val m = measure(iphone17, PlatformA11y.Ax5)
        val tops = (axDayOrder + TodayTags.NOTE).map { m.getValue(it).first }
        assertEquals(tops.sorted(), tops, "date, stair word, prompt, plan, Eten, Gewicht (stacked at AX), note in this order: $m")
        assertTrue(m.getValue(TodayTags.FOOD).second <= m.getValue(TodayTags.WEIGHT).first + 1f, "at AX5 the readouts stack: $m")
    }

    /**
     * D81 §4 (N4, N18): at AX5, on the iPhone 17 (393 pt) and at 320 pt, a line ends inside a word only at a curated split point (the
     * soft hyphen of [dev.opencoach.mobile.text.SoftHyphens]; the accepted fallback draws no "-", so the rule is the relaxed one of
     * polish-b1.md §8): Meldingen, Verloop › Overzicht, Dagdoel (ledger, key, end labels) and the food add panes.
     */
    @Test
    fun `at AX5 a word breaks only at a curated point on Meldingen Verloop Dagdoel and the food add panes`() {
        val broken = mutableListOf<String>()
        val seen = mutableListOf<String>()
        for (width in listOf(393, 320)) {
            val pages = mutableListOf<Pair<String, List<Pair<String, List<String>>>>>()
            fun page(name: String, content: @androidx.compose.runtime.Composable (AppHost) -> Unit, until: (AppHost) -> Boolean) {
                pages += name to try { lineBreaks(width, PlatformA11y.Ax5, content, until) } catch (e: Throwable) { throw AssertionError("$width $name: ${e.message}", e) }
            }
            page("Meldingen", { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) }) { h -> h.stores.notifications.settings.state.value is LoadState.Data }
            page("Verloop", { h -> VerloopScreen(h.stores.today, h.stores.api, regular = false, onSettings = {}, onOpenDay = {}) }) { h ->
                h.stores.today.status.state.value is LoadState.Data
            }
            page("Dagdoel", { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) }) { h ->
                h.stores.food.row.state.value is LoadState.Data && h.stores.food.history.state.value is LoadState.Data
            }
            for (method in AddMethod.entries) {
                page("Toevoegen ${method.name}", { h ->
                    androidx.compose.runtime.LaunchedEffect(h) { h.stores.foodAdd.open("2026-12-01"); h.stores.foodAdd.selectMethod(method) }
                    AddPanel(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), AddMode.ROOT)
                }) { h -> h.stores.foodAdd.method.value == method }
            }
            pages.forEach { (page, texts) ->
                seen += texts.map { it.first }
                texts.forEach { (t, lines) -> brokenWords(lines).forEach { broken += "$width $page \"$t\": $it" } }
            }
        }
        assertTrue(seen.any { "Trainingscijfers" in it || "binnengekomen" in it }, "Meldingen was drawn: ${seen.take(40)}")
        assertTrue(seen.any { "verbrand" in it }, "Dagdoel's key and end label were drawn")
        assertTrue(broken.isEmpty(), "words broken outside a curated point at AX5: $broken")
    }
}
