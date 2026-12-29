package dev.opencoach.mobile

import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.FoodDraftStore
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodEnv
import dev.opencoach.mobile.state.FoodStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** ADR 0022 F26 (B9): the unsent describe text on the device, in `food.draft` of the preferences. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodDraftStorageTest {
    private class Rig(val add: FoodAddStore, val clock: LongArray, val prefs: InMemoryStore)

    private val day = "2026-12-01"

    /** A fresh process over the same [prefs]: new stores, the same device storage. */
    private fun TestScope.rig(prefs: InMemoryStore = InMemoryStore(), owner: () -> String? = { "http://x|user:fatima" }, clock: LongArray = longArrayOf(1_000_000L), photos: FakePhotoPicker = FakePhotoPicker(), backend: FoodBackend = FoodBackend()): Rig {
        val env = FoodEnv(this, backend.server.api(this), { Lang.NL }, { 12 * 60 }, { day }, { clock[0] })
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, coachEnabled = { true }, modelLinked = { true }, photos = photos, drafts = FoodDraftStore(prefs, owner))
        food.open(null)
        advanceUntilIdle()
        return Rig(add, clock, prefs)
    }

    private fun Rig.record(): String? = prefs.get(FoodDraftStore.KEY)?.takeIf { it.isNotEmpty() }

    @Test
    fun `typed text survives a new store over the same storage and opens Beschrijven`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs)
        first.add.open(day)
        first.add.selectMethod(AddMethod.DESCRIBE)
        first.add.setEstimateText("twee boterhammen met kaas")
        val second = rig(prefs, clock = first.clock)
        second.add.open(day)
        assertEquals("twee boterhammen met kaas", second.add.estimateText.value)
        assertEquals(AddMethod.DESCRIBE, second.add.effectiveMethod())
    }

    @Test
    fun `after a photo estimate the record has exactly the five keys and no photo or estimate`() = runTest {
        val picker = FakePhotoPicker()
        val r = rig(photos = picker)
        r.add.open(day)
        r.add.selectMethod(AddMethod.DESCRIBE)
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        r.add.submitEstimate()
        advanceUntilIdle()
        assertIs<AddStep.Estimate>(r.add.step.value)
        val stored = Json.parseToJsonElement(requireNotNull(r.record())) as JsonObject
        assertEquals(setOf("v", "owner", "date", "at", "text"), stored.keys)
        assertEquals("twee boterhammen met kaas", (stored["text"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertTrue("AAEC" !in requireNotNull(r.record()), "the photo bytes must not be stored")
    }

    @Test
    fun `a record older than 3 hours is not restored and is removed`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs)
        first.add.open(day)
        first.add.setEstimateText("twee boterhammen met kaas")
        val second = rig(prefs, clock = longArrayOf(first.clock[0] + FoodAddStore.DRAFT_KEPT_MS))
        second.add.open(day)
        assertEquals("", second.add.estimateText.value)
        assertEquals(null, second.record())
    }

    @Test
    fun `a record of another owner is not restored and is removed`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs, owner = { "http://x|user:fatima" })
        first.add.open(day)
        first.add.setEstimateText("twee boterhammen met kaas")
        val second = rig(prefs, owner = { "http://x|user:lars" }, clock = first.clock)
        second.add.open(day)
        assertEquals("", second.add.estimateText.value)
        assertEquals(null, second.record())
    }

    private val other = "2026-11-30"
    private val bread = "twee boterhammen met kaas"

    @Test
    fun `another date shows nothing of the stored text and leaves it for its own date`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs)
        first.add.open(day)
        first.add.setEstimateText(bread)
        val second = rig(prefs, clock = first.clock)
        second.add.open(other)
        assertEquals("", second.add.estimateText.value)
        assertTrue(second.record() != null, "the stored copy stays")
        second.add.open(day)
        assertEquals(bread, second.add.estimateText.value)
    }

    @Test
    fun `text and photo wait while the flow shows another day`() = runTest {
        val picker = FakePhotoPicker()
        val r = rig(photos = picker)
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        val photo = r.add.photo.value
        assertTrue(photo != null)
        r.add.open(other)
        assertEquals("", r.add.estimateText.value)
        assertEquals(null, r.add.photo.value)
        assertTrue(r.record() != null, "the stored copy stays")
        r.add.open(day)
        assertEquals(bread, r.add.estimateText.value)
        assertEquals(photo, r.add.photo.value)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
    }

    @Test
    fun `an unconfirmed estimate comes back with its day`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        r.add.open(other)
        assertEquals(AddStep.Root, r.add.step.value)
        r.add.open(day)
        assertEquals(form, assertIs<AddStep.Estimate>(r.add.step.value).form)
    }

    @Test
    fun `one draft waits and the newest wins`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.open(other)
        r.add.setEstimateText("een appel")
        r.add.open("2026-11-29")
        r.add.open(day)
        assertEquals("", r.add.estimateText.value)
        r.add.open(other)
        assertEquals("een appel", r.add.estimateText.value)
    }

    @Test
    fun `a waiting draft ends after the 3 hours`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.open(other)
        r.clock[0] += FoodAddStore.DRAFT_KEPT_MS
        r.add.open(day)
        assertEquals("", r.add.estimateText.value)
        assertEquals(null, r.record())
    }

    @Test
    fun `typing and emptying on another day gives the record back to the waiting day`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.open(other)
        r.add.setEstimateText("een appel")
        r.add.setEstimateText("")
        assertTrue(bread in requireNotNull(r.record()), "the waiting text is on the device again")
    }

    @Test
    fun `an add on another day leaves the waiting day's record`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.open(other)
        r.add.quickFor("Kwark", MealSlot.LUNCH)
        r.add.quick.value.fields.kcal.value = "100"
        r.add.quick.value.save {}
        advanceUntilIdle()
        assertTrue(r.add.result.value != null, "the add happened")
        assertTrue(bread in requireNotNull(r.record()))
    }

    /** Text and a photo, "Schat in", and at once another day; the answer comes there. */
    private fun TestScope.sentThenLeft(backend: FoodBackend = FoodBackend()): Rig {
        val r = rig(backend = backend)
        r.add.open(day)
        r.add.setEstimateText(bread)
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        assertTrue(r.add.photo.value != null)
        r.add.submitEstimate()
        r.add.open(other)
        advanceUntilIdle()
        return r
    }

    @Test
    fun `an estimate answer that arrives on another day waits for its own day`() = runTest {
        val backend = FoodBackend()
        val r = sentThenLeft(backend)
        assertEquals(AddStep.Root, r.add.step.value, "it does not land on the day on show")
        assertEquals("", r.add.estimateText.value)
        r.add.open(day)
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertTrue(form.drafts.value.isNotEmpty())
        assertEquals(bread, r.add.estimateText.value)
        assertEquals(null, r.add.photo.value, "the photo left with the answer")
        assertEquals(1, backend.server.seen.count { it.path == "/api/food/estimate" }, "no second call")
    }

    @Test
    fun `an estimate of a photo alone comes back on Beschrijven`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.attachPhoto(dev.opencoach.mobile.photo.PhotoSource.LIBRARY)
        r.add.submitEstimate()
        r.add.open(other)
        advanceUntilIdle()
        r.add.open(day)
        assertIs<AddStep.Estimate>(r.add.step.value)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
    }

    @Test
    fun `an unusable photo answered on another day is dropped from the waiting day`() = runTest {
        listOf("PHOTO_INVALID", "PHOTO_UNSUPPORTED").forEach { code ->
            val r = sentThenLeft(FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(400, problem(code)))))
            r.add.open(day)
            assertEquals(null, r.add.photo.value, code)
            assertEquals(bread, r.add.estimateText.value, code)
            assertEquals(AddStep.Root, r.add.step.value, code)
        }
    }

    @Test
    fun `any other error answered on another day leaves the text and the photo`() = runTest {
        val r = sentThenLeft(FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(500, problem("BOOM")))))
        r.add.open(day)
        assertTrue(r.add.photo.value != null)
        assertEquals(bread, r.add.estimateText.value)
    }

    @Test
    fun `a save in flight across a logout and another login writes and removes nothing`() = runTest {
        val prefs = InMemoryStore()
        var who = "user:fatima"
        var alive = true
        val server = FoodBackend().server
        val stores = dev.opencoach.mobile.state.AppStores(
            this, server.api(this), todayDate = { day }, minuteOfDay = { 12 * 60 },
            prefs = prefs, deviceScope = { "http://x|$who" }, sessionAlive = { alive },
        )
        val add = stores.foodAdd
        stores.food.open(null)
        advanceUntilIdle()
        // A day's text waits on the shelf, and this day has an estimate whose save is under way.
        add.open(other)
        add.setEstimateText("een appel van fatima")
        add.open(day)
        add.setEstimateText(bread)
        add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(add.step.value).form
        form.slotChosen(MealSlot.LUNCH)
        form.save {}
        // Logged out, another person in, who types something of their own for the same day.
        alive = false
        who = "user:lars"
        FoodDraftStore(prefs) { "http://x|$who" }.write(day, "soep van lars", 1_000_000L)
        val lars = prefs.get(FoodDraftStore.KEY)
        advanceUntilIdle()
        assertTrue(server.seen.any { it.method == "POST" && it.path == "/api/food/entries" }, "the save happened")
        assertEquals(lars, prefs.get(FoodDraftStore.KEY))
    }

    @Test
    fun `a save of an estimate that ends on another day leaves that day's text`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.slotChosen(MealSlot.LUNCH)
        form.save {}
        r.add.open(other)
        r.add.setEstimateText("een appel")
        advanceUntilIdle()
        assertEquals("een appel", r.add.estimateText.value)
        r.add.open(day)
        assertEquals("", r.add.estimateText.value, "what was saved does not come back")
        assertEquals(AddStep.Root, r.add.step.value)
    }

    @Test
    fun `a successful add removes the record`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        assertTrue(r.record() != null)
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.slotChosen(MealSlot.LUNCH)
        form.save {}
        advanceUntilIdle()
        assertEquals(null, r.record())
    }

    @Test
    fun `emptying the field removes the record`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText("twee boterhammen met kaas")
        assertTrue(r.record() != null)
        r.add.setEstimateText("   ")
        assertEquals(null, r.record())
    }

    @Test
    fun `with no owner known nothing is read or written`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs)
        first.add.open(day)
        first.add.setEstimateText("twee boterhammen met kaas")
        val stored = prefs.get(FoodDraftStore.KEY)
        val nobody = rig(prefs, owner = { null }, clock = first.clock)
        nobody.add.open(day)
        assertEquals("", nobody.add.estimateText.value)
        assertEquals(stored, prefs.get(FoodDraftStore.KEY), "a read without an owner must not delete the record")
        nobody.add.setEstimateText("een appel")
        assertEquals(stored, prefs.get(FoodDraftStore.KEY), "a write without an owner must not change the record")
    }
}
