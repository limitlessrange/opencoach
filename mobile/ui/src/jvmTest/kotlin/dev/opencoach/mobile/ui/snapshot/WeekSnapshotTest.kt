package dev.opencoach.mobile.ui.snapshot

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0020 "Fitter of voorzichtig" shots: the Today row, the page (phone and iPad width) and Verloop:
 * `./gradlew :mobile-ui:snapshots --tests '*Week*'`; PNGs in ui/build/snapshots/week-<name>/.
 */
class WeekSnapshotTest {
    private val shots: File? = System.getProperty("gc.shots.week")?.let(::File)

    private val phone = listOf(Variant("393-light", 393, 852), Variant("393-dark", 393, 852, dark = true))
    private val phoneLong = listOf(Variant("393-long-light", 393, 1700), Variant("393-long-dark", 393, 1700, dark = true), Variant("393-long-ax3", 393, 3600, ax3 = true))
    private val pad = listOf(Variant("1180-light", 1180, 1000), Variant("1180-dark", 1180, 1000, dark = true))
    /** iPad Air 11 portrait: one column, one-line evidence rows (D28 note). */
    private val padPortrait = listOf(Variant("740-light", 740, 1100))

    private fun shoot(name: String, tab: String, status: String, detail: String? = null, week: String? = null, lang: String = "nl", variants: List<Variant>) {
        val files = Snapshots.render("week-$name", tab, variants, status = status, detail = detail, lang = lang, week = week)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        shots?.let { dir -> dir.mkdirs(); files.forEach { f -> f.copyTo(File(dir, "$name-${f.name}"), overwrite = true) } }
    }

    @Test fun `today row early warning in the status story`() = shoot("today-early", "today", "status", week = "adr20-status-early-watch", variants = phone + pad)
    @Test fun `today row fitter`() = shoot("today-fitter", "today", "adr20-status-fitter", variants = phone.take(1) + pad.take(1))
    @Test fun `page fitter`() = shoot("page-fitter", "today", "adr20-status-fitter", detail = "week", variants = phoneLong + pad + padPortrait)
    // ADR 0048 R23: no row has a mark, so there is no key line (default size, iPad and the largest text size).
    @Test fun `page stable`() = shoot("page-stable", "today", "adr20-status-stable", detail = "week", variants = phoneLong.take(1) + pad.take(1) + Variant("393-long-ax5", 393, 4200, ax5 = true))

    // ADR 0048 R32: Vandaag at 12:00 with a session that was over at 08:30 ("tijd voorbij") above one that is still to come.
    @Test fun `today with a session that is over`() {
        val w = kotlinx.serialization.json.Json.parseToJsonElement(File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "plan-week-accepted.json").readText()).jsonObject
        val today = w.getValue("acceptedToday").jsonArray.map { it.jsonObject }
        val yoga = JsonObject(today.first() + mapOf(
            "id" to JsonPrimitive(82), "kind" to JsonPrimitive("YOGA"), "title" to JsonPrimitive("Yoga"), "intensity" to JsonPrimitive("LIGHT"),
            "start" to JsonPrimitive("08:00"), "minutes" to JsonPrimitive(30), "fixed" to JsonPrimitive(false),
        ))
        val week = JsonObject(w + ("acceptedToday" to JsonArray(listOf(yoga) + today))).toString()
        val files = Snapshots.render("week-today-passed", "today", phone + Variant("393-ax5-light", 393, 4200, ax5 = true), routes = mapOf("/api/week" to week))
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
    @Test fun `page watch`() = shoot("page-watch", "today", "adr20-status-watch", detail = "week", variants = phoneLong.take(2) + pad.take(1) + Variant("393-long-ax5", 393, 8500, ax5 = true) + Variant("320-long-ax5", 320, 10000, ax5 = true) + Variant("1180-ax5", 1180, 4200, ax5 = true))
    @Test fun `page early warning`() = shoot("page-early", "today", "adr20-status-early-watch", detail = "week", variants = phoneLong + pad + padPortrait)
    @Test fun `page learning`() = shoot("page-new", "today", "adr20-status-new", detail = "week", variants = phoneLong.take(1))
    @Test fun `page early warning in English`() = shoot("page-early-en", "today", "adr20-status-early-watch", detail = "week", lang = "en", variants = phoneLong.take(1) + pad.take(1))
    @Test fun `verloop with the week words`() = shoot("verloop", "days", "adr20-status-watch", variants = listOf(Variant("393-long-light", 393, 1500), Variant("393-long-dark", 393, 1500, dark = true), Variant("1180-light", 1180, 900)))
}
