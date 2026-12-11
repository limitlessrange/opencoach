package dev.garmincoach.mobile.scan

/** Camera permission as the scanner port reports it (ADR 0022 section 8, food.md 4.4). */
enum class CameraAccess { AUTHORIZED, NOT_DETERMINED, DENIED }

/** How one scan ended. */
sealed interface ScanResult {
    /** The first recognised EAN/UPC. */
    data class Code(val code: String) : ScanResult
    /** The person closed the scanner. */
    data object Cancelled : ScanResult
    /** The camera is not allowed (denied now, or refused at the first prompt). */
    data object Denied : ScanResult
}

/**
 * The barcode scanner as the shared code sees it. The iOS shell implements it with VisionKit `DataScannerViewController`
 * (Swift, `BarcodeScanner.swift`); tests use a fake. [supported] false (simulator, old devices) hides the scan button.
 */
interface BarcodeScanner {
    val supported: Boolean
    fun access(): CameraAccess
    /** Shows the scanner and calls [onResult] once, on the main thread. */
    fun scan(onResult: (ScanResult) -> Unit)
    /** Opens the system settings page of the app (the "Camera toestaan" verb). */
    fun openSettings()
}

/** The scanner of a platform without one (the JVM harness): nothing to show. */
object NoScanner : BarcodeScanner {
    override val supported: Boolean = false
    override fun access(): CameraAccess = CameraAccess.NOT_DETERMINED
    override fun scan(onResult: (ScanResult) -> Unit) = onResult(ScanResult.Cancelled)
    override fun openSettings() {}
}

/** What the stores hold: the shell sets [target] once it has a real scanner; until then there is none. */
class ScannerSlot : BarcodeScanner {
    var target: BarcodeScanner = NoScanner
    override val supported: Boolean get() = target.supported
    override fun access(): CameraAccess = target.access()
    override fun scan(onResult: (ScanResult) -> Unit) = target.scan(onResult)
    override fun openSettings() = target.openSettings()
}
