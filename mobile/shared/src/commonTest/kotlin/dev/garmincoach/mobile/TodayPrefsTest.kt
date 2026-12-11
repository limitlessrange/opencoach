package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.settings.TodayPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0024 section 4.5 (D78): what Vandaag remembers on the device: the last weight direction and the disclosure. */
class TodayPrefsTest {
    @Test
    fun `a fresh device has no direction and the disclosure closed`() {
        val prefs = TodayPrefs(InMemoryStore())
        assertNull(prefs.direction)
        assertFalse(prefs.moreOpen)
    }

    @Test
    fun `the disclosure is remembered across a new AppSettings on the same store`() {
        val store = InMemoryStore()
        AppSettings(store).today.moreOpen = true
        assertTrue(AppSettings(store).today.moreOpen)
        AppSettings(store).today.moreOpen = false
        assertFalse(AppSettings(store).today.moreOpen)
    }

    @Test
    fun `the last direction is remembered and a not chosen direction clears it`() {
        val store = InMemoryStore()
        TodayPrefs(store).rememberDirection(WeightDirection.GAIN)
        assertEquals(WeightDirection.GAIN, TodayPrefs(store).direction)
        TodayPrefs(store).rememberDirection(WeightDirection.HOLD)
        assertEquals(WeightDirection.HOLD, TodayPrefs(store).direction)
        TodayPrefs(store).rememberDirection(null)
        assertNull(TodayPrefs(store).direction)
    }

    @Test
    fun `an unknown stored direction reads as none`() {
        assertNull(TodayPrefs(InMemoryStore(mapOf(TodayPrefs.DIRECTION to "UNKNOWN"))).direction)
        assertNull(TodayPrefs(InMemoryStore(mapOf(TodayPrefs.DIRECTION to "BULK"))).direction)
    }
}
