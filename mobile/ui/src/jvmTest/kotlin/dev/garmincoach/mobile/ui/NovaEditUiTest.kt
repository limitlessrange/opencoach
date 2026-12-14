package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.NovaDto
import dev.garmincoach.mobile.api.NovaSource
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.FoodEnv
import dev.garmincoach.mobile.state.FormRegistry
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.EntryEditorContent
import dev.garmincoach.mobile.ui.screens.food.EntryEditorScreen
import dev.garmincoach.mobile.ui.screens.food.FoodAddRoute
import dev.garmincoach.mobile.ui.screens.food.microsItemToggleTag
import dev.garmincoach.mobile.text.Nova
import dev.garmincoach.mobile.ui.screens.food.novaEditExplainTag
import dev.garmincoach.mobile.ui.screens.food.novaEditFromTag
import dev.garmincoach.mobile.ui.screens.food.novaEditLabelTag
import dev.garmincoach.mobile.ui.screens.food.novaEditMarkTag
import dev.garmincoach.mobile.ui.screens.food.novaExplainRowTag
import dev.garmincoach.mobile.ui.screens.settings.FixedMealTags
import dev.garmincoach.mobile.ui.theme.GcColors
import dev.garmincoach.mobile.ui.screens.food.novaEditOptionTag
import dev.garmincoach.mobile.ui.screens.food.novaEditTag
import dev.garmincoach.mobile.ui.screens.food.novaEditValueTag
import dev.garmincoach.mobile.ui.screens.food.novaEditToggleTag
import dev.garmincoach.mobile.ui.screens.food.novaEstimateChipTag
import dev.garmincoach.mobile.ui.screens.settings.FixedMealPage
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0042 section 8 (A1b): the NOVA control of the entry editor and of each fixed meal item (a labelled radio group of five, the stored source under it, the
 * explain disclosure), its place on the page, and the chip on the estimate confirm list. A snapshot only proves that these render; what they say and send is
 * [dev.garmincoach.mobile.NovaWriteTest] and [dev.garmincoach.mobile.NovaTest].
 */
@OptIn(ExperimentalTestApi::class)
class NovaEditUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val lunchId = "6f1c2d3e-0000-4000-8000-000000000002"
    private val nb = Char(0xA0)

    @Composable
    private fun Host(routes: Map<String, String>, a11y: PlatformA11y?, forms: FormRegistry? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-13" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}, forms)) { content(host) }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun androidx.compose.ui.test.ComposeUiTest.top(tag: String) = node(tag).boundsInRoot.top
    private fun androidx.compose.ui.test.ComposeUiTest.text(tag: String) =
        node(tag).config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
    private fun androidx.compose.ui.test.ComposeUiTest.selected(scope: String) =
        listOf<Int?>(1, 2, 3, 4, null).map { node(novaEditOptionTag(scope, it)).config.getOrNull(SemanticsProperties.Selected) }
    private fun androidx.compose.ui.test.ComposeUiTest.textTop(text: String) =
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }

    private val groups = listOf<Int?>(1, 2, 3, 4, null)

    private fun androidx.compose.ui.test.ComposeUiTest.entryEditor(fixture: String, id: Long, a11y: PlatformA11y?, held: Map<String, String> = emptyMap()): () -> EditForm? {
        var host: AppHost? = null
        setContent { Host(mapOf("/api/food" to fx(fixture)) + held, a11y) { h -> host = h; LaunchedEffect(h) { h.stores.food.open(null) }; EntryEditorScreen(h.stores.food, id, onClose = {}) } }
        waitUntil(timeoutMillis = 10_000) { has(novaEditTag("entry.$id")) }
        return { host?.stores?.food?.editor?.value }
    }

    // ---- the entry editor ----

    @Test
    fun `the control is a radio group of five with the stored group selected and a pick moves it`() = runDesktopComposeUiTest(393, 2400) {
        val form = entryEditor("adr42-food-day-partial", 51, null)
        assertEquals(listOf(true, false, false, false, false), selected("entry.51"), "the stored group 1 is the selected option")
        groups.forEach { g ->
            assertEquals(Role.RadioButton, node(novaEditOptionTag("entry.51", g)).config.getOrNull(SemanticsProperties.Role), "option $g is a radio button")
            assertTrue(node(novaEditOptionTag("entry.51", g)).boundsInRoot.height >= 44f, "option $g is at least 44 high")
        }
        assertEquals(listOf("1, Onbewerkt", "2, Keukeningrediënt", "3, Bewerkt", "4, Ultrabewerkt", "Onbekend"), groups.map {
            node(novaEditOptionTag("entry.51", it)).config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
        })
        onNodeWithTag(novaEditOptionTag("entry.51", 3), useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(listOf(false, false, true, false, false), selected("entry.51"), "the pick is selected, the old one is not")
        assertEquals(3, form()?.novaChoice?.value)
        assertTrue(has(novaEditOptionTag("entry.51", 3)), "the picked option keeps its node")
        onNodeWithTag(novaEditOptionTag("entry.51", null), useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(listOf(false, false, false, false, true), selected("entry.51"), "Onbekend is selected")
        assertNull(form()?.novaChoice?.value)
    }

    @Test
    fun `under the control the line names where the stored group came from`() {
        for ((id, line) in listOf(51L to "Van Open Food Facts", 55L to "Geschat", 52L to "Door jou gekozen")) {
            runDesktopComposeUiTest(393, 2400) {
                entryEditor("adr42-food-day-partial", id, null)
                assertEquals(line, text(novaEditFromTag("entry.$id")), "entry $id")
                assertTrue(top(novaEditFromTag("entry.$id")) > top(novaEditOptionTag("entry.$id", null)), "the line is under the options")
            }
        }
        runDesktopComposeUiTest(393, 2400) {
            entryEditor("adr42-food-day-partial", 54, null)
            assertTrue(!has(novaEditFromTag("entry.54")), "an entry without a group has no line")
            assertEquals(listOf(false, false, false, false, true), selected("entry.54"), "no group reads as Onbekend")
        }
    }

    @Test
    fun `the control sits after the nutrition fields and the slot picker and before the micros block at the default size and AX5`() {
        for ((a11y, h) in listOf(null to 3000, PlatformA11y.Ax5 to 14000)) {
            runDesktopComposeUiTest(393, h) {
                entryEditor("adr42-food-day-partial", 52, a11y)
                val fields = onAllNodes(androidx.compose.ui.test.hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNodes()
                assertTrue(fields.size >= 4, "name, amount, kcal and the macros are fields: ${fields.size}")
                val kcal = fields.maxOf { it.boundsInRoot.top }
                val slot = textTop(Lang.NL.food["food.slot.label"])
                assertTrue(kcal < top(novaEditTag("entry.52")), "$a11y: below the kcal field: kcal $kcal, control ${top(novaEditTag("entry.52"))}")
                assertTrue(slot < top(novaEditTag("entry.52")), "$a11y: below the slot picker: control ${top(novaEditTag("entry.52"))}, slot $slot")
            }
            runDesktopComposeUiTest(393, h) {
                entryEditor("adr41-food-day-partial", 52, a11y)
                val micros = microsItemToggleTag("entry.52")
                waitUntil(timeoutMillis = 10_000) { has(micros) }
                assertTrue(top(novaEditTag("entry.52")) < top(micros), "$a11y: the control comes before the micros block")
                assertTrue(top(novaEditToggleTag("entry.52")) < top(micros), "$a11y: so does its explain disclosure")
            }
        }
    }

    @Test
    fun `at AX5 every option is whole inside the page and the options are in order`() = runDesktopComposeUiTest(393, 14000) {
        entryEditor("adr42-food-day-partial", 52, PlatformA11y.Ax5)
        val nodes = groups.map { node(novaEditOptionTag("entry.52", it)).boundsInRoot }
        assertTrue(nodes.all { it.left >= 0f && it.right <= 393f }, "inside the page: $nodes")
        assertTrue(nodes.zipWithNext().all { (a, b) -> a.bottom <= b.top + 1f }, "one under the other, none over another: $nodes")
        assertTrue(nodes.all { it.height >= 44f })
    }

    @Test
    fun `the explain disclosure has a spoken state and opens on a tap`() = runDesktopComposeUiTest(393, 2600) {
        entryEditor("adr42-food-day-partial", 52, null)
        val toggle = novaEditToggleTag("entry.52")
        assertEquals("Wat zijn de NOVA-groepen?", node(toggle).config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""))
        assertEquals(Role.Button, node(toggle).config.getOrNull(SemanticsProperties.Role))
        val closed = node(toggle).config.getOrNull(SemanticsProperties.StateDescription)
        assertTrue(!has(novaEditExplainTag("entry.52")), "collapsed: the four groups are not there")
        onNodeWithTag(toggle, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(novaEditExplainTag("entry.52")) }
        assertTrue(node(toggle).config.getOrNull(SemanticsProperties.StateDescription) != closed, "the state changes with the tap")
    }

    @Test
    fun `an editor for a GARMIN entry has no control and one for another source has`() {
        val day = ApiJson.decodeFromString(FoodDay.serializer(), fx("adr42-food-day-partial"))
        val estimate = day.entries.first { it.id == 55L }
        for ((entry, expected) in listOf(estimate.copy(source = FoodSource.GARMIN) to false, estimate to true)) {
            runDesktopComposeUiTest(393, 2400) {
                setContent {
                    Host(mapOf("/api/food" to fx("adr42-food-day-partial")), null) { h ->
                        val scope = rememberCoroutineScope()
                        val form = remember { EditForm(FoodEnv(scope, GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing")), { Lang.NL }, { 720 }, { "2026-12-13" }), entry, {}, { _, _ -> }) }
                        EntryEditorContent(form, inline = false, onClose = {})
                    }
                }
                waitForIdle()
                assertEquals(expected, has(novaEditTag("entry.55")), "${entry.source}")
            }
        }
    }

    // ---- the fixed meal editor ----

    @Test
    fun `each fixed meal item has its control and a pick changes only that item`() = runDesktopComposeUiTest(393, 4200) {
        val stored = ApiJson.decodeFromString(CoachProfile.serializer(), fx("fixed-meals-profile"))
        val withNova = stored.copy(
            fixedMeals = stored.fixedMeals.map { m ->
                if (m.id != lunchId) m else m.copy(items = m.items.mapIndexed { i, it -> it.copy(nova = if (i == 0) NovaDto(3, NovaSource.OFF) else null) })
            },
        )
        val body = ApiJson.encodeToString(CoachProfile.serializer(), withNova)
        setContent { Host(mapOf("/api/coach/profile" to body), null) { h -> LaunchedEffect(h) { h.stores.coach.profile.reload() }; FixedMealPage(h.stores.coach, lunchId, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { has(novaEditTag("fixed.0")) }
        assertTrue(has(novaEditTag("fixed.1")), "the second item has one too")
        // N20: each item is one disclosure row; the group is behind it until it is opened.
        assertTrue(!has(novaEditOptionTag("fixed.0", 3)), "collapsed: no radio group")
        assertEquals(Role.Button, node(novaEditToggleTag("fixed.0")).config.getOrNull(SemanticsProperties.Role))
        assertEquals("ingeklapt", node(novaEditToggleTag("fixed.0")).config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals("NOVA-groep, 3, Bewerkt", node(novaEditToggleTag("fixed.0")).config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""))
        assertEquals("NOVA-groep, Onbekend", node(novaEditToggleTag("fixed.1")).config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""))
        assertTrue(node(novaEditToggleTag("fixed.0")).boundsInRoot.height >= 44f, "a 44 point target")
        assertTrue(onAllNodes(hasText("3${nb}·${nb}Bewerkt"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the row shows the chosen option")
        onNodeWithTag(novaEditToggleTag("fixed.0"), useUnmergedTree = true).performClick()
        onNodeWithTag(novaEditToggleTag("fixed.1"), useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals("uitgeklapt", node(novaEditToggleTag("fixed.0")).config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf(false, false, true, false, false), selected("fixed.0"))
        assertEquals(listOf(false, false, false, false, true), selected("fixed.1"), "an item without a group reads as Onbekend")
        assertEquals("Van Open Food Facts", text(novaEditFromTag("fixed.0")))
        assertTrue(!has(novaEditFromTag("fixed.1")))
        onNodeWithTag(novaEditOptionTag("fixed.1", 4), useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(listOf(false, false, false, true, false), selected("fixed.1"))
        assertEquals(listOf(false, false, true, false, false), selected("fixed.0"), "the other item is as it was")
        assertEquals("Door jou gekozen", text(novaEditFromTag("fixed.1")), "a pick is the person's own")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.fixedPage(a11y: PlatformA11y?, forms: FormRegistry? = null, held: Map<String, String> = emptyMap()) {
        val stored = ApiJson.decodeFromString(CoachProfile.serializer(), fx("fixed-meals-profile"))
        val withNova = stored.copy(
            fixedMeals = stored.fixedMeals.map { m ->
                if (m.id != lunchId) m else m.copy(items = m.items.mapIndexed { i, it -> it.copy(nova = if (i == 0) NovaDto(3, NovaSource.OFF) else null) })
            },
        )
        val body = ApiJson.encodeToString(CoachProfile.serializer(), withNova)
        setContent { Host(mapOf("/api/coach/profile" to body) + held, a11y, forms) { h -> LaunchedEffect(h) { h.stores.coach.profile.reload() }; FixedMealPage(h.stores.coach, lunchId, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { has(novaEditTag("fixed.0")) }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.assertRadiosDisabled(scope: String, picked: Int) {
        val accent = GcColors.Light.accentText.toArgb()
        for (g in groups) {
            assertTrue(node(novaEditOptionTag(scope, g)).config.contains(SemanticsProperties.Disabled), "option $g is disabled while the save is in flight")
        }
        assertEquals(0, pixels(novaEditMarkTag(scope, picked)).count { it == accent }, "the selected mark is dimmed: no exact accent pixel")
    }

    @Test
    fun `the radios are disabled while a save is in flight`() = runDesktopComposeUiTest(393, 2400) {
        val form = entryEditor("adr42-food-day-partial", 51, null, held = mapOf("PATCH /api/food/entries/51" to "HANG"))
        onNodeWithTag(novaEditOptionTag("entry.51", 3), useUnmergedTree = true).performClick()
        waitForIdle()
        val accent = GcColors.Light.accentText.toArgb()
        assertTrue(pixels(novaEditMarkTag("entry.51", 3)).count { it == accent } > 20, "before the save the picked mark is the full accent")
        assertTrue(groups.none { node(novaEditOptionTag("entry.51", it)).config.contains(SemanticsProperties.Disabled) }, "enabled before the save")
        form()?.save {}
        waitUntil(timeoutMillis = 10_000) { form()?.saving?.value == true }
        waitForIdle()
        assertRadiosDisabled("entry.51", 3)
    }

    @Test
    fun `the fixed meal radios are disabled while a save is in flight`() = runDesktopComposeUiTest(393, 4200) {
        val forms = FormRegistry()
        fixedPage(null, forms, held = mapOf("PUT /api/coach/profile" to "HANG"))
        onNodeWithTag(novaEditToggleTag("fixed.1"), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(novaEditOptionTag("fixed.1", 4)) }
        onNodeWithTag(novaEditOptionTag("fixed.1", 4), useUnmergedTree = true).performClick()
        waitForIdle()
        val accent = GcColors.Light.accentText.toArgb()
        assertTrue(pixels(novaEditMarkTag("fixed.1", 4)).count { it == accent } > 20, "before the save the picked mark is the full accent")
        forms.save {}
        waitUntil(timeoutMillis = 10_000) { forms.active.value?.saving?.value == true }
        waitForIdle()
        assertRadiosDisabled("fixed.1", 4)
    }

    @Test
    fun `the fixed meal editor says what the groups are once after the item list and before the total`() {
        for ((a11y, h) in listOf(null to 4200, PlatformA11y.Ax5 to 16000)) {
            runDesktopComposeUiTest(393, h) {
                fixedPage(a11y)
                assertEquals(1, onAllNodesWithTag(novaEditToggleTag("fixed"), useUnmergedTree = true).fetchSemanticsNodes().size, "$a11y: one explain disclosure on the page")
                val lastItem = top(FixedMealTags.ITEM_REMOVE_PREFIX + "1")
                assertTrue(top(novaEditTag("fixed.1")) < top(novaEditToggleTag("fixed")), "$a11y: after the last item's control")
                assertTrue(lastItem < top(novaEditToggleTag("fixed")), "$a11y: after the item list: item $lastItem, explain ${top(novaEditToggleTag("fixed"))}")
                assertTrue(top(novaEditToggleTag("fixed")) < top(FixedMealTags.ITEMS_TOTAL), "$a11y: before the total line")
                onNodeWithTag(novaEditToggleTag("fixed"), useUnmergedTree = true).performClick()
                waitUntil(timeoutMillis = 10_000) { has(novaEditExplainTag("fixed")) }
                assertTrue(!has(novaEditExplainTag("fixed.0")) && !has(novaEditToggleTag("fixed.0") + ".explain"), "$a11y: an item's row has no explain text of its own")
                assertTrue(node(novaEditToggleTag("fixed")).boundsInRoot.left >= 16f, "$a11y: indented with the fields")
            }
        }
    }

    @Test
    fun `the entry editor indents the explain disclosure with the field at the default size and AX5`() {
        for ((a11y, h) in listOf(null to 3000, PlatformA11y.Ax5 to 14000)) {
            runDesktopComposeUiTest(393, h) {
                entryEditor("adr42-food-day-partial", 51, a11y)
                val inset = node(novaEditFromTag("entry.51")).boundsInRoot.left
                assertTrue(inset >= 16f, "$a11y: the from line is inset: $inset")
                assertEquals(inset, node(novaEditToggleTag("entry.51")).boundsInRoot.left, "$a11y: the explain row starts where the field's text does")
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.pixels(tag: String): IntArray {
        val img = onNodeWithTag(tag, useUnmergedTree = true).captureToImage()
        return IntArray(img.width * img.height).also { img.readPixels(it) }
    }

    @Test
    fun `the selected mark is the selection accent and an unselected ring is ink3 for every group`() = runDesktopComposeUiTest(393, 2400) {
        entryEditor("adr42-food-day-partial", 51, null)
        val accent = GcColors.Light.accentText.toArgb()
        val ink3 = GcColors.Light.ink3.toArgb()
        assertTrue(pixels(novaEditMarkTag("entry.51", 1)).count { it == accent } > 20, "the selected group has an accent dot and ring")
        assertEquals(0, pixels(novaEditMarkTag("entry.51", 1)).count { it == ink3 }, "the selected ring is not ink3")
        for (g in listOf<Int?>(2, 3, 4, null)) {
            assertEquals(0, pixels(novaEditMarkTag("entry.51", g)).count { it == accent }, "group $g is not selected: no accent")
            assertTrue(pixels(novaEditMarkTag("entry.51", g)).count { it == ink3 } > 20, "group $g has an ink3 ring")
        }
        onNodeWithTag(novaEditOptionTag("entry.51", 4), useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(pixels(novaEditMarkTag("entry.51", 4)).count { it == accent } > 20, "a pick moves the accent: no colour per group")
        assertEquals(0, pixels(novaEditMarkTag("entry.51", 1)).count { it == accent })
    }

    /** The lines of [node]'s text that end inside a word of the NOVA families (a break without a space, soft hyphen or hyphen), as shown. */
    private fun androidx.compose.ui.test.ComposeUiTest.midWordBreaks(node: androidx.compose.ui.semantics.SemanticsNode, families: List<String> = listOf("onbe", "ultra", "keuken")): List<String> {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue(action != null && action(results) && results.isNotEmpty(), "the node has a text layout")
        val layout = results.first()
        val text = layout.layoutInput.text.text
        return (0 until layout.lineCount - 1).mapNotNull { i ->
            val end = layout.getLineEnd(i, visibleEnd = false)
            if (end !in 1 until text.length || !text[end - 1].isLetter() || !text[end].isLetter()) return@mapNotNull null
            // letters on both sides of the break, no space, no soft hyphen: it breaks inside this word
            val word = text.substring(0, end).takeLastWhile { it.isLetter() } + text.substring(end).takeWhile { it.isLetter() }
            if (families.isEmpty() || families.any { word.lowercase().startsWith(it) }) word else null
        }
    }

    @Test
    fun `at AX5 the fixed meal row shows its value under the label and never breaks a word`() = runDesktopComposeUiTest(393, 16000) {
        fixedPage(PlatformA11y.Ax5)
        for (i in 0..1) {
            val value = node(novaEditValueTag("fixed.$i"))
            assertEquals(emptyList(), midWordBreaks(value, families = emptyList()), "item $i: the value breaks at spaces only")
            assertTrue(value.boundsInRoot.left < 100f, "item $i: the value starts at the label's side, not squeezed to the end: ${value.boundsInRoot}")
        }
    }

    @Test
    fun `at AX5 the option labels and the explain rows never break inside onbewerkt ultrabewerkt or keukeningredient`() = ax5Breaks(393)

    /** The laid-out text of [node] as the Text got it (with the soft hyphens the break helper inserted) and how many lines it took. */
    private fun androidx.compose.ui.test.ComposeUiTest.laidOut(node: androidx.compose.ui.semantics.SemanticsNode): Pair<String, Int> {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue(action != null && action(results) && results.isNotEmpty(), "the node has a text layout")
        return results.first().layoutInput.text.text to results.first().lineCount
    }

    private fun ax5Breaks(width: Int) {
        runDesktopComposeUiTest(width, 14000) {
            entryEditor("adr42-food-day-partial", 52, PlatformA11y.Ax5)
            val shy = Char(0xAD)
            val inserted = mutableListOf<String>()
            val labels = (1..4).map { g -> g to node(novaEditLabelTag("entry.52", g)) }
            for ((g, n) in labels) {
                val (text, lines) = laidOut(n)
                inserted += "option $g: ${shy in text} ($lines lines)"
            }
            onNodeWithTag(novaEditToggleTag("entry.52"), useUnmergedTree = true).performClick()
            waitUntil(timeoutMillis = 10_000) { has(novaExplainRowTag(novaEditExplainTag("entry.52"), 0)) }
            val rows = (0..3).map { i -> i to node(novaExplainRowTag(novaEditExplainTag("entry.52"), i)) }
            for ((i, n) in rows) {
                val (text, lines) = laidOut(n)
                inserted += "row $i: ${shy in text} ($lines lines)"
            }
            println("SHY inserted at width $width and AX5: $inserted")
            // A precondition first: the guarded texts hold a soft hyphen and wrap, else "no mid-word break" holds for any text (it never has to break).
            val keuken = laidOut(labels.single { it.first == 2 }.second)
            assertTrue(shy in keuken.first && keuken.second > 1, "option 2 holds a soft hyphen and wraps: $inserted")
            // Row 3 ("4 Ultrabewerkt: ..."): at 393 x AX5 its first word fits its line whole, so no point is inserted (measured below); a point is
            // needed only where a word is wider than the line, so this row asserts that it wraps and that its first word is whole on line 0.
            val ultraNode = rows.single { it.first == 3 }.second
            val ultra = laidOut(ultraNode)
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            checkNotNull(ultraNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action)(results)
            val firstLine = ultra.first.substring(0, results.first().getLineEnd(0, visibleEnd = true))
            println("SHY row 3 at width $width: node width ${ultraNode.boundsInRoot.width}px, line 0 = '$firstLine'")
            assertTrue(ultra.second > 1 && (shy in ultra.first || "Ultrabewerkt" in firstLine), "explain row 3 wraps and its first word is whole or holds a soft hyphen: $inserted, line 0 '$firstLine'")
            for ((g, n) in labels) assertEquals(emptyList(), midWordBreaks(n), "option $g")
            for ((i, n) in rows) assertEquals(emptyList(), midWordBreaks(n), "explain row $i")
        }
    }

    @Test
    fun `at AX5 the radio mark sits at the first line of its label`() = runDesktopComposeUiTest(393, 14000) {
        entryEditor("adr42-food-day-partial", 52, PlatformA11y.Ax5)
        for (g in 1..4) {
            val label = node(novaEditLabelTag("entry.52", g))
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            label.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.first()
            val firstLineMid = label.boundsInRoot.top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
            val mark = node(novaEditMarkTag("entry.52", g)).boundsInRoot
            assertTrue(kotlin.math.abs(mark.center.y - firstLineMid) <= 6f, "option $g: mark ${mark.center.y}, first line ${firstLineMid}, lines ${layout.lineCount}")
        }
    }

    // ---- the estimate confirm list ----

    @Test
    fun `the estimate confirm list shows a chip per item with a group and keeps it while Aanpassen is open`() = runDesktopComposeUiTest(393, 3600) {
        var host: AppHost? = null
        setContent {
            Host(mapOf("POST /api/food/estimate" to fx("adr42-estimate-photo")), null) { h ->
                host = h
                LaunchedEffect(h) { h.stores.food.open(null) }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-13", step = true)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host != null }
        val add = checkNotNull(host).stores.foodAdd
        add.setEstimateText("een cola en zalm met aardappelen")
        add.submitEstimate()
        waitUntil(timeoutMillis = 10_000) { add.step.value is AddStep.Estimate }
        val form = (add.step.value as AddStep.Estimate).form
        val keys = form.drafts.value.map { it.key }
        waitUntil(timeoutMillis = 10_000) { has(novaEstimateChipTag(keys[0])) }
        assertEquals("NOVA${nb}4", text(novaEstimateChipTag(keys[0])), "an OFF group has no plus-minus")
        assertEquals("±${nb}NOVA${nb}1", text(novaEstimateChipTag(keys[1])), "the model's estimate says so in text")
        assertTrue(!has(novaEstimateChipTag(keys[2])), "an item without a group has no chip")
        form.drafts.value[1].editing.value = true
        waitForIdle()
        assertTrue(has(novaEstimateChipTag(keys[1])), "Aanpassen keeps the chip")
        assertTrue(top(novaEstimateChipTag(keys[0])) < top(novaEstimateChipTag(keys[1])), "the chips follow the items' order")
    }

    @Test
    fun `the estimate chip ends the note line and drops under it at AX5`() {
        for ((a11y, h, inline) in listOf(Triple(null, 3600, true), Triple(PlatformA11y.Ax5, 9000, false))) {
            runDesktopComposeUiTest(393, h) {
                var host: AppHost? = null
                setContent {
                    Host(mapOf("POST /api/food/estimate" to fx("adr42-estimate-photo")), a11y) { h2 ->
                        host = h2
                        LaunchedEffect(h2) { h2.stores.food.open(null) }
                        FoodAddRoute(h2.stores.foodAdd, h2.stores.food, AddHooks({}, {}), "2026-12-13", step = true)
                    }
                }
                waitUntil(timeoutMillis = 10_000) { host != null }
                val add = checkNotNull(host).stores.foodAdd
                add.setEstimateText("een cola en zalm met aardappelen")
                add.submitEstimate()
                waitUntil(timeoutMillis = 10_000) { add.step.value is AddStep.Estimate }
                val d = (add.step.value as AddStep.Estimate).form.drafts.value.first { it.counted == null && Nova.chipOf(it.current().nova, Lang.NL) != null }
                waitUntil(timeoutMillis = 10_000) { has(novaEstimateChipTag(d.key)) }
                val note = onAllNodes(hasText(dev.garmincoach.mobile.text.FoodText.estimateItemLine(d.current(), Lang.NL), substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
                val chip = node(novaEstimateChipTag(d.key)).boundsInRoot
                if (inline) assertTrue(chip.top < note.bottom && chip.left >= note.right - 1f, "$a11y: the chip sits on the note's line, after it: note $note, chip $chip")
                else assertTrue(chip.top >= note.bottom - 1f, "$a11y: the chip drops under the note: note $note, chip $chip")
            }
        }
    }
}
