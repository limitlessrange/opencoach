package dev.opencoach.mobile

import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodEnv
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** ADR 0022 F17.3 (unsent input kept in memory), F17.1 (the dropped item by name) and F17.4 (the Eten day's "Foto"). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodDraftTest {
    private class Rig(val backend: FoodBackend, val food: FoodStore, val add: FoodAddStore, val picker: FakePhotoPicker, val clock: LongArray)

    private fun TestScope.rig(picker: FakePhotoPicker = FakePhotoPicker(), coachEnabled: Boolean? = true, modelLinked: Boolean? = true, backend: FoodBackend = FoodBackend()): Rig {
        val clock = longArrayOf(1_000_000L)
        val env = FoodEnv(this, backend.server.api(this), { Lang.NL }, { 12 * 60 }, { "2026-12-01" }, { clock[0] })
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, coachEnabled = { coachEnabled }, modelLinked = { modelLinked }, providerName = { "Google Gemini" }, photos = picker)
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return Rig(backend, food, add, picker, clock)
    }

    private fun Rig.estimateCalls() = backend.server.count("POST /api/food/estimate")

    @Test
    fun `the describe text is still there after the flow closed and opened on the same date`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.close()
        r.add.ensureOpen("2026-12-01")
        assertEquals("twee boterhammen met kaas", r.add.estimateText.value)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals("twee boterhammen met kaas", r.add.estimateText.value)
    }

    @Test
    fun `an unconfirmed estimate comes back with its edits and the model is called once`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.slotChosen(MealSlot.DINNER)
        form.leaveOut(0)
        r.add.close()
        r.add.ensureOpen("2026-12-01")
        val back = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertEquals(2, back.drafts.value.size)
        assertEquals(MealSlot.DINNER, back.slot.value)
        assertEquals(1, r.estimateCalls())
    }

    @Test
    fun `a different date opens clean`() = runTest {
        val r = rig()
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        r.add.close()
        r.add.open("2026-11-30")
        assertEquals("", r.add.estimateText.value)
        assertNull(r.add.photo.value)
    }

    @Test
    fun `after more than three hours the flow opens clean`() = runTest {
        val r = rig()
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.close()
        r.clock[0] += FoodAddStore.DRAFT_KEPT_MS + 1
        r.add.ensureOpen("2026-12-01")
        assertEquals("", r.add.estimateText.value)
    }

    @Test
    fun `a photo is kept and removing it clears it`() = runTest {
        val r = rig()
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        r.add.close()
        r.add.open("2026-12-01")
        assertNotNull(r.add.photo.value)
        r.add.removePhoto()
        assertNull(r.add.photo.value)
        r.add.close()
        r.add.open("2026-12-01")
        assertNull(r.add.photo.value)
    }

    @Test
    fun `after a successful add the draft is gone`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.slotChosen(MealSlot.LUNCH)
        form.save {}
        advanceUntilIdle()
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals("", r.add.estimateText.value)
        assertIs<AddStep.Root>(r.add.step.value)
    }

    @Test
    fun `describing again drops the estimate but keeps the text`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        r.add.describeAgain()
        r.add.close()
        r.add.open("2026-12-01")
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals("twee boterhammen met kaas en een appel", r.add.estimateText.value)
    }

    @Test
    fun `without anything typed the default method stays Gepland on reopen`() = runTest {
        val r = rig()
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals(AddMethod.PLANNED, r.add.effectiveMethod())
    }

    // ---- F17.1 ----

    @Test
    fun `the dropped item is named in the line and Zelf invullen opens Snel with the name and the chosen meal`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("een boterham en een glas wijn")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertEquals(listOf("wijn"), form.droppedNames)
        assertEquals("wijn kon de coach niet schatten; het staat er niet bij.", FoodText.droppedNamedLine(form.droppedNames, Lang.NL))
        form.slotChosen(MealSlot.DINNER)
        r.add.addOwn("wijn")
        assertEquals(AddMethod.QUICK, r.add.effectiveMethod())
        assertEquals("wijn", r.add.quick.value.fields.name.value)
        assertEquals(MealSlot.DINNER, r.add.quick.value.slot.value)
    }

    @Test
    fun `several dropped names are joined with a comma and en`() {
        assertEquals("wijn, bier en chips kon de coach niet schatten; die staan er niet bij.", FoodText.droppedNamedLine(listOf("wijn", "bier", "chips"), Lang.NL))
        assertEquals("The coach couldn't estimate wine and beer; they aren't in the list.", FoodText.droppedNamedLine(listOf("wine", "beer"), Lang.EN))
        assertNull(FoodText.droppedNamedLine(emptyList(), Lang.NL))
    }

    // ---- F17.4 ----

    @Test
    fun `Foto opens on Beschrijven and the request is taken once`() = runTest {
        val r = rig()
        r.add.openWithPhoto("2026-12-01")
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
        assertTrue(r.add.takePhotoRequest())
        assertFalse(r.add.takePhotoRequest())
        r.add.attachPhotoDefault()
        assertEquals(listOf(dev.opencoach.mobile.photo.PhotoSource.CAMERA), r.picker.asked)
        assertNotNull(r.add.photo.value)
    }

    @Test
    fun `Foto falls back to the library without a camera`() = runTest {
        val r = rig(FakePhotoPicker(cameraAvailable = false))
        r.add.openWithPhoto("2026-12-01")
        r.add.attachPhotoDefault()
        assertEquals(listOf(dev.opencoach.mobile.photo.PhotoSource.LIBRARY), r.picker.asked)
    }

    @Test
    fun `Foto is not offered while the coach is off or no model is linked`() = runTest {
        assertTrue(rig().add.describeAvailable())
        assertFalse(rig(coachEnabled = false).add.describeAvailable())
        assertFalse(rig(modelLinked = false).add.describeAvailable())
    }

    @Test
    fun `Foto is hidden while the coach profile or the connection are not known yet`() = runTest {
        assertFalse(rig(coachEnabled = null).add.describeAvailable())
        assertFalse(rig(modelLinked = null).add.describeAvailable())
    }

    // ---- F17.6 ----

    private fun Rig.estimateBodies() = backend.server.seen.filter { it.path == "/api/food/estimate" }.map { it.obj() }

    private fun TestScope.estimated(r: Rig, text: String = "een boterham en een glas wijn"): dev.opencoach.mobile.state.EstimateConfirmForm {
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText(text)
        r.add.submitEstimate()
        advanceUntilIdle()
        return assertIs<AddStep.Estimate>(r.add.step.value).form
    }

    @Test
    fun `the photo leaves memory once the estimate is answered and a second estimate sends no image`() = runTest {
        val r = rig()
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        assertNotNull(r.add.photo.value)
        estimated(r)
        assertNull(r.add.photo.value)
        r.add.close()
        r.add.open("2026-12-01")
        assertNull(r.add.photo.value)
        r.add.describeAgain()
        r.add.submitEstimate()
        advanceUntilIdle()
        val bodies = r.estimateBodies()
        assertEquals(2, bodies.size)
        assertTrue("photo" in bodies[0])
        assertFalse("photo" in bodies[1])
    }

    @Test
    fun `Zelf invullen keeps the estimate and the Snel add brings it back without that name`() = runTest {
        val r = rig()
        val form = estimated(r)
        form.slotChosen(MealSlot.DINNER)
        val before = form.drafts.value.size
        r.add.addOwn("wijn")
        assertIs<AddStep.Root>(r.add.step.value)
        assertTrue(r.add.ownPending.value)
        assertEquals("wijn", r.add.quick.value.fields.name.value)
        // The iOS shell reports the popped estimate as a native back: it must not bring the estimate back by itself.
        r.add.back()
        assertIs<AddStep.Root>(r.add.step.value)
        r.add.quick.value.fields.kcal.value = "120"
        r.add.quick.value.save {}
        advanceUntilIdle()
        val back = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertSame(form, back)
        assertEquals(emptyList(), back.droppedNames)
        assertEquals(0, back.dropped)
        assertEquals(before, back.drafts.value.size)
        assertEquals(MealSlot.DINNER, back.slot.value)
        assertFalse(r.add.ownPending.value)
        assertEquals(1, r.estimateCalls())
        // Only "N toevoegen" ends the estimate: a reopen still has it.
        r.add.close()
        r.add.open("2026-12-01")
        assertIs<AddStep.Estimate>(r.add.step.value)
    }

    @Test
    fun `the saved meals door hides while a kept estimate waits behind Snel and returns with Annuleren`() = runTest {
        val backend = FoodBackend()
        backend.overrides["GET /api/food/meals"] = Answer(body = Fixtures.savedMealsList)
        val r = rig(backend = backend)
        estimated(r)
        assertEquals(dev.opencoach.mobile.text.DoorView.Count(10), r.add.meals.door.value, "the door shows before Snel")
        r.add.addOwn("wijn")
        assertTrue(r.add.ownPending.value)
        assertEquals(dev.opencoach.mobile.text.DoorView.None, r.add.meals.door.value, "hidden while the estimate is kept")
        r.add.cancelOwn()
        assertEquals(dev.opencoach.mobile.text.DoorView.Count(10), r.add.meals.door.value, "back with the estimate")
    }

    @Test
    fun `Annuleren in Snel brings the kept estimate back with the name still in its line`() = runTest {
        val r = rig()
        val form = estimated(r)
        r.add.addOwn("wijn")
        r.add.cancelOwn()
        val back = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertSame(form, back)
        assertEquals(listOf("wijn"), back.droppedNames)
        assertFalse(r.add.ownPending.value)
        assertEquals(1, r.estimateCalls())
    }

    @Test
    fun `closing on Snel after Zelf invullen reopens on the kept estimate and only the confirm ends it`() = runTest {
        val r = rig()
        val form = estimated(r)
        r.add.addOwn("wijn")
        r.add.close()
        r.add.ensureOpen("2026-12-01")
        assertSame(form, assertIs<AddStep.Estimate>(r.add.step.value).form)
        assertFalse(r.add.ownPending.value)
        r.add.addOwn("wijn")
        r.add.close()
        r.add.open("2026-11-30")
        assertIs<AddStep.Root>(r.add.step.value)
        assertFalse(r.add.ownPending.value)
    }

    @Test
    fun `Opnieuw beschrijven ends a parked estimate too`() = runTest {
        val r = rig()
        estimated(r)
        r.add.addOwn("wijn")
        r.add.describeAgain()
        assertFalse(r.add.ownPending.value)
        r.add.quick.value.fields.kcal.value = "120"
        r.add.quick.value.save {}
        advanceUntilIdle()
        assertIs<AddStep.Root>(r.add.step.value)
    }

    @Test
    fun `a remainder after the names is counted as dropped minus the names`() = runTest {
        val backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = """{"items":[{"name":"Appel","amount":1,"unit":"serving","kcal":80}],"dropped":3,"droppedNames":["wijn"]}""")))
        val r = rig(backend = backend)
        val form = estimated(r)
        assertEquals(2, form.droppedState.value.unnamed)
        assertEquals("2 onderdelen kon de coach niet goed schatten; die zijn weggelaten.", FoodText.droppedLine(form.droppedState.value.unnamed, Lang.NL))
        form.ownAdded("wijn")
        assertEquals(2, form.droppedState.value.unnamed)
        assertEquals(2, form.dropped)
    }

    @Test
    fun `a reopen keeps the method only with kept text a photo request or an estimate`() = runTest {
        val r = rig()
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals(AddMethod.PLANNED, r.add.effectiveMethod(), "a bare choice is not kept")
        r.add.selectMethod(AddMethod.QUICK)
        r.add.setEstimateText("een boterham met kaas")
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals(AddMethod.QUICK, r.add.effectiveMethod(), "kept with the text")
        // A successful add clears the meal and the method too.
        val form = estimated(r, "een boterham met kaas en een appel")
        form.slotChosen(MealSlot.LUNCH)
        form.save {}
        advanceUntilIdle()
        r.add.close()
        r.add.open("2026-12-01")
        assertEquals(AddMethod.PLANNED, r.add.effectiveMethod())
        assertEquals(r.add.defaultSlot(), r.add.quick.value.slot.value)
        assertEquals("", r.add.estimateText.value)
    }

    @Test
    fun `Foto drops a kept estimate for that date and keeps the typed text`() = runTest {
        val r = rig()
        estimated(r, "een boterham met kaas en een appel")
        r.add.addOwn("wijn")
        r.add.close()
        r.add.openWithPhoto("2026-12-01")
        assertIs<AddStep.Root>(r.add.step.value)
        assertFalse(r.add.ownPending.value)
        assertEquals("een boterham met kaas en een appel", r.add.estimateText.value)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
        assertTrue(r.add.takePhotoRequest())
        // The shown estimate step is dropped the same way.
        r.add.submitEstimate()
        advanceUntilIdle()
        assertIs<AddStep.Estimate>(r.add.step.value)
        r.add.close()
        r.add.openWithPhoto("2026-12-01")
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals("een boterham met kaas en een appel", r.add.estimateText.value)
    }

    @Test
    fun `the Foto request never fires later when Opnieuw beschrijven is shown`() = runTest {
        val r = rig()
        r.add.openWithPhoto("2026-12-01")
        // The pane did not take the request (coach off, other pane); the person goes on to Zoeken and describes later.
        r.add.selectMethod(AddMethod.SEARCH)
        assertFalse(r.add.photoRequested.value)
        r.add.openWithPhoto("2026-12-01")
        r.add.addOwn(null)
        assertFalse(r.add.photoRequested.value)
        r.add.openWithPhoto("2026-12-01")
        r.add.describeAgain()
        assertFalse(r.add.takePhotoRequest())
    }
}
