package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.FetchFailure
import dev.opencoach.mobile.text.StatusText
import kotlin.test.Test
import kotlin.test.assertEquals

/** D16 (amended 2026-12-16): the freshness readout after a failed fetch says both, the failure first, in the web's words. */
class FetchReadoutTest {
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status).copy(date = "2026-11-22")
    private val today = base.copy(lastSyncedAt = "2026-11-22T07:12:00")

    @Test
    fun `without a failure the readout is the age as before`() {
        assertEquals("Bijgewerkt 07:12", StatusText.readout(today, Lang.NL, null))
        assertEquals("Updated 07:12", StatusText.readout(today, Lang.EN, null))
    }

    @Test
    fun `after a failed fetch the failure comes first and the age stays`() {
        val failure = FetchFailure("2026-11-22T07:12:00")
        assertEquals("Ophalen lukte niet · Bijgewerkt 07:12", StatusText.readout(today, Lang.NL, failure))
        assertEquals("Fetching didn't work · Updated 07:12", StatusText.readout(today, Lang.EN, failure))
    }

    @Test
    fun `with an older sync the failure keeps that age with its capital`() {
        val old = base.copy(lastSyncedAt = "2026-11-21T21:40:00")
        assertEquals("Ophalen lukte niet · Laatste sync gisteren 21:40", StatusText.readout(old, Lang.NL, FetchFailure("2026-11-21T21:40:00")))
    }

    @Test
    fun `never fetched the failure stands alone`() {
        val never = base.copy(lastSyncedAt = null)
        assertEquals("Ophalen lukte niet", StatusText.readout(never, Lang.NL, FetchFailure(null)))
    }

    @Test
    fun `a newer sync time takes the failure away`() {
        assertEquals("Bijgewerkt 07:12", StatusText.readout(today, Lang.NL, FetchFailure("2026-11-22T06:00:00")))
    }

    @Test
    fun `the drawn readout keeps every dot with the word before it and the plain text is unchanged`() {
        val nbsp = Char(0xA0)
        assertEquals("${nbsp}· Ophalen lukte niet${nbsp}· Bijgewerkt 07:12", StatusText.dotWithPrevious(" · Ophalen lukte niet · Bijgewerkt 07:12"))
        assertEquals("Bijgewerkt 07:12", StatusText.dotWithPrevious("Bijgewerkt 07:12"), "no dot, nothing changes")
        // There is no breakable space before a dot: no line can start with it.
        assertEquals(false, StatusText.dotWithPrevious("a · b · c").contains(" ·"))
    }

    @Test
    fun `the top line of Vandaag carries the failure after the date`() {
        val (bold, rest) = StatusText.topLine(today, Lang.NL, failed = true)
        assertEquals(" · Ophalen lukte niet · Bijgewerkt 07:12", rest)
        assertEquals(true, bold.isNotEmpty())
    }
}
