package dev.opencoach.mobile.settings

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ADR 0022 F26 (B9): the unsent describe text survives a process kill. WHAT is stored: the describe text and its date, one record
 * per device in `food.draft` of the preferences, exactly `{"v":1,"owner":…,"date":…,"at":…,"text":…}`. NEVER stored: the photo (no
 * bytes, base64, file or path; ADR 0029 P3), an estimate or its edited rows, the search words, the Snel form, the chosen meal, the method.
 * The empty string means none (the store has no remove). [owner] is `deviceScope()`: while it is null nothing is read or written. A record of
 * another owner or of 3 hours ago or more is deleted when read and never shown. A record of another date is not shown either but stays: the
 * person may come back to that day within the 3 hours.
 */
class FoodDraftStore(private val store: KeyValueStore, private val owner: () -> String?) {
    /** What a read gives back: the text and the moment of its last change. */
    data class Draft(val text: String, val at: Long)

    @Serializable
    private class Record(
        @SerialName("v") val v: Int,
        @SerialName("owner") val owner: String,
        @SerialName("date") val date: String,
        @SerialName("at") val at: Long,
        @SerialName("text") val text: String,
    )

    /** The kept text changed: a non-blank text is written, a blank one removes the record. No owner known: nothing happens. */
    fun write(date: String, text: String, nowMs: Long) {
        val who = owner() ?: return
        if (text.isBlank()) { clear(date); return }
        store.set(KEY, Json.encodeToString(Record.serializer(), Record(1, who, date, nowMs, text)))
    }

    /** The kept text of [date] is gone (an add, an empty field, too old); a record of another date stays. No owner known: nothing happens. */
    fun clear(date: String) {
        if (owner() == null) return
        val record = parse()
        if (record == null || record.date == date) remove()
    }

    /** Read once, when the flow opens on [date] with nothing in memory. Any record that is not usable is deleted here. */
    fun read(date: String, nowMs: Long): Draft? {
        val who = owner() ?: return null
        if (store.get(KEY).isNullOrEmpty()) return null
        val record = parse()
        if (record == null || record.v != 1 || record.owner != who || nowMs - record.at >= KEPT_MS || record.text.isBlank()) {
            remove()
            return null
        }
        return if (record.date == date) Draft(record.text, record.at) else null
    }

    private fun parse(): Record? = try { JSON.decodeFromString(Record.serializer(), store.get(KEY).orEmpty()) } catch (_: Exception) { null }

    private fun remove() {
        if (!store.get(KEY).isNullOrEmpty()) store.set(KEY, "")
    }

    companion object {
        const val KEY = "food.draft"
        private val JSON = Json { ignoreUnknownKeys = true }

        /** F17.3's `DRAFT_KEPT_MS`: 3 hours from the last change. */
        const val KEPT_MS = 3 * 60 * 60 * 1000L

        /** "Uitloggen" and "Overal uitloggen": the record goes whoever owns it. */
        fun clearAll(store: KeyValueStore) {
            if (!store.get(KEY).isNullOrEmpty()) store.set(KEY, "")
        }
    }
}
