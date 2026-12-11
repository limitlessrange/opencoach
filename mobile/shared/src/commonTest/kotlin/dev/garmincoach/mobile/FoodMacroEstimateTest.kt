package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F32 (D96): "Laat de coach schatten" in the editor of a QUICK or ESTIMATE item with unknown macros; nothing is stored before Opslaan. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodMacroEstimateTest {
    private val nl = Lang.NL
    private val route = "POST /api/food/entries/29/estimate-macros"

    /** The contract day with the QUICK entry 29 named ("Biertje", 215 kcal, no macros) and the ESTIMATE entry 25 without protein. */
    private fun day(): String {
        val d = foodDay()
        val entries = d.entries.map {
            when (it.id) {
                29L -> it.copy(name = "Biertje", kcal = 215.0)
                25L -> it.copy(proteinG = null)
                else -> it
            }
        }
        return ApiJson.encodeToString(FoodDay.serializer(), d.copy(entries = entries))
    }

    private class Rig(val backend: FoodBackend, val food: FoodStore)

    private fun TestScope.rig(overrides: Map<String, Answer> = mapOf(route to Answer(body = Fixtures.adr22MacroEstimate)), describing: Boolean = true): Rig {
        val backend = FoodBackend(overrides.toMutableMap(), day())
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        FoodAddStore(env, food, FakeScanner(), { describing }, { "Google Gemini" }, { describing })
        food.open(null)
        advanceUntilIdle()
        return Rig(backend, food)
    }

    private fun Rig.editor(id: Long): EditForm {
        food.closeEditor()
        assertTrue(food.openEditor(id))
        return assertNotNull(food.editor.value)
    }

    private fun Rig.patches() = backend.server.seen.filter { it.method == "PATCH" }

    @Test
    fun `the link shows only for an eligible entry with describing available`() = runTest {
        val r = rig()
        assertTrue(r.editor(29).macroLinkShown(), "a QUICK entry with a name and unknown macros")
        assertTrue(r.editor(25).macroLinkShown(), "an ESTIMATE entry with protein unknown")
        assertFalse(r.editor(21).macroLinkShown(), "an Open Food Facts entry keeps the product's values")
        assertFalse(r.editor(23).macroLinkShown(), "an ESTIMATE entry with every macro known")
        assertFalse(rig(describing = false).editor(29).macroLinkShown(), "describing is not available")
        assertFalse(r.editor(26).estimable, "a recipe entry")
    }

    @Test
    fun `an ESTIMATE entry with a blank name has no link either`() = runTest {
        val d = foodDay()
        val blank = ApiJson.encodeToString(FoodDay.serializer(), d.copy(entries = d.entries.map { if (it.id == 25L) it.copy(name = "  ") else it }))
        val backend = FoodBackend(day = blank)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" }, { true })
        food.open(null)
        advanceUntilIdle()
        assertTrue(food.openEditor(25))
        val form = assertNotNull(food.editor.value)
        assertEquals(FoodSource.ESTIMATE, form.entry.source)
        assertFalse(form.estimable)
        assertFalse(form.macroLinkShown())
    }

    @Test
    fun `an answer with alcoholG null fills the named fields and keeps the alcohol field away`() = runTest {
        val form = rig(mapOf(route to Answer(body = Fixtures.adr22MacroEstimateNull))).editor(29)
        form.estimateMacros()
        advanceUntilIdle()
        assertEquals(FoodText.field(1.6, nl), form.fields.protein.value)
        assertEquals("", form.fields.alcohol.value)
        assertFalse(form.fields.alcoholShown)
        assertTrue(form.macroFilled.value)
    }

    @Test
    fun `the feel card decodes as a generic card with its title line and two buttons`() {
        val messages = ApiJson.decodeFromString(dev.garmincoach.mobile.api.CoachMessages.serializer(), Fixtures.coachFeelMessages)
        val action = messages.messages.mapNotNull { it.actions.firstOrNull() }.single()
        assertEquals("FEEL", action.kind)
        assertEquals(dev.garmincoach.mobile.api.ActionStatus.OPEN, action.status)
        assertEquals("Hoe ging het? · Hardlopen, gisteren", action.title)
        assertEquals(listOf("Ging goed"), action.lines)
        assertEquals("Opslaan", action.confirmLabel)
        assertEquals("Niet nu", action.dismissLabel)
        assertEquals(listOf("today"), action.refresh)
    }

    @Test
    fun `a QUICK entry without a name has no link`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodDay)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" }, { true })
        food.open(null)
        advanceUntilIdle()
        assertTrue(food.openEditor(29))
        assertEquals(FoodSource.QUICK, assertNotNull(food.editor.value).entry.source)
        assertFalse(assertNotNull(food.editor.value).macroLinkShown())
    }

    @Test
    fun `a tap fills only the empty fields named in filled and shows the estimated line`() = runTest {
        val r = rig(mapOf(route to Answer(body = """{"proteinG":1.6,"carbsG":17.9,"fatG":0.0,"alcoholG":19.8,"filled":["proteinG","alcoholG"]}""")))
        val form = r.editor(29)
        assertFalse(form.dirty.value)
        form.estimateMacros()
        assertTrue(form.macroBusy.value)
        advanceUntilIdle()
        val post = r.backend.server.seen.single { "${it.method} ${it.path}" == route }
        assertEquals("nl", post.obj().str("language"))
        assertEquals(60_000L, post.requestTimeoutMs, "the estimate timeout")
        assertEquals(FoodText.field(1.6, nl), form.fields.protein.value)
        assertEquals(FoodText.field(19.8, nl), form.fields.alcohol.value)
        assertEquals("", form.fields.carbs.value, "carbs were not in filled")
        assertEquals("", form.fields.fat.value)
        assertTrue(form.fields.alcoholShown, "the alcohol field appears when the coach supplied alcohol")
        assertTrue(form.macroFilled.value)
        assertFalse(form.macroLink.value, "the link is gone for this editor session")
        assertFalse(form.macroBusy.value)
        assertTrue(form.dirty.value)
        assertTrue(r.patches().isEmpty(), "nothing is stored before Opslaan")
    }

    @Test
    fun `Opslaan after a fill sends kcal and all macros together`() = runTest {
        val r = rig()
        val form = r.editor(29)
        form.estimateMacros()
        advanceUntilIdle()
        form.save {}
        advanceUntilIdle()
        val body = r.patches().single().obj()
        assertEquals(215.0, body.num("kcal"))
        assertEquals(1.6, body.num("proteinG"))
        assertEquals(17.9, body.num("carbsG"))
        assertEquals(0.0, body.num("fatG"))
        assertEquals(19.8, body.num("alcoholG"))
    }

    @Test
    fun `a field typed in before the answer keeps the typed value`() = runTest {
        val r = rig()
        val form = r.editor(29)
        form.estimateMacros()
        form.fields.protein.value = "9"
        form.touched()
        advanceUntilIdle()
        assertEquals("9", form.fields.protein.value)
        assertEquals(FoodText.field(17.9, nl), form.fields.carbs.value, "the other fields still get the coach's values")
        assertTrue(form.macroFilled.value)
    }

    @Test
    fun `Annuleren after a fill leaves the entry unchanged`() = runTest {
        val r = rig()
        val form = r.editor(29)
        form.estimateMacros()
        advanceUntilIdle()
        assertTrue(form.dirty.value)
        r.food.closeEditor()
        val again = r.editor(29)
        assertEquals("", again.fields.protein.value)
        assertFalse(again.dirty.value)
        assertNull(r.food.day.state.value.let { (it as dev.garmincoach.mobile.state.LoadState.Data<FoodDay>).value.entries.single { e -> e.id == 29L }.proteinG })
        assertTrue(again.macroLinkShown(), "a new editor session offers the link again")
        assertTrue(r.patches().isEmpty())
    }

    @Test
    fun `an error keeps the fields and shows its words`() = runTest {
        val r = rig(mapOf(route to Answer(502, problem("ESTIMATE_FAILED"))))
        val form = r.editor(29)
        form.estimateMacros()
        advanceUntilIdle()
        assertEquals("", form.fields.protein.value)
        assertEquals("", form.fields.carbs.value)
        assertFalse(form.dirty.value)
        assertFalse(form.macroFilled.value)
        val problem = assertNotNull(form.macroProblem.value)
        // Never error.ESTIMATE_FAILED ("beschrijf het anders" cannot be done in the editor).
        assertEquals(nl.food["food.entry.estimateFailed"], FoodText.macroEstimateProblem(problem, nl))
        assertTrue(form.macroLinkShown(), "ESTIMATE_FAILED keeps the link for a retry")
        assertTrue(r.patches().isEmpty())
    }

    @Test
    fun `MODEL_BUSY keeps the link and the other codes remove it with their own words`() = runTest {
        val busy = rig(mapOf(route to Answer(503, problem("MODEL_BUSY")))).editor(29)
        busy.estimateMacros()
        advanceUntilIdle()
        assertEquals(nl.plan["error.MODEL_BUSY"], FoodText.macroEstimateProblem(assertNotNull(busy.macroProblem.value), nl))
        assertTrue(busy.macroLink.value)

        for ((status, code) in listOf(429 to "ESTIMATE_DAILY_LIMIT", 422 to "MACROS_NOT_ESTIMATED", 409 to "COACH_DISABLED", 409 to "MACROS_KNOWN", 503 to "COACH_UNAVAILABLE")) {
            val form = rig(mapOf(route to Answer(status, problem(code)))).editor(29)
            form.estimateMacros()
            advanceUntilIdle()
            assertEquals(nl.food["error.$code"], FoodText.macroEstimateProblem(assertNotNull(form.macroProblem.value), nl), code)
            assertFalse(form.macroLink.value, "$code removes the link")
            assertEquals("", form.fields.protein.value)
        }
    }

    @Test
    fun `a network failure a 5xx and an unknown code keep the link with the estimateFailed words`() = runTest {
        val failed = nl.food["food.entry.estimateFailed"]
        // Network: the transport throws.
        val r = rig()
        val net = r.editor(29)
        val original = r.backend.server.handler
        r.backend.server.handler = { m, p, q, b -> if (p.endsWith("/estimate-macros")) throw RuntimeException("offline") else original(m, p, q, b) }
        net.estimateMacros()
        advanceUntilIdle()
        assertEquals(failed, FoodText.macroEstimateProblem(assertNotNull(net.macroProblem.value), nl))
        assertTrue(net.macroLinkShown(), "a network failure keeps the link")
        // 5xx without a known code, and a code this app does not know.
        for ((status, body) in listOf(500 to "{}", 504 to problem("GATEWAY_TIMEOUT"), 400 to problem("SOMETHING_NEW"), 502 to problem("ESTIMATE_FAILED"))) {
            val form = rig(mapOf(route to Answer(status, body))).editor(29)
            form.estimateMacros()
            advanceUntilIdle()
            assertEquals(failed, FoodText.macroEstimateProblem(assertNotNull(form.macroProblem.value), nl), "$status $body")
            assertTrue(form.macroLinkShown(), "$status $body keeps the link")
            assertFalse(form.macroBusy.value)
        }
        // A retry works after the failure.
        net.estimateMacros()
        advanceUntilIdle()
        assertEquals(2, r.backend.server.seen.count { it.path.endsWith("/estimate-macros") })
    }

    @Test
    fun `ENTRY_NOT_FOUND takes the gone path and shows no error row`() = runTest {
        val r = rig(mapOf(route to Answer(404, problem("ENTRY_NOT_FOUND"))))
        val form = r.editor(29)
        val reads = r.backend.server.count("GET /api/food")
        form.estimateMacros()
        advanceUntilIdle()
        assertTrue(form.gone.value, "the editor's gone path")
        assertNull(form.macroProblem.value, "no error row of its own")
        assertFalse(form.macroLink.value)
        assertTrue(r.backend.server.count("GET /api/food") > reads, "the day is read again")
    }

    @Test
    fun `closing the editor cancels an estimate in flight`() = runTest {
        val r = rig()
        r.backend.server.latency = { if (it.endsWith("/estimate-macros")) 60_000L else 0L }
        val form = r.editor(29)
        form.estimateMacros()
        runCurrent()
        assertTrue(form.macroBusy.value)
        r.food.closeEditor()
        assertFalse(form.macroBusy.value, "closing drops the request")
        advanceUntilIdle()
        assertEquals("", form.fields.protein.value, "a late answer fills nothing")
        assertFalse(form.macroFilled.value)
    }

    @Test
    fun `a 404 without a code removes the link silently`() = runTest {
        val form = rig(mapOf(route to Answer(404, "{}"))).editor(29)
        form.estimateMacros()
        advanceUntilIdle()
        assertFalse(form.macroLink.value)
        assertFalse(form.macroLinkShown())
        assertNull(FoodText.macroEstimateProblem(assertNotNull(form.macroProblem.value), nl), "no words")
        assertFalse(form.macroFilled.value)
    }

    @Test
    fun `a second tap while the request runs sends nothing more`() = runTest {
        val r = rig()
        val form = r.editor(29)
        form.estimateMacros()
        form.estimateMacros()
        advanceUntilIdle()
        form.estimateMacros()
        advanceUntilIdle()
        assertEquals(1, r.backend.server.seen.count { "${it.method} ${it.path}" == route })
    }
}
