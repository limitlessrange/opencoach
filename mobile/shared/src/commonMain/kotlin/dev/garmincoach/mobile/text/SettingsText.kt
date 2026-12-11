package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.GarminConnection
import dev.garmincoach.mobile.api.SyncRequestResult
import dev.garmincoach.mobile.api.SyncStatus
import dev.garmincoach.mobile.format.dateTimeParts
import dev.garmincoach.mobile.format.formatCode
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.settingsWords

// Instellingen as plain text from GET /api/sync/status, GET /api/garmin/connection and POST /api/sync.

object SettingsText {
    /** The value of "Laatst gesynchroniseerd": "vandaag 07:12", "21 nov, 21:10", "Bezig met synchroniseren", "nog niet". */
    fun lastSynced(status: SyncStatus, today: String?, lang: Lang): String {
        val w = lang.settingsWords
        if (status.running) return w.syncRunning
        val run = status.lastRun ?: return w.syncNever
        val (date, time) = dateTimeParts(run.finishedAt ?: run.startedAt) ?: return w.syncNever
        return if (date == today) w.today(time) else "${formatDayShort(date, lang)}, $time"
    }

    /** A line under the rows when something is off: sync disabled, or the last run did not succeed. Null = all fine. */
    fun syncNote(status: SyncStatus, lang: Lang): String? {
        val w = lang.settingsWords
        if (!status.enabled) return w.syncOff(status.disabledReason ?: "—")
        val run = status.lastRun ?: return null
        if (status.running || run.status == "SUCCEEDED" || run.status == "RUNNING") return null
        return w.lastRunFailed(formatCode(run.status, lang))
    }

    /** "ingesteld" (+ ", verloopt over 12 dagen" when it expires within a month); null for a state the app does not know. */
    fun keyState(connection: GarminConnection, lang: Lang): String? {
        val w = lang.settingsWords
        val state = w.keyState(connection.state) ?: return null
        val days = connection.daysUntilExpiry
        return if (days != null && days in 0..30) "$state, ${w.expiresIn(days)}" else state
    }

    /** The note after "Nu synchroniseren": 202 started; 409 already running; 503 disabled; anything else failed. */
    fun syncResult(result: SyncRequestResult?, error: ApiException?, lang: Lang): String {
        val w = lang.settingsWords
        if (result != null) return if (result.result == "STARTED") w.syncStarted else w.syncFailed
        return when (error?.status) {
            409 -> w.syncAlreadyRunning
            503 -> w.syncDisabled(null)
            else -> w.syncFailed
        }
    }
}
