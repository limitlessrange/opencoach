package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.SettingsSource
import dev.garmincoach.mobile.api.StrengthSettings
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.ui.screens.settings.ServerForm
import dev.garmincoach.mobile.ui.screens.strength.RepRangeForm
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Redesign R6: the server address and the rep range are form pages with the native bar's Annuleren / Opslaan, so they are
 * [dev.garmincoach.mobile.state.SaveForm]s the shell can save, guard when dirty and keep open on a failure. Part of `jvmTest`.
 */
class RedesignFormsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private fun settings() = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://localhost:8080")))

    @Test
    fun `the server form is clean until edited and saves a usable address`() {
        val s = settings()
        val form = ServerForm(scope, s, null)
        assertFalse(form.dirty.value)
        form.setAddress("http://192.168.1.20:8080")
        assertTrue(form.dirty.value && form.canSave.value)
        var done = false
        form.save { done = true }
        assertTrue(done, "a saved address leaves the page")
        assertEquals("http://192.168.1.20:8080", s.serverUrl.value)
    }

    @Test
    fun `an address the app cannot use keeps the form open with its error`() {
        val s = settings()
        val form = ServerForm(scope, s, null)
        form.setAddress("not an address")
        var done = false
        form.save { done = true }
        assertFalse(done, "the page stays")
        assertTrue(form.invalid.value)
        assertEquals("http://localhost:8080", s.serverUrl.value)
        form.setAddress("http://localhost:9090")
        assertFalse(form.invalid.value, "editing clears the error")
    }

    @Test
    fun `an empty address cannot be saved`() {
        val form = ServerForm(scope, settings(), null)
        form.setAddress("  ")
        assertFalse(form.canSave.value)
    }

    @Test
    fun `the rep range form can save only once something changed`() {
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
        val current = StrengthSettings(repLow = 8, repHigh = 12, sets = 3, stepKg = 2.0, source = SettingsSource.DEFAULT)
        val form = RepRangeForm(scope, StrengthStore(scope, api), "ROW.DUMBBELL_ROW", current)
        assertFalse(form.canSave.value || form.dirty.value)
        form.set(form.draft.value.repHighUp())
        assertTrue(form.canSave.value && form.dirty.value)
        form.set(form.draft.value.repHighDown())
        assertFalse(form.canSave.value || form.dirty.value, "back to the saved values is clean again")
    }
}
