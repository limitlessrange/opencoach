package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.FoodDraftStore
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodEnv
import dev.garmincoach.mobile.state.FoodStore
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
    private fun TestScope.rig(prefs: InMemoryStore = InMemoryStore(), owner: () -> String? = { "http://x|user:fatima" }, clock: LongArray = longArrayOf(1_000_000L), photos: FakePhotoPicker = FakePhotoPicker()): Rig {
        val backend = FoodBackend()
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
        r.add.attachPhoto(dev.garmincoach.mobile.photo.PhotoSource.LIBRARY)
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

    @Test
    fun `opening on another date removes the record`() = runTest {
        val prefs = InMemoryStore()
        val first = rig(prefs)
        first.add.open(day)
        first.add.setEstimateText("twee boterhammen met kaas")
        val second = rig(prefs, clock = first.clock)
        second.add.open("2026-11-30")
        assertEquals("", second.add.estimateText.value)
        assertEquals(null, second.record())
    }

    @Test
    fun `opening on another date removes the record while the text is in memory`() = runTest {
        val r = rig()
        r.add.open(day)
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.open("2026-11-30")
        assertEquals(null, r.record())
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
