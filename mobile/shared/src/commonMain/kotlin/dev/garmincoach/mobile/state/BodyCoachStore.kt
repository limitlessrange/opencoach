package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.BodySuggestions
import dev.garmincoach.mobile.api.ExerciseDetail
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PartSuggestions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The key of one Gedaan mark: an exercise for the spot it was opened from. */
fun doneKey(id: String, part: String): String = "$id|$part"

/**
 * The pain-aware coach (ADR 0016 section 7): what helps each open spot, the exercise pages, and Gedaan.
 * Gedaan is saved per tap (D2/D3): the mark shows at once; a failed write takes it back and puts the exercise in
 * [failed] ("Niet opgeslagen · Opnieuw"); [retry] repeats the same wish. No toast, no timed undo.
 */
class BodyCoachStore(private val scope: CoroutineScope, private val api: GarminCoachApi) {
    /** Kracht's "Voor je lichaam": every open spot with its mode. */
    val suggestions: Loader<BodySuggestions> = Loader(scope) { api.bodySuggestions() }
    val action = ActionStatus()

    private val parts = mutableMapOf<String, Loader<PartSuggestions>>()
    private val exercises = mutableMapOf<String, Loader<ExerciseDetail>>()

    /** GET /api/body/suggestions/{part}, one loader per part; the first call starts the read. */
    fun part(part: String): Loader<PartSuggestions> =
        parts.getOrPut(part) { Loader(scope) { api.partSuggestions(part) }.also { it.reload() } }

    /** GET /api/exercises/{id}, one loader per exercise. */
    fun exercise(id: String): Loader<ExerciseDetail> =
        exercises.getOrPut(id) { Loader(scope) { api.exercise(id) }.also { it.reload() } }

    /** A coach card logged a spot: every spot page that was opened is read again (an exercise page does not depend on the spots: [ExerciseDetail] has none). */
    fun reloadParts() {
        parts.values.forEach { it.reload() }
    }

    /** A visit to a spot's page: the cached suggestions show at once and are read again (the day may have changed). */
    fun openPart(part: String): Loader<PartSuggestions> {
        val existing = parts[part]
        if (existing == null) return part(part)
        existing.reload()
        return existing
    }

    private val photos = mutableMapOf<String, ByteArray>()

    /** The decoded photos of this store (the screens put their platform bitmaps here), the last [DECODED_PHOTOS] by use. */
    val decodedPhotos = Lru<String, Any>(DECODED_PHOTOS)

    /** The bytes of a photo (server path from a payload), kept in memory; null when it cannot be read (the row shows a blank). */
    suspend fun photo(path: String): ByteArray? {
        photos[path]?.let { return it }
        return try {
            api.photo(path).also {
                if (photos.size >= PHOTO_CACHE) photos.remove(photos.keys.first())
                photos[path] = it
            }
        } catch (e: ApiException) {
            null
        }
    }

    private val _marks = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** What the user decided and the server has not answered yet (true = done, false = undone). */
    val marks: StateFlow<Map<String, Boolean>> = _marks.asStateFlow()

    private val _failed = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** Exercises whose last write failed, with the wish to repeat. */
    val failed: StateFlow<Map<String, Boolean>> = _failed.asStateFlow()

    /** The newest request per key: an older answer must not overwrite a newer wish. */
    private val latest = mutableMapOf<String, Int>()
    private var counter = 0

    /** Gedaan as shown: the unanswered wish if there is one, else what the server said. */
    fun isDone(id: String, part: String, server: Boolean): Boolean = _marks.value[doneKey(id, part)] ?: server

    fun setDone(id: String, part: String, done: Boolean) {
        val key = doneKey(id, part)
        _failed.value -= key
        _marks.value += (key to done)
        counter += 1
        val mine = counter
        latest[key] = mine
        scope.launch {
            val answer = action.run { if (done) api.exerciseDone(id, part) else api.undoExerciseDone(id, part) }
            if (latest[key] != mine) return@launch
            _marks.value -= key
            if (answer != null) parts[part]?.set(answer) else _failed.value += (key to done)
        }
    }

    /** A tap on Gedaan: marks it, or takes the mark back when it is already there. */
    fun toggle(id: String, part: String, server: Boolean) = setDone(id, part, !isDone(id, part, server))

    fun retry(id: String, part: String) { _failed.value[doneKey(id, part)]?.let { setDone(id, part, it) } }

    private companion object {
        /** About 30 KB each: a few spots of photos stay, the rest is read again. */
        const val PHOTO_CACHE = 96

        /** Decoded bitmaps are big (a few MB each): ten stay. */
        const val DECODED_PHOTOS = 10
    }
}
