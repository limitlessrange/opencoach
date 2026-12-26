package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.screens.insights.EffectMeta
import dev.opencoach.mobile.api.StrengthExercise
import dev.opencoach.mobile.api.StrengthTrend
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.ui.screens.food.PickRow
import dev.opencoach.mobile.ui.screens.strength.ExerciseRow
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import androidx.compose.ui.text.rememberTextMeasurer
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fix round F of #327 / #323: what the design re-check left (system.md 15.2). */
@OptIn(ExperimentalTestApi::class)
class FixRoundFUiTest {
    private val joiner = TextFit.JOINER.single()

    private fun run(width: Int, a11y: PlatformA11y?, body: @Composable () -> Unit, check: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 4000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { Column { body() } }
                }
            }
            waitForIdle()
            check()
        }

    private fun layoutOf(n: SemanticsNode): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first()
    }

    private fun lines(r: TextLayoutResult): List<String> = (0 until r.lineCount).map { r.layoutInput.text.text.substring(r.getLineStart(it), r.getLineEnd(it)) }

    private fun ComposeUiTest.textNode(spoken: String): SemanticsNode {
        fun find(n: SemanticsNode): SemanticsNode? =
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == spoken } == true && n.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null) n
            else n.children.firstNotNullOfOrNull { find(it) }
        return checkNotNull(find(onRoot(useUnmergedTree = true).fetchSemanticsNode())) { "no text $spoken" }
    }

    private fun sinceDot(line: String) = line.trimStart(' ', TextFit.NBSP, joiner, '\n')

    /**
     * The drawn layout of [spoken]: no line starts with "·", nothing is cut (no drawn hyphen, every word whole), the spoken text is the original.
     * Returns the drawn text.
     */
    private fun ComposeUiTest.assertDotsOk(spoken: String, where: String): String {
        val n = textNode(spoken)
        assertEquals(spoken, n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }, "spoken text equal $where")
        return assertDotsOk(spoken, layoutOf(n), where)
    }

    private fun assertDotsOk(spoken: String, r: TextLayoutResult, where: String): String {
        val ls = lines(r)
        assertTrue(ls.none { sinceDot(it).startsWith("·") }, "a line starts with the dot $where: $ls")
        val drawn = r.layoutInput.text.text
        assertTrue(!drawn.contains(TextFit.DRAWN), "a word is cut $where: $ls")
        ls.zipWithNext().forEach { (a, b) -> assertTrue(!(a.last().isLetterOrDigit() && b.first().isLetterOrDigit()), "a line ends inside a word $where: $ls") }
        val plain = drawn.replace(joiner.toString(), "").replace(TextFit.NBSP, ' ').replace('\n', ' ')
        spoken.split(' ').filter { it != "·" }.forEach { w -> assertTrue(plain.contains(w), "the word $w is whole $where: $ls") }
        return drawn
    }

    private fun exercise(sessions: Int) = StrengthExercise(
        exerciseKey = "bench-press", exerciseName = "Bankdrukken", sessions = sessions, lastDate = "2026-12-01", topKg = 62.5, trend = StrengthTrend.UP,
    )

    private val meta = "12 trainingen · laatst 1 dec · gaat omhoog"

    private fun dropped(drawn: String) = drawn.contains("\n$joiner$joiner")

    private fun productRow(second: String): @Composable () -> Unit = { PickRow("Halfvolle melk", second, "x") {} }

    @Test
    fun `F1 at 320 AX5 no line of an exercise row or a product row starts with the dot, nothing is cut, the spoken text is the original`() {
        // "Zuivelhoeve ·" fits its line at 320: the dot stays, after its word.
        val product = "Zuivelhoeve · 200 ml · 62 kcal"
        run(320, PlatformA11y.Ax5, productRow(product)) { assertTrue(!dropped(assertDotsOk(product, "product 320"))) }
        run(320, PlatformA11y.Ax5, { ExerciseRow(exercise(12)) {} }) { assertDotsOk(meta, "exercise 320") }
        // A brand whose word fits and whose "word ·" does not: the dot is not drawn and the line breaks after the word.
        val wide = "Boerenzuivelhoeve · 200 ml · 62 kcal"
        run(320, PlatformA11y.Ax5, productRow(wide)) {
            val drawn = assertDotsOk(wide, "wide product 320")
            assertTrue(dropped(drawn), "the dot behind the word that fills the line is dropped: ${drawn.replace(joiner, '^')}")
            assertEquals("Boerenzuivelhoeve\n$joiner${joiner}200 ml · 62 kcal", drawn.replace(TextFit.NBSP, ' '))
        }
    }

    @Test
    fun `F1 on every width an exercise row and a product row start no line with the dot and drop it where the word fills the line`() {
        var droppedAny = false
        for (w in 240..330 step 3) {
            run(w, PlatformA11y.Ax5, { ExerciseRow(exercise(12)) {} }) { droppedAny = dropped(assertDotsOk(meta, "exercise $w")) || droppedAny }
        }
        assertTrue(droppedAny, "some width drops the dot in the exercise row, or the sweep proves nothing")
        droppedAny = false
        val product = "Zuivelhoeve · 200 ml · 62 kcal"
        for (w in 190..330 step 3) run(w, PlatformA11y.Ax5, productRow(product)) { droppedAny = dropped(assertDotsOk(product, "product $w")) || droppedAny }
        assertTrue(droppedAny, "some width drops the dot in the product row, or the sweep proves nothing")
    }

    @Test
    fun `F1 at xxxl no line starts with the dot either and the default size is the text as it was`() {
        val product = "Zuivelhoeve · 200 ml · 62 kcal"
        for (w in 150..330 step 3) run(w, XxxLarge, productRow(product)) { assertDotsOk(product, "xxxl $w") }
        run(320, null, productRow(product)) {
            val n = textNode(product)
            assertEquals(product, layoutOf(n).layoutInput.text.text, "the default size draws the typed text")
        }
    }

    @Test
    fun `F1 a word that is itself cut keeps its dot behind its last piece`() {
        val product = "Zuivelhoeve · 200 ml · 62 kcal"
        run(130, PlatformA11y.Ax5, productRow(product)) {
            val r = layoutOf(textNode(product))
            val ls = lines(r)
            assertTrue(ls.none { sinceDot(it).startsWith("·") }, "$ls")
            val drawn = r.layoutInput.text.text
            assertTrue(drawn.contains(TextFit.DRAWN), "the word is cut here: ${ls}")
            assertTrue(Regex("\\p{L}+ ·").containsMatchIn(drawn.replace(TextFit.DRAWN, "").replace(joiner.toString(), "")), "the dot stands behind the last piece: $ls")
            assertTrue(!dropped(drawn), "no dot is dropped here: $ls")
        }
    }

    private fun card() = WhatWorksText.build(
        ApiJson.decodeFromString(InsightsResponse.serializer(), CheckinHarness.read("insights")),
        ApiJson.decodeFromString(Home.serializer(), CheckinHarness.read("home")).painPatterns, Lang.NL,
    ).ranked.first { it.clear }

    @Test
    fun `F10 at xxxl the meta line of an effect is one text and no drawn line starts with the dot, at the default it is parts in a flow`() {
        val e = card()
        val spoken = (listOf(e.sizeWord) + listOfNotNull(e.valenceWord, e.countText, e.consistencyText)).joinToString(" · ")
        for (w in 150..393 step 7) {
            var laid: TextLayoutResult? = null
            run(w, XxxLarge, { CompositionLocalProvider(LocalTextLayoutProbe provides { s, r -> if (s == spoken) laid = r }) { EffectMeta(e) } }) {
                assertDotsOk(spoken, checkNotNull(laid) { "the meta line was laid out at $w" }, "effect meta xxxl $w")
            }
        }
        run(393, null, { EffectMeta(e) }) {
            val drawn = collectTexts(onRoot(useUnmergedTree = true).fetchSemanticsNode())
            assertTrue(drawn.any { it.startsWith("· ") }, "at the default size each part carries its own dot: $drawn")
            assertTrue(drawn.none { it == spoken }, "and is no single text: $drawn")
        }
    }

    private fun collectTexts(n: SemanticsNode): List<String> =
        (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + n.children.flatMap { collectTexts(it) }

    // ---- F2: the check-in line's failed save, as the one part of FailedRetry ----

    @Test
    fun `F2 at AX5 a failed check-in save has Opnieuw under the words at their left edge, with no dot`() {
        val put = "PUT /api/checkin/today"
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 2400) {
            setContent { CheckinHarness.Today(CheckinHarness.noSpots(CheckinHarness.read("status")), mutableMapOf(put to """500 {"code":"INTERNAL"}"""), mutableListOf(), a11y = PlatformA11y.Ax5) }
            with(CheckinHarness) {
                ready()
                tap(energyWord("Moe"))
                waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "‘Moe’ is niet opgeslagen" }
                val words = tagged(TodayTags.CHECK_STATUS).single()
                val retry = tagged(TodayTags.CHECK_STATUS + ".retry").single()
                assertTrue(retry.positionInRoot.y >= words.positionInRoot.y + words.size.height - 1f, "$w: Opnieuw under the words")
                // The drawn word of the button, not its 44 pt target (which reaches 10 to the left of it).
                val word = onAllNodes(androidx.compose.ui.test.hasText("Opnieuw"), useUnmergedTree = true).fetchSemanticsNodes().single()
                assertEquals(words.positionInRoot.x, word.positionInRoot.x, 0.5f, "$w: one left edge")
            }
        }
    }

    // ---- F3: "Garmin koppelen" on an Energie screen uses the Energie text role ----

    private val fixtures = java.io.File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fixture(name: String) = java.io.File(fixtures, "$name.json").readText()

    /** The layouts the app's list rows report (`LocalTextLayoutProbe`), by their text. */
    private val probed = mutableMapOf<String, TextLayoutResult>()

    private fun ComposeUiTest.energyApp(routes: Map<String, String>, a11y: PlatformA11y?) {
        probed.clear()
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = dev.opencoach.mobile.settings.AppSettings(
            dev.opencoach.mobile.settings.InMemoryStore(mapOf(dev.opencoach.mobile.settings.AppSettings.SERVER_URL to "http://fixtures", dev.opencoach.mobile.settings.AppSettings.LANG to "nl", dev.opencoach.mobile.settings.AppSettings.INITIAL_TAB to "energy")),
        )
        val api = dev.opencoach.mobile.api.OpenCoachApi("http://fixtures", dev.opencoach.mobile.ui.snapshot.Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val host = androidx.compose.runtime.remember {
                AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            CompositionLocalProvider(LocalTextLayoutProbe provides { s, r -> probed[s] = r }) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-01" })
            }
        }
    }

    @Test
    fun `F3 at AX5 Garmin koppelen on Energie is drawn in the size of the Energie text beside it`() {
        val functions = fixture("adr33-functions-all-on").let { all ->
            all.replace("\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }", "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }")
        }
        val routes = mapOf("/api/functions" to functions, "/api/energy/day" to fixture("adr35-battery-day-no-garmin"), "/api/energy/categories" to fixture("adr34-energy-categories"))
        val connect = Lang.NL.energy["energy.noGarmin.connect"]
        val explain = dev.opencoach.mobile.text.EnergyText.noGarmin(Lang.NL)
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 4000) {
            energyApp(routes, PlatformA11y.Ax5)
            waitUntil(timeoutMillis = 10_000) { onAllNodes(androidx.compose.ui.test.hasTestTag(dev.opencoach.mobile.ui.screens.energy.DayTags.CONNECT_GARMIN), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            val row = checkNotNull(probed[connect]) { "$w: the connect row reported its layout" }.layoutInput.style.fontSize.value
            val beside = layoutOf(textNode(explain)).layoutInput.style.fontSize.value
            assertEquals(beside, row, "$w: the connect row has the size of the Energie text beside it")
        }
    }

    // ---- F6: the plain word of a pair is no larger than the verb in its shape ----

    private fun sizeOfText(text: String): ComposeUiTest.() -> Float = { layoutOf(textNode(text)).layoutInput.style.fontSize.value }

    @Test
    fun `F6 Annuleren of a confirm card is at most button at AX5 on both phones and is body at the default size`() {
        for (w in listOf(320, 393)) {
            var limit = 0f
            var size = 0f
            run(w, PlatformA11y.Ax5, { limit = Gc.type.button.fontSize.value; dev.opencoach.mobile.ui.screens.settings.ConfirmActions("Verwijderen", {}, {}) }) { size = sizeOfText("Annuleren")() }
            assertTrue(size <= limit, "$w: Annuleren $size over button $limit")
        }
        var body = 0f
        var size = 0f
        run(393, null, { body = Gc.type.body.fontSize.value; dev.opencoach.mobile.ui.screens.settings.ConfirmActions("Verwijderen", {}, {}) }) { size = sizeOfText("Annuleren")() }
        assertEquals(body, size, "the default size is untouched")
    }

    @Test
    fun `F6 Niet gegeten is at most button at AX5 and is the usual verb at the default size`() {
        val routes = mutableMapOf("/api/food" to fixture("food-planned-skipped"), "/api/food?date=2026-11-30" to fixture("food-same-yesterday"))
        for ((a11y, w) in listOf(PlatformA11y.Ax5 to 320, PlatformA11y.Ax5 to 393, null to 393)) runDesktopComposeUiTest(w, 2400) {
            var button = 0f
            var subhead = 0f
            setContent {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val host = androidx.compose.runtime.remember {
                    val settings = dev.opencoach.mobile.settings.AppSettings(
                        dev.opencoach.mobile.settings.InMemoryStore(mapOf(dev.opencoach.mobile.settings.AppSettings.SERVER_URL to "http://fixtures", dev.opencoach.mobile.settings.AppSettings.LANG to "nl")),
                    )
                    val api = dev.opencoach.mobile.api.OpenCoachApi("http://fixtures", dev.opencoach.mobile.ui.snapshot.Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 7 * 60 + 40 })
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                        button = Gc.type.button.fontSize.value
                        subhead = Gc.type.subhead.fontSize.value
                        dev.opencoach.mobile.ui.screens.food.FoodDayScreen(host.stores.food, host.stores.foodAdd, dev.opencoach.mobile.ui.screens.food.FoodNav({}, {}, {}, {}, dev.opencoach.mobile.ui.screens.food.AddHooks({}, {})), null)
                    }
                }
            }
            val tag = dev.opencoach.mobile.ui.screens.food.plannedSkipTag("p:41")
            waitUntil(timeoutMillis = 10_000) { onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            fun below(n: SemanticsNode): SemanticsNode? =
                if (n.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null) n else n.children.firstNotNullOfOrNull { below(it) }
            val words = checkNotNull(below(onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().first())) { "the words of the link" }
            val size = layoutOf(words).layoutInput.style.fontSize.value
            if (a11y != null) assertTrue(size <= button, "$w: Niet gegeten $size over button $button")
            else assertEquals(subhead, size, "the default size is untouched")
        }
    }

    @Test
    fun `F1 the word joiner draws nothing and takes no width`() {
        var widths = emptyList<Float>()
        run(320, PlatformA11y.Ax5, {
            val m = rememberTextMeasurer()
            val style = Gc.type.footnote
            widths = listOf("200 ml", "$joiner$joiner" + "200 ml", "200 ml$joiner", "$joiner$joiner").map { m.measure(it, style, softWrap = false).size.width.toFloat() }
        }) {
            assertEquals(widths[0], widths[1], "two joiners in front add no width")
            assertEquals(widths[0], widths[2], "a joiner behind adds no width")
            assertEquals(0f, widths[3], "two joiners alone are no width at all")
        }
    }
}
