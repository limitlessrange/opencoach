package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v4 shots (docs/design/v4/system.md) for comparison with `docs/design/v4/final/shots/`:
 * `./gradlew :mobile-ui:snapshots --tests '*V4*'`. PNGs in ui/build/snapshots/v4-<page>/ and copied to
 * docs/design/v4/app-shots/<page>-<variant>.png. The JVM renders the Compose chrome (the shell's tab bar and navigation
 * bar are SwiftUI and only appear in the simulator shots); the content is the same code.
 */
class V4SnapshotTest {
    private val shots: File? = System.getProperty("gc.shots.v4")?.let(::File)

    private val phone = listOf(Variant("393-light", 393, 852), Variant("393-dark", 393, 852, dark = true))
    private val phoneLong = listOf(Variant("393-long-light", 393, 1900), Variant("393-long-dark", 393, 1900, dark = true))
    private val pad = listOf(Variant("1180-light", 1180, 1305), Variant("1180-dark", 1180, 1305, dark = true))

    private fun shoot(page: String, tab: String, status: String = "status", detail: String? = null, variants: List<Variant>) {
        val files = Snapshots.render("v4-$page", tab, variants, status = status, detail = detail, lang = "nl")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        shots?.let { dir -> dir.mkdirs(); files.forEach { f -> f.copyTo(File(dir, "$page-${f.name}"), overwrite = true) } }
    }

    @Test fun `today morning with two spots, check-in open`() = shoot("today", "today", variants = phone + phoneLong + pad)
    @Test fun `today check-in collapsed`() = shoot("today-collapsed", "today", "status-evening", variants = phoneLong.take(1) + pad.take(1))
    @Test fun `today night pending`() = shoot("today-pending", "today", "status-wait", variants = phone.take(1) + pad.take(1))
    @Test fun `herstel detail page`() = shoot("herstel", "today", detail = "herstel", variants = listOf(Variant("393-long-light", 393, 1600), Variant("393-long-dark", 393, 1600, dark = true)) + pad)
    @Test fun `verloop`() = shoot("verloop", "days", variants = listOf(Variant("393-long-light", 393, 1400), Variant("393-long-dark", 393, 1400, dark = true)) + pad.map { it.copy(height = 900) })
    @Test fun `settings sheet`() = shoot("settings", "settings", variants = phone + pad.map { it.copy(height = 900) })
}
