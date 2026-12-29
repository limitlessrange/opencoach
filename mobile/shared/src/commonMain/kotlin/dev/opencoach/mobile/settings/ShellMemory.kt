package dev.opencoach.mobile.settings

import dev.opencoach.mobile.state.ActiveFunctions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ADR 0033 E65 (#328): the tabs of the last answers, kept on the device so that the first frame of the next start draws the bar the answers will
 * give: the four switches of `GET /api/functions` and whether the app starts on Energie (`GET /api/display`). It decides only what is drawn until
 * the server answers. One record in `shell.last` of the preferences, no user name in it. A record of another [server], or one that cannot be read,
 * is no record. The login ending in any way forgets it ([forget]); [alive] is false once these stores belong to an ended login, so a late answer
 * writes nothing.
 */
class ShellMemory(private val store: KeyValueStore, private val server: String, private val alive: () -> Boolean = { true }) {
    @Serializable
    private data class Switches(val week: Boolean, val food: Boolean, val weight: Boolean, val energy: Boolean)

    /** [switches] null: the display answered first and the switches not yet. */
    @Serializable
    private data class Record(val v: Int, val server: String, val switches: Switches? = null, val startEnergy: Boolean = false)

    private fun read(): Record? {
        val text = store.get(KEY)?.ifEmpty { null } ?: return null
        val record = try { JSON.decodeFromString(Record.serializer(), text) } catch (_: IllegalArgumentException) { null }
        return record?.takeIf { it.v == 1 && it.server == server }
    }

    private fun change(edit: (Record) -> Record) {
        if (alive()) store.set(KEY, JSON.encodeToString(Record.serializer(), edit(read() ?: Record(1, server))))
    }

    /** The switches of this server's last answer; null = none kept. */
    val functions: ActiveFunctions? get() = read()?.switches?.let { ActiveFunctions(it.week, it.food, it.weight, it.energy) }

    /** True when by the last answers the app starts on Energie, and Energie is on. */
    val startsOnEnergy: Boolean get() = read()?.let { it.startEnergy && it.switches?.energy == true } ?: false

    fun remember(a: ActiveFunctions) = change { it.copy(switches = Switches(a.week, a.food, a.weight, a.energy)) }

    fun rememberStart(energy: Boolean) = change { it.copy(startEnergy = energy) }

    companion object {
        const val KEY = "shell.last"
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** The login ended (logout, everywhere, account deleted, a rejected login, another server): the next person starts from all five tabs. */
        fun forget(store: KeyValueStore) {
            if (!store.get(KEY).isNullOrEmpty()) store.set(KEY, "")
        }
    }
}
