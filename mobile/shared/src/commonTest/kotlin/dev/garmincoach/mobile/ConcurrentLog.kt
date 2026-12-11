package dev.garmincoach.mobile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * What a MockEngine handler records. The handler runs on the engine's dispatcher while the test reads on another thread, so a
 * plain `mutableListOf` threw ConcurrentModificationException now and then. Every read here sees an immutable snapshot.
 */
class ConcurrentLog<T> : AbstractList<T>() {
    private val items = MutableStateFlow<List<T>>(emptyList())

    override val size: Int get() = items.value.size

    override fun get(index: Int): T = items.value[index]

    override fun iterator(): Iterator<T> = items.value.iterator()

    operator fun plusAssign(item: T) = items.update { it + item }
}
