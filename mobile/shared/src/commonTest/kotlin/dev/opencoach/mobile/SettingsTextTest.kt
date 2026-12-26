package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.ConnectionState
import dev.opencoach.mobile.api.GarminConnection
import dev.opencoach.mobile.api.SyncRequestResult
import dev.opencoach.mobile.api.SyncRun
import dev.opencoach.mobile.api.SyncStatus
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.SettingsText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Instellingen: the sync line, the Garmin key state (never the key) and the answer to "Nu synchroniseren". */
class SettingsTextTest {
    private val ok = SyncStatus(enabled = true, running = false, lastRun = SyncRun(1, "SCHEDULED", "SUCCEEDED", "2026-11-22T07:11:00", "2026-11-22T07:12:00"))

    @Test
    fun `the last sync reads vandaag with the time or the day before it`() {
        assertEquals("vandaag 07:12", SettingsText.lastSynced(ok, "2026-11-22", Lang.NL))
        assertEquals("today 07:12", SettingsText.lastSynced(ok, "2026-11-22", Lang.EN))
        assertTrue(SettingsText.lastSynced(ok, "2026-11-23", Lang.NL).endsWith(", 07:12"))
        assertEquals("Bezig met synchroniseren", SettingsText.lastSynced(ok.copy(running = true), "2026-11-22", Lang.NL))
        assertEquals("nog niet", SettingsText.lastSynced(ok.copy(lastRun = null), "2026-11-22", Lang.NL))
    }

    @Test
    fun `a note only when sync is off or the last run failed`() {
        assertNull(SettingsText.syncNote(ok, Lang.NL))
        assertEquals("Synchroniseren staat uit: geen sleutel", SettingsText.syncNote(ok.copy(enabled = false, disabledReason = "geen sleutel"), Lang.NL))
        val failed = ok.copy(lastRun = ok.lastRun!!.copy(status = "FAILED"))
        assertTrue(SettingsText.syncNote(failed, Lang.NL)!!.startsWith("Laatste poging: "))
    }

    @Test
    fun `the key state is a word with the expiry when it is close`() {
        val fixture = ApiJson.decodeFromString<GarminConnection>(Fixtures.garminConnection)
        assertEquals(ConnectionState.CONNECTED, fixture.state)
        assertEquals("ingesteld", SettingsText.keyState(fixture, Lang.NL))
        assertEquals("ingesteld, verloopt over 12 dagen", SettingsText.keyState(fixture.copy(daysUntilExpiry = 12), Lang.NL))
        assertEquals("ingesteld", SettingsText.keyState(fixture.copy(daysUntilExpiry = 200), Lang.NL))
        assertEquals("not set", SettingsText.keyState(GarminConnection(ConnectionState.NOT_CONNECTED), Lang.EN))
        assertNull(SettingsText.keyState(GarminConnection(ConnectionState.UNKNOWN), Lang.NL))
    }

    @Test
    fun `sync now answers started already running disabled or failed`() {
        assertEquals("Gestart. Nieuwe gegevens verschijnen zodra het klaar is.", SettingsText.syncResult(SyncRequestResult("STARTED"), null, Lang.NL))
        assertEquals("Er loopt al een synchronisatie.", SettingsText.syncResult(null, ApiException(ApiException.Kind.HTTP, 409), Lang.NL))
        assertEquals("Synchroniseren staat uit op je server.", SettingsText.syncResult(null, ApiException(ApiException.Kind.HTTP, 503), Lang.NL))
        assertEquals("Could not start. Try again in a moment.", SettingsText.syncResult(null, ApiException(ApiException.Kind.NETWORK), Lang.EN))
        // ADR 0048 R22: a 200 DISABLED is the same refusal as the 503, not a failure
        assertEquals("Synchroniseren staat uit op je server.", SettingsText.syncResult(SyncRequestResult("DISABLED"), null, Lang.NL))
    }
}
