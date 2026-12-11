package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.scan.BarcodeScanner
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.LookupState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The product step after a scan, in every state: loading (skeleton), loading after 3 s (the way out), found (the amount step with the
 * default serving), not found, Open Food Facts unavailable. The scanned digits are in none of them. Light and dark, NL and one EN.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*ScanFlow*'`; PNGs in ui/build/snapshots/scan/<state>/.
 */
class ScanFlowSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))

    private class Scanner(val code: String) : BarcodeScanner {
        override val supported = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun scan(onResult: (ScanResult) -> Unit) = onResult(ScanResult.Code(code))
        override fun openSettings() {}
    }

    private val found = "8710400000035"
    private val missing = "5000000000000"

    private fun shoot(name: String, code: String, routes: Map<String, String> = emptyMap(), lang: String = "nl", vs: List<Variant> = phone, ready: ((dev.garmincoach.mobile.ui.AppHost) -> Boolean)? = null): List<File> =
        Snapshots.render("scan/$name", "today", vs, detail = "food-add::SEARCH:scan", lang = lang, routes = routes, scanner = Scanner(code), ready = ready)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `the product step renders loading slow found not found and unavailable`() {
        val hang = mapOf("/api/food/products/barcode/$found" to "HANG")
        check(shoot("loading", found, hang, ready = { it.stores.foodAdd.step.value == AddStep.Lookup(LookupState.Loading()) }))
        check(shoot("slow", found, hang, ready = { it.stores.foodAdd.step.value == AddStep.Lookup(LookupState.Loading(slow = true)) }))
        check(shoot("found", found, ready = { it.stores.foodAdd.step.value is AddStep.Amount }))
        check(shoot("notfound", missing, mapOf("/api/food/products/barcode/$missing" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), ready = { it.stores.foodAdd.step.value == AddStep.Lookup(LookupState.NotFound) }))
        check(shoot("unavailable", found, mapOf("/api/food/products/barcode/$found" to """502 {"code":"FOOD_SOURCE_UNAVAILABLE"}"""), ready = { it.stores.foodAdd.step.value is AddStep.Lookup && it.stores.foodAdd.step.value != AddStep.Lookup(LookupState.Loading()) }))
        check(shoot("loading-en", found, hang, "en", phone.take(1), ready = { it.stores.foodAdd.step.value == AddStep.Lookup(LookupState.Loading()) }))
        check(shoot("notfound-en", missing, mapOf("/api/food/products/barcode/$missing" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), "en", phone.take(1), ready = { it.stores.foodAdd.step.value == AddStep.Lookup(LookupState.NotFound) }))
    }
}
