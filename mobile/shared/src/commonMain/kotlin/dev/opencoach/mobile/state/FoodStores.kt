package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodEntryInput
import dev.opencoach.mobile.api.FoodProduct
import dev.opencoach.mobile.api.FoodRecentItem
import dev.opencoach.mobile.api.FoodRecipe
import dev.opencoach.mobile.api.FoodRecent
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.api.PhotoInput
import dev.opencoach.mobile.photo.NoPhotoPicker
import dev.opencoach.mobile.photo.PhotoAttachment
import dev.opencoach.mobile.photo.PhotoPicker
import dev.opencoach.mobile.photo.PhotoResult
import dev.opencoach.mobile.photo.PhotoSource
import dev.opencoach.mobile.scan.BarcodeScanner
import dev.opencoach.mobile.scan.CameraAccess
import dev.opencoach.mobile.scan.NoScanner
import dev.opencoach.mobile.scan.ScanResult
import dev.opencoach.mobile.text.BurnedLog
import dev.opencoach.mobile.text.CopyRow
import dev.opencoach.mobile.text.LogSaving
import dev.opencoach.mobile.text.LogSend
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Micros
import dev.opencoach.mobile.text.Nova
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// The food log and the daily target (ADR 0022, docs/design/v4/food.md): the day page and the Vandaag row ([FoodStore]) and
// the add flow ([FoodAddStore]). Nothing is saved before a person commits (S1: an estimate is only ever stored by its own
// POST); a write that fails keeps the screen as it was and says so in words the screens look up in FoodDict.

/** The method switch of the add flow (food.md 4.2). Barcode is not a segment: the scan button sits beside the search field. */
enum class AddMethod { PLANNED, SEARCH, DESCRIBE, QUICK }

/** The polite line after an add: one item by name, or [count] items of an estimate ("3 onderdelen toegevoegd bij lunch."). */
data class AddedLine(val name: String?, val slot: MealSlot, val count: Int = 1, /** An estimate: `estimate.saved.*` words, not `food.added`. */ val estimate: Boolean = false,
    /** A saved meal logged again (F36): its undo also reads the list (the "+" count of nothing changes, but the door stays live). */
    val meal: Boolean = false,
    /** The day the entries are on; the day page draws the line only there ([onDay]). No default, so every place that makes a line says it (null = any day). */
    val date: String?,
)

/** The line for the day page [date] shows: its own day, or a line without a day. The add flow's root draws the line whatever the day. */
fun AddedLine?.onDay(date: String): AddedLine? = this?.takeIf { it.date == null || it.date == date }

/** F35.5c: the control that takes accessibility focus after a tapped skip (the skipped line's "Terugzetten"), put-back (the row's "Gegeten") or a 404 (the slot's heading). */
enum class PlannedFocusTarget { UNSKIP, EAT, HEADING }

/** [key] is the [PlannedMealItem.key] of the meal, [slot] its slot (the heading's). */
data class PlannedFocus(val key: String, val slot: MealSlot, val target: PlannedFocusTarget)

/**
 * D75: the undo of the result line [line]: the entries it created. It lives as long as [line] is the page's result line (compare with `===`
 * against [FoodStore.added]); there is no timer. [failed]: a delete failed, [ids] are the ones left.
 */
data class UndoLine(val line: AddedLine, val ids: List<Long>, val busy: Boolean = false, val failed: Boolean = false)

/** Eten (day page, Vandaag row, entry editor, Garmin items, the incomplete toggle) and Dagdoel (the target and its history). */
class FoodStore(val env: FoodEnv) {
    private val scope: CoroutineScope = env.scope
    private val api = env.api

    /** F36: the signed-in user's saved meals, one list shared by the day page and the add flow (a new [FoodStore] per sign-in holds nothing). */
    val meals: SavedMealsStore = SavedMealsStore(
        env,
        DayHooks(
            loaded = ::loaded,
            date = { _date.value },
            reread = { reloadAll(keepOnError = true); day.state.first { it is LoadState.Error || it is LoadState.Data && !it.refreshing }; loaded() },
            closeEditor = ::closeEditor,
        ),
    )

    /** Today, no date: the Vandaag row and the target page. */
    val row: Loader<FoodDay> = Loader(scope, env.nowMs, env.dayOf) { readToday() }

    /** The `GET /api/food` that is running now, if any: the row and the day page both want today, so they share one request. */
    private var todayRead: CompletableDeferred<FoodDay>? = null

    private suspend fun readToday(): FoodDay {
        val running = todayRead?.takeIf { it.isActive }
        if (running != null) return running.await()
        val read = CompletableDeferred<FoodDay>()
        todayRead = read
        // Launched in the store's scope, not in the caller's loader job: a newer load cancelling its predecessor must not cancel the other's answer.
        scope.launch {
            try {
                read.complete(api.food().also { serverToday = it.date })
            } catch (e: Throwable) {
                read.completeExceptionally(e)
                if (e is CancellationException) throw e
            }
        }
        return read.await()
    }

    /**
     * "Today" is the `date` that `GET /api/food` without `?date=` answers (the sync zone's today, like Vandaag), never the device
     * clock (ADR 0022 F13). Until the first such answer it falls back to the device's date.
     */
    private var serverToday: String? = null
    fun today(): String = serverToday ?: env.today()

    /** The device's calendar date: "day changed" of Gewicht's "Gegeten en verbrand" compares it with the last day of the history (ADR 0022 F37, D98). */
    fun deviceToday(): String = env.today()

    private val _date = MutableStateFlow(env.today())
    /** The day the page shows. */
    val date: StateFlow<String> = _date.asStateFlow()
    /** True while the page asks for today (no `?date=`): the answer then names the date. */
    private var viewingToday = true
    val day: Loader<FoodDay> = Loader(scope, env.nowMs, env.dayOf) {
        if (viewingToday) readToday().also { _date.value = it.date; readYesterday(it) } else api.food(_date.value)
    }.also { loader -> loader.onLanded = { d -> _dayLog.value = BurnedLog.afterPageLanding(_dayLog.value, d, today()) } }

    // ---- D75: "Gisteren ... Ook vandaag" ----

    private val _yesterday = MutableStateFlow<FoodDay?>(null)
    /** Yesterday's day, read once per visit for the copy preview; null until read, or when the read failed (the row then stays away, silently). */
    val yesterday: StateFlow<FoodDay?> = _yesterday.asStateFlow()
    private var yesterdayRead: String? = null

    /** After today's day loaded and a slot passes the row's conditions 1, 2 and 4: yesterday is read, once per visit (and again on a pull). */
    private fun readYesterday(today: FoodDay) {
        val from = CalendarDate.parse(today.date)?.plusDays(-1)?.toString() ?: return
        if (yesterdayRead == from || FoodText.copySlots(today, env.minuteOfDay()).isEmpty()) return
        yesterdayRead = from
        scope.launch {
            try {
                _yesterday.value = api.food(from)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _yesterday.value = null
            }
        }
    }

    /** The slots of [day] that offer "Ook vandaag" now (today only; the device clock only chooses which slot has started). */
    fun copyRows(day: FoodDay): List<CopyRow> =
        if (day.date != today()) emptyList() else FoodText.copyRows(day, _yesterday.value, env.minuteOfDay())

    private val _copying = MutableStateFlow<Set<MealSlot>>(emptySet())
    /** Slots whose copy runs (the capsule shows the spinner). */
    val copying: StateFlow<Set<MealSlot>> = _copying.asStateFlow()
    private val _copyFailed = MutableStateFlow<Set<MealSlot>>(emptySet())
    /** Slots whose last copy failed ("Niet opgeslagen · Opnieuw"). */
    val copyFailed: StateFlow<Set<MealSlot>> = _copyFailed.asStateFlow()
    private val _copyStale = MutableStateFlow<MealSlot?>(null)
    /** 409 COPY_STALE: `error.COPY_STALE` shows as the result line under this slot's head. */
    val copyStale: StateFlow<MealSlot?> = _copyStale.asStateFlow()
    private val _undo = MutableStateFlow<UndoLine?>(null)
    /** The undo of the page's result line, if that line has one (see [UndoLine]). */
    val undo: StateFlow<UndoLine?> = _undo.asStateFlow()

    /** The result line a copy made: its undo ([undo]) returns focus to the slot's row. */
    private var copyLine: AddedLine? = null
    private val _copyFocus = MutableStateFlow<MealSlot?>(null)
    /** The slot whose "Ook vandaag" takes focus once its row is back (after the undo of a copy); the row calls [copyFocusTaken]. */
    val copyFocus: StateFlow<MealSlot?> = _copyFocus.asStateFlow()
    fun copyFocusTaken() { _copyFocus.value = null }

    /** "Ook vandaag": one POST copies yesterday's slot; then the day is read again and the result line carries the undo. */
    fun copyYesterday(row: CopyRow) {
        val slot = row.slot
        val from = _yesterday.value?.date ?: return
        if (slot in _copying.value) return
        val date = rowDate()
        _copyFailed.value -= slot
        _copyStale.value = null
        _copying.value += slot
        scope.launch {
            try {
                val created = api.copyFood(date, from, slot)
                // The result line names what was CREATED (the 201), not the preview.
                val line = AddedLine(FoodText.copyNames(created.ifEmpty { row.entries }, env.lang()), slot, date = date)
                _added.value = line
                _deleted.value = null
                _undo.value = UndoLine(line, created.map { it.id })
                copyLine = line
                reloadAll()
                // The slot stays busy until the reloaded day answers (data or error): the old empty day must not show a tappable row again.
                day.state.first { it is LoadState.Error || it is LoadState.Data && !it.refreshing }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 409 && e.code == "COPY_STALE") {
                    _copyStale.value = slot
                    _added.value = null
                    _undo.value = null
                    yesterdayRead = null
                    reloadAll()
                } else _copyFailed.value += slot
            } finally {
                _copying.value -= slot
            }
        }
    }

    /**
     * Takes back what the page's result line added: every id is deleted (a 404 counts as done); then the day is read again and
     * `food.deleted` names the same items. A failure keeps the ids that are left and the line (retry deletes only those).
     */
    fun undo(onDone: () -> Unit = {}) {
        val u = _undo.value ?: return
        if (_added.value !== u.line || u.busy) return
        _undo.value = u.copy(busy = true, failed = false)
        scope.launch {
            var left = u.ids
            try {
                for (id in u.ids) {
                    try {
                        api.deleteFoodEntry(id)
                    } catch (e: ApiException) {
                        if (e.status != 404) throw e
                    }
                    left = left - id
                }
                _deleted.value = AddedLine(u.line.name, u.line.slot, date = u.line.date)
                _added.value = null
                _undo.value = null
                // D75 section 3: after the undo of a copy, focus returns to that slot's "Ook vandaag".
                if (u.line === copyLine) _copyFocus.value = u.line.slot
                if (u.line.meal) meals.reload()
                onDone()
                reloadAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _undo.value = UndoLine(u.line, left, failed = true)
            }
        }
    }

    private val _logSaving = MutableStateFlow<LogSaving?>(null)
    /**
     * "Ik heb alles ingevuld" on Gewicht (design D98 section 8, ADR 0022 F38): the section's one saving. It lives here, not in the page, so it
     * goes on when the tab changes; a new visit, a log-out and the mode "no Garmin" drop it ([dropLog], [endLog]).
     */
    val logSaving: StateFlow<LogSaving?> = _logSaving.asStateFlow()
    /** Counts the savings: an answer that arrives for an older one (dropped, replaced) changes nothing. */
    private var logSeq = 0
    /** The session is over (log-out): nothing of it lands, not even the reads behind a PUT that was already sent. */
    private var logEnded = false

    /** "De laatste 8 weken" (GET /api/food/target/history?weeks=8). */
    val history: Loader<dev.opencoach.mobile.api.TargetHistory> = Loader(scope, env.nowMs, env.dayOf) { api.foodTargetHistory(8) }
        // A read that lands moves the phase (design 8 "history lands"); one that was sent before the 204 never lands after it (the read after the
        // 204 replaces it, [Loader.reload] cancels the older one).
        .also { loader -> loader.onLanded = { h -> _logSaving.value = BurnedLog.afterLanding(_logSaving.value, h) } }

    /**
     * A tap on the one button of an open day: [sends] is what the button's line offers. Nothing while a save or the read behind it runs (every
     * button of the section is busy); after a failed save the same PUT; after a failed read the read only.
     */
    fun tapLog(date: String, sends: LogSend) {
        if (logEnded) return
        val tap = BurnedLog.tap(_logSaving.value, date, sends) ?: return
        val mine = ++logSeq
        _logSaving.value = tap.next
        scope.launch {
            if (tap.put) {
                try {
                    if (tap.next.sends == LogSend.COMPLETE) api.putFoodDayComplete(date, true) else api.putFoodDay(date, true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ApiException) {
                    if (mine == logSeq) _logSaving.value = BurnedLog.saveFailed(_logSaving.value, tap.next)
                    return@launch
                }
                if (logEnded) return@launch
                if (mine == logSeq) _logSaving.value = BurnedLog.stored(_logSaving.value, tap.next)
                // The kept Eten day of that date says the same fact (its tick): read again, after the 204.
                loaded()?.takeIf { it.date == date }?.let { day.reload(keepOnError = true) }
            }
            // The read after the 204 starts even when another read is running (it cancels that one: sent before the 204, it may not land after it).
            val before = history.landings
            history.reload(keepOnError = true)
            history.awaitRead()
            if (mine == logSeq && history.landings == before) _logSaving.value = BurnedLog.readFailed(_logSaving.value, tap.next)
        }
    }

    /** The day [date] was closed on Gewicht: a failure of it ends; a save that runs goes on. */
    fun logDayClosed(date: String) { _logSaving.value = BurnedLog.afterClosing(_logSaving.value, date) }

    /** ‹ or ›: a failure ends, a save that runs goes on. */
    fun logWeekMoved() { _logSaving.value = BurnedLog.afterWeekChange(_logSaving.value) }

    /** A new visit of Gewicht, or the mode became "no Garmin": nothing is shown of it any more; a PUT already sent goes on and its 204 still reads. */
    fun dropLog() { logSeq++; _logSaving.value = null }

    /** Log-out: as [dropLog], and nothing that answers later does anything. */
    fun endLog() { logEnded = true; dropLog(); dropDayLog() }

    // ---- ADR 0022 F40: the same block on a day's own page in Eten ----

    private val _dayLog = MutableStateFlow<LogSaving?>(null)
    /** The saving of the day page's one button; another day, or a new visit, drops it. */
    val dayLogSaving: StateFlow<LogSaving?> = _dayLog.asStateFlow()
    private var dayLogSeq = 0

    private fun dropDayLog() { dayLogSeq++; _dayLog.value = null }

    /** A tap on the button of the day page: the PUT, then the day is read again (the server's answer wins, the tick follows). */
    fun tapDayLog(date: String, sends: LogSend) {
        if (logEnded) return
        val tap = BurnedLog.tap(_dayLog.value, date, sends) ?: return
        val mine = ++dayLogSeq
        _dayLog.value = tap.next
        _incompleteFailed.value = false
        scope.launch {
            if (tap.put) {
                try {
                    if (tap.next.sends == LogSend.COMPLETE) api.putFoodDayComplete(date, true) else api.putFoodDay(date, true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ApiException) {
                    if (mine == dayLogSeq) _dayLog.value = BurnedLog.saveFailed(_dayLog.value, tap.next)
                    return@launch
                }
                if (logEnded) return@launch
                if (mine == dayLogSeq) _dayLog.value = BurnedLog.stored(_dayLog.value, tap.next)
                rereadHistory()
            }
            // She may have paged on and back while the PUT ran: the day on show is read after it, whatever became of the saving.
            if (_date.value != date) return@launch
            val before = day.landings
            day.reload(keepOnError = true)
            day.awaitRead()
            if (mine == dayLogSeq && day.landings == before) _dayLog.value = BurnedLog.readFailed(_dayLog.value, tap.next)
        }
    }

    /** "Gegeten en verbrand" says the same fact: a history that was read is read again after a statement. */
    private fun rereadHistory() { if (history.state.value is LoadState.Data) history.reload(keepOnError = true) }

    private val _added = MutableStateFlow<AddedLine?>(null)
    /** The polite line `food.added` / `estimate.saved` for this visit. */
    val added: StateFlow<AddedLine?> = _added.asStateFlow()
    private val _deleted = MutableStateFlow<AddedLine?>(null)
    /** What `food.deleted` names (and the slot head it sits under) for this visit. */
    val deleted: StateFlow<AddedLine?> = _deleted.asStateFlow()

    private val _busyPlanned = MutableStateFlow<Set<String>>(emptySet())
    /** Planned and fixed meals ([PlannedMealItem.key]) whose "Gegeten" runs (the capsule shows the spinner in place). */
    val busyPlanned: StateFlow<Set<String>> = _busyPlanned.asStateFlow()
    private val _failedPlanned = MutableStateFlow<Set<String>>(emptySet())
    /** Planned and fixed meals ([PlannedMealItem.key]) whose last "Gegeten" failed ("Niet opgeslagen · Opnieuw"). */
    val failedPlanned: StateFlow<Set<String>> = _failedPlanned.asStateFlow()
    private val _failedSkip = MutableStateFlow<Set<String>>(emptySet())
    /** The subset of [failedPlanned] whose failed request was a skip or put-back: the retry repeats that PUT, not "Gegeten" (F35.5c). */
    val failedSkip: StateFlow<Set<String>> = _failedSkip.asStateFlow()

    private val _incompleteOverride = MutableStateFlow<Boolean?>(null)
    /** The box as the person set it while the PUT runs; null = what the day says. */
    val incompleteOverride: StateFlow<Boolean?> = _incompleteOverride.asStateFlow()
    private val _incompleteFailed = MutableStateFlow(false)
    val incompleteFailed: StateFlow<Boolean> = _incompleteFailed.asStateFlow()

    private val _hideFailed = MutableStateFlow<Set<Long>>(emptySet())
    /** Garmin items whose hide/show failed. */
    val hideFailed: StateFlow<Set<Long>> = _hideFailed.asStateFlow()

    private val _editor = MutableStateFlow<EditForm?>(null)
    /** The entry editor on screen, or null. */
    val editor: StateFlow<EditForm?> = _editor.asStateFlow()

    /** Vandaag appeared (or returned from Eten): the row is read again. */
    fun reloadRow() {
        // A hard read follows a write: it must not join a read that started before the write answered.
        todayRead = null
        row.reload()
    }

    /** Vandaag's row appeared again (a tab, a page popped): read only when it is stale and not already being read. */
    fun reloadRowIfStale() = row.reloadIfStale()

    /** [keepOnError]: the read behind a write; when it fails the day (and the row) on show stay, there is no Error page for a day that was fine. */
    fun reloadAll(keepOnError: Boolean = false) {
        // One fresh read of today serves both the row and (when it shows today) the day page.
        todayRead = null
        row.reload(keepOnError)
        // Only a day that is the one named by the date: after a shift the loader still holds the old day, and keeping it would show it under the new date (review M2).
        day.reload(keepOnError && loaded()?.date == _date.value)
    }

    /** A day asked for by a door (the coach's `food:<date>` link) that the Eten root has not shown yet; the root takes it when it first appears. */
    private var requestedDay: String? = null

    /** ADR 0025 §7: the Eten tab on [date]. Shown at once when the root is already up; a root that appears later takes [takeRequestedDay]. */
    fun showDay(date: String) {
        requestedDay = date
        daysShown++
        open(date)
    }

    private var daysShown = 0

    /** What the Eten tab showed: its day and the lines of its visit. A pushed day page takes the one store and gives this back ([restore]). */
    class Visit internal constructor(
        internal val date: String, internal val viewingToday: Boolean, internal val added: AddedLine?, internal val deleted: AddedLine?,
        internal val undo: UndoLine?, internal val copyLine: AddedLine?, internal val daysShown: Int,
    )

    fun keepVisit(): Visit = Visit(_date.value, viewingToday, _added.value, _deleted.value, _undo.value, copyLine, daysShown)

    /** The tab's day is back, with its lines. Not when a door asked for another day since: that day is the newer wish. */
    fun restore(visit: Visit) {
        if (visit.daysShown != daysShown) return
        newVisit()
        viewingToday = visit.viewingToday
        _date.value = visit.date
        _added.value = visit.added
        _deleted.value = visit.deleted
        _undo.value = visit.undo
        copyLine = visit.copyLine
        day.reload()
        meals.reload()
    }

    /** The day a door asked for, once; null when none. */
    fun takeRequestedDay(): String? = requestedDay.also { requestedDay = null }

    /** Eten opened on [date] (null = today). The lines of an earlier visit go. */
    fun open(date: String?) {
        newVisit()
        env.portions.ensureLoaded()
        viewingToday = date == null || date >= today()
        _date.value = date ?: today()
        day.reload()
        meals.reload()
    }

    /** A pull or ↻ on the day page: everything is read again, yesterday's preview too. */
    fun pull() {
        yesterdayRead = null
        reloadAll()
        meals.reload()
    }

    fun newVisit() {
        meals.closeSave()
        meals.clearNotice()
        _added.value = null
        _deleted.value = null
        _undo.value = null
        _copyStale.value = null
        _copyFailed.value = emptySet()
        _copyFocus.value = null
        copyLine = null
        _yesterday.value = null
        yesterdayRead = null
        _failedPlanned.value = emptySet()
        _failedSkip.value = emptySet()
        _plannedFocus.value = null
        _incompleteFailed.value = false
        _incompleteOverride.value = null
        _hideFailed.value = emptySet()
        dropDayLog()
        closeEditor()
    }

    val canGoNext: Boolean get() = _date.value < today()

    fun previous() = shift(-1)
    fun next() { if (canGoNext) shift(1) }

    private fun shift(days: Long) {
        // A save of the save form runs: its answer belongs to the day it was sent for (review S2).
        if (meals.saveRunning) return
        val current = CalendarDate.parse(_date.value) ?: return
        val target = current.plusDays(days).toString()
        requestedDay = null
        _date.value = target
        viewingToday = target >= today()
        meals.closeSave()
        meals.clearNotice()
        _added.value = null
        _deleted.value = null
        _undo.value = null
        _copyStale.value = null
        _incompleteOverride.value = null
        dropDayLog()
        day.reload()
    }

    /**
     * The Eten tab was selected: the day is read again, hard, and so is the list of "Mijn maaltijden" (its count on the door is as old as its last
     * read: a meal saved on another device shows with the tab; review S5).
     */
    fun tabSelected() {
        reloadAll()
        meals.reload()
    }

    /** The loaded day, if it has arrived. */
    fun loaded(): FoodDay? = (day.state.value as? LoadState.Data)?.value

    /** #235: the date of the rows on screen. While the next day loads they are still the old day's. */
    private fun rowDate(): String = loaded()?.date ?: _date.value

    // ---- planned meals: one tap (food.md 3.1) ----

    /** True when the meal has no calories: "Gegeten" then opens Snel with the name (F1.6) instead of posting. */
    fun needsQuick(meal: PlannedMealItem): Boolean = meal.kcalPerServing == null

    /** "Gegeten": POST PLANNED with 1 serving, then the day is read again and the polite line shows. */
    fun eatPlanned(meal: PlannedMealItem, on: String = rowDate()) {
        val key = meal.key
        if (needsQuick(meal) || key in _busyPlanned.value) return
        _failedPlanned.value -= key
        _failedSkip.value -= key
        _busyPlanned.value += key
        val sentOn = on
        scope.launch {
            try {
                // F21: a fixed meal posts only its id (the server writes one line per item and ignores client values).
                api.addFoodEntry(
                    if (meal.fixedMealId != null) FoodEntryInput(date = sentOn, slot = meal.slot, source = FoodSource.PLANNED, fixedMealId = meal.fixedMealId)
                    else FoodEntryInput(
                        date = sentOn, slot = meal.slot, source = FoodSource.PLANNED, name = meal.recipeName, amount = 1.0, unit = FoodUnit.SERVING,
                        plannedMealId = meal.plannedMealId, servings = 1.0,
                    ),
                )
                _added.value = AddedLine(meal.recipeName, meal.slot, date = sentOn)
                _undo.value = null
                _copyStale.value = null
                reloadAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _failedPlanned.value += key
            } finally {
                _busyPlanned.value -= key
            }
        }
    }

    // ---- F35: "Niet gegeten" and "Terugzetten" ----

    private val _plannedFocus = MutableStateFlow<PlannedFocus?>(null)
    /** Where accessibility focus goes once the day is read again after a tapped skip or put-back (F35.5c); the row that takes it calls [plannedFocusTaken]. */
    val plannedFocus: StateFlow<PlannedFocus?> = _plannedFocus.asStateFlow()
    fun plannedFocusTaken() { _plannedFocus.value = null }

    /**
     * "Niet gegeten": PUT skipped true, then the day is read again. [focus] is true for the link (focus moves to the skipped line's
     * "Terugzetten"), false for the swipe (focus moves only if it was already inside the row, which the row decides).
     */
    fun skipPlanned(meal: PlannedMealItem, focus: Boolean = true) = setSkipped(meal, true, focus)

    /** "Terugzetten": PUT skipped false, then the day is read again. */
    fun unskipPlanned(meal: PlannedMealItem, focus: Boolean = true) = setSkipped(meal, false, focus)

    private fun setSkipped(meal: PlannedMealItem, skipped: Boolean, focus: Boolean) {
        val key = meal.key
        // One request per row: it shares the key of "Gegeten".
        if (key in _busyPlanned.value) return
        _failedPlanned.value -= key
        _failedSkip.value -= key
        _busyPlanned.value += key
        val date = rowDate()
        scope.launch {
            try {
                api.setFoodMealSkipped(date, meal, skipped)
                if (focus) _plannedFocus.value = PlannedFocus(key, meal.slot, if (skipped) PlannedFocusTarget.UNSKIP else PlannedFocusTarget.EAT)
                reloadAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == "MEAL_NOT_FOUND") {
                    // The plan changed meanwhile: the day is read again and the row may be gone, so focus goes to the slot's heading.
                    if (focus) _plannedFocus.value = PlannedFocus(key, meal.slot, PlannedFocusTarget.HEADING)
                    reloadAll()
                } else {
                    _failedPlanned.value += key
                    _failedSkip.value += key
                }
            } finally {
                _busyPlanned.value -= key
            }
        }
    }

    // ---- the incomplete toggle: saves on tap (D59) ----

    fun setIncomplete(on: Boolean) {
        val date = rowDate()
        _incompleteFailed.value = false
        _incompleteOverride.value = on
        scope.launch {
            try {
                api.putFoodDay(date, on)
                loaded()?.takeIf { it.date == date }?.let { day.set(it.copy(incomplete = on)) }
                _incompleteOverride.value = null
                // F40.2: the tick and the line never contradict: a day before today is read again, and its line follows.
                if (date < today()) {
                    dropDayLog()
                    rereadHistory()
                    if (_date.value == date) day.reload(keepOnError = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _incompleteOverride.value = null
                _incompleteFailed.value = true
            }
        }
    }

    // ---- Garmin items: hide / show (PATCH hidden, saves on tap) ----

    fun hideGarmin(entry: FoodEntry, hidden: Boolean) {
        _hideFailed.value -= entry.id
        scope.launch {
            try {
                api.hideFoodEntry(entry.id, hidden)
                reloadAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _hideFailed.value += entry.id
            }
        }
    }

    // ---- the entry editor ----

    /** Opens the editor of the loaded entry [id]; false when it is not there (or is a Garmin item, which has no editor). */
    fun openEditor(id: Long): Boolean {
        // Already open, or its lookup is running: a day reload must not start a second lookup.
        if (_editor.value?.entry?.id == id) return true
        if (_editorRequested.value == id && lookup?.isActive == true) return true
        val held = loaded() ?: return false
        val entry = held.entries.firstOrNull { it.id == id && it.source != FoodSource.GARMIN && it.editable } ?: return false
        // A save of the save form runs: the editor waits (review S2).
        if (meals.saveRunning) return false
        meals.closeSave()
        // Another entry was asked for before: its answer must not replace this one.
        lookup?.cancel()
        _editor.value?.cancelEstimate()
        _editor.value = null
        _editorError.value = null
        _editorRequested.value = id
        val code = entry.productCode
        if (entry.source == FoodSource.OFF && entry.unit == FoodUnit.SERVING && code != null) {
            // F12.2: an OFF entry in servings first loads the product for its unit, serving size and label; an error shows its own line.
            lookup = scope.launch {
                try {
                    val p = api.foodProductByBarcode(code)
                    if (_editorRequested.value == id) _editor.value = makeEditor(entry.copy(servingG = p.servingG, servingLabel = p.servingLabel), if (p.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, held.date)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    if (_editorRequested.value == id) _editorError.value = e
                }
            }
            return true
        }
        _editor.value = makeEditor(entry, if (entry.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, held.date)
        return true
    }

    private var lookup: kotlinx.coroutines.Job? = null
    private val _editorRequested = MutableStateFlow<Long?>(null)
    /** The entry whose editor was asked for: while its product loads the row (docked) or the sheet (phone) shows the pending state, or the error. */
    val editorRequested: StateFlow<Long?> = _editorRequested.asStateFlow()

    /** [on]: the day the entry was read from (not the date on show: that moves first when she pages). */
    private fun makeEditor(entry: FoodEntry, productUnit: FoodUnit, on: String) = EditForm(
        env, entry,
        // D75: editing or deleting an entry ends the undo of the line that added it.
        onSaved = { _undo.value = null; reloadAll() },
        onDeleted = { name, slot -> _deleted.value = AddedLine(name, slot, date = on); _added.value = null; _undo.value = null; _copyStale.value = null; reloadAll() },
        onGone = { reloadAll() },
        productUnit = productUnit,
        describing = describeProbe,
    )

    /** F32.5: whether describing is available, for the editor's coach link; [FoodAddStore] sets it (it knows the coach profile and the model). */
    var describeProbe: DescribeProbe = DescribeProbe()

    private val _editorError = MutableStateFlow<ApiException?>(null)
    /** The product of an OFF entry in servings could not be loaded: its error line shows instead of the editor. */
    val editorError: StateFlow<ApiException?> = _editorError.asStateFlow()

    fun closeEditor() {
        lookup?.cancel()
        // F32: a coach estimate still running for this editor is dropped with it (it must not fill a dead form or count twice after a reopen).
        _editor.value?.cancelEstimate()
        _editor.value = null
        _editorError.value = null
        _editorRequested.value = null
    }

    /** An add flow finished one commit: the day is read again and the line shows under the slot head. */
    fun added(line: AddedLine, undoIds: List<Long> = emptyList(), shown: String? = null) {
        // [shown] is the day on show when the POST was sent. An answer that finds another day on show (she paged on while the POST ran): the data is
        // read again, but the line and its undo would name entries that are not on this page. The entries' own day does not matter here (review M1).
        if (shown != null && shown != _date.value) { reloadAll(); return }
        _added.value = line
        _deleted.value = null
        _copyStale.value = null
        meals.clearNotice()
        _undo.value = if (undoIds.isEmpty()) null else UndoLine(line, undoIds)
        reloadAll()
    }
}

// ---- The add flow ----

/** The search pane's states (food.md 4.4): inline in the pane, one sentence, never a toast. */
sealed interface SearchState {
    data object Idle : SearchState
    /** [barcode]: a lookup by code (`food.barcode.looking`), else a search (the spinner by "Zoek"). */
    data class Loading(val barcode: Boolean) : SearchState
    data class Results(val query: String, val products: List<FoodProduct>, val recipes: List<FoodRecipe>) : SearchState {
        /** F18.2: results with a known kcal per 100, in the order given. */
        val known: List<FoodProduct> get() = products.filter { it.per100.kcal != null }
        /** F18.2: results without kcal (the collapsed group). */
        val unknown: List<FoodProduct> get() = products.filter { it.per100.kcal == null }
        /** F18.2: no product has a kcal: the list shows open under `food.search.allUnknown`. */
        val allUnknown: Boolean get() = products.isNotEmpty() && known.isEmpty()
    }
    data class None(val query: String) : SearchState
    /** [error] null = the query is under 3 characters (nothing was called). [recipes] still show when Open Food Facts failed. */
    data class Problem(val error: ApiException?, val query: String, val recipes: List<FoodRecipe> = emptyList()) : SearchState {
        val tooShort: Boolean get() = error == null
        val code: String? get() = error?.code
    }
}

/** The describe pane's states (food.md 4.8). */
sealed interface EstimateState {
    data object Idle : EstimateState
    data object Working : EstimateState
    /** [tooShort]: under 3 characters, nothing was sent. [error] is the server's answer. */
    data class Problem(val error: ApiException?, val tooShort: Boolean = false) : EstimateState
}

/** Where the scan button stands. */
enum class ScanState { IDLE, DENIED }

/** What the add flow shows besides the method panes: the pushed steps (a sheet's own stack on the phone). */
sealed interface AddStep {
    data object Root : AddStep
    data class Amount(val form: AmountForm) : AddStep
    data class Recipe(val form: RecipeForm) : AddStep
    data class Estimate(val form: EstimateConfirmForm) : AddStep
    /** ADR 0022 F28.6c, d: the own-product form (new or changing one); a step like the amount step. */
    data class Own(val form: OwnProductForm) : AddStep
    /** After a scan: the product is being looked up, or it was not found, or the lookup failed. The code is never in it (the screen never shows digits). */
    data class Lookup(val state: LookupState) : AddStep
}

/** The states of the product step after a scan (the found state is [AddStep.Amount]). */
sealed interface LookupState {
    /** [slow]: Open Food Facts has not answered after [FoodAddStore.SLOW_AFTER_MS]. */
    data class Loading(val slow: Boolean = false) : LookupState
    /** 404 PRODUCT_NOT_FOUND. */
    data object NotFound : LookupState
    /** 429 FOOD_RATE_LIMIT, 502 FOOD_SOURCE_UNAVAILABLE, or no answer in time / no network (`code` null: shown as unavailable). */
    data class Problem(val code: String?) : LookupState
}

/**
 * The add flow (food.md 4-5): Gepland / Zoeken / Beschrijven / Snel and the steps that follow. The search runs only on a
 * submit (min 3, cap 80, ADR 0022 section 4); a typed 8-14 digit code is a barcode lookup; a scan hands its code to the
 * same lookup. Every commit is its own POST; the container stays open after an add.
 */
class FoodAddStore(
    private val env: FoodEnv,
    private val food: FoodStore,
    val scanner: BarcodeScanner = NoScanner,
    /** `enabled` of the coach profile when it is known (the describe pane opens in its off state without it). */
    private val coachEnabled: () -> Boolean? = { null },
    /** `providerName` of the coach connection, or null (`provider.unknown`). */
    private val providerName: () -> String? = { null },
    /** Whether a language model is linked, when known (`provider` of the connection is not "none"). */
    private val modelLinked: () -> Boolean? = { null },
    /** Called when the flow opens: reads what the describe pane needs to know beforehand (the coach profile and the model). */
    private val warm: () -> Unit = {},
    /** What [coachOff] and [provider] read: the describe pane collects these so it redraws when they arrive. */
    val watch: List<StateFlow<Any?>> = emptyList(),
    /** ADR 0029: the camera and the photo library of the platform; none on the JVM. */
    val photos: PhotoPicker = NoPhotoPicker,
    /** ADR 0022 F26: the describe text on the device (nothing else, never the photo); none = memory only, as before. */
    private val drafts: dev.opencoach.mobile.settings.FoodDraftStore? = null,
) {
    private val scope = env.scope
    private val api = env.api

    init {
        // F32.5: the entry editor offers "Laat de coach schatten" under the same availability as the describe pane.
        food.describeProbe = DescribeProbe({ describeAvailable() }, watch, warm)
    }

    private val _date = MutableStateFlow(env.today())
    val date: StateFlow<String> = _date.asStateFlow()
    private val _method = MutableStateFlow(AddMethod.SEARCH)
    /** The person's choice; [effectiveMethod] falls back to Zoeken when Gepland has nothing left. */
    val method: StateFlow<AddMethod> = _method.asStateFlow()
    private val _step = MutableStateFlow<AddStep>(AddStep.Root)
    val step: StateFlow<AddStep> = _step.asStateFlow()
    private val _result = MutableStateFlow<AddedLine?>(null)
    /** The polite line under the method switch after an add. */
    val result: StateFlow<AddedLine?> = _result.asStateFlow()

    /** F36: "Mijn maaltijden" in the add flow: the door, the list, the log step and the change page (D97). */
    val meals: SavedMealFlow = SavedMealFlow(env, food, object : MealHost {
        override fun slot() = recentSlotNow()
        override fun slotMissing() { _recentSlotMissing.value = true; _recentSlotAsks.value += 1 }
        override fun slotUsed() { _recentSlot.value = defaultSlot(); _recentSlotMissing.value = false }
        override fun interacted() = this@FoodAddStore.interacted()
        override fun ownPending() = _ownPending.value
        override fun date() = _date.value
        override fun result(line: AddedLine) = showResult(line)
        override fun clearResult() { _result.value = null }
    })

    /** The root shows ONE line at any time, the newest: a result takes the place of a notice of the meals flow (review S2). */
    private fun showResult(line: AddedLine) {
        _result.value = line
        meals.resultShown()
        // The notice of the list page is that page's own line ("back" clears it); only a notice at the root gives way (review N1).
        if (meals.page.value == MealPage.Root) meals.clearNotice()
    }

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _search = MutableStateFlow<SearchState>(SearchState.Idle)
    val search: StateFlow<SearchState> = _search.asStateFlow()
    /** "Eerder toegevoegd": no API call to Open Food Facts; a failure is silent (no section). */
    val recent: Loader<FoodRecent> = Loader(scope) {
        // A new list can move the items to other positions: a failed line or a spinner keyed by an old position would land under another item.
        api.foodRecent(20).also { _recentFailed.value = emptySet(); _recentBusy.value = emptySet() }
    }
    /** ADR 0022 F28.6a: the person's own products, read once per open; a failure shows no section (no error is shown for it). */
    val ownProducts: Loader<dev.opencoach.mobile.api.OwnProducts> = Loader(scope) { api.ownProducts() }

    /** F28.6a: the own products that match the search field now (name or brand, at least 2 code points, at most 5); a pure filter, no request. */
    fun ownRows(text: String = _query.value): List<FoodProduct> =
        FoodText.ownMatches((ownProducts.state.value as? LoadState.Data)?.value?.products.orEmpty(), text)
    private val _scan = MutableStateFlow(ScanState.IDLE)
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private val _estimateText = MutableStateFlow("")
    val estimateText: StateFlow<String> = _estimateText.asStateFlow()
    private val _estimate = MutableStateFlow<EstimateState>(EstimateState.Idle)
    val estimate: StateFlow<EstimateState> = _estimate.asStateFlow()
    private val _photo = MutableStateFlow<PhotoAttachment?>(null)
    /** ADR 0029: the photo attached to the describe field; never kept after the request (a success drops it). */
    val photo: StateFlow<PhotoAttachment?> = _photo.asStateFlow()
    private val _photoUnreadable = MutableStateFlow(false)
    /** The picked item could not be read: `photo.invalid` shows under the field. */
    val photoUnreadable: StateFlow<Boolean> = _photoUnreadable.asStateFlow()

    /** Whether "Maak een foto" is offered: a camera that exists and is not refused (else only the library). */
    fun canTakePhoto(): Boolean = photos.cameraAvailable && photos.access() != CameraAccess.DENIED

    /** The "Foto" button's two choices: the shell shows the camera or the library, and the result is attached. */
    fun attachPhoto(source: PhotoSource) {
        if (_estimate.value == EstimateState.Working) return
        if (source == PhotoSource.CAMERA && !canTakePhoto()) return
        // The slot shows at once, busy, until the pick ends; a cancel or a refusal leaves no slot.
        _photoPreparing.value = true
        photos.pick(source) { result ->
            _photoPreparing.value = false
            when (result) {
                is PhotoResult.Picked -> { _photo.value = result.photo; _photoUnreadable.value = false; clearPhotoProblem(); touchDraft() }
                PhotoResult.Unreadable -> { _photoUnreadable.value = true }
                PhotoResult.Cancelled, PhotoResult.Denied -> {}
            }
        }
    }

    private val _photoPreparing = MutableStateFlow(false)
    /** A photo was asked for and is not in yet: the slot shows busy and "Schat in" waits. */
    val photoPreparing: StateFlow<Boolean> = _photoPreparing.asStateFlow()

    fun removePhoto() {
        _photo.value = null
        _photoUnreadable.value = false
        clearPhotoProblem()
    }

    private fun clearPhotoProblem() {
        val p = _estimate.value as? EstimateState.Problem
        if (p != null && (p.tooShort || p.error?.code == "PHOTO_INVALID" || p.error?.code == "PHOTO_UNSUPPORTED")) _estimate.value = EstimateState.Idle
    }

    private val _quickReady = MutableStateFlow(newQuick())
    /** The Snel form (made anew after every add, so its fields are empty again). */
    val quick: StateFlow<QuickForm> = _quickReady.asStateFlow()

    private fun newQuick(preset: NutritionFields = NutritionFields(), slot: MealSlot? = defaultSlot()): QuickForm =
        _date.value.let { on -> QuickForm(env, on, slot, preset, onSaved = { name, s -> committed(AddedLine(name, s, date = on)) }) }

    /** food.md 4.2: for today by the clock; for another day no default (a guessed slot for yesterday would be fake data). */
    fun defaultSlot(on: String = _date.value): MealSlot? = if (on == food.today()) FoodText.slotByClock(env.minuteOfDay()) else null

    /** The planned meals of this day that are not logged yet. */
    fun planned(): List<PlannedMealItem> = food.loaded()?.takeIf { it.date == _date.value }?.plannedMeals?.filter { !it.logged }.orEmpty()

    /** F31.1: the order of use, spelled out (not the enum order): Gepland (only while a meal waits), Beschrijven, Zoeken, Snel. */
    fun methods(): List<AddMethod> =
        if (planned().isEmpty()) listOf(AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK)
        else listOf(AddMethod.PLANNED, AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK)

    /**
     * F31.2 (a): Gepland while a meal waits, else Beschrijven unless describing is KNOWN to be unavailable (coach known off, or no model
     * known to be linked: unknown counts as available), else Zoeken.
     */
    private fun defaultMethod(): AddMethod = when {
        planned().isNotEmpty() -> AddMethod.PLANNED
        !coachOff() && !modelUnlinked() -> AddMethod.DESCRIBE
        else -> AddMethod.SEARCH
    }

    /** F31.2 (b): the person has interacted: a pick, a typed character in any pane, a photo, a result ("+", "Gegeten") or a step. */
    private fun interacted(): Boolean =
        userChose || _query.value.isNotEmpty() || _estimateText.value.isNotEmpty() || _photo.value != null || _result.value != null ||
            _step.value !is AddStep.Root || quick.value.fields.name.value.isNotEmpty() || quick.value.fields.kcal.value.isNotEmpty() ||
            meals.touched()

    /** The default last shown before any interaction: after one a late availability answer never changes the method (F31.2 (b)). */
    private var settled: AddMethod? = null

    /** Until the person picks a segment, Gepland is the default while the day has a planned meal (it may arrive after the flow opened). */
    private val _chose = MutableStateFlow(false)
    /**
     * Whether the person has picked a method. Part of the emitted state: while Gepland is the default ([effectiveMethod]) the raw [method]
     * may already be SEARCH, so picking Zoeken changes nothing in [method] and the pane would not redraw (B3).
     */
    val chose: StateFlow<Boolean> = _chose.asStateFlow()
    private var userChose: Boolean
        get() = _chose.value
        set(v) { _chose.value = v }

    /** F31.2 (d): a picked method that is gone (Gepland after its last meal was eaten) shows the default of (a) computed now. */
    fun effectiveMethod(): AddMethod = when {
        userChose -> _method.value.takeIf { it in methods() } ?: defaultMethod()
        interacted() -> settled?.takeIf { it in methods() } ?: defaultMethod()
        else -> defaultMethod().also { settled = it }
    }

    /** The coach is known to be off: the describe pane shows its off state instead of the field. */
    fun coachOff(): Boolean = coachEnabled() == false

    fun provider(): String? = providerName()

    /** No model is linked (known before the call, coach on): the pane opens like the off state, with the link (F5 review). */
    fun modelUnlinked(): Boolean = coachEnabled() == true && modelLinked() == false

    /** The add flow opens on [date]: everything starts clean; the method is the default of F31.2 (a) until the person interacts. */
    fun open(date: String) {
        sessionOpen = true
        settled = null
        lookupJob?.cancel()
        // F17.3: unsent input of the same date, touched within 3 hours of this session, survives a close and a reopen.
        val keep = draftKept(date)
        // Another day does not end it: it waits (one, the newest wins) and comes back with its own day. The docked panel changes day by itself (#233).
        val now = env.nowMs()
        val leaving = draftAt?.takeIf { !keep && _date.value != date && now - it < DRAFT_KEPT_MS && hasDraft() }?.let {
            Shelved(_date.value, it, _estimateText.value, _photo.value, parked?.step ?: _step.value as? AddStep.Estimate, userChose, _method.value)
        }
        val waiting = shelved?.takeIf { it.date == date }
        val back = waiting?.takeIf { now - it.at < DRAFT_KEPT_MS }
        if (waiting != null) {
            shelved = null
            if (back == null) drafts?.clear(date)
        }
        if (leaving != null) shelved = leaving
        // F26.5: a fresh process (nothing in memory) reads the stored describe text once; a record that does not fit is deleted by the read.
        val restored = if (draftAt == null && _estimateText.value.isEmpty() && back == null) drafts?.read(date, now) else null
        // What is in memory for this day and too old, or emptied, takes its record with it.
        if (!keep && draftAt != null && leaving == null) drafts?.clear(_date.value)
        _date.value = date
        // F17.6: a flow closed on Snel ("zelf invullen") comes back on its kept estimate.
        if (keep) parked?.let { _step.value = it.step }
        park(null)
        if (!keep) _step.value = back?.estimate ?: AddStep.Root else if (_step.value !is AddStep.Estimate) _step.value = AddStep.Root
        _result.value = null
        meals.reset()
        food.meals.ensure()
        _recentSlot.value = defaultSlot()
        _recentSlotMissing.value = false
        _recentBusy.value = emptySet()
        _recentFailed.value = emptySet()
        _query.value = ""
        _search.value = SearchState.Idle
        if (!keep) {
            _estimateText.value = back?.text.orEmpty()
            _estimate.value = EstimateState.Idle
            _photo.value = back?.photo
            _photoUnreadable.value = false
            draftAt = back?.at
            // The other day may have taken the one record: the returned text is kept on the device again.
            if (back != null) drafts?.write(date, back.text, back.at)
        }
        _photoPreparing.value = false
        _quickReady.value = newQuick()
        _scan.value = if (scanner.supported && scanner.access() == CameraAccess.DENIED) ScanState.DENIED else ScanState.IDLE
        userChose = keep && userChose
        if (back != null) {
            val describing = back.text.isNotBlank() || back.photo != null || back.estimate != null
            userChose = back.userChose || describing
            _method.value = if (back.userChose) back.method else AddMethod.DESCRIBE
        }
        if (!userChose) _method.value = defaultMethod()
        // F26.5: the flow opens on Beschrijven with the stored text (the method follows kept text, F17.6), the meal by the clock.
        if (restored != null && !keep) {
            _estimateText.value = restored.text
            draftAt = restored.at
            userChose = true
            _method.value = AddMethod.DESCRIBE
        }
        // F17.4: "Foto" on the Eten day starts on Beschrijven, whatever the open above decided.
        if (_photoRequested.value) {
            userChose = true
            _method.value = AddMethod.DESCRIBE
            // F17.6: a new photo means a new estimate, also for one that waited on this day.
            if (_step.value is AddStep.Estimate) _step.value = AddStep.Root
        }
        recent.reload()
        ownProducts.reload()
        env.portions.ensureLoaded()
        warm()
    }

    // ---- F17.3: unsent input kept in memory ----

    private var draftAt: Long? = null

    /** The unsent input of the day the flow left, kept until the flow opens on that day again. The photo stays in memory only. */
    private class Shelved(
        val date: String, val at: Long, val text: String, val photo: PhotoAttachment?, val estimate: AddStep.Estimate?,
        val userChose: Boolean, val method: AddMethod,
    ) {
        /** Its estimate answered: the photo leaves memory with the answer (F17.6, ADR 0029). */
        fun answered(estimate: AddStep.Estimate, at: Long) = Shelved(date, at, text, null, estimate, userChose, method)
        fun withoutPhoto() = Shelved(date, at, text, null, estimate, userChose, method)
    }
    private var shelved: Shelved? = null

    /** The record of the day on show goes; the waiting day's text takes the one record back. */
    private fun dropRecord() {
        drafts?.clear(_date.value)
        shelved?.takeIf { it.text.isNotBlank() }?.let { drafts?.write(it.date, it.text, it.at) }
    }

    private fun hasDraft(): Boolean = _estimateText.value.isNotBlank() || _photo.value != null || _step.value is AddStep.Estimate || parked != null

    /** F17.6: the kept estimate while Snel is open for one of its dropped names ([name]; null for the unnamed one). */
    private class Parked(val step: AddStep.Estimate, val name: String?)
    private var parked: Parked? = null
    private val _ownPending = MutableStateFlow(false)
    /** Snel is open for "zelf invullen": the estimate is kept and "Annuleren" brings it back. */
    val ownPending: StateFlow<Boolean> = _ownPending.asStateFlow()

    private fun park(value: Parked?) {
        parked = value
        _ownPending.value = value != null
        meals.refreshDoor()
    }

    /** "Annuleren" in Snel after "zelf invullen": back on the kept estimate, the name still in its line (nothing was added). */
    fun cancelOwn() {
        val p = parked ?: return
        park(null)
        _step.value = p.step
        touchDraft()
    }

    private fun touchDraft() { draftAt = env.nowMs() }

    private fun draftKept(date: String): Boolean {
        val at = draftAt ?: return false
        return _date.value == date && env.nowMs() - at < DRAFT_KEPT_MS && hasDraft()
    }

    /** A successful add: the draft is gone (text, photo, the unconfirmed estimate). */
    private fun clearDraft() {
        _estimateText.value = ""
        _estimate.value = EstimateState.Idle
        _photo.value = null
        _photoUnreadable.value = false
        park(null)
        draftAt = null
        dropRecord()
    }

    // ---- F17.4: "Foto" on the Eten day ----

    private val _photoRequested = MutableStateFlow(false)
    /** The day's "Foto" button asked for a picture: the describe pane takes the request once it is on screen ([takePhotoRequest]). */
    val photoRequested: StateFlow<Boolean> = _photoRequested.asStateFlow()

    /** Beschrijven is where "Foto" can work: the coach is on and a model is linked (or not known to be missing). */
    fun describeAvailable(): Boolean = coachEnabled() == true && modelLinked() == true

    /**
     * "Foto" on the Eten day: the add flow on [date], on Beschrijven, and the picture is asked for as soon as the pane shows. A new photo
     * means a new estimate: a kept unconfirmed estimate of this date is dropped (F17.6), the kept text stays.
     */
    fun openWithPhoto(date: String) {
        if (draftKept(date)) {
            park(null)
            if (_step.value is AddStep.Estimate) _step.value = AddStep.Root
        }
        _photoRequested.value = true
        open(date)
    }

    /** The describe pane is up: true once for a pending "Foto" request. */
    fun takePhotoRequest(): Boolean {
        if (!_photoRequested.value) return false
        _photoRequested.value = false
        return true
    }

    /** The camera when there is one, else the library. */
    fun attachPhotoDefault() = attachPhoto(if (canTakePhoto()) PhotoSource.CAMERA else PhotoSource.LIBRARY)

    /** ADR 0030: the portion words (the list of the endpoint, the local copy until it answers). */
    val portions: PortionCatalog get() = env.portions

    private var sessionOpen = false

    /** A screen of the flow appeared: start it clean unless it is already open on [date] (a pushed step, or Snel filled by a planned meal). */
    fun ensureOpen(date: String) {
        if (!sessionOpen || _date.value != date) open(date)
    }

    /** The sheet or panel closed: the next appearance starts clean. */
    fun close() {
        sessionOpen = false
        _photoRequested.value = false
        // The 3 hours of a kept draft count from the moment the flow closed.
        if (hasDraft()) touchDraft()
    }

    /**
     * The "+" sheet closed: the next appearance starts clean. D97: a sheet closed on a meal page starts at the root next time, and the docked panel shares
     * the flow, so it is at its root too (always: wide or not; review M1).
     */
    fun sheetClosed() {
        close()
        meals.setSheetOpen(false)
        meals.reset()
        // #233: the docked panel stays on screen, so it starts its own session now, on the day Eten shows (the sheet may have added to another).
        if (meals.docked.value) open(food.date.value)
    }

    /** A planned meal without calories: the flow opens on Snel with the recipe name filled in (F1.6). */
    fun openWithQuick(date: String, name: String, slot: MealSlot) {
        open(date)
        quickFor(name, slot)
    }

    fun selectMethod(value: AddMethod) {
        // A pending "Foto" request is for the pane it opened on; choosing another method ends it.
        _photoRequested.value = false
        userChose = true
        _method.value = value
    }

    /** Back to the method pane (native back from a step, "‹ Zoeken" docked). */
    fun back() {
        lookupJob?.cancel()
        _step.value = AddStep.Root
    }

    private fun committed(line: AddedLine) {
        val p = parked
        if (p != null) {
            // F17.6: an add made while the estimate is kept ends in the estimate again; a Snel add took the name it was opened for.
            if (_step.value is AddStep.Root) p.step.form.ownAdded(p.name)
            park(null)
            _step.value = p.step
            touchDraft()
        } else {
            clearDraft()
            _step.value = AddStep.Root
        }
        showResult(line)
        _quickReady.value = newQuick()
        food.added(line)
        recent.reload()
    }

    // ---- Zoeken ----

    fun setQuery(value: String) {
        _query.value = FoodText.capCodePoints(value, FoodText.MAX_QUERY)
        // Typing is the person's own action: an ask for a row that was not on screen must not take focus out of the field later (review S2).
        meals.dropFocusAsk()
    }

    /** "Zoek" / the keyboard's search key: never as you type. */
    fun submit() {
        // The keyboard's search key and the button must not spend Open Food Facts' bucket twice.
        if (_search.value is SearchState.Loading) return
        val q = _query.value.trim()
        if (FoodText.isBarcodeQuery(q)) { lookupBarcode(q); return }
        if (FoodText.codePoints(q) < FoodText.MIN_QUERY) { _search.value = SearchState.Problem(null, q); return }
        _search.value = SearchState.Loading(barcode = false)
        scope.launch {
            val recipes = async { try { api.foodRecipes(q).recipes } catch (e: CancellationException) { throw e } catch (_: ApiException) { emptyList() } }
            val products = async { try { Result.success(api.foodProducts(q).products) } catch (e: CancellationException) { throw e } catch (e: ApiException) { Result.failure(e) } }
            val found = products.await()
            val mealie = recipes.await()
            _search.value = found.fold(
                onSuccess = { p -> if (p.isEmpty() && mealie.isEmpty()) SearchState.None(q) else SearchState.Results(q, p, mealie) },
                onFailure = { e -> SearchState.Problem(e as? ApiException ?: ApiException(ApiException.Kind.INVALID_RESPONSE), q, mealie) },
            )
        }
    }

    /** "Zoek op naam": clears the field (the focus goes into it). */
    fun searchByName() {
        _query.value = ""
        _search.value = SearchState.Idle
    }

    /** "Snel invoeren": Snel with what was searched for as the name. */
    fun toQuick(name: String? = null) {
        quickFor(name ?: _query.value.trim(), defaultSlot())
    }

    private fun lookupBarcode(code: String) {
        _search.value = SearchState.Loading(barcode = true)
        scope.launch {
            try {
                val product = api.foodProductByBarcode(code)
                _search.value = SearchState.Idle
                openProduct(product)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _search.value = SearchState.Problem(e, code)
            }
        }
    }

    // ---- scan (app only) ----

    /** The scan button: the scanner shows itself and hands the first EAN/UPC to the barcode lookup. */
    fun scanBarcode() {
        if (!scanner.supported) return
        if (scanner.access() == CameraAccess.DENIED) { _scan.value = ScanState.DENIED; return }
        scanner.scan { result ->
            when (result) {
                // The code goes straight to the product step: never into the search field, never on screen.
                is ScanResult.Code -> { _scan.value = ScanState.IDLE; lookupScanned(result.code) }
                ScanResult.Denied -> _scan.value = ScanState.DENIED
                ScanResult.Cancelled -> {}
            }
        }
    }

    private var scannedCode: String? = null
    private var lookupJob: kotlinx.coroutines.Job? = null

    /**
     * The product step (docs/design: redesign of the flow after a scan): the step opens at once with a calm loading state, says after
     * [SLOW_AFTER_MS] that Open Food Facts is slow, and gives up after [GIVE_UP_MS]. A found product opens the amount step with its
     * default amount; a product without calories goes to Snel with its name (F12.1). The answer of a lookup the person left is dropped.
     */
    private fun lookupScanned(code: String) {
        scannedCode = code
        lookupJob?.cancel()
        _step.value = AddStep.Lookup(LookupState.Loading())
        val job = scope.launch {
            val slow = launch {
                kotlinx.coroutines.delay(SLOW_AFTER_MS)
                if (_step.value == AddStep.Lookup(LookupState.Loading())) _step.value = AddStep.Lookup(LookupState.Loading(slow = true))
            }
            val outcome: Result<FoodProduct?> = try {
                Result.success(kotlinx.coroutines.withTimeoutOrNull(GIVE_UP_MS) { api.foodProductByBarcode(code) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                Result.failure(e)
            }
            slow.cancel()
            // The person went back, or scanned again: this answer is not theirs any more.
            if (_step.value !is AddStep.Lookup || scannedCode != code) return@launch
            outcome.fold(
                onSuccess = { p -> if (p == null) _step.value = AddStep.Lookup(LookupState.Problem(null)) else openProduct(p) },
                onFailure = { e ->
                    val e = e as ApiException
                    _step.value = AddStep.Lookup(
                        when {
                            e.kind == ApiException.Kind.HTTP && e.status == 404 && (e.code == null || e.code == "PRODUCT_NOT_FOUND") -> LookupState.NotFound
                            e.code == "FOOD_RATE_LIMIT" || e.code == "FOOD_SOURCE_UNAVAILABLE" -> LookupState.Problem(e.code)
                            else -> LookupState.Problem(null)
                        },
                    )
                },
            )
        }
        lookupJob = job
    }

    /** "Opnieuw" in the product step: the same code again (the person never typed or saw it). */
    fun retryLookup() { scannedCode?.let(::lookupScanned) }

    /**
     * F18.3 "Laat de coach schatten": Beschrijven with [text] (the search words or a product name) in the field.
     * The meal is chosen at the confirm step, never before, so the default meal of the moment stays. No-op when describing is unavailable.
     */
    fun estimateFrom(text: String) {
        if (!describeAvailable()) return
        lookupJob?.cancel()
        _step.value = AddStep.Root
        setEstimateText(text.trim())
        _photoRequested.value = false
        userChose = true
        _method.value = AddMethod.DESCRIBE
    }

    /** "Beschrijven" from the product step: back to the panes on Beschrijven. */
    fun describeInstead() {
        lookupJob?.cancel()
        _step.value = AddStep.Root
        selectMethod(AddMethod.DESCRIBE)
    }

    /** "Snel" from the product step: Snel with no name (there is none; the code is not a name). */
    fun quickInstead() {
        lookupJob?.cancel()
        quickFor("", defaultSlot())
    }

    companion object {
        /** After this long without an answer the product step says Open Food Facts is slow. */
        const val SLOW_AFTER_MS = 3_000L
        /** F17.3: unsent input is kept this long (memory only). */
        const val DRAFT_KEPT_MS = 3 * 60 * 60 * 1000L
        /** The client gives up on a barcode lookup after this long (the request timeout of the call, too). */
        const val GIVE_UP_MS = 8_000L
    }

    /** "Camera toestaan": the system settings of the app. */
    fun allowCamera() = scanner.openSettings()

    // ---- the steps ----

    fun openProduct(product: FoodProduct, amount: Double? = null, unit: FoodUnit? = null, slot: MealSlot? = defaultSlot(), notice: String? = null) {
        // F12.1: OFF nutrition is computed by the server and needs the calories; a product without them goes to Snel with its name.
        // An own product always has its calories (F28.2).
        if (product.per100.kcal == null && !product.own) {
            val brand = product.brand?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            quickFor(FoodText.capCodePoints(product.name + brand, 120), slot)
            return
        }
        val on = _date.value
        _step.value = AddStep.Amount(AmountForm(env, on, slot, product, amount, unit, notice, onSaved = { name, s -> committed(AddedLine(name, s, date = on)) }))
    }

    // ---- ADR 0022 F28: own products ----

    /**
     * "Eigen product toevoegen" (F28.6b): the form, from a search with the search words as the name, from a barcode the lookup did not know with
     * that barcode filled in, else empty. Never prefilled from an Open Food Facts product (F28.5).
     */
    fun openOwnForm(name: String = "", barcode: String = "") {
        lookupJob?.cancel()
        val slot = defaultSlot()
        _step.value = AddStep.Own(ownForm(null, FoodText.capCodePoints(name.trim(), 120), barcode.trim(), slot))
    }

    /** "Product aanpassen" on the amount step of an own product: the same form, filled in (PUT). */
    fun editOwn(product: FoodProduct, slot: MealSlot? = defaultSlot()) {
        // The form opens with the LIVE product (real barcode, unit, brand): a recent item never carries the barcode.
        val live = liveOwn(product) ?: return
        _step.value = AddStep.Own(ownForm(live, "", "", slot))
    }

    /** Own ids whose amount step was built from a recent item (no barcode in it): editable only through the loaded list. */
    private val recentOwnIds = mutableSetOf<Long>()

    private fun listedOwn(id: Long): FoodProduct? =
        (ownProducts.state.value as? LoadState.Data)?.value?.products.orEmpty().firstOrNull { it.ownProductId == id }

    /** The live own product behind [product]: the loaded list by id, else the product itself unless it came from a recent item; null = not editable now. */
    fun liveOwn(product: FoodProduct): FoodProduct? {
        val id = product.ownProductId?.takeIf { product.own } ?: return null
        return listedOwn(id) ?: product.takeIf { id !in recentOwnIds }
    }

    /** The scan's not-found state: the form with the scanned code filled in (the code was never shown before). */
    fun openOwnFormForScan() = openOwnForm(barcode = scannedCode.orEmpty())

    private fun ownForm(editing: FoodProduct?, name: String, barcode: String, slot: MealSlot?) = OwnProductForm(
        env, editing, name, barcode,
        onSaved = { saved ->
            // The own list is read again (a new or changed product matches from now on); the amount step of the product opens with the polite line.
            ownProducts.reload()
            saved.ownProductId?.let { recentOwnIds -= it }
            openProduct(saved, slot = slot, notice = FoodText.w(env.lang(), "food.own.saved", "name" to saved.name))
        },
        onDeleted = { ownProducts.reload(); back() },
        onGone = { ownProducts.reload() },
    )

    /** A Mealie recipe: servings and a slot; one without calories goes to Snel with its name (F1.6). */
    fun openRecipe(recipe: FoodRecipe, servings: Double = 1.0, slot: MealSlot? = defaultSlot()) {
        if (recipe.kcalPerServing == null) { quickFor(recipe.name, slot); return }
        val on = _date.value
        _step.value = AddStep.Recipe(RecipeForm(env, on, slot, recipe, servings, onSaved = { name, s -> committed(AddedLine(name, s, date = on)) }))
    }

    // ---- D75 section 4: "Eerder toegevoegd" with a one-tap "+" ----

    private val _recentSlot = MutableStateFlow<MealSlot?>(null)
    /** The meal picked above the recent list (default by the clock for today, none for another day); kept while the container stays open. */
    val recentSlot: StateFlow<MealSlot?> = _recentSlot.asStateFlow()
    private val _recentSlotMissing = MutableStateFlow(false)
    /** A "+" was tapped with no meal picked: `food.slot.missing` shows under the picker. */
    val recentSlotMissing: StateFlow<Boolean> = _recentSlotMissing.asStateFlow()
    private val _recentSlotAsks = MutableStateFlow(0)
    /** Counts every "+" that found no meal: the meal picker takes focus on each (D75 section 3), also on a repeated tap. */
    val recentSlotAsks: StateFlow<Int> = _recentSlotAsks.asStateFlow()
    private val _recentBusy = MutableStateFlow<Set<Int>>(emptySet())
    /** Positions in the recent list whose "+" posts now (the spinner). */
    val recentBusy: StateFlow<Set<Int>> = _recentBusy.asStateFlow()
    private val _recentFailed = MutableStateFlow<Set<Int>>(emptySet())
    val recentFailed: StateFlow<Set<Int>> = _recentFailed.asStateFlow()

    /** The picked meal, else the clock's default for today (none for another day). */
    private fun recentSlotNow(): MealSlot? = _recentSlot.value ?: defaultSlot()

    fun pickRecentSlot(slot: MealSlot) {
        _recentSlot.value = slot
        _recentSlotMissing.value = false
    }

    /** D75 section 4: the "+" shows when the POST needs no screen: kcal known and the source's own fields known (an OFF item needs its code; servings are no exception). */
    fun canQuickAdd(item: FoodRecentItem): Boolean = item.kcal != null && when {
        item.source == FoodSource.OFF -> item.productCode != null
        // F28.3: an OWN item is listed only while its product exists; the "+" logs through the live product.
        item.source == FoodSource.OWN -> item.ownProductId != null
        item.recipeId != null -> true
        item.source == FoodSource.ESTIMATE -> !item.name.isNullOrBlank()
        item.source == FoodSource.QUICK -> true
        else -> false
    }

    /** The "+" of recent row [position]: adds the item with its last amount to the picked meal; `food.added` with the undo follows. */
    fun addRecent(position: Int, item: FoodRecentItem) {
        if (!canQuickAdd(item) || position in _recentBusy.value) return
        val slot = recentSlotNow()
        if (slot == null) { _recentSlotMissing.value = true; _recentSlotAsks.value += 1; return }
        val date = _date.value
        val input = when {
            item.source == FoodSource.OFF -> FoodEntryInput(
                date = date, slot = slot, source = FoodSource.OFF, name = item.name, amount = item.amount, unit = item.unit,
                kcal = item.kcal, proteinG = item.proteinG, carbsG = item.carbsG, fatG = item.fatG, productCode = item.productCode,
                portion = item.portion, count = item.count.takeIf { item.portion != null },
            )
            item.source == FoodSource.OWN -> FoodEntryInput(
                date = date, slot = slot, source = FoodSource.OWN, name = item.name, amount = item.amount, unit = item.unit, ownProductId = item.ownProductId,
                portion = item.portion, count = item.count.takeIf { item.portion != null },
            )
            item.recipeId != null -> FoodEntryInput(
                date = date, slot = slot, source = FoodSource.MEALIE, name = item.name, amount = item.amount, unit = FoodUnit.SERVING,
                kcal = item.kcal, proteinG = item.proteinG, carbsG = item.carbsG, fatG = item.fatG, recipeId = item.recipeId, servings = item.amount,
            )
            item.source == FoodSource.ESTIMATE -> FoodEntryInput(
                date = date, slot = slot, source = FoodSource.ESTIMATE, name = item.name, amount = item.amount, unit = item.unit,
                kcal = item.kcal, proteinG = item.proteinG, carbsG = item.carbsG, fatG = item.fatG, alcoholG = item.alcoholG,
                portion = item.portion, count = item.count.takeIf { item.portion != null },
                // ADR 0041 section 8 (review W1): the recent item's micros are for its amount, and it is added with that amount and kcal; OFF is
                // computed by the server, every other source sends none.
                micros = Micros.followKcal(item.micros, item.kcal, item.kcal, item.amount, item.unit, item.amount, item.unit),
                // ADR 0042 row 20 (N16): the item's `{group, source}` as it is (a USER choice stays USER); OFF is the server's, other sources send none.
                nova = Nova.sent(item.nova),
            )
            else -> FoodEntryInput(
                date = date, slot = slot, source = FoodSource.QUICK, name = item.name, amount = 1.0, unit = FoodUnit.SERVING,
                kcal = item.kcal, proteinG = item.proteinG, carbsG = item.carbsG, fatG = item.fatG, alcoholG = item.alcoholG,
                nova = Nova.sent(item.nova),
            )
        }
        _recentFailed.value -= position
        _recentBusy.value += position
        // The day on show when this "+" is sent (the sheet from Vandaag adds to today while Eten may stand on another day, review M1).
        val shown = food.date.value
        scope.launch {
            try {
                val entry = api.addFoodEntry(input)
                val line = AddedLine(item.name, slot, date = date)
                // The root's line and the day's undo belong to the day on show; an answer after she paged to another day only reads the data again.
                if (shown == food.date.value) showResult(line)
                // The recent list keeps its order for this visit: no recent.reload(), so the next "+" stays on its item.
                food.added(line, listOf(entry.id), shown)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _recentFailed.value += position
            } finally {
                _recentBusy.value -= position
            }
        }
    }

    /** The undo of the pane's result line; the line goes with it. */
    fun undoResult() = food.undo { _result.value = null }

    /** A row of "Eerder toegevoegd": an OFF product opens its amount step with the last amount, a recipe its servings, the rest Snel. */
    fun openRecent(item: FoodRecentItem) {
        val code = item.productCode
        val per = item.per100
        // D75 section 4: the meal picked above the list goes with the row into the amount step.
        val slot = recentSlotNow()
        when {
            // F28.6e: an own item reopens its amount step through the live product's per100 (the list gives the live values).
            item.source == FoodSource.OWN && item.ownProductId != null && per != null -> {
                val id = item.ownProductId
                val listed = listedOwn(id)
                // The live product (real code, unit, brand) when the list holds it; else the recent item's values, and no "Product aanpassen".
                val product = listed?.copy(portion = item.portion, count = item.count) ?: FoodProduct(
                    code = code ?: "own:$id", name = item.name.orEmpty(), brand = item.brand, per100 = per,
                    unit = if (item.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, portion = item.portion, count = item.count,
                    source = FoodSource.OWN, ownProductId = id,
                )
                if (listed == null) recentOwnIds += id
                openProduct(product, item.amount, item.unit, slot)
            }
            // F28.3: an own item without its per100 is not listed; it never falls through to Snel.
            item.source == FoodSource.OWN -> Unit
            // F12.2: g or ml is the product's own unit; servings first load the product (its unit, serving size and label), never a guessed g.
            item.source == FoodSource.OFF && code != null && per != null && item.unit != FoodUnit.SERVING ->
                // ADR 0030: a recent "2 plakjes" reopens as a count of that portion.
                openProduct(FoodProduct(code, item.name.orEmpty(), item.brand, per, item.servingG, item.servingLabel, if (item.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, item.portion, item.count), item.amount, item.unit, slot)
            item.source == FoodSource.OFF && code != null -> reopenProduct(code, item.amount, item.unit, item.portion, item.count, slot)
            item.recipeId != null && item.kcal != null ->
                openRecipe(FoodRecipe(item.recipeId, item.name.orEmpty(), item.kcal / (if (item.amount > 0) item.amount else 1.0), item.proteinG?.let { it / (if (item.amount > 0) item.amount else 1.0) }), item.amount, slot)
            else -> quickFor(item.name.orEmpty(), slot, item)
        }
    }

    private fun reopenProduct(code: String, amount: Double, unit: FoodUnit, portion: dev.opencoach.mobile.api.FoodPortion? = null, count: Double? = null, slot: MealSlot? = defaultSlot()) {
        _search.value = SearchState.Loading(barcode = true)
        scope.launch {
            try {
                val product = api.foodProductByBarcode(code)
                _search.value = SearchState.Idle
                openProduct(if (portion != null && count != null) product.copy(portion = portion, count = count) else product, amount, unit, slot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _search.value = SearchState.Problem(e, code)
            }
        }
    }

    /** Snel, with a name (and, for a recent item, its kcal and macros) filled in. */
    fun quickFor(name: String, slot: MealSlot?, from: FoodRecentItem? = null) {
        val lang = env.lang()
        _quickReady.value = newQuick(
            NutritionFields(name, "", FoodUnit.SERVING, FoodText.field(from?.kcal, lang), FoodText.field(from?.proteinG, lang), FoodText.field(from?.carbsG, lang), FoodText.field(from?.fatG, lang), FoodText.field(from?.alcoholG, lang)),
            slot,
        )
        _step.value = AddStep.Root
        _photoRequested.value = false
        userChose = true
        _method.value = AddMethod.QUICK
    }

    // ---- Beschrijven ----

    fun setEstimateText(value: String) {
        _estimateText.value = FoodText.capCodePoints(value, FoodText.MAX_ESTIMATE_TEXT)
        touchDraft()
        // F26.4: the record mirrors the kept text: written while it is non-blank, removed when it is blank.
        if (_estimateText.value.isBlank()) dropRecord() else drafts?.write(_date.value, _estimateText.value, env.nowMs())
        if (_estimate.value is EstimateState.Problem && (_estimate.value as EstimateState.Problem).tooShort) _estimate.value = EstimateState.Idle
    }

    /** "Schat in": POST /api/food/estimate (nothing is stored); the text stays in every error state. */
    fun submitEstimate() {
        if (_estimate.value == EstimateState.Working || _photoPreparing.value) return
        val text = _estimateText.value.trim()
        // ADR 0029 section 5: a photo makes the text optional (a photo alone is a request).
        val photo = _photo.value
        if (photo == null && FoodText.codePoints(text) < FoodText.MIN_QUERY) { _estimate.value = EstimateState.Problem(null, tooShort = true); return }
        _estimate.value = EstimateState.Working
        val sentFor = _date.value
        scope.launch {
            try {
                val answer = api.foodEstimate(text, env.lang().code, photo?.let { PhotoInput(it.mimeType, it.data) })
                // The flow moved to another day meanwhile: the answer is not that day's; it waits with its own day's input.
                if (_date.value != sentFor) {
                    shelved?.takeIf { it.date == sentFor }?.let {
                        val form = estimateForm(sentFor, answer.items, answer.dropped, answer.droppedNames, answer.assumption)
                        shelved = it.answered(AddStep.Estimate(form), env.nowMs())
                    }
                    return@launch
                }
                _estimate.value = EstimateState.Idle
                // Never kept after the request: the photo leaves with the answer.
                _photo.value = null
                park(null)
                _step.value = AddStep.Estimate(estimateForm(sentFor, answer.items, answer.dropped, answer.droppedNames, answer.assumption))
                touchDraft()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val unusable = e.code == "PHOTO_INVALID" || e.code == "PHOTO_UNSUPPORTED"
                if (_date.value != sentFor) {
                    if (unusable) shelved?.takeIf { it.date == sentFor }?.let { shelved = it.withoutPhoto() }
                    return@launch
                }
                // A photo the server cannot use is dropped with its words; any other failure keeps it for "Schat in" again.
                if (unusable) _photo.value = null
                _estimate.value = EstimateState.Problem(e)
            }
        }
    }

    /** F17.1: "{name} zelf invullen" (no name: "Zelf invullen"): Snel with the name filled in and the chosen meal kept. */
    fun addOwn(name: String?) {
        val current = _step.value as? AddStep.Estimate
        val chosen = current?.form?.slot?.value
        // F17.6: the estimate is kept while Snel is open; the next add (or Annuleren) brings it back.
        if (current != null) { park(Parked(current, name)); touchDraft() }
        quickFor(name.orEmpty(), chosen ?: defaultSlot())
    }

    private fun estimateForm(on: String, items: List<EstimateItem>, dropped: Int, droppedNames: List<String>, assumption: String? = null): EstimateConfirmForm {
        return EstimateConfirmForm(
            env, on, defaultSlot(on), items, dropped, assumption,
            droppedNames = droppedNames,
            onSaved = { count, slot, complete ->
                // Every item that was saved is in the day already; the confirm step closes only when none is left to retry.
                if (complete && _date.value == on) {
                    showResult(AddedLine(null, slot, count, estimate = true, date = on))
                    clearDraft()
                    _step.value = AddStep.Root
                } else if (complete && shelved?.date == on) {
                    // The answer of a save that ends on another day: that day's draft is saved, the one on show is not.
                    shelved = null
                    drafts?.clear(on)
                }
                food.added(AddedLine(null, slot, count, estimate = true, date = on))
                recent.reload()
            },
        )
    }

    /** "Opnieuw beschrijven" in the confirm step: back to the field with the text still in it. */
    fun describeAgain() {
        _step.value = AddStep.Root
        park(null)
        _photoRequested.value = false
        userChose = true
        _method.value = AddMethod.DESCRIBE
    }
}
