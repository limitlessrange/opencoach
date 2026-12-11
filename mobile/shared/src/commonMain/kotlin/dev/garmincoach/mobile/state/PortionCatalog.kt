package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PortionWords
import dev.garmincoach.mobile.text.Portions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The words of the fixed portion list (ADR 0030 section 5): `GET /api/food/portions`, read once. Until the answer arrives, and when it
 * fails or is empty, the local copy ([Portions.FALLBACK]) stands, so a row never shows without its word. A name the list does not know
 * (an older app, a newer server) is shown as it is by [Portions.word].
 */
class PortionCatalog(private val scope: CoroutineScope, private val api: GarminCoachApi) {
    private val _list = MutableStateFlow(Portions.FALLBACK)
    val list: StateFlow<List<PortionWords>> = _list.asStateFlow()
    private var asked = false

    fun ensureLoaded() {
        if (asked) return
        asked = true
        scope.launch {
            try {
                val answer = api.foodPortions().portions
                if (answer.isNotEmpty()) _list.value = answer
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                asked = false // the next open tries again; the fallback stands meanwhile
            }
        }
    }
}
