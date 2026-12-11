package dev.garmincoach.mobile.photo

import dev.garmincoach.mobile.scan.CameraAccess

/** Where a photo comes from (ADR 0029 section 6). */
enum class PhotoSource { CAMERA, LIBRARY }

/**
 * One photo as the request carries it: JPEG, already downscaled to 1280 px on the long edge (quality ~0.8) by the shell,
 * as base64 (the `photo.data` of ADR 0029 section 5). Kept in memory only while it is attached or being sent; never stored.
 */
data class PhotoAttachment(val mimeType: String, val data: String)

/** How one pick ended. */
sealed interface PhotoResult {
    data class Picked(val photo: PhotoAttachment) : PhotoResult
    /** The person closed the camera or the library. */
    data object Cancelled : PhotoResult
    /** The camera is not allowed (denied now, or refused at the first prompt). */
    data object Denied : PhotoResult
    /** The picked item could not be read or converted. */
    data object Unreadable : PhotoResult
}

/**
 * The camera and the photo library as the shared code sees them (ADR 0029 section 6). The iOS shell implements it with
 * `UIImagePickerController` and `PHPickerViewController` (Swift, `PhotoPicker.swift`); tests use a fake.
 */
interface PhotoPicker {
    /** False on the simulator and on devices without a camera: only the library is offered. */
    val cameraAvailable: Boolean
    fun access(): CameraAccess
    /** Shows the camera or the library and calls [onResult] once, on the main thread. */
    fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit)
    fun openSettings()
}

/** The picker of a platform without one (the JVM harness). */
object NoPhotoPicker : PhotoPicker {
    override val cameraAvailable: Boolean = false
    override fun access(): CameraAccess = CameraAccess.NOT_DETERMINED
    override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) = onResult(PhotoResult.Cancelled)
    override fun openSettings() {}
}

/** What the stores hold: the shell sets [target] once it has a real picker. */
class PhotoPickerSlot : PhotoPicker {
    var target: PhotoPicker = NoPhotoPicker
    override val cameraAvailable: Boolean get() = target.cameraAvailable
    override fun access(): CameraAccess = target.access()
    override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) = target.pick(source, onResult)
    override fun openSettings() = target.openSettings()
}
