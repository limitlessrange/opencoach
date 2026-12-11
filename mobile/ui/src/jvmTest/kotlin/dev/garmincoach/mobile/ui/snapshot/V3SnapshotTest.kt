package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v3 shots (system.md §10 states, Verloop, Alle cijfers, the spot page, the domain pages) from the backend's
 * ADR 0014 contract fixtures (`adr-*`, stub scenarios T1-T8; night missing, rest day and 3 spots use the client's own
 * `status-*` fixtures, for which the backend set has no scenario): `./gradlew :mobile-ui:snapshots --tests '*V3*'`. PNGs in ui/build/snapshots/v3-<page>/ and, for review next
 * to the mock's shots, copied to docs/design/v3/app-shots/<page>-<variant>.png.
 */
class V3SnapshotTest {
    private val shots: File? = System.getProperty("gc.shots")?.let(::File)
    private val fold = Snapshots.V3.take(2)

    private fun shoot(page: String, tab: String, status: String = "adr-t4-morning-healing", detail: String? = null, lang: String = "nl", variants: List<Variant> = Snapshots.V3) {
        val files = Snapshots.render("v3-$page", tab, variants, status = status, detail = detail, lang = lang)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        shots?.let { dir -> files.forEach { f -> f.copyTo(File(dir, "$page-${f.name}"), overwrite = true) } }
    }

    @Test fun `today morning`() = shoot("today", "today")
    @Test fun `today morning in English`() = shoot("today-en", "today", lang = "en", variants = fold)
    @Test fun `today night not in yet`() = shoot("today-wait", "today", "adr-t2-night-pending")
    @Test fun `today night missing`() = shoot("today-missing", "today", "status-missing", variants = fold)
    @Test fun `today warming up`() = shoot("today-new", "today", "adr-t3-new")
    @Test fun `today evening`() = shoot("today-evening", "today", "adr-t5-evening")
    @Test fun `today evening busy`() = shoot("today-evening-busy", "today", "adr-t5-evening-busy", variants = fold)
    @Test fun `today after a session`() = shoot("today-after", "today", "adr-t6-after-session", variants = fold)
    @Test fun `today rest day`() = shoot("today-rest", "today", "status-rest", variants = fold)
    @Test fun `today no training`() = shoot("today-notraining", "today", "adr-t7-no-training", variants = fold)
    @Test fun `today feel higher`() = shoot("today-feel-higher", "today", "adr-t8-feel-higher", variants = fold)
    @Test fun `today feel lower`() = shoot("today-feel-lower", "today", "adr-t8-feel-lower", variants = fold)
    @Test fun `today three spots`() = shoot("today-spots", "today", "status-spots", variants = fold + Snapshots.V3[3])
    @Test fun `today good day`() = shoot("today-good", "today", "adr-t1-good-day", variants = fold)
    @Test fun `verloop`() = shoot("verloop", "days")
    @Test fun `alle cijfers`() = shoot("cijfers", "today", detail = "cijfers")
    @Test fun `healing spot page`() = shoot("heal", "today", detail = "heal:gastrocnemius-right")
    @Test fun `presteren page`() = shoot("presteren", "today", detail = "presteren", variants = fold + Snapshots.V3[3])
    @Test fun `herstel page`() = shoot("herstel", "today", detail = "herstel", variants = fold + Snapshots.V3[3])
    @Test fun `slaap page`() = shoot("slaap", "today", detail = "slaap", variants = fold + Snapshots.V3[3])
}
