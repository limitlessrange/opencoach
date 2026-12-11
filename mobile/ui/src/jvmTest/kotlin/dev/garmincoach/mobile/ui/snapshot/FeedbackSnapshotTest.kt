package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.AppHost
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0032 / design D88 in the app: Instellingen with the Feedback group, the form empty and filled with a screenshot, sending, sent, and a 429
 * (and a 502) under the form. iPhone light and AX5, one dark. The JVM renders the Compose chrome (the bar's Annuleren | Versturen is
 * drawn by the page); the screenshot is a synthetic phone screen drawn here, never a real picture. Synthetic data only.
 * Known artefact: in the AX5 snapshots the JVM-only fallback FormBar (Annuleren | title | Versturen) overlaps its own title; on the phone that bar is
 * the native SwiftUI toolbar (the title wraps between the capsules, D52/S5), so read the form below the bar, not the bar.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*FeedbackSnapshot*'`; PNGs in ui/build/snapshots/feedback/<state>/.
 */
@OptIn(ExperimentalEncodingApi::class)
class FeedbackSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val info = File(fixtures, "feedback-info.json").readText()
    private val ok = mapOf("/api/feedback" to info, "POST /api/feedback" to "")

    private val light = Variant("iphone-light", 393, 852)
    private val dark = Variant("iphone-dark", 393, 852, dark = true)
    private val ax5 = Variant("iphone-ax5", 393, 3600, ax5 = true)
    private val all = listOf(light, dark, ax5)
    private val lightAndAx5 = listOf(light, ax5)

    /** The whole Instellingen root (Feedback sits near its end, directly above Over). */
    private val rootViews = listOf(
        Variant("iphone-long-light", 393, 2600),
        Variant("iphone-long-dark", 393, 2600, dark = true),
        Variant("iphone-long-ax5", 393, 9500, ax5 = true),
    )

    private val text = "De HRV-kaart op Herstel laat gisteren een lage waarde zien, maar mijn horloge zei dat ik goed sliep. " +
        "Klopt dat? Het bleef de hele ochtend staan."

    /** A drawn phone screen (a title bar, cards, a tab bar), JPEG, base64: what the library would hand over, minus any real screenshot. */
    private fun screen(): PhotoAttachment {
        val surface = Surface.makeRasterN32Premul(270, 585)
        val canvas = surface.canvas
        canvas.clear(0xFFEEECE9.toInt())
        fun block(top: Float, bottom: Float, color: Int) = canvas.drawRRect(org.jetbrains.skia.RRect.makeLTRB(16f, top, 254f, bottom, 14f), Paint().apply { this.color = color; isAntiAlias = true })
        block(60f, 110f, 0xFFFFFFFF.toInt())
        block(130f, 300f, 0xFFFFFFFF.toInt())
        block(320f, 420f, 0xFFFFFFFF.toInt())
        block(440f, 500f, 0xFF3F5E4A.toInt())
        canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, 535f, 270f, 585f), Paint().apply { color = 0xFFFFFFFF.toInt() })
        val jpeg = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 80)?.bytes ?: error("JPEG encoding failed for the stand-in screenshot")
        return PhotoAttachment("image/jpeg", Base64.encode(jpeg))
    }

    private class Library(val photo: PhotoAttachment) : PhotoPicker {
        override val cameraAvailable = false
        override fun access() = CameraAccess.AUTHORIZED
        override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) = onResult(PhotoResult.Picked(photo))
        override fun openSettings() {}
    }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    /** Types the text and, with [shot], picks the screenshot (idempotent: the harness polls it until it holds). */
    private fun filled(h: AppHost, shot: Boolean): Boolean {
        val f = h.stores.feedback
        if (f.text.value.isEmpty() && !f.sent.value) f.setText(text)
        if (shot && f.screenshot.value == null && !f.preparing.value && !f.sent.value) f.pickScreenshot()
        return f.text.value.isNotEmpty() && (!shot || f.screenshot.value != null) && f.screenshotsAllowed()
    }

    private fun page(state: String, v: List<Variant>, routes: Map<String, String> = ok, lang: String = "nl", ready: ((AppHost) -> Boolean)? = null) =
        check(Snapshots.render("feedback/$state", "settings", v, detail = "feedback", auth = AuthState.Ready, routes = routes, lang = lang, photos = Library(screen()), ready = ready ?: { h -> h.stores.feedback.screenshotsAllowed() }))

    @Test
    fun `the Instellingen root with the Feedback group`() =
        check(Snapshots.render("feedback/root", "settings", rootViews, auth = AuthState.Ready, routes = ok, ready = { h -> h.stores.feedback.available() }))

    @Test
    fun `the Instellingen root without the group when the server has feedback off`() =
        check(Snapshots.render("feedback/root-off", "settings", rootViews.take(1), auth = AuthState.Ready, routes = mapOf("/api/feedback" to """{"available": false, "screenshots": false, "dailyLimit": 5}""")))

    @Test fun `the empty form`() = page("empty", all)

    @Test fun `the form filled with text and a screenshot`() = page("filled", all, ready = { h -> filled(h, shot = true) })

    @Test fun `the form filled with text only`() = page("text-only", lightAndAx5, ready = { h -> filled(h, shot = false) })

    @Test fun `the form filled in English`() = page("filled-en", listOf(light), lang = "en", ready = { h -> filled(h, shot = true) })

    @Test
    fun `the form while sending`() = page("sending", all, routes = ok + ("POST /api/feedback" to "HANG"), ready = { h ->
        val f = h.stores.feedback
        filled(h, shot = true) && (f.sending.value || run { if (f.canSend()) f.send(); f.sending.value })
    })

    @Test
    fun `the sent state`() = page("sent", all, ready = { h ->
        val f = h.stores.feedback
        if (!f.sent.value && filled(h, shot = true) && f.canSend()) f.send()
        f.sent.value
    })

    @Test
    fun `a 429 under the form keeps the text and the screenshot`() = page("limit", all, routes = ok + ("POST /api/feedback" to """429 {"code":"FEEDBACK_DAILY_LIMIT"}"""), ready = { h ->
        val f = h.stores.feedback
        if (f.error.value == null && filled(h, shot = true) && f.canSend()) f.send()
        f.error.value != null
    })

    @Test
    fun `a 502 under the form keeps the text and the screenshot`() = page("failed", lightAndAx5, routes = ok + ("POST /api/feedback" to """502 {"code":"FEEDBACK_FAILED"}"""), ready = { h ->
        val f = h.stores.feedback
        if (f.error.value == null && filled(h, shot = true) && f.canSend()) f.send()
        f.error.value != null
    })
}
