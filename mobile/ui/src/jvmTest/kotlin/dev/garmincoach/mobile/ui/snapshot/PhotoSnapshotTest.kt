package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.state.AddStep
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0029: food from a photo. Beschrijven with a photo attached (thumbnail, "Foto weghalen", the privacy line), the result with an
 * Open Food Facts product and the model's assumption, and the Coach composer with a thumbnail, plus a sent photo message (the "foto"
 * marker, never the image). Light, dark and AX5, NL; one EN. The photo is a synthetic plate drawn here, never a real picture.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*PhotoSnapshot*'`; PNGs in ui/build/snapshots/photo/<state>/.
 */
@OptIn(ExperimentalEncodingApi::class)
class PhotoSnapshotTest {
    private val vs = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-ax5", 393, 2400, ax5 = true),
    )

    /** A drawn plate (a circle on a table), JPEG, base64: what the picker would hand over, minus any real photo. */
    private fun plate(): PhotoAttachment {
        val surface = Surface.makeRasterN32Premul(320, 240)
        val canvas = surface.canvas
        canvas.clear(0xFFB89B72.toInt())
        canvas.drawCircle(160f, 120f, 100f, Paint().apply { color = 0xFFF2EFE9.toInt(); isAntiAlias = true })
        canvas.drawCircle(160f, 120f, 62f, Paint().apply { color = 0xFFC8553D.toInt(); isAntiAlias = true })
        val jpeg = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 80)?.bytes ?: error("JPEG encoding failed for the stand-in photo")
        return PhotoAttachment("image/jpeg", Base64.encode(jpeg))
    }

    private class Picker(val photo: PhotoAttachment, override val cameraAvailable: Boolean = true) : PhotoPicker {
        override fun access() = CameraAccess.AUTHORIZED
        override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) = onResult(PhotoResult.Picked(photo))
        override fun openSettings() {}
    }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private val withProduct = """{"items":[
        {"name":"Calvé Pindakaas","amount":15,"unit":"g","kcal":94,"proteinG":3.8,"carbsG":1.5,"fatG":7.6,"product":{"code":"8712100325953","name":"Pindakaas","brand":"Calvé"}},
        {"name":"Volkoren boterham","amount":1,"unit":"serving","kcal":110,"proteinG":4.5,"carbsG":19.0,"fatG":1.5}
    ],"dropped":0,"assumption":"1 boterham met ~15 g pindakaas, het etiket was te lezen"}"""

    private val withProductEn = """{"items":[
        {"name":"Calvé Peanut butter","amount":15,"unit":"g","kcal":94,"proteinG":3.8,"carbsG":1.5,"fatG":7.6,"product":{"code":"8712100325953","name":"Peanut butter","brand":"Calvé"}},
        {"name":"Wholemeal bread","amount":1,"unit":"serving","kcal":110,"proteinG":4.5,"carbsG":19.0,"fatG":1.5}
    ],"dropped":0,"assumption":"1 slice with ~15 g peanut butter, the label was readable"}"""

    @Test
    fun `Beschrijven with a photo attached renders in light dark and AX5`() {
        val picker = Picker(plate())
        check(
            Snapshots.render(
                "photo/describe-photo", "today", vs, detail = "food-add::DESCRIBE", photos = picker,
                ready = { h -> val add = h.stores.foodAdd; if (add.photo.value == null) add.attachPhoto(PhotoSource.LIBRARY); add.photo.value != null },
            ),
        )
        check(
            Snapshots.render(
                "photo/describe-photo-en", "today", vs.take(1), detail = "food-add::DESCRIBE", photos = picker, lang = "en",
                ready = { h -> val add = h.stores.foodAdd; if (add.photo.value == null) add.attachPhoto(PhotoSource.LIBRARY); add.photo.value != null },
            ),
        )
    }

    @Test
    fun `Beschrijven without a photo offers the photo button`() {
        check(Snapshots.render("photo/describe-button", "today", vs, detail = "food-add::DESCRIBE", photos = Picker(plate())))
        // No camera (the simulator): the button opens the library at once, so only its label is there to see.
        check(Snapshots.render("photo/describe-button-nocamera", "today", vs.take(1), detail = "food-add::DESCRIBE", photos = Picker(plate(), cameraAvailable = false)))
    }

    @Test
    fun `the photo estimate result shows the product and the assumption in light dark and AX5`() {
        val picker = Picker(plate())
        fun go(h: dev.garmincoach.mobile.ui.AppHost): Boolean {
            val add = h.stores.foodAdd
            if (add.photo.value == null && add.step.value !is AddStep.Estimate && add.estimate.value == dev.garmincoach.mobile.state.EstimateState.Idle) {
                add.attachPhoto(PhotoSource.LIBRARY)
                add.submitEstimate()
            }
            return add.step.value is AddStep.Estimate
        }
        check(Snapshots.render("photo/result-product", "today", vs, detail = "food-add::DESCRIBE", photos = picker, routes = mapOf("POST /api/food/estimate" to withProduct), ready = ::go))
        check(Snapshots.render("photo/result-product-en", "today", vs.take(1), detail = "food-add::DESCRIBE", photos = picker, lang = "en", routes = mapOf("POST /api/food/estimate" to withProductEn), ready = ::go))
    }

    @Test
    fun `the Coach composer with a thumbnail renders in light dark and AX5`() {
        val picker = Picker(plate())
        val ready = { h: dev.garmincoach.mobile.ui.AppHost -> val chat = h.stores.chat; if (chat.photo.value == null) chat.attachPhoto(PhotoSource.LIBRARY); chat.photo.value != null }
        check(Snapshots.render("photo/coach-composer", "coach", vs, photos = picker, ready = ready))
        check(Snapshots.render("photo/coach-composer-en", "coach", vs.take(1), photos = picker, lang = "en", ready = ready))
    }

    /** A picker whose pick never ends: the photo is being prepared. */
    private class Slow : PhotoPicker {
        override val cameraAvailable = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) {}
        override fun openSettings() {}
    }

    @Test
    fun `the busy photo slot renders in Beschrijven and in the Coach composer in light dark and AX5`() {
        check(
            Snapshots.render(
                "photo/preparing-describe", "today", vs, detail = "food-add::DESCRIBE", photos = Slow(),
                ready = { h -> val add = h.stores.foodAdd; if (!add.photoPreparing.value) add.attachPhoto(PhotoSource.LIBRARY); add.photoPreparing.value },
            ),
        )
        check(
            Snapshots.render(
                "photo/preparing-coach", "coach", vs, photos = Slow(),
                ready = { h -> val chat = h.stores.chat; if (!chat.photoPreparing.value) chat.attachPhoto(PhotoSource.LIBRARY); chat.photoPreparing.value },
            ),
        )
        check(
            Snapshots.render(
                "photo/preparing-describe-en", "today", vs.take(1), detail = "food-add::DESCRIBE", photos = Slow(), lang = "en",
                ready = { h -> val add = h.stores.foodAdd; if (!add.photoPreparing.value) add.attachPhoto(PhotoSource.LIBRARY); add.photoPreparing.value },
            ),
        )
    }

    @Test
    fun `the open photo menu renders in Beschrijven and in the Coach composer in light dark and AX5`() {
        dev.garmincoach.mobile.ui.components.PhotoMenuDebug.startOpen = true
        try {
            check(Snapshots.render("photo/menu-describe", "today", vs, detail = "food-add::DESCRIBE", photos = Picker(plate())))
            check(Snapshots.render("photo/menu-coach", "coach", vs, photos = Picker(plate())))
        } finally {
            dev.garmincoach.mobile.ui.components.PhotoMenuDebug.startOpen = false
        }
    }

    @Test
    fun `a sent photo message shows the foto marker and never the image`() {
        val messages = """{"messages":[
            {"id":3,"role":"USER","text":"[foto] Dit at ik net","createdAt":"2026-12-01T12:10:00Z","proposalIds":[],"photo":true},
            {"id":4,"role":"COACH","text":"Dat lijkt op een bord pasta met tomatensaus, ongeveer 450 g: rond de 650 kcal.","createdAt":"2026-12-01T12:10:20Z","proposalIds":[]},
            {"id":5,"role":"USER","text":"[foto]","createdAt":"2026-12-01T12:11:00Z","proposalIds":[],"photo":true}
        ],"hasMore":false}"""
        check(Snapshots.render("photo/coach-sent", "coach", vs, routes = mapOf("/api/coach/messages" to messages)))
    }
}
