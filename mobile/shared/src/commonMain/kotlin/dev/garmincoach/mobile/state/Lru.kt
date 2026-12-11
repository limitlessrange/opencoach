package dev.garmincoach.mobile.state

/**
 * A small least-recently-used map. Decoded photos are kept in one per store ([BodyCoachStore.decodedPhotos]), so a row that
 * scrolls back into view does not decode its photo again, and a store that goes away takes its photos with it.
 * Main thread only: it is read and written from composition code.
 */
class Lru<K : Any, V : Any>(private val capacity: Int) {
    private val map = LinkedHashMap<K, V>()

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val size: Int get() = map.size

    operator fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    operator fun set(key: K, value: V) {
        map.remove(key)
        map[key] = value
        while (map.size > capacity) {
            val oldest = map.keys.firstOrNull() ?: break
            map.remove(oldest)
        }
    }
}
