package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.AppInfo
import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.FeedbackBody
import dev.garmincoach.mobile.api.FeedbackInfo
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PhotoInput
import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The page the person was on before Instellingen (ADR 0032 section 1), in memory only. The SwiftUI shell sets it before each sheet
 * it opens from a page; the form sends it as `page`. It holds the route KEY without its argument (`workout`, `strength-exercise`) and,
 * for a Vandaag domain page, `today/<domain>` (`today/herstel`): never an id, a date or an exercise key.
 */
class FeedbackPage {
    private var key: String? = null

    /** The route key to send as `page`; null = none known (a form opened without a page behind it). */
    val value: String? get() = key

    /** [routeKey] may carry an argument after a `:`; it is cut off here, so no argument can ever reach the server. */
    fun set(routeKey: String?) {
        key = routeKey?.substringBefore(':')?.takeIf { PAGE.matches(it) }
    }

    /** A route as the shell knows it: its key and its argument. Only Vandaag's domain pages keep the domain of the argument. */
    fun setRoute(routeKey: String, arg: String) {
        val base = routeKey.substringBefore(':')
        val domain = arg.substringBefore(':')
        set(if (base == "today" && domain in DOMAINS) "today/$domain" else base)
    }

    companion object {
        /** The server's own check of `page` (ADR 0032 section 6). */
        private val PAGE = Regex("^[a-z0-9/_-]{1,40}$")
        private val DOMAINS = setOf("presteren", "herstel", "slaap")
    }
}

/** What went wrong with the last send; the page words it (`feedback.error.<name>`). */
enum class FeedbackError { FEEDBACK_DAILY_LIMIT, FEEDBACK_FAILED, FEEDBACK_UNAVAILABLE, PHOTO_INVALID, DEMO_READ_ONLY }

/**
 * Instellingen > Feedback geven (ADR 0032): `GET /api/feedback` decides whether the entry exists, and the form state of one message.
 * The text and the screenshot live here, in memory, and nowhere else: never in `AppSettings`, never on the device (the stores are
 * new after a logout, so they go with the session). Every error keeps both so the person can try again.
 */
class FeedbackStore(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val photos: PhotoPicker,
    private val version: () -> String = { AppInfo.version },
) {
    /** Any failure of the read is "not available": the entry is quiet, no error line (ADR 0032 section 1). */
    val info: Loader<FeedbackInfo> = Loader(scope) {
        val read = try {
            api.feedback()
        } catch (_: ApiException) {
            FeedbackInfo(available = false, screenshots = false)
        }
        // A screenshot is attached only while the info allows it: when it stops, the attached one goes (ADR 0032 section 11.5),
        // and so does a capture the bar still offers (section 12.4).
        if (!(read.available && read.screenshots)) {
            dropCapture()
            if (_screenshot.value != null) {
                _screenshot.value = null
                changed()
            }
        }
        read
    }

    /** The page behind the settings sheet (the shell sets it). */
    val page = FeedbackPage()

    /** The entry is shown only when the server said so. */
    fun available(): Boolean = (info.state.value as? LoadState.Data)?.value?.available == true

    /** Whether the server takes a screenshot (the button and its warning are drawn only then). */
    fun screenshotsAllowed(): Boolean = (info.state.value as? LoadState.Data)?.value?.let { it.available && it.screenshots } == true

    fun dailyLimit(): Int = (info.state.value as? LoadState.Data)?.value?.dailyLimit ?: DEFAULT_LIMIT

    // ---- ADR 0032 section 12: a screenshot the person took offers feedback ----

    /** The capture the bar offers: the picture (memory only, never written anywhere) and the page that was on screen. */
    private class Capture(val photo: PhotoAttachment, val page: String?)

    private var capture: Capture? = null
    private var captureTimer: Job? = null
    private val _offered = MutableStateFlow(false)

    /** True while the bar shows its question: the shell draws the bar from this one flag, never from the picture. */
    val offered: StateFlow<Boolean> = _offered.asStateFlow()

    /**
     * Whether the shell should draw the screen at all for a screenshot (section 12.1): the info allows screenshots and the form is not the
     * screen on top. The shell has already checked that someone is logged in and past onboarding. Otherwise: no capture, no bar.
     */
    fun captureWanted(formOnTop: Boolean): Boolean = !formOnTop && screenshotsAllowed()

    /**
     * The bar offers [photo] (the screen as it was) with [routeKey] and [arg] of the screen in it; the page is worked out by the form's
     * own rules (an id never travels). Returns false (nothing kept) when the rules of [captureWanted] no longer hold. A capture that is
     * still on offer is replaced and the 8 seconds start again. [autoHide] false (VoiceOver runs): the bar stays until the person answers.
     */
    fun offerCapture(photo: PhotoAttachment, routeKey: String, arg: String, formOnTop: Boolean = false, autoHide: Boolean = true): Boolean {
        if (!captureWanted(formOnTop)) {
            dropCapture()
            return false
        }
        captureTimer?.cancel()
        capture = Capture(photo, FeedbackPage().also { it.setRoute(routeKey, arg) }.value)
        _offered.value = true
        captureTimer = if (autoHide) {
            scope.launch {
                delay(CAPTURE_OFFER_MS)
                dropCapture()
            }
        } else {
            null
        }
        return true
    }

    /**
     * "Feedback geven" on the bar: the capture becomes the form's screenshot and its page the form's `page`. Returns false (and drops the
     * capture) when the info stopped allowing screenshots meanwhile; the shell opens the form only on true.
     */
    fun acceptCapture(): Boolean {
        val taken = capture
        if (taken == null || !screenshotsAllowed()) {
            dropCapture()
            return false
        }
        dropCapture()
        _screenshot.value = taken.photo
        _error.value = null
        page.set(taken.page)
        changed()
        return true
    }

    /** The feedback form is on screen by any route (the row, the long press, the bar's own accept): an offer still showing goes (ADR 0032 section 12.8). */
    fun formShown() = dropCapture()

    /** "Niet nu", the 8 seconds, the background, a logout or a new form: the capture is let go. */
    fun dropCapture() {
        captureTimer?.cancel()
        captureTimer = null
        capture = null
        _offered.value = false
    }

    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text.asStateFlow()
    private val _screenshot = MutableStateFlow<PhotoAttachment?>(null)
    val screenshot: StateFlow<PhotoAttachment?> = _screenshot.asStateFlow()
    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing.asStateFlow()
    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()
    private val _sent = MutableStateFlow(false)
    val sent: StateFlow<Boolean> = _sent.asStateFlow()
    private val _error = MutableStateFlow<FeedbackError?>(null)
    val error: StateFlow<FeedbackError?> = _error.asStateFlow()

    private val _canSave = MutableStateFlow(false)
    private val _dirty = MutableStateFlow(false)

    /** Every state change ends here: the two Booleans the native bar reads (never the text itself). */
    private fun changed() {
        _canSave.value = canSend()
        _dirty.value = dirty()
    }

    /** Typing: the text stops at [MAX_CHARS] (a paste over it is cut there), and the error line goes. */
    fun setText(value: String) {
        if (_sending.value || _sent.value) return
        _text.value = cap(value)
        _error.value = null
        changed()
    }

    /** Versturen is possible: a non-blank text, nothing running, not already sent. */
    fun canSend(): Boolean = _text.value.isNotBlank() && !_sending.value && !_preparing.value && !_sent.value

    /** The photo library only (never the camera): the picked image is the screenshot. */
    fun pickScreenshot() {
        if (_sending.value || _preparing.value || _sent.value) return
        _preparing.value = true
        changed()
        photos.pick(PhotoSource.LIBRARY) { result ->
            _preparing.value = false
            when (result) {
                is PhotoResult.Picked -> { _screenshot.value = result.photo; _error.value = null }
                // An unreadable pick is the server's PHOTO_INVALID sentence; nothing was attached.
                PhotoResult.Unreadable -> _error.value = FeedbackError.PHOTO_INVALID
                PhotoResult.Cancelled, PhotoResult.Denied -> {}
            }
            changed()
        }
    }

    fun removeScreenshot() {
        if (_sending.value) return
        _screenshot.value = null
        changed()
    }

    /** Anything typed or attached that a discard would lose (a Boolean for the shell's question). */
    fun dirty(): Boolean = !_sent.value && (_text.value.isNotBlank() || _screenshot.value != null)

    fun send() {
        if (!canSend()) return
        val screenshot = _screenshot.value.takeIf { screenshotsAllowed() }
        val body = FeedbackBody(
            text = _text.value.trim(),
            page = page.value,
            appVersion = version().takeIf { VERSION.matches(it) },
            screenshot = screenshot?.let { PhotoInput(it.mimeType, it.data) },
        )
        _sending.value = true
        _error.value = null
        changed()
        val epoch = left
        scope.launch {
            try {
                api.sendFeedback(body)
                // The text and the screenshot are let go: the server has them. (A form left meanwhile stays empty and shows no sent line.)
                if (epoch == left) {
                    _text.value = ""
                    _screenshot.value = null
                    _sent.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (epoch == left) read(e)
            } finally {
                _sending.value = false
                changed()
            }
        }
    }

    private fun read(e: ApiException) {
        val code = e.code
        _error.value = when {
            e.isDemoReadOnly -> FeedbackError.DEMO_READ_ONLY
            e.status == 429 && code == "FEEDBACK_DAILY_LIMIT" -> FeedbackError.FEEDBACK_DAILY_LIMIT
            e.status == 503 && code == "FEEDBACK_UNAVAILABLE" -> FeedbackError.FEEDBACK_UNAVAILABLE.also { info.reload() }
            e.status == 400 && code == "PHOTO_INVALID" -> FeedbackError.PHOTO_INVALID.also { _screenshot.value = null }
            // A 502 FEEDBACK_FAILED, a network error and anything unexpected.
            else -> FeedbackError.FEEDBACK_FAILED
        }
    }

    /** "Nog iets sturen": an empty form. */
    fun again() {
        _text.value = ""
        _screenshot.value = null
        _error.value = null
        _sent.value = false
        changed()
    }

    /** Counts the times the form was left, so a send that answers after the person left does not touch the next form. */
    private var left = 0

    /**
     * The form is left in any way (Weggooien, Annuleren on a clean form, back or Klaar after a 204): the draft lives only while the form is
     * open, so the text, the screenshot, the sent state and the error all go (ADR 0032 section 11.5).
     */
    fun discard() {
        left++
        dropCapture()
        _text.value = ""
        _screenshot.value = null
        _error.value = null
        _sent.value = false
        _sending.value = false
        _preparing.value = false
        changed()
    }

    /** The form on screen is a [SaveForm] for the native bar: Versturen is its Opslaan; the page stays after it (the sent line is the page). */
    val form: SaveForm = object : SaveForm {
        override val saving: StateFlow<Boolean> get() = sending
        override val canSave: StateFlow<Boolean> get() = _canSave.asStateFlow()
        override val dirty: StateFlow<Boolean> get() = _dirty.asStateFlow()
        override fun save(onDone: () -> Unit) = send()
    }

    companion object {
        /** ADR 0032 section 2: 2000 UTF-16 code units. */
        const val MAX_CHARS = 2000
        private const val DEFAULT_LIMIT = 5

        /** ADR 0032 section 12.3: the bar goes after 8 seconds (never while VoiceOver runs: the shell then offers without a timer). */
        const val CAPTURE_OFFER_MS = 8_000L

        /** The server's own check of `appVersion` (ADR 0032 section 6): anything else is not sent. */
        private val VERSION = Regex("^[A-Za-z0-9._+() -]{1,40}$")

        /** Cuts at [MAX_CHARS] without leaving half a surrogate pair at the end. */
        fun cap(value: String): String {
            if (value.length <= MAX_CHARS) return value
            val cut = value.take(MAX_CHARS)
            return if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
        }
    }
}
